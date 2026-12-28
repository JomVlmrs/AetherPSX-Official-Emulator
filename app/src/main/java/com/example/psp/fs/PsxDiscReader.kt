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
  val sectorSize: Int = 2048,
  val dataOffset: Int = 0,
  val totalSectors: Int = 0,
)

data class PsxExeHeader(
  val pc0: Int,
  val gp0: Int,
  val tAddr: Int,
  val tSize: Int,
  val dAddr: Int,
  val dSize: Int,
  val bAddr: Int,
  val bSize: Int,
  val sAddr: Int,
  val sSize: Int,
  val regionMarker: String,
)

data class PsarInfo(
  val magic: String,
  val discId: String,
  val isMultiDisc: Boolean,
  val discCount: Int,
  val isEncrypted: Boolean,
  val isoBaseOffset: Long,
  val sectorStride: Int,
  val sectorDataOffset: Int,
  val estimatedSectors: Int,
  val headerHex: String,
)

data class PsxBootExtraction(
  val exeBytes: ByteArray?,
  val discInfo: PsxDiscInfo,
  val psarInfo: PsarInfo? = null,
  val message: String = "",
)

/**
 * DuckStation-aligned PS1 (PSX) disc image, ISO9660 SYSTEM.CNF boot extractor,
 * PS-X EXE header parser, and PSP POPS (DATA.PSAR / PSISOIMG0000) inspector.
 */
object PsxDiscReader {
  private const val PSX_EXE_MAGIC = "PS-X EXE"
  private const val ISO_SECTOR_SIZE = 2048
  private const val RAW_MODE2_STRIDE = 2352
  private const val RAW_MODE2_DATA_OFFSET = 24
  private const val MAX_PSX_EXE_BYTES = 4 * 1024 * 1024

  private data class IsoDirRecord(
    val name: String,
    val lba: Int,
    val size: Long,
    val isDir: Boolean,
  )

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

        val geometry = detectCdGeometry(raf, baseOffset = 0L)
          ?: return PsxDiscInfo(title = fallbackTitle, discId = "PSX_DISC", bootExePath = null, systemCnfText = null)

        val (sectorStride, dataStartOffset) = geometry
        val totalSectors = ((raf.length()) / sectorStride).toInt()
        val cnfPair = readSystemCnfFromIso(raf, baseOffset = 0L, sectorStride = sectorStride, dataOffset = dataStartOffset)
          ?: scanForSystemCnfText(raf, baseOffset = 0L, sectorStride = sectorStride, dataOffset = dataStartOffset)

        val cnfText = cnfPair?.first
        val bootExe = cnfPair?.second
        val discId = deriveDiscId(bootExe) ?: "PSX_DISC"

