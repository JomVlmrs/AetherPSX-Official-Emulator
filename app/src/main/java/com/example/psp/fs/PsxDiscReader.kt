package com.example.psp.fs

import java.io.File
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.charset.StandardCharsets

data class PsxDiscInfo(
  val title: String,
  val discId: String,
  val bootExePath: String?,
  val systemCnfText: String?,
  val isPsxExeDirect: Boolean = false,
)

/**
 * Inspects PS1 (PSX) EBOOT.PBP (PSISOIMG0000), raw 2352-byte Mode2 .BIN/.IMG discs,
 * and standalone PS-X EXE binaries.
 */
object PsxDiscReader {
  private const val PSX_EXE_MAGIC = "PS-X EXE"

  fun isPsxExe(bytes: ByteArray): Boolean {
    if (bytes.size < 0x800) return false
    return String(bytes, 0, 8, StandardCharsets.US_ASCII) == PSX_EXE_MAGIC
  }

  fun isPs1DataPsar(pbpFile: File, dataPsarOffset: Long): Boolean {
    if (dataPsarOffset <= 0 || dataPsarOffset + 16 > pbpFile.length()) return false
    return try {
      RandomAccessFile(pbpFile, "r").use { raf ->
        raf.seek(dataPsarOffset)
        val hdr = ByteArray(12)
        raf.readFully(hdr)
        val tag = String(hdr, StandardCharsets.US_ASCII)
        tag.startsWith("PSISOIMG") || tag.startsWith("PSTITLEI")
      }
    } catch (_: Exception) {
      false
    }
  }

  fun inspectBinOrImg(file: File): PsxDiscInfo {
    val fallbackTitle = file.nameWithoutExtension.replace('_', ' ')
    if (!file.exists() || file.length() < 0x800) {
      return PsxDiscInfo(title = fallbackTitle, discId = "PSX_BIN", bootExePath = null, systemCnfText = null)
    }

    return try {
      RandomAccessFile(file, "r").use { raf ->
        // Check direct PS-X EXE first
        val first16 = ByteArray(16)
        raf.readFully(first16)
        if (String(first16, 0, 8, StandardCharsets.US_ASCII) == PSX_EXE_MAGIC) {
          return PsxDiscInfo(
            title = fallbackTitle,
            discId = "PSX_EXE",
            bootExePath = file.name,
            systemCnfText = null,
            isPsxExeDirect = true,
          )
        }

        // Check raw Mode 2/2352 sector 16 (offset 16 * 2352 + 24 = 37656) or 2048-byte sector 16 (32768)
        val rawMode2Offset = 16L * 2352L + 24L
        val isoOffset = 16L * 2048L
        val (sectorStride, dataStartOffset) = when {
          checkCd001(raf, rawMode2Offset) -> 2352L to 24L
          checkCd001(raf, isoOffset) -> 2048L to 0L
          else -> return PsxDiscInfo(title = fallbackTitle, discId = "PSX_DISC", bootExePath = null, systemCnfText = null)
        }

        // Scan first 64 sectors for SYSTEM.CNF text ("BOOT = cdrom:")
        var cnfText: String? = null
        var bootExe: String? = null
        var discId = "PSX_DISC"
        val scanLimit = minOf(128, (raf.length() / sectorStride).toInt())
        val buf = ByteArray(2048)
        for (lba in 16 until scanLimit) {
          val pos = lba.toLong() * sectorStride + dataStartOffset
          if (pos + 2048 > raf.length()) break
          raf.seek(pos)
          raf.readFully(buf)
          val text = String(buf, StandardCharsets.US_ASCII)
          val bootIdx = text.indexOf("BOOT", ignoreCase = true)
          if (bootIdx >= 0 && text.contains("cdrom", ignoreCase = true)) {
            cnfText = text.substring(bootIdx).take(160).trim { it <= ' ' || it == '\u0000' }
            val line = cnfText.lineSequence().firstOrNull { it.contains("cdrom", true) }.orEmpty()
            bootExe = line.substringAfter(':', "").substringBefore(';').trim('\\', '/', ' ')
            if (bootExe.isNotEmpty()) {
              discId = bootExe.replace("_", "").replace(".", "").uppercase().take(10)
            }
            break
          }
        }

        PsxDiscInfo(
          title = fallbackTitle,
          discId = discId,
          bootExePath = bootExe,
          systemCnfText = cnfText,
        )
      }
    } catch (_: Exception) {
      PsxDiscInfo(title = fallbackTitle, discId = "PSX_BIN", bootExePath = null, systemCnfText = null)
    }
  }

  private fun checkCd001(raf: RandomAccessFile, offset: Long): Boolean {
    if (offset + 6 > raf.length()) return false
    raf.seek(offset)
    val sig = ByteArray(6)
    raf.readFully(sig)
    return sig[1] == 'C'.code.toByte() &&
      sig[2] == 'D'.code.toByte() &&
      sig[3] == '0'.code.toByte() &&
      sig[4] == '0'.code.toByte() &&
      sig[5] == '1'.code.toByte()
  }

  fun parsePsxExeHeader(bytes: ByteArray): Pair<Int, Int>? {
    if (!isPsxExe(bytes)) return null
    val buf = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
    val pc0 = buf.getInt(0x10)
    val tAddr = buf.getInt(0x18)
    return pc0 to tAddr
  }
}
