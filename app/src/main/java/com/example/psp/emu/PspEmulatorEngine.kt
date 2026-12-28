package com.example.psp.emu

import android.graphics.Bitmap
import com.example.psp.fs.IsoCsoReader
import com.example.psp.fs.PbpParser
import com.example.psp.fs.PspGameEntry
import com.example.psp.fs.PspGameFormat
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.File

data class EmulatorTelemetry(
  val fps: Int = 0,
  val instructionsPerSecond: Long = 0L,
  val pcHex: String = "0x08800000",
  val statusMessage: String = "Ready",
  val isRunning: Boolean = false,
  val isEncryptedPrxNotice: Boolean = false,
  val bootHeaderHex: String = "",
)

class PspEmulatorEngine {
  val memory = PspMemory()
  val kernel = PspHleKernel(memory)
  val cpu = MipsCpu(memory) { code, c -> kernel.handleSyscall(code, c) }

  private val pixelBuffer = IntArray(PspHleKernel.SCREEN_WIDTH * PspHleKernel.SCREEN_HEIGHT)
  private val _frameBitmap = MutableStateFlow<Bitmap?>(null)
  val frameBitmap: StateFlow<Bitmap?> = _frameBitmap.asStateFlow()

  private val _telemetry = MutableStateFlow(EmulatorTelemetry())
  val telemetry: StateFlow<EmulatorTelemetry> = _telemetry.asStateFlow()

  private var runnerJob: Job? = null
  private var activeScope: CoroutineScope? = null

  fun loadAndStart(game: PspGameEntry, scope: CoroutineScope, soundEnabled: Boolean) {
    stop()
    activeScope = scope
    memory.reset()
    kernel.reset()
    kernel.soundEnabled = soundEnabled

    val file = File(game.filePath)
    val binaryBytes: ByteArray? = when (game.format) {
      PspGameFormat.PBP, PspGameFormat.PS1_PBP -> PbpParser.parse(file, includeDataPsp = true)?.second
      PspGameFormat.ELF, PspGameFormat.PSX_EXE -> if (file.exists()) file.readBytes() else null
      PspGameFormat.ISO, PspGameFormat.CSO -> IsoCsoReader.extractBootBinary(file)
      PspGameFormat.PS1_BIN -> {
        val header = ByteArray(minOf(file.length(), 256 * 1024L).toInt())
        file.inputStream().use { it.read(header) }
        if (com.example.psp.fs.PsxDiscReader.isPsxExe(header)) header else null
      }
    }

    if (binaryBytes == null || binaryBytes.isEmpty()) {
      val msg = if (game.format == PspGameFormat.PS1_BIN || game.format == PspGameFormat.PS1_PBP) {
        "PS1 Disc Image (${game.discId}) inspected. Full commercial PS1 POPS/BIOS disc emulation requires an unencrypted PS-X EXE or MIPS homebrew binary."
      } else {
        "Unable to locate bootable binary in ${game.relativePath}"
      }
      _telemetry.value = EmulatorTelemetry(
        statusMessage = msg,
        isRunning = false,
        isEncryptedPrxNotice = game.format == PspGameFormat.PS1_BIN || game.format == PspGameFormat.PS1_PBP,
      )
      return
    }

    val loadResult = PspElfLoader.loadElf(binaryBytes, memory)
    if (!loadResult.success) {
      val headerHex = binaryBytes.take(16).joinToString(" ") { "%02X".format(it) }
      _telemetry.value = EmulatorTelemetry(
        statusMessage = loadResult.message,
        isRunning = false,
        isEncryptedPrxNotice = loadResult.isEncryptedPrx || game.format == PspGameFormat.PS1_PBP,
        bootHeaderHex = headerHex,
      )
      return
    }

    cpu.reset(entryPc = loadResult.entryPoint, stackPointer = if (memory.ps1Mode) 0x801FFF00.toInt() else 0x08FF0000)
    startLoop(scope)
  }