        PsxDiscInfo(
          title = fallbackTitle,
          discId = discId,
          bootExePath = bootExe,
          systemCnfText = cnfText,
          sectorSize = sectorStride,
          dataOffset = dataStartOffset,
          totalSectors = totalSectors,
        )
      }
    } catch (_: Exception) {
      PsxDiscInfo(title = fallbackTitle, discId = "PSX_BIN", bootExePath = null, systemCnfText = null)
    }
  }

  /**
   * Walks the ISO9660 filesystem inside a PS1 .BIN/.IMG (Mode 2/2352 or 2048-byte ISO)
   * to locate SYSTEM.CNF and extract the bootable PS-X EXE binary.
   */
  fun extractPsxExeFromDisc(file: File): PsxBootExtraction {
    val fallbackTitle = file.nameWithoutExtension.replace('_', ' ')
    if (!file.exists() || file.length() < 0x800) {
      return PsxBootExtraction(
        exeBytes = null,
        discInfo = PsxDiscInfo(title = fallbackTitle, discId = "PSX_BIN", bootExePath = null, systemCnfText = null),
        message = "Disc file missing or smaller than 2 KB.",
      )
    }

    return try {
      RandomAccessFile(file, "r").use { raf ->
        // Standalone PS-X EXE?
        val sig = ByteArray(8)
        raf.readFully(sig)
        if (String(sig, StandardCharsets.US_ASCII) == PSX_EXE_MAGIC) {
          val len = minOf(raf.length(), MAX_PSX_EXE_BYTES.toLong()).toInt()
          raf.seek(0L)
          val bytes = ByteArray(len)
          raf.readFully(bytes)
          return PsxBootExtraction(
            exeBytes = bytes,
            discInfo = PsxDiscInfo(
              title = fallbackTitle,
              discId = "PSX_EXE",
              bootExePath = file.name,
              systemCnfText = null,
              isPsxExeDirect = true,
            ),
            message = "Loaded standalone PS-X EXE (${bytes.size} bytes).",
          )
        }

        val geometry = detectCdGeometry(raf, baseOffset = 0L)
          ?: return PsxBootExtraction(
            exeBytes = null,
            discInfo = PsxDiscInfo(title = fallbackTitle, discId = "PSX_DISC", bootExePath = null, systemCnfText = null),
            message = "No ISO9660 Primary Volume Descriptor (CD001) found at LBA 16.",
          )

        val (stride, dataOffset) = geometry
        val totalSectors = (raf.length() / stride).toInt()
        val extraction = extractExeFromIsoStream(
          raf = raf,
          baseOffset = 0L,
          sectorStride = stride,
          dataOffset = dataOffset,
          fallbackTitle = fallbackTitle,
          totalSectors = totalSectors,
        )
        extraction
      }
    } catch (e: Exception) {
      PsxBootExtraction(
        exeBytes = null,
        discInfo = PsxDiscInfo(title = fallbackTitle, discId = "PSX_BIN", bootExePath = null, systemCnfText = null),
        message = "Failed to read PS1 disc: ${e.message ?: "I/O error"}",
      )
    }
  }

  /**
   * Inspects the DATA.PSAR section of a PS1-to-PSP EBOOT.PBP (PSISOIMG0000 / PSTITLEIMG0000).
   */
  fun inspectPbpDataPsar(pbpFile: File, dataPsarOffset: Long): PsarInfo? {
    if (dataPsarOffset <= 0L || dataPsarOffset + 0x100 > pbpFile.length()) return null
    return try {
      RandomAccessFile(pbpFile, "r").use { raf ->
        raf.seek(dataPsarOffset)
        val header = ByteArray(16)
        raf.readFully(header)
        val magic = String(header, 0, 12, StandardCharsets.US_ASCII).trimEnd('\u0000')
        val headerHex = header.joinToString(" ") { "%02X".format(it) }
        val isMulti = magic.startsWith("PSTITLEI")
        val isSingle = magic.startsWith("PSISOIMG")
        if (!isMulti && !isSingle) return null

        var discOffset = dataPsarOffset
        var discCount = 1
        if (isMulti && dataPsarOffset + 0x220 <= pbpFile.length()) {
          raf.seek(dataPsarOffset + 0x200)
          val table = ByteArray(20)
          raf.readFully(table)
          val tBuf = ByteBuffer.wrap(table).order(ByteOrder.LITTLE_ENDIAN)
          var firstRel = 0L
          var count = 0
          for (i in 0 until 5) {
            val rel = tBuf.getInt(i * 4).toLong() and 0xFFFFFFFFL
            if (rel > 0L) {
              if (firstRel == 0L) firstRel = rel
              count++
            }
          }
          discCount = count.coerceAtLeast(1)
          if (firstRel > 0L) {
            discOffset = dataPsarOffset + firstRel
          }
        }

        // Read disc ID string at discOffset + 0x400 (e.g. "_SLUS_00748")
        var discId = "PS1_PBP"
        if (discOffset + 0x410 <= pbpFile.length()) {
          raf.seek(discOffset + 0x400)
          val idBytes = ByteArray(16)
          raf.readFully(idBytes)
          val rawId = String(idBytes, StandardCharsets.US_ASCII)
            .takeWhile { it.code in 0x20..0x7E }
            .trim('_', ' ')
          if (rawId.length >= 4) {
            discId = rawId.replace("_", "").uppercase().take(10)
          }
        }

        // Probe for unencrypted ISO9660 volume inside PSISOIMG (standard unencrypted offset is +0x100000)
        val probeCandidates = listOf(discOffset + 0x100000L, discOffset + 0x10000L, discOffset + 0x4000L)
        var detectedBase = discOffset + 0x100000L
        var stride = RAW_MODE2_STRIDE
        var dataOff = RAW_MODE2_DATA_OFFSET
        var isEncrypted = true
        for (base in probeCandidates) {
          val geo = detectCdGeometry(raf, base)
          if (geo != null) {
            detectedBase = base
            stride = geo.first
            dataOff = geo.second
            isEncrypted = false
            break
          }
        }

        val remainingBytes = (pbpFile.length() - detectedBase).coerceAtLeast(0L)
        val estimatedSectors = if (stride > 0) (remainingBytes / stride).toInt() else 0

        PsarInfo(
          magic = magic,
          discId = discId,
          isMultiDisc = isMulti,
          discCount = discCount,
          isEncrypted = isEncrypted,
          isoBaseOffset = detectedBase,
          sectorStride = stride,
          sectorDataOffset = dataOff,
          estimatedSectors = estimatedSectors,
          headerHex = headerHex,
        )
      }
    } catch (_: Exception) {
      null
    }
  }

  /**
   * Attempts to extract an unencrypted PS-X EXE directly from a PS1-to-PSP EBOOT.PBP DATA.PSAR.
   */
  fun extractUnencryptedPsxExeFromPbp(pbpFile: File, dataPsarOffset: Long, fallbackTitle: String): PsxBootExtraction? {
    val psar = inspectPbpDataPsar(pbpFile, dataPsarOffset) ?: return null
    if (psar.isEncrypted) {
      return PsxBootExtraction(
        exeBytes = null,
        discInfo = PsxDiscInfo(
          title = fallbackTitle,
          discId = psar.discId,
          bootExePath = null,
          systemCnfText = null,
          sectorSize = psar.sectorStride,
          dataOffset = psar.sectorDataOffset,
          totalSectors = psar.estimatedSectors,
        ),
        psarInfo = psar,
        message = "PS1-to-PSP EBOOT (${psar.magic}, ${psar.discCount} disc(s)) contains encrypted Sony POPS image data. Unencrypted ISO/PS-X EXE required for DuckStation-HLE boot.",
      )
    }

    return try {
      RandomAccessFile(pbpFile, "r").use { raf ->
        val extraction = extractExeFromIsoStream(
          raf = raf,
          baseOffset = psar.isoBaseOffset,
          sectorStride = psar.sectorStride,
          dataOffset = psar.sectorDataOffset,
          fallbackTitle = fallbackTitle,
          totalSectors = psar.estimatedSectors,
        )
        extraction.copy(psarInfo = psar)
      }
    } catch (_: Exception) {
      null
    }
  }

  fun parsePsxExeHeader(bytes: ByteArray): Pair<Int, Int>? {
    val full = parsePsxExeHeaderFull(bytes) ?: return null
    return full.pc0 to full.tAddr
  }

  fun parsePsxExeHeaderFull(bytes: ByteArray): PsxExeHeader? {
    if (!isPsxExe(bytes)) return null
    val buf = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
    val region = String(bytes, 0x4C, minOf(64, bytes.size - 0x4C), StandardCharsets.US_ASCII)
      .takeWhile { it != '\u0000' }
      .trim()
    return PsxExeHeader(
      pc0 = buf.getInt(0x10),
      gp0 = buf.getInt(0x14),
      tAddr = buf.getInt(0x18),
      tSize = buf.getInt(0x1C),
      dAddr = buf.getInt(0x20),
      dSize = buf.getInt(0x24),
      bAddr = buf.getInt(0x28),
      bSize = buf.getInt(0x2C),
      sAddr = buf.getInt(0x30),
      sSize = buf.getInt(0x34),
      regionMarker = region,
    )
  }

  private fun detectCdGeometry(raf: RandomAccessFile, baseOffset: Long): Pair<Int, Int>? {
    val rawMode2Offset = baseOffset + 16L * RAW_MODE2_STRIDE + RAW_MODE2_DATA_OFFSET
    if (checkCd001(raf, rawMode2Offset)) return RAW_MODE2_STRIDE to RAW_MODE2_DATA_OFFSET
    val isoOffset = baseOffset + 16L * ISO_SECTOR_SIZE
    if (checkCd001(raf, isoOffset)) return ISO_SECTOR_SIZE to 0
    // Mode 1 raw 2352 (data offset 16)
    val rawMode1Offset = baseOffset + 16L * RAW_MODE2_STRIDE + 16L
    if (checkCd001(raf, rawMode1Offset)) return RAW_MODE2_STRIDE to 16
    return null
  }

  private fun checkCd001(raf: RandomAccessFile, offset: Long): Boolean {
    if (offset < 0L || offset + 6 > raf.length()) return false
    raf.seek(offset)
    val sig = ByteArray(6)
    raf.readFully(sig)
    return sig[1] == 'C'.code.toByte() &&
      sig[2] == 'D'.code.toByte() &&
      sig[3] == '0'.code.toByte() &&
      sig[4] == '0'.code.toByte() &&
      sig[5] == '1'.code.toByte()
  }

  private fun extractExeFromIsoStream(
    raf: RandomAccessFile,
    baseOffset: Long,
    sectorStride: Int,
    dataOffset: Int,
    fallbackTitle: String,
    totalSectors: Int,
  ): PsxBootExtraction {
    val cnfPair = readSystemCnfFromIso(raf, baseOffset, sectorStride, dataOffset)
      ?: scanForSystemCnfText(raf, baseOffset, sectorStride, dataOffset)

    val cnfText = cnfPair?.first
    val bootPath = cnfPair?.second
    val discId = deriveDiscId(bootPath) ?: "PSX_DISC"
    val info = PsxDiscInfo(
      title = fallbackTitle,
      discId = discId,
      bootExePath = bootPath,
      systemCnfText = cnfText,
      sectorSize = sectorStride,
      dataOffset = dataOffset,
      totalSectors = totalSectors,
    )

    if (bootPath.isNullOrBlank()) {
      return PsxBootExtraction(
        exeBytes = null,
        discInfo = info,
        message = "ISO9660 disc mounted ($discId, $totalSectors sectors), but SYSTEM.CNF BOOT entry was not found.",
      )
    }

    val record = findIsoPath(raf, baseOffset, sectorStride, dataOffset, bootPath)
      ?: return PsxBootExtraction(
        exeBytes = null,
        discInfo = info,
        message = "SYSTEM.CNF points to $bootPath, but that executable was not found in the ISO9660 directory tree.",
      )

    if (record.size < 0x800 || record.size > MAX_PSX_EXE_BYTES) {
      return PsxBootExtraction(
        exeBytes = null,
        discInfo = info,
        message = "Boot target $bootPath has invalid size (${record.size} bytes).",
      )
    }

    val exeBytes = readIsoFileBytes(raf, baseOffset, sectorStride, dataOffset, record.lba, record.size.toInt())
    if (exeBytes == null || !isPsxExe(exeBytes)) {
      return PsxBootExtraction(
        exeBytes = null,
        discInfo = info,
        message = "Extracted $bootPath (${exeBytes?.size ?: 0} bytes), but header does not match PS-X EXE.",
      )
    }

    return PsxBootExtraction(
      exeBytes = exeBytes,
      discInfo = info,
      message = "Extracted $bootPath (${exeBytes.size} bytes) via ISO9660.",
    )
  }

  private fun readSystemCnfFromIso(
    raf: RandomAccessFile,
    baseOffset: Long,
    sectorStride: Int,
    dataOffset: Int,
  ): Pair<String, String?>? {
    val rec = findIsoPath(raf, baseOffset, sectorStride, dataOffset, "SYSTEM.CNF") ?: return null
    val bytes = readIsoFileBytes(raf, baseOffset, sectorStride, dataOffset, rec.lba, minOf(rec.size.toInt(), 8192))
      ?: return null
    val text = String(bytes, StandardCharsets.US_ASCII).trim { it <= ' ' || it == '\u0000' }
    val bootExe = parseBootLineFromSystemCnf(text)
    return text to bootExe
  }

  private fun scanForSystemCnfText(
    raf: RandomAccessFile,
    baseOffset: Long,
    sectorStride: Int,
    dataOffset: Int,
  ): Pair<String, String?>? {
    val maxLba = minOf(128, ((raf.length() - baseOffset) / sectorStride).toInt().coerceAtLeast(0))
    val buf = ByteArray(ISO_SECTOR_SIZE)
    for (lba in 16 until maxLba) {
      val pos = baseOffset + lba.toLong() * sectorStride + dataOffset
      if (pos + ISO_SECTOR_SIZE > raf.length()) break
      raf.seek(pos)
      raf.readFully(buf)
      val text = String(buf, StandardCharsets.US_ASCII)
      val bootIdx = text.indexOf("BOOT", ignoreCase = true)
      if (bootIdx >= 0 && text.contains("cdrom", ignoreCase = true)) {
        val cnfText = text.substring(bootIdx).take(200).trim { it <= ' ' || it == '\u0000' }
        val bootExe = parseBootLineFromSystemCnf(cnfText)
        return cnfText to bootExe
      }
    }
    return null
  }

  private fun parseBootLineFromSystemCnf(cnfText: String): String? {
    val line = cnfText.lineSequence()
      .firstOrNull { it.contains("BOOT", ignoreCase = true) && it.contains("cdrom", ignoreCase = true) }
      ?: return null
    val afterColon = line.substringAfter(':', "").trim()
    val path = afterColon.substringBefore(';').trim('\\', '/', ' ', '\r', '\n', '\u0000')
    return path.takeIf { it.isNotEmpty() }
  }

  private fun deriveDiscId(bootExe: String?): String? {
    if (bootExe.isNullOrBlank()) return null
    val fileName = bootExe.substringAfterLast('\\').substringAfterLast('/')
    val clean = fileName.replace("_", "").replace(".", "").uppercase().take(10)
    return clean.takeIf { it.isNotEmpty() }
  }

  private fun readRootDirectory(
    raf: RandomAccessFile,
    baseOffset: Long,
    sectorStride: Int,
    dataOffset: Int,
  ): List<IsoDirRecord> {
    val pvd = readSector(raf, baseOffset, sectorStride, dataOffset, 16) ?: return emptyList()
    if (String(pvd, 1, 5, StandardCharsets.US_ASCII) != "CD001") return emptyList()
    val pvdBuf = ByteBuffer.wrap(pvd).order(ByteOrder.LITTLE_ENDIAN)
    val rootLba = pvdBuf.getInt(156 + 2)
    val rootSize = pvdBuf.getInt(156 + 10).toLong() and 0xFFFFFFFFL
    return readDirectory(raf, baseOffset, sectorStride, dataOffset, rootLba, rootSize)
  }

  private fun findIsoPath(
    raf: RandomAccessFile,
    baseOffset: Long,
    sectorStride: Int,
    dataOffset: Int,
    rawPath: String,
  ): IsoDirRecord? {
    val parts = rawPath
      .replace('\\', '/')
      .split('/')
      .map { it.substringBefore(';').trim() }
      .filter { it.isNotEmpty() }
    if (parts.isEmpty()) return null

    var entries = readRootDirectory(raf, baseOffset, sectorStride, dataOffset)
    var current: IsoDirRecord? = null
    for ((idx, part) in parts.withIndex()) {
      val found = entries.firstOrNull { it.name.equals(part, ignoreCase = true) } ?: return null
      current = found
      if (idx < parts.lastIndex) {
        if (!found.isDir) return null
        entries = readDirectory(raf, baseOffset, sectorStride, dataOffset, found.lba, found.size)
      }
    }
    return current
  }

  private fun readDirectory(
    raf: RandomAccessFile,
    baseOffset: Long,
    sectorStride: Int,
    dataOffset: Int,
    lba: Int,
    size: Long,
  ): List<IsoDirRecord> {
    val safeSize = size.coerceIn(0L, 512L * 1024L).toInt()
    if (safeSize <= 0) return emptyList()
    val bytes = readIsoFileBytes(raf, baseOffset, sectorStride, dataOffset, lba, safeSize) ?: return emptyList()
    val buf = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
    val records = mutableListOf<IsoDirRecord>()
    var pos = 0
    while (pos < bytes.size) {
      val recLen = bytes[pos].toInt() and 0xFF
      if (recLen == 0) {
        val nextSector = ((pos / ISO_SECTOR_SIZE) + 1) * ISO_SECTOR_SIZE
        if (nextSector >= bytes.size) break
        pos = nextSector
        continue
      }
      if (pos + recLen > bytes.size || recLen < 34) break
      val extentLba = buf.getInt(pos + 2)
      val dataLen = buf.getInt(pos + 10).toLong() and 0xFFFFFFFFL
      val flags = bytes[pos + 25].toInt() and 0xFF
      val idLen = bytes[pos + 32].toInt() and 0xFF
      if (pos + 33 + idLen <= bytes.size) {
        val rawName = String(bytes, pos + 33, idLen, StandardCharsets.US_ASCII)
        val cleanName = rawName.substringBefore(';').trim()
        val isSelfOrParent = idLen == 1 && (bytes[pos + 33] == 0.toByte() || bytes[pos + 33] == 1.toByte())
        if (!isSelfOrParent && cleanName.isNotEmpty()) {
          records.add(
            IsoDirRecord(
              name = cleanName,
              lba = extentLba,
              size = dataLen,
              isDir = (flags and 0x02) != 0,
            ),
          )
        }
      }
      pos += recLen
    }
    return records
  }

  private fun readIsoFileBytes(
    raf: RandomAccessFile,
    baseOffset: Long,
    sectorStride: Int,
    dataOffset: Int,
    startLba: Int,
    size: Int,
  ): ByteArray? {
    if (size <= 0 || startLba < 0) return null
    val out = ByteArray(size)
    var remaining = size
    var outOff = 0
    var lba = startLba
    while (remaining > 0) {
      val sec = readSector(raf, baseOffset, sectorStride, dataOffset, lba) ?: return null
      val copyLen = minOf(remaining, ISO_SECTOR_SIZE)
      System.arraycopy(sec, 0, out, outOff, copyLen)
      remaining -= copyLen
      outOff += copyLen
      lba++
    }
    return out
  }

  private fun readSector(
    raf: RandomAccessFile,
    baseOffset: Long,
    sectorStride: Int,
    dataOffset: Int,
    lba: Int,
  ): ByteArray? {
    val pos = baseOffset + lba.toLong() * sectorStride + dataOffset
    if (pos < 0L || pos + ISO_SECTOR_SIZE > raf.length()) return null
    val buf = ByteArray(ISO_SECTOR_SIZE)
    raf.seek(pos)
    raf.readFully(buf)
    return buf
  }
}
