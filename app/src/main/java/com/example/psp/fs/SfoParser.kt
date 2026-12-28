package com.example.psp.fs

import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.charset.StandardCharsets

data class SfoMetadata(
  val title: String = "Untitled PSP Title",
  val discId: String = "HOMEBREW",
  val discVersion: String = "1.00",
  val systemVersion: String = "6.61",
  val category: String = "MG",
  val savedataDetail: String = "",
  val rawEntries: Map<String, String> = emptyMap(),
)

object SfoParser {
  private const val MAGIC_PSF = 0x46535000 // "\x00PSF" in little-endian

  fun parse(bytes: ByteArray): SfoMetadata? {
    if (bytes.size < 20) return null
    val buf = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
    val magic = buf.getInt(0)
    if (magic != MAGIC_PSF) return null

    val keyTableStart = buf.getInt(8)
    val dataTableStart = buf.getInt(12)
    val entryCount = buf.getInt(16)
    if (entryCount < 0 || entryCount > 256) return null
    if (20 + entryCount * 16 > bytes.size) return null

    val entries = linkedMapOf<String, String>()
    for (i in 0 until entryCount) {
      val base = 20 + i * 16
      val keyOffset = buf.getShort(base).toInt() and 0xFFFF
      val dataFmt = buf.getShort(base + 2).toInt() and 0xFFFF
      val dataLen = buf.getInt(base + 4)
      val dataOffset = buf.getInt(base + 12)

      val keyAbs = keyTableStart + keyOffset
      if (keyAbs < 0 || keyAbs >= bytes.size) continue
      val key = readNullTerminatedUtf8(bytes, keyAbs)

      val dataAbs = dataTableStart + dataOffset
      if (dataAbs < 0 || dataAbs >= bytes.size) continue
      val safeLen = dataLen.coerceIn(0, bytes.size - dataAbs)

      val valueStr = when (dataFmt) {
        0x0404 -> {
          if (safeLen >= 4) buf.getInt(dataAbs).toString() else "0"
        }
        0x0204, 0x0004 -> {
          readNullTerminatedUtf8(bytes, dataAbs, safeLen)
        }
        else -> {
          readNullTerminatedUtf8(bytes, dataAbs, safeLen)
        }
      }
      entries[key] = valueStr
    }

    return SfoMetadata(
      title = entries["TITLE"]?.ifBlank { null } ?: "PSP Software",
      discId = entries["DISC_ID"]?.ifBlank { null } ?: entries["SAVEDATA_DIRECTORY"] ?: "HOMEBREW",
      discVersion = entries["DISC_VERSION"]?.ifBlank { null } ?: "1.00",
      systemVersion = entries["PSP_SYSTEM_VER"]?.ifBlank { null } ?: "6.61",
      category = entries["CATEGORY"]?.ifBlank { null } ?: "MG",
      savedataDetail = entries["SAVEDATA_DETAIL"] ?: "",
      rawEntries = entries,
    )
  }

  fun build(entries: Map<String, Any>): ByteArray {
    val sortedKeys = entries.keys.sorted()
    val keyStream = ByteArrayOutputStream()
    val dataStream = ByteArrayOutputStream()
    val keyOffsets = IntArray(sortedKeys.size)
    val dataOffsets = IntArray(sortedKeys.size)
    val dataFormats = IntArray(sortedKeys.size)
    val dataLens = IntArray(sortedKeys.size)
    val dataMaxLens = IntArray(sortedKeys.size)

    sortedKeys.forEachIndexed { idx, key ->
      keyOffsets[idx] = keyStream.size()
      keyStream.write(key.toByteArray(StandardCharsets.UTF_8))
      keyStream.write(0)

      // Align data to 4 bytes
      while (dataStream.size() % 4 != 0) dataStream.write(0)
      dataOffsets[idx] = dataStream.size()

      when (val v = entries[key]) {
        is Int -> {
          dataFormats[idx] = 0x0404
          dataLens[idx] = 4
          dataMaxLens[idx] = 4
          val b = ByteBuffer.allocate(4).order(ByteOrder.LITTLE_ENDIAN).putInt(v).array()
          dataStream.write(b)
        }
        else -> {
          val strBytes = (v?.toString() ?: "").toByteArray(StandardCharsets.UTF_8)
          val maxLen = maxOf(4, ((strBytes.size + 1 + 3) / 4) * 4)
          dataFormats[idx] = 0x0204
          dataLens[idx] = strBytes.size + 1
          dataMaxLens[idx] = maxLen
          dataStream.write(strBytes)
          repeat(maxLen - strBytes.size) { dataStream.write(0) }
        }
      }
    }

    while (keyStream.size() % 4 != 0) keyStream.write(0)
    val keyTableStart = 20 + sortedKeys.size * 16
    val dataTableStart = keyTableStart + keyStream.size()

    val out = ByteBuffer.allocate(dataTableStart + dataStream.size()).order(ByteOrder.LITTLE_ENDIAN)
    out.putInt(MAGIC_PSF)
    out.putInt(0x00000101)
    out.putInt(keyTableStart)
    out.putInt(dataTableStart)
    out.putInt(sortedKeys.size)

    for (i in sortedKeys.indices) {
      out.putShort(keyOffsets[i].toShort())
      out.putShort(dataFormats[i].toShort())
      out.putInt(dataLens[i])
      out.putInt(dataMaxLens[i])
      out.putInt(dataOffsets[i])
    }
    out.put(keyStream.toByteArray())
    out.put(dataStream.toByteArray())
    return out.array()
  }

  private fun readNullTerminatedUtf8(bytes: ByteArray, start: Int, maxLen: Int = bytes.size - start): String {
    var end = start
    val limit = minOf(bytes.size, start + maxLen)
    while (end < limit && bytes[end] != 0.toByte()) {
      end++
    }
    return String(bytes, start, end - start, StandardCharsets.UTF_8).trim()
  }
}
