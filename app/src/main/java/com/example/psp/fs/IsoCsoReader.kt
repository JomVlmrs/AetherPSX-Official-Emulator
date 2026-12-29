package com.example.psp.fs

import java.io.File
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.charset.StandardCharsets
import java.util.zip.Inflater

data class IsoDiscInfo(
  val metadata: SfoMetadata?,
  val icon0Png: ByteArray?,
  val pic1Png: ByteArray?,
  val bootBinaryHeader: ByteArray?,
  val bootBinaryPath: String?,
  val bootBinarySize: Long,
  val isEncryptedPrx: Boolean,
  val rootEntries: List<String>,
)

/**
 * Reads ISO-9660 (.iso) and CISO-compressed (.cso) PSP disc images natively in Kotlin.
 */
object IsoCsoReader {
  private const val SECTOR_SIZE = 2048
  private const val CISO_MAGIC = 0x4F534943 // "CISO" little-endian

  private interface SectorSource : AutoCloseable {
    val totalSectors: Int
    fun readSector(lba: Int): ByteArray?
  }

  private class RawIsoSource(file: File) : SectorSource {
    private val raf = RandomAccessFile(file, "r")
    override val totalSectors: Int = (file.length() / SECTOR_SIZE).toInt()

    override fun readSector(lba: Int): ByteArray? {
      if (lba < 0 || lba >= totalSectors) return null
      val buf = ByteArray(SECTOR_SIZE)
      raf.seek(lba.toLong() * SECTOR_SIZE)
      val read = raf.read(buf)
      return if (read > 0) buf else null
    }

    override fun close() = raf.close()
  }

  private class CsoSource(file: File) : SectorSource {
    private val raf = RandomAccessFile(file, "r")
    private val blockSize: Int
    private val alignShift: Int
    private val indexTable: LongArray
    override val totalSectors: Int

    init {
      val hdr = ByteArray(24)
      raf.readFully(hdr)
      val buf = ByteBuffer.wrap(hdr).order(ByteOrder.LITTLE_ENDIAN)
      require(buf.getInt(0) == CISO_MAGIC) { "Not a valid CISO file" }
      val totalBytes = buf.getLong(8)
      blockSize = buf.getInt(16)
      alignShift = hdr[21].toInt() and 0xFF
      val totalBlocks = (totalBytes / blockSize).toInt().coerceAtLeast(0)
      totalSectors = totalBlocks
      val tableBytes = ByteArray((totalBlocks + 1) * 4)
      raf.readFully(tableBytes)
      val tBuf = ByteBuffer.wrap(tableBytes).order(ByteOrder.LITTLE_ENDIAN)
      indexTable = LongArray(totalBlocks + 1) { i -> tBuf.getInt(i * 4).toLong() and 0xFFFFFFFFL }
    }

    override fun readSector(lba: Int): ByteArray? {
      if (lba < 0 || lba >= totalSectors) return null
      val rawIndex = indexTable[lba]
      val nextIndex = indexTable[lba + 1]
      val uncompressed = (rawIndex and 0x80000000L) != 0L
      val offset = (rawIndex and 0x7FFFFFFFL) shl alignShift
      val nextOffset = (nextIndex and 0x7FFFFFFFL) shl alignShift
      val compSize = (nextOffset - offset).toInt().coerceIn(0, blockSize * 2)
      if (compSize <= 0) return ByteArray(SECTOR_SIZE)

      val raw = ByteArray(compSize)
      raf.seek(offset)
      raf.readFully(raw)
      if (uncompressed) {
        return if (raw.size == SECTOR_SIZE) raw else raw.copyOf(SECTOR_SIZE)
      }
      val inflater = Inflater(true)
      return try {
        inflater.setInput(raw)
        val out = ByteArray(blockSize)
        val count = inflater.inflate(out)
        if (count >= SECTOR_SIZE) out.copyOf(SECTOR_SIZE) else out.copyOf(SECTOR_SIZE)
      } catch (_: Exception) {
        null
      } finally {
        inflater.end()
      }
    }

    override fun close() = raf.close()
  }

  private data class DirRecord(
    val name: String,
    val lba: Int,
    val size: Long,
    val isDir: Boolean,
  )

