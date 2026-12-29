package com.example.psp.emu

import android.graphics.Bitmap
import com.example.psp.fs.IsoCsoReader
import com.example.psp.fs.PbpParser
import com.example.psp.fs.PspGameEntry
import com.example.psp.fs.PspGameFormat
import com.example.psp.fs.PsxDiscReader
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
  val engineCore: String = "PPSSPP-HLE",
  val discDetail: String = "",
)

/**
 * Dual-core HLE emulator orchestrator:
 * - PSP (.ISO / .CSO / .PBP / .ELF) -> PPSSPP-aligned HLE Allegrex core
 * - PS1 (.BIN / .IMG / .EXE) & PS1-to-PSP (EBOOT.PBP PSISOIMG0000) -> DuckStation-aligned HLE R3000A core
 */
class PspEmulatorEngine {
  val memory = PspMemory()
  val kernel = PspHleKernel(memory)
  val psx = PsxSubsystem(memory, kernel)
  val cpu = MipsCpu(
    memory = memory,
    onSyscall = { code, c -> kernel.handleSyscall(code, c) },
    onBiosCall = { vec, c -> psx.handleBiosCall(vec, c) },
  )

  private val pixelBuffer = IntArray(PspHleKernel.SCREEN_WIDTH * PspHleKernel.SCREEN_HEIGHT)
  private val _frameBitmap = MutableStateFlow<Bitmap?>(null)
  val frameBitmap: StateFlow<Bitmap?> = _frameBitmap.asStateFlow()

  private val _telemetry = MutableStateFlow(EmulatorTelemetry())
  val telemetry: StateFlow<EmulatorTelemetry> = _telemetry.asStateFlow()

  private var runnerJob: Job? = null
  private var activeScope: CoroutineScope? = null
  private var activeCoreName: String = "PPSSPP-HLE"

  fun loadAndStart(
    game: PspGameEntry,
    scope: CoroutineScope,
    soundEnabled: Boolean,
    msRootOverride: File? = null,
  ) {
    stop()
    activeScope = scope
    val isPs1Format = game.format == PspGameFormat.PS1_BIN ||
      game.format == PspGameFormat.PS1_PBP ||
      game.format == PspGameFormat.PSX_EXE
    activeCoreName = if (isPs1Format) "DuckStation-HLE" else "PPSSPP-HLE"

    _telemetry.value = EmulatorTelemetry(
      statusMessage = "Loading ${game.title}...",
      isRunning = false,
      engineCore = activeCoreName,
      discDetail = "${game.format.name} • ${game.discId}",
    )

    runnerJob = scope.launch(Dispatchers.IO) {
      memory.reset(enablePs1Mode = isPs1Format)
      memory.psxMmio = if (isPs1Format) psx else null
      kernel.reset()
      kernel.soundEnabled = soundEnabled
      if (isPs1Format) psx.reset()

      val file = File(game.filePath)
      val msRoot = msRootOverride ?: file.parentFile?.let { dir ->
        var cur: File? = dir
        while (cur != null && cur.name != "PSP" && cur.name != "ISO") {
          cur = cur.parentFile
        }
        cur?.parentFile ?: file.parentFile
      }
      kernel.setMemoryStickRoot(msRoot)

      val (binaryBytes, discDiagnostic, bootHexHint) = resolveBootBinary(game, file)

      if (binaryBytes == null || binaryBytes.isEmpty()) {
        val fallbackMsg = discDiagnostic.ifBlank {
          "Unable to locate bootable binary in ${game.relativePath}"
        }
        _telemetry.value = EmulatorTelemetry(
          statusMessage = fallbackMsg,
          isRunning = false,
          isEncryptedPrxNotice = true,
          bootHeaderHex = bootHexHint,
          engineCore = activeCoreName,
          discDetail = "${game.format.name} • ${game.discId}",
        )
        return@launch
      }

      val loadResult = PspElfLoader.loadElf(binaryBytes, memory)
      if (!loadResult.success) {
        val headerHex = bootHexHint.ifBlank {
          binaryBytes.take(16).joinToString(" ") { "%02X".format(it) }
        }
        _telemetry.value = EmulatorTelemetry(
          statusMessage = loadResult.message,
          isRunning = false,
          isEncryptedPrxNotice = true,
          bootHeaderHex = headerHex,
          engineCore = activeCoreName,
          discDetail = discDiagnostic.ifBlank { "${game.format.name} • ${game.discId}" },
        )
        return@launch
      }

      if (loadResult.isPs1Exe || memory.ps1Mode) {
        activeCoreName = "DuckStation-HLE"
        memory.ps1Mode = true
        memory.psxMmio = psx
        memory.writeWord(0x000000A0, 0x03E00008)
        memory.writeWord(0x000000B0, 0x03E00008)
        memory.writeWord(0x000000C0, 0x03E00008)
      }

      cpu.reset(
        entryPc = loadResult.entryPoint,
        stackPointer = loadResult.stackPointer,
        globalPointer = loadResult.globalPointer,
      )
      _telemetry.value = EmulatorTelemetry(
        pcHex = "0x%08X".format(loadResult.entryPoint),
        statusMessage = loadResult.message,
        isRunning = true,
        engineCore = activeCoreName,
        discDetail = discDiagnostic,
      )
      runEmulationLoop(game, isPs1Format)
    }
  }

