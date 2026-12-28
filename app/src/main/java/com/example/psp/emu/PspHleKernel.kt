package com.example.psp.emu

import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import java.io.File
import java.io.RandomAccessFile
import kotlin.math.sin

object PspButtons {
  const val SELECT = 0x000001
  const val START = 0x000008
  const val UP = 0x000010
  const val RIGHT = 0x000020
  const val DOWN = 0x000040
  const val LEFT = 0x000080
  const val L_TRIGGER = 0x000100
  const val R_TRIGGER = 0x000200
  const val TRIANGLE = 0x001000
  const val CIRCLE = 0x002000
  const val CROSS = 0x004000
  const val SQUARE = 0x008000
  const val HOME = 0x010000
}

/**
 * PPSSPP-aligned High-Level Emulation (HLE) PSP OS kernel, sceDisplay, sceCtrl,
 * sceIo (ms0:/ sandboxed), sceRtc, scePower, sceGe, and Audio bridge.
 */
class PspHleKernel(
  private val memory: PspMemory,
) {
  companion object {
    const val SCREEN_WIDTH = 480
    const val SCREEN_HEIGHT = 272
    const val VRAM_STRIDE = 512

    // Standard + PPSSPP-aligned HLE Syscall numbers
    const val SYS_DISPLAY_WAIT_VBLANK = 0x2000
    const val SYS_CTRL_READ_BUFFER = 0x2001
    const val SYS_KERNEL_EXIT_GAME = 0x2002
    const val SYS_GET_TIME_LOW = 0x2003
    const val SYS_GE_CLEAR = 0x2004
    const val SYS_GE_FILL_RECT = 0x2005
    const val SYS_GE_FILL_CIRCLE = 0x2006
    const val SYS_GE_DRAW_TEXT = 0x2007
    const val SYS_AUDIO_BEEP = 0x2008
    const val SYS_DISPLAY_SET_FRAMEBUF = 0x2009
    const val SYS_GE_DRAW_GRID_PLASMA = 0x200A
    const val SYS_KERNEL_DELAY_THREAD = 0x200B
    const val SYS_RTC_GET_CURRENT_TICK = 0x200C
    const val SYS_POWER_SET_CLOCK_FREQ = 0x200D
    const val SYS_IO_OPEN = 0x200E
    const val SYS_IO_READ = 0x200F
    const val SYS_IO_CLOSE = 0x2010
    const val SYS_IO_WRITE = 0x2011
    const val SYS_GE_LIST_ENQUEUE = 0x2012
    const val SYS_GE_DRAW_SYNC = 0x2013
    const val SYS_DISPLAY_GET_MODE = 0x2014
    const val SYS_KERNEL_GET_SYSTEM_TIME_WIDE = 0x2015

    fun glyph5x7(ch: Char): IntArray = BitmapFont5x7.glyphFor(ch)
  }

  @Volatile var pressedButtons: Int = 0
  @Volatile var analogX: Int = 128 // 0..255 (128 center)
  @Volatile var analogY: Int = 128 // 0..255 (128 center)
  @Volatile var frameReady: Boolean = false
  @Volatile var exitRequested: Boolean = false
  @Volatile var soundEnabled: Boolean = true
  @Volatile var cpuClockMhz: Int = 222
  @Volatile var busClockMhz: Int = 111
  @Volatile var unhandledSyscalls: Int = 0

  var activeFrameBufAddr: Int = PspMemory.VRAM_BASE
  private var memoryStickRoot: File? = null
  private val openFds = mutableMapOf<Int, RandomAccessFile>()
  private var nextFd = 3
  private var nextGeListId = 1
  private val startNanos = System.nanoTime()
  private var lastBeepMs = 0L

  fun setMemoryStickRoot(root: File?) {
    memoryStickRoot = root
  }

  fun reset() {
    pressedButtons = 0
    analogX = 128
    analogY = 128
    frameReady = false
    exitRequested = false
    activeFrameBufAddr = PspMemory.VRAM_BASE
    cpuClockMhz = 222
    busClockMhz = 111
    unhandledSyscalls = 0
    nextGeListId = 1
    closeAllFds()
  }

  private fun closeAllFds() {
    openFds.values.forEach {
      try { it.close() } catch (_: Exception) {}
    }
    openFds.clear()
    nextFd = 3
  }

  fun handleSyscall(code: Int, cpu: MipsCpu) {
    when (code) {
      SYS_DISPLAY_WAIT_VBLANK -> {
        frameReady = true
        cpu.gpr[2] = 0
      }
      SYS_CTRL_READ_BUFFER -> {
        // $a0 = ptr to SceCtrlData { uint32 timestamp; uint32 buttons; uint8 lx; uint8 ly; ... }
        val ptr = cpu.gpr[4]
        val ts = ((System.nanoTime() - startNanos) / 1000L).toInt()
        if (ptr != 0) {
          memory.writeWord(ptr, ts)
          memory.writeWord(ptr + 4, pressedButtons)
          memory.writeByte(ptr + 8, analogX.coerceIn(0, 255))
          memory.writeByte(ptr + 9, analogY.coerceIn(0, 255))
        }
        cpu.gpr[2] = 1
      }
      SYS_KERNEL_EXIT_GAME -> {
        exitRequested = true
        cpu.halted = true
      }
      SYS_GET_TIME_LOW -> {
        cpu.gpr[2] = ((System.nanoTime() - startNanos) / 1000L).toInt()
      }
      SYS_KERNEL_GET_SYSTEM_TIME_WIDE -> {
        val us = (System.nanoTime() - startNanos) / 1000L
        cpu.gpr[2] = (us and 0xFFFFFFFFL).toInt()
        cpu.gpr[3] = ((us ushr 32) and 0xFFFFFFFFL).toInt()
      }
      SYS_KERNEL_DELAY_THREAD -> {
        val usec = cpu.gpr[4]
        if (usec >= 16_000) frameReady = true
        cpu.gpr[2] = 0
      }
      SYS_RTC_GET_CURRENT_TICK -> {
        val ptr = cpu.gpr[4]
        val tick = System.currentTimeMillis() * 1000L
        if (ptr != 0) {
          memory.writeWord(ptr, (tick and 0xFFFFFFFFL).toInt())
          memory.writeWord(ptr + 4, ((tick ushr 32) and 0xFFFFFFFFL).toInt())
        }
        cpu.gpr[2] = 0
      }
      SYS_POWER_SET_CLOCK_FREQ -> {
        cpuClockMhz = cpu.gpr[5].coerceIn(66, 333)
        busClockMhz = cpu.gpr[6].coerceIn(33, 166)
        cpu.gpr[2] = 0
      }
      SYS_DISPLAY_SET_FRAMEBUF -> {
        val addr = cpu.gpr[4]
        if (addr != 0) activeFrameBufAddr = addr
        cpu.gpr[2] = 0
      }
      SYS_DISPLAY_GET_MODE -> {
        // $a0 = mode*, $a1 = width*, $a2 = height*
        if (cpu.gpr[4] != 0) memory.writeWord(cpu.gpr[4], 0)
        if (cpu.gpr[5] != 0) memory.writeWord(cpu.gpr[5], SCREEN_WIDTH)
        if (cpu.gpr[6] != 0) memory.writeWord(cpu.gpr[6], SCREEN_HEIGHT)
        cpu.gpr[2] = 0
      }
      SYS_IO_OPEN -> handleIoOpen(cpu)
      SYS_IO_READ -> handleIoRead(cpu)
      SYS_IO_WRITE -> handleIoWrite(cpu)
      SYS_IO_CLOSE -> {
        val fd = cpu.gpr[4]
        val raf = openFds.remove(fd)
        try { raf?.close() } catch (_: Exception) {}
        cpu.gpr[2] = if (raf != null) 0 else -1
      }
      SYS_GE_LIST_ENQUEUE -> {
        cpu.gpr[2] = nextGeListId++
      }
      SYS_GE_DRAW_SYNC -> {
        cpu.gpr[2] = 0
      }
      SYS_GE_CLEAR -> {
        // $a0 = ARGB color
        val argb = cpu.gpr[4] or 0xFF000000.toInt()
        val baseIdx = ((activeFrameBufAddr and 0x1FFFFFFF) - PspMemory.VRAM_BASE) ushr 2
        if (baseIdx >= 0 && baseIdx + VRAM_STRIDE * SCREEN_HEIGHT <= memory.vram.size) {
          for (y in 0 until SCREEN_HEIGHT) {
            val row = baseIdx + y * VRAM_STRIDE
            memory.vram.fill(argb, row, row + SCREEN_WIDTH)
          }
        }
      }
      SYS_GE_FILL_RECT -> {
        // $a0 = x, $a1 = y, $a2 = w, $a3 = h, $t0 ($8) = ARGB color
        val x0 = cpu.gpr[4].coerceIn(0, SCREEN_WIDTH)
        val y0 = cpu.gpr[5].coerceIn(0, SCREEN_HEIGHT)
        val x1 = (cpu.gpr[4] + cpu.gpr[6]).coerceIn(0, SCREEN_WIDTH)
        val y1 = (cpu.gpr[5] + cpu.gpr[7]).coerceIn(0, SCREEN_HEIGHT)
        val color = cpu.gpr[8] or 0xFF000000.toInt()
        val baseIdx = ((activeFrameBufAddr and 0x1FFFFFFF) - PspMemory.VRAM_BASE) ushr 2
        if (x1 > x0 && y1 > y0 && baseIdx >= 0) {
          for (y in y0 until y1) {
            val row = baseIdx + y * VRAM_STRIDE
            memory.vram.fill(color, row + x0, row + x1)
          }
        }
      }
      SYS_GE_FILL_CIRCLE -> {
        // $a0 = cx, $a1 = cy, $a2 = radius, $a3 = ARGB color
        val cx = cpu.gpr[4]
        val cy = cpu.gpr[5]
        val r = cpu.gpr[6].coerceIn(1, 140)
        val color = cpu.gpr[7] or 0xFF000000.toInt()
        val r2 = r * r
        val baseIdx = ((activeFrameBufAddr and 0x1FFFFFFF) - PspMemory.VRAM_BASE) ushr 2
        val minY = (cy - r).coerceIn(0, SCREEN_HEIGHT - 1)
        val maxY = (cy + r).coerceIn(0, SCREEN_HEIGHT - 1)
        val minX = (cx - r).coerceIn(0, SCREEN_WIDTH - 1)
        val maxX = (cx + r).coerceIn(0, SCREEN_WIDTH - 1)
        for (y in minY..maxY) {
          val dy = y - cy
          val row = baseIdx + y * VRAM_STRIDE
          for (x in minX..maxX) {
            val dx = x - cx
            if (dx * dx + dy * dy <= r2) {
              memory.vram[row + x] = color
            }
          }
        }
      }
      SYS_GE_DRAW_TEXT -> {
        // $a0 = x, $a1 = y, $a2 = string addr, $a3 = ARGB color, $t0 ($8) = scale (1..3)
        val x = cpu.gpr[4]
        val y = cpu.gpr[5]
        val strAddr = cpu.gpr[6]
        val color = cpu.gpr[7] or 0xFF000000.toInt()
        val scale = cpu.gpr[8].coerceIn(1, 3)
        val text = memory.readAsciiString(strAddr, 64)
        drawBitmapText(x, y, text, color, scale)
      }
      SYS_AUDIO_BEEP -> {
        // $a0 = freqHz, $a1 = durationMs
        val now = System.currentTimeMillis()
        if (soundEnabled && now - lastBeepMs > 45L) {
          lastBeepMs = now
          playToneAsync(cpu.gpr[4].coerceIn(120, 2400), cpu.gpr[5].coerceIn(20, 180))
        }
      }
      SYS_GE_DRAW_GRID_PLASMA -> {
        // $a0 = tick, $a1 = speedMul, $a2 = hueShift
        val tick = cpu.gpr[4]
        val baseIdx = ((activeFrameBufAddr and 0x1FFFFFFF) - PspMemory.VRAM_BASE) ushr 2
        for (y in 0 until SCREEN_HEIGHT step 2) {
          val row0 = baseIdx + y * VRAM_STRIDE
          val row1 = baseIdx + (y + 1) * VRAM_STRIDE
          for (x in 0 until SCREEN_WIDTH step 2) {
            val v = ((x + tick * 2) xor (y + tick)) + ((x * y + tick * 5) ushr 6)
            val r = (30 + ((v * 3) and 0x7F)).coerceIn(0, 255)
            val g = (80 + (((v + tick) * 2) and 0x9F)).coerceIn(0, 255)
            val b = (160 + ((v * 5) and 0x5F)).coerceIn(0, 255)
            val col = (0xFF shl 24) or (r shl 16) or (g shl 8) or b
            memory.vram[row0 + x] = col
            memory.vram[row0 + x + 1] = col
            memory.vram[row1 + x] = col
            memory.vram[row1 + x + 1] = col
          }
        }
      }
      else -> {
        unhandledSyscalls++
        cpu.gpr[2] = 0
      }
    }
  }

  private fun handleIoOpen(cpu: MipsCpu) {
    val root = memoryStickRoot ?: run { cpu.gpr[2] = -1; return }
    val rawPath = memory.readAsciiString(cpu.gpr[4], 160)
    val rel = rawPath.removePrefix("ms0:/").removePrefix("ms0:").trimStart('/')
    val flags = cpu.gpr[5]
    val writable = (flags and 0x0002) != 0 || (flags and 0x0200) != 0
    try {
      val rootCanon = root.canonicalFile
      val target = File(rootCanon, rel).canonicalFile
      if (!target.path.startsWith(rootCanon.path + File.separator) && target != rootCanon) {
        cpu.gpr[2] = -1
        return
      }
      if (writable) target.parentFile?.mkdirs()
      if (!writable && !target.exists()) {
        cpu.gpr[2] = -1
        return
      }
      val fd = nextFd++
      openFds[fd] = RandomAccessFile(target, if (writable) "rw" else "r")
      cpu.gpr[2] = fd
    } catch (_: Exception) {
      cpu.gpr[2] = -1
    }
  }

  private fun handleIoRead(cpu: MipsCpu) {
    val raf = openFds[cpu.gpr[4]] ?: run { cpu.gpr[2] = -1; return }
    val dst = cpu.gpr[5]
    val len = cpu.gpr[6].coerceIn(0, 256 * 1024)
    val buf = ByteArray(len)
    val read = try { raf.read(buf) } catch (_: Exception) { -1 }
    if (read > 0) memory.writeBytes(dst, buf, 0, read)
    cpu.gpr[2] = read.coerceAtLeast(0)
  }

  private fun handleIoWrite(cpu: MipsCpu) {
    val raf = openFds[cpu.gpr[4]] ?: run { cpu.gpr[2] = -1; return }
    val src = cpu.gpr[5]
    val len = cpu.gpr[6].coerceIn(0, 256 * 1024)
    val buf = ByteArray(len) { i -> memory.readByte(src + i).toByte() }
    try {
      raf.write(buf)
      cpu.gpr[2] = len
    } catch (_: Exception) {
      cpu.gpr[2] = -1
    }
  }

  fun copyFramebufferToPixels(dest: IntArray) {
    val baseIdx = ((activeFrameBufAddr and 0x1FFFFFFF) - PspMemory.VRAM_BASE) ushr 2
    if (baseIdx < 0 || baseIdx + VRAM_STRIDE * SCREEN_HEIGHT > memory.vram.size) return
    for (y in 0 until SCREEN_HEIGHT) {
      System.arraycopy(memory.vram, baseIdx + y * VRAM_STRIDE, dest, y * SCREEN_WIDTH, SCREEN_WIDTH)
    }
  }

  private fun drawBitmapText(startX: Int, startY: Int, text: String, color: Int, scale: Int) {
    val baseIdx = ((activeFrameBufAddr and 0x1FFFFFFF) - PspMemory.VRAM_BASE) ushr 2
    var cursorX = startX
    for (ch in text) {
      val glyph = BitmapFont5x7.glyphFor(ch)
      for (row in 0 until 7) {
        val bits = glyph[row]
        for (col in 0 until 5) {
          if ((bits and (1 shl (4 - col))) != 0) {
            for (sy in 0 until scale) {
              val py = startY + row * scale + sy
              if (py !in 0 until SCREEN_HEIGHT) continue
              for (sx in 0 until scale) {
                val px = cursorX + col * scale + sx
                if (px in 0 until SCREEN_WIDTH) {
                  memory.vram[baseIdx + py * VRAM_STRIDE + px] = color
                }
              }
            }
          }
        }
      }
      cursorX += 6 * scale
    }
  }

  private fun playToneAsync(freqHz: Int, durationMs: Int) {
    Thread {
      try {
        val sampleRate = 22050
        val count = (sampleRate * durationMs) / 1000
        val buf = ShortArray(count)
        for (i in 0 until count) {
          val env = 1.0 - (i.toDouble() / count)
          val s = sin(2.0 * Math.PI * freqHz * i / sampleRate)
          buf[i] = (s * 4500.0 * env).toInt().toShort()
        }
        val track = AudioTrack.Builder()
          .setAudioAttributes(
            AudioAttributes.Builder()
              .setUsage(AudioAttributes.USAGE_GAME)
              .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
              .build(),
          )
          .setAudioFormat(
            AudioFormat.Builder()
              .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
              .setSampleRate(sampleRate)
              .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
              .build(),
          )
          .setBufferSizeInBytes(buf.size * 2)
          .setTransferMode(AudioTrack.MODE_STATIC)
          .build()
        track.write(buf, 0, buf.size)
        track.play()
        Thread.sleep(durationMs.toLong() + 30L)
        track.release()
      } catch (_: Throwable) {
      }
    }.start()
  }
}

