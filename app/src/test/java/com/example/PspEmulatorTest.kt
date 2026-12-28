package com.example

import com.example.psp.emu.MipsCpu
import com.example.psp.emu.PspElfLoader
import com.example.psp.emu.PspHleKernel
import com.example.psp.emu.PspMemory
import com.example.psp.emu.PsxSubsystem
import com.example.psp.fs.PbpParser
import com.example.psp.fs.PsxDiscReader
import com.example.psp.fs.SfoParser
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.charset.StandardCharsets

class PspEmulatorTest {

  @Test
  fun sfoBuildAndParse_roundTrip() {
    val bytes = SfoParser.build(
      mapOf(
        "TITLE" to "Neon Drift",
        "DISC_ID" to "ULUS90001",
        "DISC_VERSION" to "1.02",
        "CATEGORY" to "MG",
      ),
    )
    val parsed = SfoParser.parse(bytes)
    assertNotNull(parsed)
    assertEquals("Neon Drift", parsed?.title)
    assertEquals("ULUS90001", parsed?.discId)
    assertEquals("1.02", parsed?.discVersion)
  }

  @Test
  fun pbpBuildAndParse_roundTrip() {
    val sfo = SfoParser.build(mapOf("TITLE" to "Test PBP", "DISC_ID" to "NPUH00001"))
    val fakeElf = ByteArray(128) { it.toByte() }
    val pbp = PbpParser.build(paramSfo = sfo, dataPsp = fakeElf)
    val tempFile = File.createTempFile("test_eboot", ".pbp")
    try {
      tempFile.writeBytes(pbp)
      val result = PbpParser.parse(tempFile, includeDataPsp = true)
      assertNotNull(result)
      val (contents, dataPsp) = result!!
      assertEquals("Test PBP", SfoParser.parse(contents.paramSfo!!)?.title)
      assertEquals(128, dataPsp?.size)
    } finally {
      tempFile.delete()
    }
  }

  @Test
  fun mipsCpu_executesElfAndWritesVramViaHleSyscall() {
    val mem = PspMemory()
    val kernel = PspHleKernel(mem)
    val cpu = MipsCpu(mem, onSyscall = { code, c -> kernel.handleSyscall(code, c) })

    // Program:
    // lui/ori $a0 = 0xFF112233, syscall SYS_GE_CLEAR, syscall SYS_KERNEL_EXIT_GAME
    val prog = ByteBuffer.allocate(20).order(ByteOrder.LITTLE_ENDIAN)
    prog.putInt(0x3C04FF11.toInt()) // lui $a0, 0xFF11
    prog.putInt(0x34842233)          // ori $a0, $a0, 0x2233
    prog.putInt(((PspHleKernel.SYS_GE_CLEAR shl 6) or 0x0C))
    prog.putInt(((PspHleKernel.SYS_KERNEL_EXIT_GAME shl 6) or 0x0C))
    prog.putInt(0) // nop

    val elf = PspElfLoader.wrapMipsProgramAsElf(prog.array())
    val loadRes = PspElfLoader.loadElf(elf, mem)
    assertTrue(loadRes.success)

    cpu.reset(entryPc = loadRes.entryPoint)
    var steps = 0
    while (steps < 20 && !cpu.halted) {
      cpu.step()
      steps++
    }

    assertTrue(cpu.halted)
    assertEquals(0xFF112233.toInt(), mem.vram[0])
  }

  @Test
  fun pspHleKernel_updatesClocksAndDelaysThread() {
    val mem = PspMemory()
    val kernel = PspHleKernel(mem)
    val cpu = MipsCpu(mem, onSyscall = { code, c -> kernel.handleSyscall(code, c) })
    cpu.gpr[5] = 333
    cpu.gpr[6] = 166
    kernel.handleSyscall(PspHleKernel.SYS_POWER_SET_CLOCK_FREQ, cpu)
    assertEquals(333, kernel.cpuClockMhz)
    assertEquals(166, kernel.busClockMhz)

    cpu.gpr[4] = 16_666
    kernel.handleSyscall(PspHleKernel.SYS_KERNEL_DELAY_THREAD, cpu)
    assertTrue(kernel.frameReady)
  }

