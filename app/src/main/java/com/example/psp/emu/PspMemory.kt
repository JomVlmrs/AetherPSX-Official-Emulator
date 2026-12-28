package com.example.psp.emu

import java.io.DataInputStream
import java.io.DataOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder

/**
 * Bridge interface for DuckStation-aligned PS1 memory-mapped I/O registers
 * (0x1F801000 .. 0x1F802FFF): GPU GP0/GP1, I_STAT/I_MASK, Timers, JOY_DATA, CD-ROM.
 */
interface PsxMmioBridge {
  fun readByte(physAddr: Int): Int
  fun readHalf(physAddr: Int): Int
  fun readWord(physAddr: Int): Int
  fun writeByte(physAddr: Int, value: Int)
  fun writeHalf(physAddr: Int, value: Int)
  fun writeWord(physAddr: Int, value: Int)
}

/**
 * Unified Memory Bus:
 * - PSP Allegrex mode (PPSSPP-aligned):
 *   - 0x00010000 .. 0x00013FFF : 16 KB Scratchpad
 *   - 0x04000000 .. 0x041FFFFF : 2 MB VRAM (mirrored at 0x44000000)
 *   - 0x08000000 .. 0x08FFFFFF : 16 MB Main User RAM (mirrored at 0x48/0x88)
 * - PS1 R3000A mode (DuckStation-aligned):
 *   - 0x00000000 .. 0x007FFFFF : 2 MB Main RAM (4x mirrored)
 *   - 0x1F800000 .. 0x1F8003FF : 1 KB D-Cache Scratchpad
 *   - 0x1F801000 .. 0x1F802FFF : Hardware MMIO Registers via PsxMmioBridge
 *   - 0x1FC00000 .. 0x1FC7FFFF : BIOS ROM Stub (safe JR $ra)
 */
class PspMemory {
  companion object {
    const val SCRATCHPAD_BASE = 0x00010000
    const val SCRATCHPAD_SIZE = 16 * 1024

    const val VRAM_BASE = 0x04000000
    const val VRAM_SIZE = 2 * 1024 * 1024 // 512 * 272 * 4 * 2 buffers

    const val RAM_BASE = 0x08000000
    const val RAM_SIZE = 16 * 1024 * 1024

    const val PS1_RAM_SIZE = 2 * 1024 * 1024
    const val PS1_RAM_MIRROR_END = 0x00800000
    const val PS1_SCRATCHPAD_BASE = 0x1F800000
    const val PS1_SCRATCHPAD_SIZE = 0x400
    const val PS1_IO_BASE = 0x1F801000
    const val PS1_IO_END = 0x1F803000
    const val PS1_BIOS_BASE = 0x1FC00000
    const val PS1_BIOS_END = 0x1FC80000
  }

  val scratchpad = ByteArray(SCRATCHPAD_SIZE)
  val vram = IntArray(VRAM_SIZE / 4) // Stored as 32-bit words for fast framebuffer access
  val ram = ByteArray(RAM_SIZE)
  val ps1Ram = ByteArray(PS1_RAM_SIZE)
  val ps1Scratchpad = ByteArray(PS1_SCRATCHPAD_SIZE)
  @Volatile var ps1Mode: Boolean = false
  @Volatile var psxMmio: PsxMmioBridge? = null

  fun reset(enablePs1Mode: Boolean = false) {
    ps1Mode = enablePs1Mode
    scratchpad.fill(0)
    vram.fill(0xFF000000.toInt())
    ram.fill(0)
    ps1Ram.fill(0)
    ps1Scratchpad.fill(0)
  }

  private fun normalizeAddr(addr: Int): Int = addr and 0x1FFFFFFF

  fun readByte(addr: Int): Int {
    val p = normalizeAddr(addr)
    if (ps1Mode) {
      return when {
        p in 0 until PS1_RAM_MIRROR_END -> ps1Ram[p and 0x001FFFFF].toInt() and 0xFF
        p in PS1_SCRATCHPAD_BASE until (PS1_SCRATCHPAD_BASE + PS1_SCRATCHPAD_SIZE) ->
          ps1Scratchpad[p - PS1_SCRATCHPAD_BASE].toInt() and 0xFF
        p in PS1_IO_BASE until PS1_IO_END -> psxMmio?.readByte(p) ?: 0
        else -> 0
      }
    }
    return when {
      p in RAM_BASE until (RAM_BASE + RAM_SIZE) -> ram[p - RAM_BASE].toInt() and 0xFF
      p in SCRATCHPAD_BASE until (SCRATCHPAD_BASE + SCRATCHPAD_SIZE) -> scratchpad[p - SCRATCHPAD_BASE].toInt() and 0xFF
      p in VRAM_BASE until (VRAM_BASE + VRAM_SIZE) -> {
        val word = vram[(p - VRAM_BASE) ushr 2]
        val shift = (p and 3) * 8
        (word ushr shift) and 0xFF
      }
      else -> 0
    }
  }