private object BitmapFont5x7 {
  private val glyphs: Map<Char, IntArray> = mapOf(
    'A' to intArrayOf(0b01110, 0b10001, 0b10001, 0b11111, 0b10001, 0b10001, 0b10001),
    'B' to intArrayOf(0b11110, 0b10001, 0b10001, 0b11110, 0b10001, 0b10001, 0b11110),
    'C' to intArrayOf(0b01110, 0b10001, 0b10000, 0b10000, 0b10000, 0b10001, 0b01110),
    'D' to intArrayOf(0b11100, 0b10010, 0b10001, 0b10001, 0b10001, 0b10010, 0b11100),
    'E' to intArrayOf(0b11111, 0b10000, 0b10000, 0b11110, 0b10000, 0b10000, 0b11111),
    'F' to intArrayOf(0b11111, 0b10000, 0b10000, 0b11110, 0b10000, 0b10000, 0b10000),
    'G' to intArrayOf(0b01110, 0b10001, 0b10000, 0b10111, 0b10001, 0b10001, 0b01111),
    'H' to intArrayOf(0b10001, 0b10001, 0b10001, 0b11111, 0b10001, 0b10001, 0b10001),
    'I' to intArrayOf(0b01110, 0b00100, 0b00100, 0b00100, 0b00100, 0b00100, 0b01110),
    'J' to intArrayOf(0b00111, 0b00010, 0b00010, 0b00010, 0b10010, 0b10010, 0b01100),
    'K' to intArrayOf(0b10001, 0b10010, 0b10100, 0b11000, 0b10100, 0b10010, 0b10001),
    'L' to intArrayOf(0b10000, 0b10000, 0b10000, 0b10000, 0b10000, 0b10000, 0b11111),
    'M' to intArrayOf(0b10001, 0b11011, 0b10101, 0b10101, 0b10001, 0b10001, 0b10001),
    'N' to intArrayOf(0b10001, 0b11001, 0b10101, 0b10011, 0b10001, 0b10001, 0b10001),
    'O' to intArrayOf(0b01110, 0b10001, 0b10001, 0b10001, 0b10001, 0b10001, 0b01110),
    'P' to intArrayOf(0b11110, 0b10001, 0b10001, 0b11110, 0b10000, 0b10000, 0b10000),
    'Q' to intArrayOf(0b01110, 0b10001, 0b10001, 0b10001, 0b10101, 0b10010, 0b01101),
    'R' to intArrayOf(0b11110, 0b10001, 0b10001, 0b11110, 0b10100, 0b10010, 0b10001),
    'S' to intArrayOf(0b01111, 0b10000, 0b10000, 0b01110, 0b00001, 0b00001, 0b11110),
    'T' to intArrayOf(0b11111, 0b00100, 0b00100, 0b00100, 0b00100, 0b00100, 0b00100),
    'U' to intArrayOf(0b10001, 0b10001, 0b10001, 0b10001, 0b10001, 0b10001, 0b01110),
    'V' to intArrayOf(0b10001, 0b10001, 0b10001, 0b10001, 0b10001, 0b01010, 0b00100),
    'W' to intArrayOf(0b10001, 0b10001, 0b10001, 0b10101, 0b10101, 0b11011, 0b10001),
    'X' to intArrayOf(0b10001, 0b10001, 0b01010, 0b00100, 0b01010, 0b10001, 0b10001),
    'Y' to intArrayOf(0b10001, 0b10001, 0b01010, 0b00100, 0b00100, 0b00100, 0b00100),
    'Z' to intArrayOf(0b11111, 0b00001, 0b00010, 0b00100, 0b01000, 0b10000, 0b11111),
    '0' to intArrayOf(0b01110, 0b10001, 0b10011, 0b10101, 0b11001, 0b10001, 0b01110),
    '1' to intArrayOf(0b00100, 0b01100, 0b00100, 0b00100, 0b00100, 0b00100, 0b01110),
    '2' to intArrayOf(0b01110, 0b10001, 0b00001, 0b00110, 0b01000, 0b10000, 0b11111),
    '3' to intArrayOf(0b11110, 0b00001, 0b00001, 0b01110, 0b00001, 0b00001, 0b11110),
    '4' to intArrayOf(0b00010, 0b00110, 0b01010, 0b10010, 0b11111, 0b00010, 0b00010),
    '5' to intArrayOf(0b11111, 0b10000, 0b11110, 0b00001, 0b00001, 0b10001, 0b01110),
    '6' to intArrayOf(0b01110, 0b10000, 0b10000, 0b11110, 0b10001, 0b10001, 0b01110),
    '7' to intArrayOf(0b11111, 0b00001, 0b00010, 0b00100, 0b01000, 0b01000, 0b01000),
    '8' to intArrayOf(0b01110, 0b10001, 0b10001, 0b01110, 0b10001, 0b10001, 0b01110),
    '9' to intArrayOf(0b01110, 0b10001, 0b10001, 0b01111, 0b00001, 0b00001, 0b01110),
    ':' to intArrayOf(0b00000, 0b00100, 0b00100, 0b00000, 0b00100, 0b00100, 0b00000),
    '-' to intArrayOf(0b00000, 0b00000, 0b00000, 0b11111, 0b00000, 0b00000, 0b00000),
    '+' to intArrayOf(0b00000, 0b00100, 0b00100, 0b11111, 0b00100, 0b00100, 0b00000),
    '.' to intArrayOf(0b00000, 0b00000, 0b00000, 0b00000, 0b00000, 0b00100, 0b00100),
    '/' to intArrayOf(0b00001, 0b00010, 0b00010, 0b00100, 0b01000, 0b01000, 0b10000),
    '!' to intArrayOf(0b00100, 0b00100, 0b00100, 0b00100, 0b00100, 0b00000, 0b00100),
    '[' to intArrayOf(0b01110, 0b01000, 0b01000, 0b01000, 0b01000, 0b01000, 0b01110),
    ']' to intArrayOf(0b01110, 0b00010, 0b00010, 0b00010, 0b00010, 0b00010, 0b01110),
    '(' to intArrayOf(0b00010, 0b00100, 0b01000, 0b01000, 0b01000, 0b00100, 0b00010),
    ')' to intArrayOf(0b01000, 0b00100, 0b00010, 0b00010, 0b00010, 0b00100, 0b01000),
    '_' to intArrayOf(0b00000, 0b00000, 0b00000, 0b00000, 0b00000, 0b00000, 0b11111),
    ' ' to intArrayOf(0, 0, 0, 0, 0, 0, 0),
  )

  fun glyphFor(ch: Char): IntArray = glyphs[ch.uppercaseChar()] ?: glyphs[' ']!!
}