  private fun resolveBootBinary(game: PspGameEntry, file: File): Triple<ByteArray?, String, String> {
    return when (game.format) {
      PspGameFormat.PS1_BIN -> {
        val extraction = PsxDiscReader.extractPsxExeFromDisc(file)
        val detail = buildString {
          append(extraction.discInfo.discId)
          if (extraction.discInfo.totalSectors > 0) {
            append(" • ${extraction.discInfo.totalSectors} sectors (${extraction.discInfo.sectorSize}B)")
          }
          if (!extraction.discInfo.bootExePath.isNullOrBlank()) {
            append(" • BOOT=${extraction.discInfo.bootExePath}")
          }
        }
        Triple(extraction.exeBytes, extraction.message.ifBlank { detail }, "")
      }

      PspGameFormat.PS1_PBP -> {
        val parsed = PbpParser.parse(file, includeDataPsp = true)
        val contents = parsed?.first
        val dataPsp = parsed?.second
        // First try unencrypted PS-X EXE / ELF inside DATA.PSP
        if (dataPsp != null && dataPsp.isNotEmpty() && PsxDiscReader.isPsxExe(dataPsp)) {
          return Triple(dataPsp, "PS1-to-PSP unencrypted PS-X EXE payload", "")
        }
        // Next inspect DATA.PSAR (PSISOIMG0000 / PSTITLEIMG0000)
        if (contents != null && contents.dataPsarOffset > 0L) {
          val psarExtraction = PsxDiscReader.extractUnencryptedPsxExeFromPbp(
            pbpFile = file,
            dataPsarOffset = contents.dataPsarOffset,
            fallbackTitle = game.title,
          )
          if (psarExtraction != null) {
            val hdrHex = psarExtraction.psarInfo?.headerHex.orEmpty()
            return Triple(psarExtraction.exeBytes, psarExtraction.message, hdrHex)
          }
        }
        // Fallback: hand DATA.PSP to loader so ~PSP encrypted PRX or ELF is diagnosed accurately
        val hex = dataPsp?.take(16)?.joinToString(" ") { "%02X".format(it) }.orEmpty()
        Triple(
          dataPsp,
          "PS1-to-PSP EBOOT (${game.discId}) requires an unencrypted PSISOIMG0000 ISO or PS-X EXE payload for DuckStation-HLE boot.",
          hex,
        )
      }

      PspGameFormat.PSX_EXE -> {
        val bytes = if (file.exists()) file.readBytes() else null
        Triple(bytes, "Standalone PS-X EXE • ${game.discId}", "")
      }

      PspGameFormat.PBP -> {
        val bytes = PbpParser.parse(file, includeDataPsp = true)?.second
        Triple(bytes, "PSP EBOOT.PBP • ${game.discId}", "")
      }

      PspGameFormat.ELF -> {
        val bytes = if (file.exists()) file.readBytes() else null
        Triple(bytes, "PSP MIPS ELF • ${game.discId}", "")
      }

      PspGameFormat.ISO, PspGameFormat.CSO -> {
        val bytes = IsoCsoReader.extractBootBinary(file)
        val hex = bytes?.take(16)?.joinToString(" ") { "%02X".format(it) }.orEmpty()
        val msg = if (bytes == null) {
          "Unable to locate PSP_GAME/SYSDIR/BOOT.BIN or EBOOT.BIN in ${game.relativePath}."
        } else {
          "${game.format.name} • ${game.discId}"
        }
        Triple(bytes, msg, hex)
      }
    }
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
    _frameBitmap.value = null
    _telemetry.value = EmulatorTelemetry(isRunning = false, statusMessage = "Stopped", engineCore = activeCoreName)
  }

  private fun startLoop(scope: CoroutineScope) {
    runnerJob?.cancel()
    runnerJob = scope.launch(Dispatchers.Default) {
      runEmulationLoop(null, memory.ps1Mode)
    }
  }

