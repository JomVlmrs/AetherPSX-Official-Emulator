package com.example

import com.example.psp.emu.MipsCpu
import com.example.psp.emu.PspElfLoader
import com.example.psp.emu.PspHleKernel
import com.example.psp.emu.PspMemory
import com.example.psp.fs.PbpParser
import com.example.psp.fs.SfoParser
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder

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
    val cpu = MipsCpu(mem) { code, c -> kernel.handleSyscall(code, c) }

    // Program:
    // addiu $a0, $zero, 0x1234 -> lui/ori $a0 = 0xFF112233, syscall SYS_GE_CLEAR, syscall SYS_KERNEL_EXIT_GAME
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
}