  fun inspectDisc(file: File): IsoDiscInfo? {
    if (!file.exists() || file.length() < 24) return null
    val isCso = RandomAccessFile(file, "r").use { raf ->
      val magic = ByteArray(4)
      raf.readFully(magic)
      ByteBuffer.wrap(magic).order(ByteOrder.LITTLE_ENDIAN).getInt(0) == CISO_MAGIC
    }
    return try {
      val source: SectorSource = if (isCso) CsoSource(file) else RawIsoSource(file)
      source.use { src ->
        val pvd = src.readSector(16) ?: return null
        if (String(pvd, 1, 5, StandardCharsets.US_ASCII) != "CD001") return null
        val pvdBuf = ByteBuffer.wrap(pvd).order(ByteOrder.LITTLE_ENDIAN)
        val rootLba = pvdBuf.getInt(156 + 2)
        val rootSize = pvdBuf.getInt(156 + 10).toLong() and 0xFFFFFFFFL

        val rootDirs = readDirectory(src, rootLba, rootSize)
        val pspGameDir = rootDirs.firstOrNull { it.isDir && it.name.equals("PSP_GAME", ignoreCase = true) }
        val pspGameEntries = if (pspGameDir != null) readDirectory(src, pspGameDir.lba, pspGameDir.size) else emptyList()

        val sfoEntry = pspGameEntries.firstOrNull { !it.isDir && it.name.equals("PARAM.SFO", ignoreCase = true) }
        val iconEntry = pspGameEntries.firstOrNull { !it.isDir && it.name.equals("ICON0.PNG", ignoreCase = true) }
        val pic1Entry = pspGameEntries.firstOrNull { !it.isDir && it.name.equals("PIC1.PNG", ignoreCase = true) }
        val sysDirEntry = pspGameEntries.firstOrNull { it.isDir && it.name.equals("SYSDIR", ignoreCase = true) }
        val sysEntries = if (sysDirEntry != null) readDirectory(src, sysDirEntry.lba, sysDirEntry.size) else emptyList()
        val bootBinEntry = sysEntries.firstOrNull { !it.isDir && it.name.equals("BOOT.BIN", ignoreCase = true) }
        val ebootBinEntry = sysEntries.firstOrNull { !it.isDir && it.name.equals("EBOOT.BIN", ignoreCase = true) }
        val bootBinHeader = bootBinEntry?.let { readFileBytes(src, it.lba, minOf(it.size, 64L), 64) }
        val ebootBinHeader = ebootBinEntry?.let { readFileBytes(src, it.lba, minOf(it.size, 64L), 64) }
        val useBootBin = bootBinEntry != null && hasValidBootMagic(bootBinHeader)
        val bootEntry = when {
          useBootBin -> bootBinEntry
          ebootBinEntry != null -> ebootBinEntry
          else -> bootBinEntry
        }
        val bootHeader = if (bootEntry === ebootBinEntry) ebootBinHeader else bootBinHeader

        val sfoBytes = sfoEntry?.let { readFileBytes(src, it.lba, it.size, 512 * 1024) }
        val iconBytes = iconEntry?.let { readFileBytes(src, it.lba, it.size, 2 * 1024 * 1024) }
        val pic1Bytes = pic1Entry?.let { readFileBytes(src, it.lba, it.size, 4 * 1024 * 1024) }
        val isEncrypted = isEncryptedPrxHeader(bootHeader) || isEncryptedPrxHeader(ebootBinHeader) && !useBootBin

        IsoDiscInfo(
          metadata = sfoBytes?.let { SfoParser.parse(it) },
          icon0Png = iconBytes,
          pic1Png = pic1Bytes,
          bootBinaryHeader = bootHeader,
          bootBinaryPath = bootEntry?.let { "PSP_GAME/SYSDIR/${it.name}" },
          bootBinarySize = bootEntry?.size ?: 0L,
          isEncryptedPrx = isEncrypted,
          rootEntries = (rootDirs.map { it.name } + pspGameEntries.map { "PSP_GAME/${it.name}" }).distinct(),
        )
      }
    } catch (_: Exception) {
      null
    }
  }