  @Test
  fun psxSubsystem_bootsPsxExeAndExecutesGp0FillAndBiosPuts() {
    val mem = PspMemory()
    val kernel = PspHleKernel(mem)
    val psx = PsxSubsystem(mem, kernel)
    mem.reset(enablePs1Mode = true)
    mem.psxMmio = psx
    psx.reset()

    // Build a minimal valid PS-X EXE loaded at 0x80010000
    val exe = ByteArray(0x1000)
    val buf = ByteBuffer.wrap(exe).order(ByteOrder.LITTLE_ENDIAN)
    "PS-X EXE".toByteArray(StandardCharsets.US_ASCII).copyInto(exe, 0)
    buf.putInt(0x10, 0x80010000.toInt()) // pc0
    buf.putInt(0x14, 0x80018000.toInt()) // gp0
    buf.putInt(0x18, 0x80010000.toInt()) // t_addr
    buf.putInt(0x1C, 0x800)              // t_size
    buf.putInt(0x30, 0x801F0000.toInt()) // s_addr
    buf.putInt(0x34, 0xFFF0)             // s_size

    // Code: GP0(0x02) fill rect blue (0x02FF0000) at (0,0) size (32,32), then return via $ra=0
    val codeOff = 0x800
    buf.putInt(codeOff + 0x00, 0x3C081F80)         // lui $t0, 0x1F80
    buf.putInt(codeOff + 0x04, 0x35081810)         // ori $t0, $t0, 0x1810 (GP0)
    buf.putInt(codeOff + 0x08, 0x3C0902FF)         // lui $t1, 0x02FF (cmd 0x02, B=0xFF)
    buf.putInt(codeOff + 0x0C, 0xAD090000.toInt()) // sw $t1, 0($t0)
    buf.putInt(codeOff + 0x10, 0xAD000000.toInt()) // sw $zero, 0($t0)  (x=0,y=0)
    buf.putInt(codeOff + 0x14, 0x3C090020)         // lui $t1, 0x0020   (h=32)
    buf.putInt(codeOff + 0x18, 0x35290020)         // ori $t1, $t1, 0x0020 (w=32)
    buf.putInt(codeOff + 0x1C, 0xAD090000.toInt()) // sw $t1, 0($t0)
    // Call BIOS A0(0x3E) puts("OK")
    buf.putInt(codeOff + 0x20, 0x3C048001.toInt()) // lui $a0, 0x8001
    buf.putInt(codeOff + 0x24, 0x34840080)         // ori $a0, $a0, 0x0080
    buf.putInt(codeOff + 0x28, 0x2409003E)         // addiu $t1, $zero, 0x3E
    buf.putInt(codeOff + 0x2C, 0x0C000028)         // jal 0x000000A0
    buf.putInt(codeOff + 0x30, 0x00000000)         // nop
    buf.putInt(codeOff + 0x34, 0x00000008)         // jr $zero (halt)
    buf.putInt(codeOff + 0x38, 0x00000000)         // nop
    "OK\u0000".toByteArray(StandardCharsets.US_ASCII).copyInto(exe, 0x880)

    val loadRes = PspElfLoader.loadElf(exe, mem)
    assertTrue(loadRes.success)
    assertTrue(loadRes.isPs1Exe)
    assertEquals(0x80018000.toInt(), loadRes.globalPointer)
    assertEquals(0x801FFFF0.toInt(), loadRes.stackPointer)

    val cpu = MipsCpu(
      memory = mem,
      onSyscall = { code, c -> kernel.handleSyscall(code, c) },
      onBiosCall = { vec, c -> psx.handleBiosCall(vec, c) },
    )
    cpu.reset(loadRes.entryPoint, loadRes.stackPointer, loadRes.globalPointer)
    var steps = 0
    while (steps < 40 && !cpu.halted) {
      cpu.step()
      steps++
    }

    assertTrue(cpu.halted)
    assertEquals(listOf("OK"), psx.consoleLines)
    // Verify top-left pixel in RGB555 VRAM is bright blue (0x1F << 10 = 0x7C00)
    assertEquals(0x7C00, psx.vram16[0].toInt() and 0xFFFF)
  }