  fun readHalf(addr: Int): Int {
    val p = normalizeAddr(addr)
    if (ps1Mode) {
      return when {
        p in 0 until PS1_RAM_MIRROR_END -> {
          val off = p and 0x001FFFFF
          if (off + 1 < PS1_RAM_SIZE) {
            (ps1Ram[off].toInt() and 0xFF) or ((ps1Ram[off + 1].toInt() and 0xFF) shl 8)
          } else 0
        }
        p in PS1_SCRATCHPAD_BASE until (PS1_SCRATCHPAD_BASE + PS1_SCRATCHPAD_SIZE - 1) -> {
          val off = p - PS1_SCRATCHPAD_BASE
          (ps1Scratchpad[off].toInt() and 0xFF) or ((ps1Scratchpad[off + 1].toInt() and 0xFF) shl 8)
        }
        p in PS1_IO_BASE until PS1_IO_END -> psxMmio?.readHalf(p) ?: 0
        else -> 0
      }
    }
    return when {
      p >= RAM_BASE && p + 1 < RAM_BASE + RAM_SIZE -> {
        val off = p - RAM_BASE
        (ram[off].toInt() and 0xFF) or ((ram[off + 1].toInt() and 0xFF) shl 8)
      }
      p >= SCRATCHPAD_BASE && p + 1 < SCRATCHPAD_BASE + SCRATCHPAD_SIZE -> {
        val off = p - SCRATCHPAD_BASE
        (scratchpad[off].toInt() and 0xFF) or ((scratchpad[off + 1].toInt() and 0xFF) shl 8)
      }
      p in VRAM_BASE until (VRAM_BASE + VRAM_SIZE) -> {
        val word = vram[(p - VRAM_BASE) ushr 2]
        val shift = (p and 2) * 8
        (word ushr shift) and 0xFFFF
      }
      else -> 0
    }
  }

  fun readWord(addr: Int): Int {
    val p = normalizeAddr(addr)
    if (ps1Mode) {
      return when {
        p in 0 until PS1_RAM_MIRROR_END -> {
          val off = p and 0x001FFFFF
          if (off + 3 < PS1_RAM_SIZE) {
            (ps1Ram[off].toInt() and 0xFF) or
              ((ps1Ram[off + 1].toInt() and 0xFF) shl 8) or
              ((ps1Ram[off + 2].toInt() and 0xFF) shl 16) or
              ((ps1Ram[off + 3].toInt() and 0xFF) shl 24)
          } else 0
        }
        p in PS1_SCRATCHPAD_BASE until (PS1_SCRATCHPAD_BASE + PS1_SCRATCHPAD_SIZE - 3) -> {
          val off = p - PS1_SCRATCHPAD_BASE
          (ps1Scratchpad[off].toInt() and 0xFF) or
            ((ps1Scratchpad[off + 1].toInt() and 0xFF) shl 8) or
            ((ps1Scratchpad[off + 2].toInt() and 0xFF) shl 16) or
            ((ps1Scratchpad[off + 3].toInt() and 0xFF) shl 24)
        }
        p in PS1_IO_BASE until PS1_IO_END -> psxMmio?.readWord(p) ?: 0
        p in PS1_BIOS_BASE until PS1_BIOS_END -> 0x03E00008 // JR $ra safe stub
        else -> 0
      }
    }
    return when {
      p >= RAM_BASE && p + 3 < RAM_BASE + RAM_SIZE -> {
        val off = p - RAM_BASE
        (ram[off].toInt() and 0xFF) or
          ((ram[off + 1].toInt() and 0xFF) shl 8) or
          ((ram[off + 2].toInt() and 0xFF) shl 16) or
          ((ram[off + 3].toInt() and 0xFF) shl 24)
      }
      p >= SCRATCHPAD_BASE && p + 3 < SCRATCHPAD_BASE + SCRATCHPAD_SIZE -> {
        val off = p - SCRATCHPAD_BASE
        (scratchpad[off].toInt() and 0xFF) or
          ((scratchpad[off + 1].toInt() and 0xFF) shl 8) or
          ((scratchpad[off + 2].toInt() and 0xFF) shl 16) or
          ((scratchpad[off + 3].toInt() and 0xFF) shl 24)
      }
      p >= VRAM_BASE && p + 3 < VRAM_BASE + VRAM_SIZE -> {
        vram[(p - VRAM_BASE) ushr 2]
      }
      else -> 0
    }
  }