  private suspend fun runEmulationLoop(game: PspGameEntry?, isPs1Format: Boolean) {
    var framesThisSecond = 0
    var totalFrames = 0
    var hasVisibleFrame = false
    var lastFpsTime = System.currentTimeMillis()
    var lastInstrCount = cpu.totalInstructions

    _telemetry.value = _telemetry.value.copy(
      isRunning = true,
      statusMessage = if (memory.ps1Mode) "R3000A Active ($activeCoreName)" else "Allegrex Active ($activeCoreName)",
      engineCore = activeCoreName,
    )

    while (kotlinx.coroutines.currentCoroutineContext().isActive && !cpu.halted && !kernel.exitRequested) {
      val frameStart = System.currentTimeMillis()
      kernel.frameReady = false

      var steps = 0
      val maxStepsPerFrame = 80_000
      while (steps < maxStepsPerFrame && !kernel.frameReady && !cpu.halted) {
        cpu.step()
        steps++
      }

      if (memory.ps1Mode) {
        psx.tickVBlank()
      }

      val visible = renderFrameSnapshot()
      if (visible) hasVisibleFrame = true
      framesThisSecond++
      totalFrames++

      // If a commercial game stalls on black screen due to unsupported Allegrex/VFPU/GPU/syscall features,
      // show a clear Boot Inspector with one-tap handoff to PPSSPP or DuckStation instead of a black box.
      val isCommercial = game != null && (game.format == PspGameFormat.ISO || game.format == PspGameFormat.CSO || game.isEncryptedPrx || game.format == PspGameFormat.PS1_PBP || game.format == PspGameFormat.PS1_BIN)
      if (!hasVisibleFrame && totalFrames >= 75 && (cpu.unhandledOpcodes > 0 || kernel.unhandledSyscalls > 0 || isCommercial)) {
        cpu.halted = true
        val targetApp = if (isPs1Format) "DuckStation" else "PPSSPP"
        val details = buildString {
          append("No display output after $totalFrames frames in the built-in Kotlin HLE core. ")
          if (cpu.unhandledOpcodes > 0) append("Hit ${cpu.unhandledOpcodes} unsupported opcode(s) (last 0x%08X @ 0x%08X). ".format(cpu.lastUnhandledInstr, cpu.lastUnhandledPc))
          if (kernel.unhandledSyscalls > 0) append("Hit ${kernel.unhandledSyscalls} unsupported syscall(s). ")
          append("Commercial titles need native C++ $targetApp (full CPU/VFPU, 3D GPU, BIOS & audio).")
        }
        _frameBitmap.value = null
        _telemetry.value = EmulatorTelemetry(
          fps = 0,
          instructionsPerSecond = cpu.totalInstructions,
          pcHex = "0x%08X".format(cpu.pc),
          statusMessage = details,
          isRunning = false,
          isEncryptedPrxNotice = true,
          bootHeaderHex = "PC=0x%08X • OP=0x%08X".format(cpu.lastUnhandledPc, cpu.lastUnhandledInstr),
          engineCore = activeCoreName,
          discDetail = game?.let { "${it.format.name} • ${it.discId} • ${it.relativePath}" }.orEmpty(),
        )
        return
      }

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
          engineCore = activeCoreName,
          discDetail = if (memory.ps1Mode) psx.readConsoleSummary().take(80) else "${kernel.cpuClockMhz}/${kernel.busClockMhz} MHz",
        )
        framesThisSecond = 0
        lastFpsTime = now
      }

      val elapsed = System.currentTimeMillis() - frameStart
      val sleepMs = (16L - elapsed).coerceAtLeast(1L)
      delay(sleepMs)
    }

    if (kotlinx.coroutines.currentCoroutineContext().isActive && cpu.halted && !kernel.exitRequested && !hasVisibleFrame) {
      val targetApp = if (isPs1Format) "DuckStation" else "PPSSPP"
      _frameBitmap.value = null
      _telemetry.value = EmulatorTelemetry(
        pcHex = "0x%08X".format(cpu.pc),
        statusMessage = "Game halted before drawing a frame (PC=0x%08X, unhandled ops=${cpu.unhandledOpcodes}, syscalls=${kernel.unhandledSyscalls}). Use native C++ $targetApp to play this title.".format(cpu.pc),
        isRunning = false,
        isEncryptedPrxNotice = true,
        bootHeaderHex = "OP=0x%08X @ 0x%08X".format(cpu.lastUnhandledInstr, cpu.lastUnhandledPc),
        engineCore = activeCoreName,
        discDetail = game?.let { "${it.format.name} • ${it.discId}" }.orEmpty(),
      )
      return
    }

    _telemetry.value = _telemetry.value.copy(
      isRunning = false,
      statusMessage = "Exited to XMB",
      engineCore = activeCoreName,
    )
  }

  private fun renderFrameSnapshot(): Boolean {
    if (memory.ps1Mode) {
      psx.blitToArgbFramebuffer(pixelBuffer, PspHleKernel.SCREEN_WIDTH, PspHleKernel.SCREEN_HEIGHT)
    } else {
      kernel.copyFramebufferToPixels(pixelBuffer)
    }
    var nonBlack = false
    for (i in pixelBuffer.indices step 17) {
      if ((pixelBuffer[i] and 0x00FFFFFF) != 0) {
        nonBlack = true
        break
      }
    }
    val bmp = Bitmap.createBitmap(
      pixelBuffer,
      PspHleKernel.SCREEN_WIDTH,
      PspHleKernel.SCREEN_HEIGHT,
      Bitmap.Config.ARGB_8888,
    )
    _frameBitmap.value = bmp
    return nonBlack
  }
}
