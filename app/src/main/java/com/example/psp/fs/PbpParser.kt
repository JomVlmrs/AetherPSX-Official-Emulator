package com.example.psp.fs

import java.io.ByteArrayOutputStream
import java.io.File
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.nio.ByteOrder

data class PbpContents(
  val paramSfo: ByteArray? = null,
  val icon0Png: ByteArray? = null,
  val pic1Png: ByteArray? = null,
  val dataPspOffset: Long = 0L,
  val dataPspSize: Long = 0L,
  val dataPsarOffset: Long = 0L,
)

object PbpParser {
  private const val MAGIC_PBP = 0x50425000 // "\x00PBP" little-endian

  fun isValidPbp(file: File): Boolean {
    if (!file.exists() || file.length() < 40) return false
    return RandomAccessFile(file, "r").use { raf ->
      val hdr = ByteArray(4)
      raf.readFully(hdr)
      ByteBuffer.wrap(hdr).order(ByteOrder.LITTLE_ENDIAN).getInt(0) == MAGIC_PBP
    }
  }

  fun parse(file: File, includeDataPsp: Boolean = false): Pair<PbpContents, ByteArray?>? {
    if (!file.exists() || file.length() < 40) return null
    RandomAccessFile(file, "r").use { raf ->
      val hdr = ByteArray(40)
      raf.readFully(hdr)
      val buf = ByteBuffer.wrap(hdr).order(ByteOrder.LITTLE_ENDIAN)
      if (buf.getInt(0) != MAGIC_PBP) return null

      val offsets = LongArray(8)
      for (i in 0 until 8) {
        offsets[i] = buf.getInt(8 + i * 4).toLong() and 0xFFFFFFFFL
      }
      val fileLen = file.length()

      fun readSection(idx: Int, maxCap: Long = 8L * 1024 * 1024): ByteArray? {
        val start = offsets[idx]
        val end = if (idx < 7) offsets[idx + 1] else fileLen
        val size = (end - start).coerceAtLeast(0L)
        if (size == 0L || start >= fileLen || size > maxCap) return null
        raf.seek(start)
        val out = ByteArray(size.toInt())
        raf.readFully(out)
        return out
      }

      val sfo = readSection(0, 512 * 1024)
      val icon0 = readSection(1, 2 * 1024 * 1024)
      val pic1 = readSection(4, 4 * 1024 * 1024)
      val dataStart = offsets[6]
      val dataEnd = offsets[7].coerceAtLeast(dataStart).coerceAtMost(fileLen)
      val dataSize = (dataEnd - dataStart).coerceAtLeast(0L)
      val dataPsp = if (includeDataPsp) readSection(6, 32L * 1024 * 1024) else null

      return PbpContents(
        paramSfo = sfo,
        icon0Png = icon0,
        pic1Png = pic1,
        dataPspOffset = dataStart,
        dataPspSize = dataSize,
        dataPsarOffset = offsets[7],
      ) to dataPsp
    }
  }

  fun build(
    paramSfo: ByteArray,
    icon0Png: ByteArray = ByteArray(0),
    pic1Png: ByteArray = ByteArray(0),
    dataPsp: ByteArray = ByteArray(0),
  ): ByteArray {
    val sections = arrayOf(
      paramSfo,
      icon0Png,
      ByteArray(0), // ICON1.PMF
      ByteArray(0), // PIC0.PNG
      pic1Png,
      ByteArray(0), // SND0.AT3
      dataPsp,
      ByteArray(0), // DATA.PSAR
    )
    var cursor = 40
    val offsets = IntArray(8)
    for (i in 0 until 8) {
      offsets[i] = cursor
      cursor += sections[i].size
    }
    val out = ByteArrayOutputStream(cursor)
    val hdr = ByteBuffer.allocate(40).order(ByteOrder.LITTLE_ENDIAN)
    hdr.putInt(MAGIC_PBP)
    hdr.putInt(0x00010000)
    offsets.forEach { hdr.putInt(it) }
    out.write(hdr.array())
    sections.forEach { out.write(it) }
    return out.toByteArray()
  }
}