  fun extractBootBinary(file: File, maxBytes: Int = 16 * 1024 * 1024): ByteArray? {
    if (!file.exists() || file.length() < 24) return null
    val isCso = RandomAccessFile(file, "r").use { raf ->
      val magic = ByteArray(4)
      raf.readFully(magic)
      ByteBuffer.wrap(magic).order(ByteOrder.LITTLE_ENDIAN).getInt(0) == CISO_MAGIC
    }
    return try {
      val source: SectorSource = if (isCso) CsoSource(file) else RawIsoSource(file)
      source.use { src ->
        val pvd = src.readSector(16) ?: return null
        val pvdBuf = ByteBuffer.wrap(pvd).order(ByteOrder.LITTLE_ENDIAN)
        val rootLba = pvdBuf.getInt(156 + 2)
        val rootSize = pvdBuf.getInt(156 + 10).toLong() and 0xFFFFFFFFL
        val rootDirs = readDirectory(src, rootLba, rootSize)
        val pspGameDir = rootDirs.firstOrNull { it.isDir && it.name.equals("PSP_GAME", ignoreCase = true) } ?: return null
        val pspGameEntries = readDirectory(src, pspGameDir.lba, pspGameDir.size)
        val sysDir = pspGameEntries.firstOrNull { it.isDir && it.name.equals("SYSDIR", ignoreCase = true) } ?: return null
        val sysEntries = readDirectory(src, sysDir.lba, sysDir.size)
        val bootBinEntry = sysEntries.firstOrNull { !it.isDir && it.name.equals("BOOT.BIN", ignoreCase = true) }
        val ebootBinEntry = sysEntries.firstOrNull { !it.isDir && it.name.equals("EBOOT.BIN", ignoreCase = true) }
        val bootBinHeader = bootBinEntry?.let { readFileBytes(src, it.lba, minOf(it.size, 64L), 64) }
        val bootEntry = when {
          bootBinEntry != null && hasValidBootMagic(bootBinHeader) -> bootBinEntry
          ebootBinEntry != null -> ebootBinEntry
          else -> bootBinEntry
        } ?: return null
        readFileBytes(src, bootEntry.lba, bootEntry.size, maxBytes)
      }
    } catch (_: Exception) {
      null
    }
  }

  private fun isEncryptedPrxHeader(hdr: ByteArray?): Boolean =
    hdr != null && hdr.size >= 4 &&
      hdr[0] == '~'.code.toByte() && hdr[1] == 'P'.code.toByte() &&
      hdr[2] == 'S'.code.toByte() && hdr[3] == 'P'.code.toByte()

  private fun hasValidBootMagic(hdr: ByteArray?): Boolean {
    if (hdr == null || hdr.size < 4) return false
    val isElf = hdr[0] == 0x7F.toByte() && hdr[1] == 'E'.code.toByte() &&
      hdr[2] == 'L'.code.toByte() && hdr[3] == 'F'.code.toByte()
    return isElf || isEncryptedPrxHeader(hdr)
  }

  private fun readDirectory(src: SectorSource, lba: Int, size: Long): List<DirRecord> {
    val bytes = readFileBytes(src, lba, size, 1024 * 1024) ?: return emptyList()
    val buf = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
    val records = mutableListOf<DirRecord>()
    var pos = 0
    while (pos < bytes.size) {
      val recLen = bytes[pos].toInt() and 0xFF
      if (recLen == 0) {
        // Advance to next sector boundary
        val nextSector = ((pos / SECTOR_SIZE) + 1) * SECTOR_SIZE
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
        if (idLen == 1 && (bytes[pos + 33] == 0.toByte() || bytes[pos + 33] == 1.toByte())) {
          // Skip "." and ".."
        } else if (cleanName.isNotEmpty()) {
          records.add(
            DirRecord(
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

  private fun readFileBytes(src: SectorSource, startLba: Int, size: Long, maxBytes: Int): ByteArray? {
    if (size <= 0 || size > maxBytes) return null
    val total = size.toInt()
    val out = ByteArray(total)
    var remaining = total
    var offset = 0
    var lba = startLba
    while (remaining > 0) {
      val sec = src.readSector(lba) ?: break
      val copyLen = minOf(remaining, SECTOR_SIZE)
      System.arraycopy(sec, 0, out, offset, copyLen)
      remaining -= copyLen
      offset += copyLen
      lba++
    }
    return out
  }
}