  fun writeByte(addr: Int, value: Int) {
    val p = normalizeAddr(addr)
    val b = (value and 0xFF).toByte()
    if (ps1Mode) {
      when {
        p in 0 until PS1_RAM_MIRROR_END -> ps1Ram[p and 0x001FFFFF] = b
        p in PS1_SCRATCHPAD_BASE until (PS1_SCRATCHPAD_BASE + PS1_SCRATCHPAD_SIZE) ->
          ps1Scratchpad[p - PS1_SCRATCHPAD_BASE] = b
        p in PS1_IO_BASE until PS1_IO_END -> psxMmio?.writeByte(p, value)
      }
      return
    }
    when {
      p in RAM_BASE until (RAM_BASE + RAM_SIZE) -> ram[p - RAM_BASE] = b
      p in SCRATCHPAD_BASE until (SCRATCHPAD_BASE + SCRATCHPAD_SIZE) -> scratchpad[p - SCRATCHPAD_BASE] = b
      p in VRAM_BASE until (VRAM_BASE + VRAM_SIZE) -> {
        val idx = (p - VRAM_BASE) ushr 2
        val shift = (p and 3) * 8
        val mask = (0xFF shl shift).inv()
        vram[idx] = (vram[idx] and mask) or ((value and 0xFF) shl shift)
      }
    }
  }

  fun writeHalf(addr: Int, value: Int) {
    val p = normalizeAddr(addr)
    if (ps1Mode) {
      when {
        p in 0 until PS1_RAM_MIRROR_END -> {
          val off = p and 0x001FFFFF
          if (off + 1 < PS1_RAM_SIZE) {
            ps1Ram[off] = (value and 0xFF).toByte()
            ps1Ram[off + 1] = ((value ushr 8) and 0xFF).toByte()
          }
        }
        p in PS1_SCRATCHPAD_BASE until (PS1_SCRATCHPAD_BASE + PS1_SCRATCHPAD_SIZE - 1) -> {
          val off = p - PS1_SCRATCHPAD_BASE
          ps1Scratchpad[off] = (value and 0xFF).toByte()
          ps1Scratchpad[off + 1] = ((value ushr 8) and 0xFF).toByte()
        }
        p in PS1_IO_BASE until PS1_IO_END -> psxMmio?.writeHalf(p, value)
      }
      return
    }
    when {
      p >= RAM_BASE && p + 1 < RAM_BASE + RAM_SIZE -> {
        val off = p - RAM_BASE
        ram[off] = (value and 0xFF).toByte()
        ram[off + 1] = ((value ushr 8) and 0xFF).toByte()
      }
      p >= SCRATCHPAD_BASE && p + 1 < SCRATCHPAD_BASE + SCRATCHPAD_SIZE -> {
        val off = p - SCRATCHPAD_BASE
        scratchpad[off] = (value and 0xFF).toByte()
        scratchpad[off + 1] = ((value ushr 8) and 0xFF).toByte()
      }
      p in VRAM_BASE until (VRAM_BASE + VRAM_SIZE) -> {
        val idx = (p - VRAM_BASE) ushr 2
        val shift = (p and 2) * 8
        val mask = (0xFFFF shl shift).inv()
        vram[idx] = (vram[idx] and mask) or ((value and 0xFFFF) shl shift)
      }
    }
  }

  fun writeWord(addr: Int, value: Int) {
    val p = normalizeAddr(addr)
    if (ps1Mode) {
      when {
        p in 0 until PS1_RAM_MIRROR_END -> {
          val off = p and 0x001FFFFF
          if (off + 3 < PS1_RAM_SIZE) {
            ps1Ram[off] = (value and 0xFF).toByte()
            ps1Ram[off + 1] = ((value ushr 8) and 0xFF).toByte()
            ps1Ram[off + 2] = ((value ushr 16) and 0xFF).toByte()
            ps1Ram[off + 3] = ((value ushr 24) and 0xFF).toByte()
          }
        }
        p in PS1_SCRATCHPAD_BASE until (PS1_SCRATCHPAD_BASE + PS1_SCRATCHPAD_SIZE - 3) -> {
          val off = p - PS1_SCRATCHPAD_BASE
          ps1Scratchpad[off] = (value and 0xFF).toByte()
          ps1Scratchpad[off + 1] = ((value ushr 8) and 0xFF).toByte()
          ps1Scratchpad[off + 2] = ((value ushr 16) and 0xFF).toByte()
          ps1Scratchpad[off + 3] = ((value ushr 24) and 0xFF).toByte()
        }
        p in PS1_IO_BASE until PS1_IO_END -> psxMmio?.writeWord(p, value)
      }
      return
    }
    when {
      p >= RAM_BASE && p + 3 < RAM_BASE + RAM_SIZE -> {
        val off = p - RAM_BASE
        ram[off] = (value and 0xFF).toByte()
        ram[off + 1] = ((value ushr 8) and 0xFF).toByte()
        ram[off + 2] = ((value ushr 16) and 0xFF).toByte()
        ram[off + 3] = ((value ushr 24) and 0xFF).toByte()
      }
      p >= SCRATCHPAD_BASE && p + 3 < SCRATCHPAD_BASE + SCRATCHPAD_SIZE -> {
        val off = p - SCRATCHPAD_BASE
        scratchpad[off] = (value and 0xFF).toByte()
        scratchpad[off + 1] = ((value ushr 8) and 0xFF).toByte()
        scratchpad[off + 2] = ((value ushr 16) and 0xFF).toByte()
        scratchpad[off + 3] = ((value ushr 24) and 0xFF).toByte()
      }
      p >= VRAM_BASE && p + 3 < VRAM_BASE + VRAM_SIZE -> {
        vram[(p - VRAM_BASE) ushr 2] = value
      }
    }
  }