  fun setPaused(paused: Boolean) {
    if (paused) {
      runnerJob?.cancel()
      runnerJob = null
      _telemetry.value = _telemetry.value.copy(isRunning = false, statusMessage = "Paused")
    } else if (activeScope != null && !cpu.halted && !_telemetry.value.isEncryptedPrxNotice) {
      startLoop(activeScope!!)
    }
  }

  fun setButton(buttonMask: Int, down: Boolean) {
    kernel.pressedButtons = if (down) {
      kernel.pressedButtons or buttonMask
    } else {
      kernel.pressedButtons and buttonMask.inv()
    }
  }

  fun setAnalog(nx: Float, ny: Float) {
    kernel.analogX = ((nx.coerceIn(-1f, 1f) + 1f) * 127.5f).toInt().coerceIn(0, 255)
    kernel.analogY = ((ny.coerceIn(-1f, 1f) + 1f) * 127.5f).toInt().coerceIn(0, 255)
  }

  fun captureStateBytes(): ByteArray {
    val baos = ByteArrayOutputStream()
    DataOutputStream(baos).use { dos ->
      dos.writeInt(0x50535053) // "PSPS"
      cpu.serializeInto(dos)
      memory.serializeInto(dos)
    }
    return baos.toByteArray()
  }

  fun restoreStateBytes(bytes: ByteArray): Boolean {
    return try {
      DataInputStream(ByteArrayInputStream(bytes)).use { dis ->
        if (dis.readInt() != 0x50535053) return false
        cpu.deserializeFrom(dis)
        memory.deserializeFrom(dis)
      }
      renderFrameSnapshot()
      true
    } catch (_: Exception) {
      false
    }
  }

  fun captureScreenshotPng(): ByteArray? {
    val bmp = _frameBitmap.value ?: return null
    val out = ByteArrayOutputStream()
    bmp.compress(Bitmap.CompressFormat.PNG, 100, out)
    return out.toByteArray()
  }

  fun stop() {
    runnerJob?.cancel()
    runnerJob = null
    cpu.halted = true
    _telemetry.value = EmulatorTelemetry(isRunning = false, statusMessage = "Stopped")
  }

  private fun startLoop(scope: CoroutineScope) {
    runnerJob?.cancel()
    runnerJob = scope.launch(Dispatchers.Default) {
      var framesThisSecond = 0
      var lastFpsTime = System.currentTimeMillis()
      var lastInstrCount = cpu.totalInstructions

      _telemetry.value = _telemetry.value.copy(isRunning = true, statusMessage = "MIPS R4000 Active")

      while (isActive && !cpu.halted && !kernel.exitRequested) {
        val frameStart = System.currentTimeMillis()
        kernel.frameReady = false

        var steps = 0
        val maxStepsPerFrame = 80_000
        while (steps < maxStepsPerFrame && !kernel.frameReady && !cpu.halted) {
          cpu.step()
          steps++
        }

        renderFrameSnapshot()
        framesThisSecond++

        val now = System.currentTimeMillis()
        if (now - lastFpsTime >= 1000L) {
          val ips = cpu.totalInstructions - lastInstrCount
          lastInstrCount = cpu.totalInstructions
          _telemetry.value = EmulatorTelemetry(
            fps = framesThisSecond,
            instructionsPerSecond = ips,
            pcHex = "0x%08X".format(cpu.pc),
            statusMessage = "Running",
            isRunning = true,
          )
          framesThisSecond = 0
          lastFpsTime = now
        }

        val elapsed = System.currentTimeMillis() - frameStart
        val sleepMs = (16L - elapsed).coerceAtLeast(1L)
        delay(sleepMs)
      }

      _telemetry.value = _telemetry.value.copy(isRunning = false, statusMessage = "Exited to XMB")
    }
  }

  private fun renderFrameSnapshot() {
    kernel.copyFramebufferToPixels(pixelBuffer)
    val bmp = Bitmap.createBitmap(
      pixelBuffer,
      PspHleKernel.SCREEN_WIDTH,
      PspHleKernel.SCREEN_HEIGHT,
      Bitmap.Config.ARGB_8888,
    )
    _frameBitmap.value = bmp
  }
}