  @Test
  fun psxDiscReader_extractsPsxExeFromIso9660ViaSystemCnf() {
    val sectorSize = 2048
    val totalSectors = 22
    val iso = ByteArray(totalSectors * sectorSize)
    val bb = ByteBuffer.wrap(iso).order(ByteOrder.LITTLE_ENDIAN)

    // LBA 16: Primary Volume Descriptor
    val pvdOff = 16 * sectorSize
    iso[pvdOff] = 1
    "CD001".toByteArray(StandardCharsets.US_ASCII).copyInto(iso, pvdOff + 1)
    bb.putInt(pvdOff + 156 + 2, 18) // root dir LBA
    bb.putInt(pvdOff + 156 + 10, sectorSize) // root dir size

    // LBA 18: Root Directory entries (SYSTEM.CNF at LBA 19, SLUS_001.23 at LBA 20)
    fun writeDirEntry(pos: Int, name: String, lba: Int, size: Int): Int {
      val nameBytes = name.toByteArray(StandardCharsets.US_ASCII)
      val recLen = (33 + nameBytes.size + 1) and 1.inv()
      iso[pos] = recLen.toByte()
      bb.putInt(pos + 2, lba)
      bb.putInt(pos + 10, size)
      iso[pos + 25] = 0
      iso[pos + 32] = nameBytes.size.toByte()
      nameBytes.copyInto(iso, pos + 33)
      return pos + recLen
    }

    val cnfContent = "BOOT = cdrom:\\SLUS_001.23;1\r\nTCB = 4\r\n".toByteArray(StandardCharsets.US_ASCII)
    val fakePsxExe = ByteArray(0x800).also {
      "PS-X EXE".toByteArray(StandardCharsets.US_ASCII).copyInto(it, 0)
      ByteBuffer.wrap(it).order(ByteOrder.LITTLE_ENDIAN).putInt(0x10, 0x80010000.toInt())
      ByteBuffer.wrap(it).order(ByteOrder.LITTLE_ENDIAN).putInt(0x18, 0x80010000.toInt())
    }

    var dirCursor = 18 * sectorSize
    dirCursor = writeDirEntry(dirCursor, "SYSTEM.CNF;1", 19, cnfContent.size)
    writeDirEntry(dirCursor, "SLUS_001.23;1", 20, fakePsxExe.size)

    cnfContent.copyInto(iso, 19 * sectorSize)
    fakePsxExe.copyInto(iso, 20 * sectorSize)

    val tempIso = File.createTempFile("ps1_test", ".bin")
    try {
      tempIso.writeBytes(iso)
      val extraction = PsxDiscReader.extractPsxExeFromDisc(tempIso)
      assertNotNull(extraction.exeBytes)
      assertTrue(PsxDiscReader.isPsxExe(extraction.exeBytes!!))
      assertEquals("SLUS00123", extraction.discInfo.discId)
      assertEquals("SLUS_001.23", extraction.discInfo.bootExePath)
    } finally {
      tempIso.delete()
    }
  }

  @Test
  fun psxDiscReader_inspectsPopsPsisoimgHeader() {
    val psarOff = 40
    val data = ByteArray(psarOff + 0x1000)
    "PSISOIMG0000".toByteArray(StandardCharsets.US_ASCII).copyInto(data, psarOff)
    "_SLUS_00748".toByteArray(StandardCharsets.US_ASCII).copyInto(data, psarOff + 0x400)
    val tempPbp = File.createTempFile("ps1_pops", ".pbp")
    try {
      tempPbp.writeBytes(data)
      val info = PsxDiscReader.inspectPbpDataPsar(tempPbp, psarOff.toLong())
      assertNotNull(info)
      assertEquals("PSISOIMG0000", info?.magic)
      assertEquals("SLUS00748", info?.discId)
      assertFalse(info?.isMultiDisc == true)
      assertTrue(info?.isEncrypted == true)
    } finally {
      tempPbp.delete()
    }
  }
}