  fun writeBytes(addr: Int, data: ByteArray, offset: Int = 0, length: Int = data.size) {
    val p = normalizeAddr(addr)
    if (ps1Mode && p in 0 until PS1_RAM_MIRROR_END) {
      val dst = p and 0x001FFFFF
      val copyLen = minOf(length, PS1_RAM_SIZE - dst).coerceAtLeast(0)
      if (copyLen > 0) System.arraycopy(data, offset, ps1Ram, dst, copyLen)
      return
    }
    if (!ps1Mode && p >= RAM_BASE && p + length <= RAM_BASE + RAM_SIZE) {
      System.arraycopy(data, offset, ram, p - RAM_BASE, length)
    } else {
      for (i in 0 until length) {
        writeByte(addr + i, data[offset + i].toInt())
      }
    }
  }

  fun zeroFill(addr: Int, length: Int) {
    val p = normalizeAddr(addr)
    val safeLen = length.coerceIn(0, 2 * 1024 * 1024)
    if (safeLen == 0) return
    if (ps1Mode && p in 0 until PS1_RAM_MIRROR_END) {
      val dst = p and 0x001FFFFF
      val end = (dst + safeLen).coerceAtMost(PS1_RAM_SIZE)
      ps1Ram.fill(0, dst, end)
    } else if (!ps1Mode && p >= RAM_BASE && p < RAM_BASE + RAM_SIZE) {
      val dst = p - RAM_BASE
      val end = (dst + safeLen).coerceAtMost(RAM_SIZE)
      ram.fill(0, dst, end)
    }
  }

  fun readAsciiString(addr: Int, maxLen: Int = 128): String {
    val sb = StringBuilder()
    for (i in 0 until maxLen) {
      val c = readByte(addr + i)
      if (c == 0) break
      sb.append(c.toChar())
    }
    return sb.toString()
  }

  fun serializeInto(dos: DataOutputStream, usedRamBytes: Int = 1024 * 1024) {
    dos.writeBoolean(ps1Mode)
    if (ps1Mode) {
      dos.writeInt(PS1_RAM_SIZE)
      dos.write(ps1Ram)
      dos.write(ps1Scratchpad)
      return
    }
    val clamped = usedRamBytes.coerceIn(0, RAM_SIZE)
    dos.writeInt(clamped)
    dos.write(ram, 0, clamped)
    dos.write(scratchpad)
    // Save active first 512KB of VRAM (front/back buffer)
    val vramWords = minOf(vram.size, 512 * 272 * 2)
    dos.writeInt(vramWords)
    val bb = ByteBuffer.allocate(vramWords * 4).order(ByteOrder.LITTLE_ENDIAN)
    for (i in 0 until vramWords) bb.putInt(vram[i])
    dos.write(bb.array())
  }

  fun deserializeFrom(dis: DataInputStream) {
    ps1Mode = dis.readBoolean()
    if (ps1Mode) {
      val ramLen = dis.readInt().coerceIn(0, PS1_RAM_SIZE)
      dis.readFully(ps1Ram, 0, ramLen)
      dis.readFully(ps1Scratchpad)
      return
    }
    val ramLen = dis.readInt().coerceIn(0, RAM_SIZE)
    dis.readFully(ram, 0, ramLen)
    dis.readFully(scratchpad)
    val vramWords = dis.readInt().coerceIn(0, vram.size)
    val bytes = ByteArray(vramWords * 4)
    dis.readFully(bytes)
    val bb = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
    for (i in 0 until vramWords) vram[i] = bb.getInt(i * 4)
  }
}
