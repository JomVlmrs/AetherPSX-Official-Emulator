package com.example.psp.emu

import com.example.psp.fs.PsxDiscReader
import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder

data class ElfLoadResult(
  val success: Boolean,
  val entryPoint: Int = 0,
  val loadBase: Int = 0x08800000,
  val segmentCount: Int = 0,
  val isEncryptedPrx: Boolean = false,
  val message: String = "",
)

/**
 * Loads 32-bit little-endian MIPS ELF binaries (\x7FELF) into PSP user memory (0x08800000+)
 * and builds valid ELF32 executables from assembled MIPS machine code.
 */
object PspElfLoader {
  private const val ELF_MAGIC = 0x464C457F // "\x7FELF"
  private const val PT_LOAD = 1

  fun loadElf(elfBytes: ByteArray, memory: PspMemory, defaultBase: Int = 0x08800000): ElfLoadResult {
    if (elfBytes.size >= 0x800 && PsxDiscReader.isPsxExe(elfBytes)) {
      val hdr = PsxDiscReader.parsePsxExeHeader(elfBytes)
      if (hdr != null) {
        val (pc0, tAddr) = hdr
        memory.ps1Mode = true
        val payloadLen = elfBytes.size - 0x800
        memory.writeBytes(tAddr, elfBytes, 0x800, payloadLen)
        return ElfLoadResult(
          success = true,
          entryPoint = pc0,
          loadBase = tAddr,
          segmentCount = 1,
          message = "Loaded PS1 PS-X EXE payload ($payloadLen bytes) at 0x%08X".format(tAddr),
        )
      }
    }
    if (elfBytes.size < 52) return ElfLoadResult(false, message = "Binary too small for ELF32 header")

    // Check ~PSP encrypted PRX signature
    if (elfBytes[0] == '~'.code.toByte() && elfBytes[1] == 'P'.code.toByte() &&
      elfBytes[2] == 'S'.code.toByte() && elfBytes[3] == 'P'.code.toByte()
    ) {
      return ElfLoadResult(
        success = false,
        isEncryptedPrx = true,
        message = "Encrypted ~PSP PRX executable detected (commercial UMD binary). Decrypt or use an unencrypted ELF/PBP homebrew binary.",
      )
    }

    val buf = ByteBuffer.wrap(elfBytes).order(ByteOrder.LITTLE_ENDIAN)
    if (buf.getInt(0) != ELF_MAGIC) {
      return ElfLoadResult(false, message = "Invalid ELF magic header")
    }
    val eType = buf.getShort(16).toInt() and 0xFFFF
    val eMachine = buf.getShort(18).toInt() and 0xFFFF
    if (eMachine != 8) { // EM_MIPS = 8
      return ElfLoadResult(false, message = "Unsupported ELF architecture ($eMachine); expected MIPS (8)")
    }

    var eEntry = buf.getInt(24)
    val phOff = buf.getInt(28)
    val phEntSize = buf.getShort(42).toInt() and 0xFFFF
    val phNum = buf.getShort(44).toInt() and 0xFFFF

    // ET_EXEC (2) has absolute virtual addresses; ET_SCE_EXEC (0xFFA0) or ET_DYN may use relative offsets
    val relocateBase = if (eType == 2 && eEntry >= PspMemory.RAM_BASE) 0 else defaultBase
    if (eEntry < PspMemory.RAM_BASE) eEntry += relocateBase

    var loaded = 0
    for (i in 0 until phNum) {
      val off = phOff + i * phEntSize
      if (off + 32 > elfBytes.size) break
      val pType = buf.getInt(off)
      if (pType != PT_LOAD) continue
      val pOffset = buf.getInt(off + 4)
      val pVaddr = buf.getInt(off + 8)
      val pFileSz = buf.getInt(off + 16)
      val pMemSz = buf.getInt(off + 20)

      val targetAddr = if (pVaddr >= PspMemory.RAM_BASE) pVaddr else pVaddr + relocateBase
      if (pFileSz > 0 && pOffset >= 0 && pOffset + pFileSz <= elfBytes.size) {
        memory.writeBytes(targetAddr, elfBytes, pOffset, pFileSz)
      }
      if (pMemSz > pFileSz) {
        val zeros = ByteArray((pMemSz - pFileSz).coerceAtMost(4 * 1024 * 1024))
        memory.writeBytes(targetAddr + pFileSz, zeros, 0, zeros.size)
      }
      loaded++
    }

    return ElfLoadResult(
      success = loaded > 0,
      entryPoint = eEntry,
      loadBase = defaultBase,
      segmentCount = loaded,
      message = if (loaded > 0) "Loaded $loaded MIPS ELF segment(s)" else "No PT_LOAD segments found",
    )
  }

  fun wrapMipsProgramAsElf(codeAndData: ByteArray, entryAddr: Int = 0x08800000, baseAddr: Int = 0x08800000): ByteArray {
    val ehdrSize = 52
    val phdrSize = 32
    val fileOffset = ehdrSize + phdrSize
    val memSize = codeAndData.size + 65536

    val out = ByteArrayOutputStream(fileOffset + codeAndData.size)
    val hdr = ByteBuffer.allocate(fileOffset).order(ByteOrder.LITTLE_ENDIAN)

    // ELF32 Header (52 bytes)
    hdr.putInt(ELF_MAGIC)
    hdr.put(1) // EI_CLASS: 32-bit
    hdr.put(1) // EI_DATA: Little Endian
    hdr.put(1) // EI_VERSION
    hdr.put(0) // EI_OSABI
    hdr.putLong(0L) // padding
    hdr.putShort(2) // e_type: ET_EXEC
    hdr.putShort(8) // e_machine: EM_MIPS
    hdr.putInt(1) // e_version
    hdr.putInt(entryAddr) // e_entry
    hdr.putInt(ehdrSize) // e_phoff
    hdr.putInt(0) // e_shoff
    hdr.putInt(0x10A23001) // PSP Allegrex flags
    hdr.putShort(ehdrSize.toShort())
    hdr.putShort(phdrSize.toShort())
    hdr.putShort(1) // e_phnum
    hdr.putShort(0) // e_shentsize
    hdr.putShort(0) // e_shnum
    hdr.putShort(0) // e_shstrndx

    // Program Header (32 bytes)
    hdr.putInt(PT_LOAD)
    hdr.putInt(fileOffset)
    hdr.putInt(baseAddr)
    hdr.putInt(baseAddr)
    hdr.putInt(codeAndData.size)
    hdr.putInt(memSize)
    hdr.putInt(7) // PF_R | PF_W | PF_X
    hdr.putInt(16)

    out.write(hdr.array())
    out.write(codeAndData)
    return out.toByteArray()
  }
}
