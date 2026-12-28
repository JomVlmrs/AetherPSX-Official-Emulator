package com.example.psp.emu

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Shader
import com.example.psp.fs.PbpParser
import com.example.psp.fs.PspMemoryStickManager
import com.example.psp.fs.SfoParser
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.charset.StandardCharsets

private class MipsAssembler(private val baseAddr: Int = 0x08800000) {
  companion object {
    const val ZERO = 0
    const val AT = 1
    const val V0 = 2
    const val V1 = 3
    const val A0 = 4
    const val A1 = 5
    const val A2 = 6
    const val A3 = 7
    const val T0 = 8
    const val T1 = 9
    const val T2 = 10
    const val T3 = 11
    const val T4 = 12
    const val T5 = 13
    const val T6 = 14
    const val T7 = 15
    const val S0 = 16
    const val S1 = 17
    const val S2 = 18
    const val S3 = 19
    const val S4 = 20
    const val S5 = 21
    const val S6 = 22
    const val S7 = 23
    const val T8 = 24
    const val T9 = 25
    const val SP = 29
    const val RA = 31
  }

  private val words = mutableListOf<Int>()
  private val labels = mutableMapOf<String, Int>()
  private val fixups = mutableListOf<Triple<Int, String, Boolean>>() // wordIndex, label, isBranch
  private val laFixups = mutableListOf<Pair<Int, String>>() // wordIndex of lui+ori pair, label
  private val stringPool = mutableListOf<Pair<String, ByteArray>>()

  fun currentAddr(): Int = baseAddr + words.size * 4

  fun label(name: String) {
    labels[name] = currentAddr()
  }

  private fun emit(word: Int) {
    words.add(word)
  }

  private fun rType(rs: Int, rt: Int, rd: Int, shamt: Int, funct: Int): Int =
    ((rs and 0x1F) shl 21) or ((rt and 0x1F) shl 16) or ((rd and 0x1F) shl 11) or ((shamt and 0x1F) shl 6) or (funct and 0x3F)

  private fun iType(op: Int, rs: Int, rt: Int, imm: Int): Int =
    ((op and 0x3F) shl 26) or ((rs and 0x1F) shl 21) or ((rt and 0x1F) shl 16) or (imm and 0xFFFF)

  fun nop() = emit(0)
  fun add(rd: Int, rs: Int, rt: Int) = emit(rType(rs, rt, rd, 0, 0x21))
  fun sub(rd: Int, rs: Int, rt: Int) = emit(rType(rs, rt, rd, 0, 0x23))
  fun and(rd: Int, rs: Int, rt: Int) = emit(rType(rs, rt, rd, 0, 0x24))
  fun or(rd: Int, rs: Int, rt: Int) = emit(rType(rs, rt, rd, 0, 0x25))
  fun slt(rd: Int, rs: Int, rt: Int) = emit(rType(rs, rt, rd, 0, 0x2A))
  fun sll(rd: Int, rt: Int, sa: Int) = emit(rType(0, rt, rd, sa, 0x00))
  fun srl(rd: Int, rt: Int, sa: Int) = emit(rType(0, rt, rd, sa, 0x02))
  fun jr(rs: Int) {
    emit(rType(rs, 0, 0, 0, 0x08))
    nop()
  }

  fun addi(rt: Int, rs: Int, imm: Int) = emit(iType(0x09, rs, rt, imm))
  fun andi(rt: Int, rs: Int, imm: Int) = emit(iType(0x0C, rs, rt, imm))
  fun ori(rt: Int, rs: Int, imm: Int) = emit(iType(0x0D, rs, rt, imm))
  fun lui(rt: Int, imm: Int) = emit(iType(0x0F, 0, rt, imm))
  fun slti(rt: Int, rs: Int, imm: Int) = emit(iType(0x0A, rs, rt, imm))
  fun lw(rt: Int, offset: Int, base: Int) = emit(iType(0x23, base, rt, offset))
  fun lbu(rt: Int, offset: Int, base: Int) = emit(iType(0x24, base, rt, offset))
  fun sw(rt: Int, offset: Int, base: Int) = emit(iType(0x2B, base, rt, offset))
  fun syscall(code: Int) = emit(((code and 0xFFFFF) shl 6) or 0x0C)

  fun li(rt: Int, value: Int) {
    if (value in -32768..32767) {
      addi(rt, ZERO, value)
    } else if ((value and 0xFFFF) == 0) {
      lui(rt, value ushr 16)
    } else {
      lui(rt, value ushr 16)
      ori(rt, rt, value and 0xFFFF)
    }
  }

  fun beq(rs: Int, rt: Int, target: String) {
    fixups.add(Triple(words.size, target, true))
    emit(iType(0x04, rs, rt, 0))
    nop()
  }

  fun bne(rs: Int, rt: Int, target: String) {
    fixups.add(Triple(words.size, target, true))
    emit(iType(0x05, rs, rt, 0))
    nop()
  }

  fun blt(rs: Int, rt: Int, target: String) {
    slt(AT, rs, rt)
    bne(AT, ZERO, target)
  }

  fun bge(rs: Int, rt: Int, target: String) {
    slt(AT, rs, rt)
    beq(AT, ZERO, target)
  }

  fun j(target: String) {
    fixups.add(Triple(words.size, target, false))
    emit(0x02 shl 26)
    nop()
  }

  fun jal(target: String) {
    fixups.add(Triple(words.size, target, false))
    emit(0x03 shl 26)
    nop()
  }

  fun la(rt: Int, labelName: String) {
    laFixups.add(words.size to labelName)
    lui(rt, 0)
    ori(rt, rt, 0)
  }

  fun addString(labelName: String, text: String) {
    val raw = text.toByteArray(StandardCharsets.US_ASCII) + byteArrayOf(0)
    val paddedLen = ((raw.size + 3) / 4) * 4
    stringPool.add(labelName to raw.copyOf(paddedLen))
  }

  fun build(): ByteArray {
    // Emit string pool after code
    for ((lbl, bytes) in stringPool) {
      label(lbl)
      val bb = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
      for (i in 0 until bytes.size / 4) {
        emit(bb.getInt(i * 4))
      }
    }

    // Resolve branches and jumps
    for ((idx, lbl, isBranch) in fixups) {
      val targetAddr = labels[lbl] ?: error("Unknown MIPS label: $lbl")
      if (isBranch) {
        val pcAfter = baseAddr + (idx + 1) * 4
        val rel = (targetAddr - pcAfter) shr 2
        words[idx] = (words[idx] and 0xFFFF0000.toInt()) or (rel and 0xFFFF)
      } else {
        val jIdx = (targetAddr ushr 2) and 0x03FFFFFF
        words[idx] = (words[idx] and 0xFC000000.toInt()) or jIdx
      }
    }

    // Resolve la (lui + ori) pairs
    for ((idx, lbl) in laFixups) {
      val targetAddr = labels[lbl] ?: error("Unknown MIPS label: $lbl")
      words[idx] = (words[idx] and 0xFFFF0000.toInt()) or ((targetAddr ushr 16) and 0xFFFF)
      words[idx + 1] = (words[idx + 1] and 0xFFFF0000.toInt()) or (targetAddr and 0xFFFF)
    }

    val out = ByteBuffer.allocate(words.size * 4).order(ByteOrder.LITTLE_ENDIAN)
    words.forEach { out.putInt(it) }
    return out.array()
  }
}

/**
 * Generates real MIPS R4000 homebrew EBOOT.PBP binaries into ms0:/PSP/GAME/
 * on first boot so the user immediately has authentic playable PSP software.
 */
object HomebrewRomBuilder {

  suspend fun installBuiltInHomebrews(manager: PspMemoryStickManager) = withContext(Dispatchers.IO) {
    manager.ensureMemoryStickStructure()

    installFlatPbp(
      gameDir = manager.gameDir,
      fileName = "NEON_DRIFT.PBP",
      legacyFolderName = "NEON_DRIFT",
      title = "Neon Drift: Starfighter",
      discId = "ULUS90001",
      accentColor = 0xFF39D9FF.toInt(),
      secondaryColor = 0xFF1A3A7A.toInt(),
      badge = "MIPS ELF",
      elfBytes = PspElfLoader.wrapMipsProgramAsElf(buildNeonDriftMips()),
    )

    installFlatPbp(
      gameDir = manager.gameDir,
      fileName = "CYBER_PADDLE.PBP",
      legacyFolderName = "CYBER_PADDLE",
      title = "Cyber Paddle DX",
      discId = "ULUS90002",
      accentColor = 0xFF39D98A.toInt(),
      secondaryColor = 0xFF13483A.toInt(),
      badge = "ARCADE",
      elfBytes = PspElfLoader.wrapMipsProgramAsElf(buildCyberPaddleMips()),
    )

    installFlatPbp(
      gameDir = manager.gameDir,
      fileName = "WAVEBENCH.PBP",
      legacyFolderName = "WAVEBENCH",
      title = "WaveBench 64 Diagnostics",
      discId = "NPUH90003",
      accentColor = 0xFFD972FF.toInt(),
      secondaryColor = 0xFF3C1A6E.toInt(),
      badge = "TOOL",
      elfBytes = PspElfLoader.wrapMipsProgramAsElf(buildWaveBenchMips()),
    )
  }

  private fun installFlatPbp(
    gameDir: File,
    fileName: String,
    legacyFolderName: String,
    title: String,
    discId: String,
    accentColor: Int,
    secondaryColor: Int,
    badge: String,
    elfBytes: ByteArray,
    category: String = "MG",
  ) {
    val targetFile = File(gameDir, fileName)
    // Remove legacy PSP subfolder layout so PSP games stay flat directly in ms0:/PSP/GAME/
    val legacyDir = File(gameDir, legacyFolderName)
    if (legacyDir.exists() && legacyDir.isDirectory) {
      val legacyEboot = File(legacyDir, "EBOOT.PBP")
      if (!targetFile.exists() && legacyEboot.exists() && legacyEboot.length() > 1024) {
        legacyEboot.copyTo(targetFile, overwrite = true)
      }
      legacyDir.deleteRecursively()
    }
    if (targetFile.exists() && targetFile.length() > 1024) return

    val sfo = SfoParser.build(
      mapOf(
        "TITLE" to title,
        "DISC_ID" to discId,
        "DISC_VERSION" to "1.00",
        "PSP_SYSTEM_VER" to if (category == "ME") "PS1" else "6.61",
        "CATEGORY" to category,
      ),
    )
    val icon0 = renderIconPng(title, badge, accentColor, secondaryColor)
    val pic1 = renderPic1Png(accentColor, secondaryColor)
    val pbp = PbpParser.build(sfo, icon0, pic1, elfBytes)
    targetFile.writeBytes(pbp)
  }

  private fun installPbp(
    dir: File,
    title: String,
    discId: String,
    accentColor: Int,
    secondaryColor: Int,
    badge: String,
    elfBytes: ByteArray,
    category: String = "MG",
  ) {
    dir.mkdirs()
    val ebootFile = File(dir, "EBOOT.PBP")
    if (ebootFile.exists() && ebootFile.length() > 1024) return

    val sfo = SfoParser.build(
      mapOf(
        "TITLE" to title,
        "DISC_ID" to discId,
        "DISC_VERSION" to "1.00",
        "PSP_SYSTEM_VER" to if (category == "ME") "PS1" else "6.61",
        "CATEGORY" to category,
      ),
    )
    val icon0 = renderIconPng(title, badge, accentColor, secondaryColor)
    val pic1 = renderPic1Png(accentColor, secondaryColor)
    val pbp = PbpParser.build(sfo, icon0, pic1, elfBytes)
    ebootFile.writeBytes(pbp)
  }

  private fun renderIconPng(title: String, badge: String, accent: Int, bg: Int): ByteArray {
    val bmp = Bitmap.createBitmap(144, 80, Bitmap.Config.ARGB_8888)
    val canvas = Canvas(bmp)
    val p = Paint(Paint.ANTI_ALIAS_FLAG)
    p.shader = LinearGradient(0f, 0f, 144f, 80f, bg, 0xFF060B16.toInt(), Shader.TileMode.CLAMP)
    canvas.drawRect(0f, 0f, 144f, 80f, p)
    p.shader = null
    p.color = accent
    p.alpha = 90
    canvas.drawCircle(118f, 20f, 34f, p)
    p.alpha = 255
    p.textSize = 11f
    p.isFakeBoldText = true
    canvas.drawText(badge, 10f, 22f, p)
    p.color = Color.WHITE
    p.textSize = 13f
    val line1 = title.substringBefore(':').take(16)
    canvas.drawText(line1, 10f, 52f, p)
    p.color = Color.argb(180, 210, 225, 255)
    p.textSize = 10f
    canvas.drawText("PSP HOMEBREW", 10f, 68f, p)

    val out = ByteArrayOutputStream()
    bmp.compress(Bitmap.CompressFormat.PNG, 100, out)
    bmp.recycle()
    return out.toByteArray()
  }

  private fun renderPic1Png(accent: Int, bg: Int): ByteArray {
    val bmp = Bitmap.createBitmap(480, 272, Bitmap.Config.ARGB_8888)
    val canvas = Canvas(bmp)
    val p = Paint(Paint.ANTI_ALIAS_FLAG)
    p.shader = LinearGradient(0f, 0f, 480f, 272f, bg, 0xFF050812.toInt(), Shader.TileMode.CLAMP)
    canvas.drawRect(0f, 0f, 480f, 272f, p)
    p.shader = null
    p.color = accent
    p.alpha = 55
    canvas.drawCircle(370f, 95f, 145f, p)
    val out = ByteArrayOutputStream()
    bmp.compress(Bitmap.CompressFormat.PNG, 90, out)
    bmp.recycle()
    return out.toByteArray()
  }

  /**
   * Real MIPS R4000 space shooter!
   * RAM State Base ($s7 = 0x08900000):
   *   0: shipX (default 228)
   *   4: shipY (default 220)
   *   8: bulletX
   *  12: bulletY
   *  16: bulletActive
   *  20: enemyX
   *  24: enemyY
   *  28: enemyDir (+4 or -4)
   *  32: score
   *  36: tick
   * 128: SceCtrlData buffer (16 bytes)
   */
  private fun buildNeonDriftMips(): ByteArray {
    val a = MipsAssembler()
    a.addString("str_title", "NEON DRIFT - MIPS R4000")
    a.addString("str_hint", "DPAD/ANALOG: FLY   X: FIRE")
    a.addString("str_hit", "TARGET HIT! +100")

    // Init state
    a.li(MipsAssembler.S7, 0x08900000)
    a.li(MipsAssembler.T0, 228)
    a.sw(MipsAssembler.T0, 0, MipsAssembler.S7) // shipX
    a.li(MipsAssembler.T0, 222)
    a.sw(MipsAssembler.T0, 4, MipsAssembler.S7) // shipY
    a.sw(MipsAssembler.ZERO, 16, MipsAssembler.S7) // bulletActive = 0
    a.li(MipsAssembler.T0, 210)
    a.sw(MipsAssembler.T0, 20, MipsAssembler.S7) // enemyX
    a.li(MipsAssembler.T0, 48)
    a.sw(MipsAssembler.T0, 24, MipsAssembler.S7) // enemyY
    a.li(MipsAssembler.T0, 4)
    a.sw(MipsAssembler.T0, 28, MipsAssembler.S7) // enemyDir
    a.sw(MipsAssembler.ZERO, 32, MipsAssembler.S7) // score
    a.sw(MipsAssembler.ZERO, 36, MipsAssembler.S7) // tick

    a.label("loop")
    // Read controller into 0x08900080
    a.addi(MipsAssembler.A0, MipsAssembler.S7, 128)
    a.syscall(PspHleKernel.SYS_CTRL_READ_BUFFER)
    a.lw(MipsAssembler.S0, 132, MipsAssembler.S7) // $s0 = buttons

    // Increment tick
    a.lw(MipsAssembler.T0, 36, MipsAssembler.S7)
    a.addi(MipsAssembler.T0, MipsAssembler.T0, 1)
    a.sw(MipsAssembler.T0, 36, MipsAssembler.S7)

    // Move ship left/right/up/down via D-pad
    a.lw(MipsAssembler.S1, 0, MipsAssembler.S7) // shipX
    a.lw(MipsAssembler.S2, 4, MipsAssembler.S7) // shipY

    a.andi(MipsAssembler.T0, MipsAssembler.S0, PspButtons.LEFT)
    a.beq(MipsAssembler.T0, MipsAssembler.ZERO, "chk_right")
    a.addi(MipsAssembler.S1, MipsAssembler.S1, -5)
    a.label("chk_right")
    a.andi(MipsAssembler.T0, MipsAssembler.S0, PspButtons.RIGHT)
    a.beq(MipsAssembler.T0, MipsAssembler.ZERO, "chk_up")
    a.addi(MipsAssembler.S1, MipsAssembler.S1, 5)
    a.label("chk_up")
    a.andi(MipsAssembler.T0, MipsAssembler.S0, PspButtons.UP)
    a.beq(MipsAssembler.T0, MipsAssembler.ZERO, "chk_down")
    a.addi(MipsAssembler.S2, MipsAssembler.S2, -4)
    a.label("chk_down")
    a.andi(MipsAssembler.T0, MipsAssembler.S0, PspButtons.DOWN)
    a.beq(MipsAssembler.T0, MipsAssembler.ZERO, "chk_analog")
    a.addi(MipsAssembler.S2, MipsAssembler.S2, 4)

    // Analog X offset
    a.label("chk_analog")
    a.lbu(MipsAssembler.T0, 136, MipsAssembler.S7) // lx
    a.li(MipsAssembler.T1, 96)
    a.bge(MipsAssembler.T0, MipsAssembler.T1, "ana_r")
    a.addi(MipsAssembler.S1, MipsAssembler.S1, -5)
    a.label("ana_r")
    a.li(MipsAssembler.T1, 160)
    a.blt(MipsAssembler.T0, MipsAssembler.T1, "clamp_ship")
    a.addi(MipsAssembler.S1, MipsAssembler.S1, 5)

    a.label("clamp_ship")
    a.li(MipsAssembler.T0, 20)
    a.bge(MipsAssembler.S1, MipsAssembler.T0, "c_xmax")
    a.li(MipsAssembler.S1, 20)
    a.label("c_xmax")
    a.li(MipsAssembler.T0, 440)
    a.blt(MipsAssembler.S1, MipsAssembler.T0, "c_ymin")
    a.li(MipsAssembler.S1, 440)
    a.label("c_ymin")
    a.li(MipsAssembler.T0, 90)
    a.bge(MipsAssembler.S2, MipsAssembler.T0, "c_ymax")
    a.li(MipsAssembler.S2, 90)
    a.label("c_ymax")
    a.li(MipsAssembler.T0, 240)
    a.blt(MipsAssembler.S2, MipsAssembler.T0, "save_ship")
    a.li(MipsAssembler.S2, 240)
    a.label("save_ship")
    a.sw(MipsAssembler.S1, 0, MipsAssembler.S7)
    a.sw(MipsAssembler.S2, 4, MipsAssembler.S7)

    // Fire bullet on Cross (0x4000) or Circle (0x2000)
    a.lw(MipsAssembler.T2, 16, MipsAssembler.S7)
    a.bne(MipsAssembler.T2, MipsAssembler.ZERO, "move_bullet")
    a.andi(MipsAssembler.T0, MipsAssembler.S0, PspButtons.CROSS or PspButtons.CIRCLE)
    a.beq(MipsAssembler.T0, MipsAssembler.ZERO, "move_enemy")
    a.li(MipsAssembler.T0, 1)
    a.sw(MipsAssembler.T0, 16, MipsAssembler.S7)
    a.addi(MipsAssembler.T1, MipsAssembler.S1, 10)
    a.sw(MipsAssembler.T1, 8, MipsAssembler.S7)
    a.addi(MipsAssembler.T1, MipsAssembler.S2, -8)
    a.sw(MipsAssembler.T1, 12, MipsAssembler.S7)
    a.li(MipsAssembler.A0, 880)
    a.li(MipsAssembler.A1, 40)
    a.syscall(PspHleKernel.SYS_AUDIO_BEEP)
    a.j("move_enemy")

    a.label("move_bullet")
    a.lw(MipsAssembler.T3, 12, MipsAssembler.S7)
    a.addi(MipsAssembler.T3, MipsAssembler.T3, -10)
    a.sw(MipsAssembler.T3, 12, MipsAssembler.S7)
    a.li(MipsAssembler.T0, 12)
    a.bge(MipsAssembler.T3, MipsAssembler.T0, "chk_hit")
    a.sw(MipsAssembler.ZERO, 16, MipsAssembler.S7)
    a.j("move_enemy")

    // Check collision with enemy (42x20 box)
    a.label("chk_hit")
    a.lw(MipsAssembler.T4, 8, MipsAssembler.S7)  // bulletX
    a.lw(MipsAssembler.T5, 20, MipsAssembler.S7) // enemyX
    a.addi(MipsAssembler.T6, MipsAssembler.T5, -6)
    a.blt(MipsAssembler.T4, MipsAssembler.T6, "move_enemy")
    a.addi(MipsAssembler.T6, MipsAssembler.T5, 48)
    a.bge(MipsAssembler.T4, MipsAssembler.T6, "move_enemy")
    a.lw(MipsAssembler.T6, 24, MipsAssembler.S7) // enemyY
    a.addi(MipsAssembler.T7, MipsAssembler.T6, 24)
    a.bge(MipsAssembler.T3, MipsAssembler.T7, "move_enemy")
    a.addi(MipsAssembler.T7, MipsAssembler.T6, -8)
    a.blt(MipsAssembler.T3, MipsAssembler.T7, "move_enemy")
    // Hit!
    a.sw(MipsAssembler.ZERO, 16, MipsAssembler.S7)
    a.lw(MipsAssembler.T0, 32, MipsAssembler.S7)
    a.addi(MipsAssembler.T0, MipsAssembler.T0, 1)
    a.sw(MipsAssembler.T0, 32, MipsAssembler.S7)
    a.li(MipsAssembler.A0, 1320)
    a.li(MipsAssembler.A1, 65)
    a.syscall(PspHleKernel.SYS_AUDIO_BEEP)

    // Move enemy horizontally
    a.label("move_enemy")
    a.lw(MipsAssembler.T5, 20, MipsAssembler.S7)
    a.lw(MipsAssembler.T6, 28, MipsAssembler.S7)
    a.add(MipsAssembler.T5, MipsAssembler.T5, MipsAssembler.T6)
    a.li(MipsAssembler.T0, 24)
    a.bge(MipsAssembler.T5, MipsAssembler.T0, "e_max")
    a.li(MipsAssembler.T6, 4)
    a.sw(MipsAssembler.T6, 28, MipsAssembler.S7)
    a.label("e_max")
    a.li(MipsAssembler.T0, 412)
    a.blt(MipsAssembler.T5, MipsAssembler.T0, "save_enemy")
    a.li(MipsAssembler.T6, -4)
    a.sw(MipsAssembler.T6, 28, MipsAssembler.S7)
    a.label("save_enemy")
    a.sw(MipsAssembler.T5, 20, MipsAssembler.S7)

    // --- RENDER FRAME ---
    a.li(MipsAssembler.A0, 0xFF060B18.toInt())
    a.syscall(PspHleKernel.SYS_GE_CLEAR)

    // Draw HUD Bar
    a.li(MipsAssembler.A0, 0)
    a.li(MipsAssembler.A1, 0)
    a.li(MipsAssembler.A2, 480)
    a.li(MipsAssembler.A3, 28)
    a.li(MipsAssembler.T0, 0xFF101D38.toInt())
    a.syscall(PspHleKernel.SYS_GE_FILL_RECT)

    // Draw HUD Title
    a.li(MipsAssembler.A0, 14)
    a.li(MipsAssembler.A1, 10)
    a.la(MipsAssembler.A2, "str_title")
    a.li(MipsAssembler.A3, 0xFF4FD1FF.toInt())
    a.li(MipsAssembler.T0, 1)
    a.syscall(PspHleKernel.SYS_GE_DRAW_TEXT)

    // Draw starfield (12 scrolling stars)
    a.li(MipsAssembler.S3, 0) // star index
    a.lw(MipsAssembler.S4, 36, MipsAssembler.S7) // tick
    a.label("star_loop")
    a.li(MipsAssembler.T0, 12)
    a.bge(MipsAssembler.S3, MipsAssembler.T0, "stars_done")
    // x = (i * 41) % 470
    a.li(MipsAssembler.T1, 39)
    a.li(MipsAssembler.A0, 20)
    a.li(MipsAssembler.T2, 0)
    // simple deterministic star x = 18 + i*38, y = ((i*53 + tick*3) & 0xFF) + 30
    a.add(MipsAssembler.T3, MipsAssembler.S3, MipsAssembler.S3) // 2*i
    a.sll(MipsAssembler.A0, MipsAssembler.S3, 5) // 32*i
    a.add(MipsAssembler.A0, MipsAssembler.A0, MipsAssembler.T3)
    a.addi(MipsAssembler.A0, MipsAssembler.A0, 18)
    a.sll(MipsAssembler.A1, MipsAssembler.S3, 5)
    a.add(MipsAssembler.A1, MipsAssembler.A1, MipsAssembler.S4)
    a.add(MipsAssembler.A1, MipsAssembler.A1, MipsAssembler.S4)
    a.andi(MipsAssembler.A1, MipsAssembler.A1, 0xDF)
    a.addi(MipsAssembler.A1, MipsAssembler.A1, 32)
    a.li(MipsAssembler.A2, 3)
    a.li(MipsAssembler.A3, 3)
    a.li(MipsAssembler.T0, 0xFF4FD1FF.toInt())
    a.syscall(PspHleKernel.SYS_GE_FILL_RECT)
    a.addi(MipsAssembler.S3, MipsAssembler.S3, 1)
    a.j("star_loop")
    a.label("stars_done")

    // Draw Enemy Saucer
    a.lw(MipsAssembler.A0, 20, MipsAssembler.S7)
    a.lw(MipsAssembler.A1, 24, MipsAssembler.S7)
    a.li(MipsAssembler.A2, 42)
    a.li(MipsAssembler.A3, 14)
    a.li(MipsAssembler.T0, 0xFFFF5C77.toInt())
    a.syscall(PspHleKernel.SYS_GE_FILL_RECT)
    a.lw(MipsAssembler.A0, 20, MipsAssembler.S7)
    a.addi(MipsAssembler.A0, MipsAssembler.A0, 10)
    a.lw(MipsAssembler.A1, 24, MipsAssembler.S7)
    a.addi(MipsAssembler.A1, MipsAssembler.A1, -6)
    a.li(MipsAssembler.A2, 22)
    a.li(MipsAssembler.A3, 8)
    a.li(MipsAssembler.T0, 0xFFFFB84D.toInt())
    a.syscall(PspHleKernel.SYS_GE_FILL_RECT)

    // Draw Bullet if active
    a.lw(MipsAssembler.T0, 16, MipsAssembler.S7)
    a.beq(MipsAssembler.T0, MipsAssembler.ZERO, "draw_ship")
    a.lw(MipsAssembler.A0, 8, MipsAssembler.S7)
    a.lw(MipsAssembler.A1, 12, MipsAssembler.S7)
    a.li(MipsAssembler.A2, 4)
    a.li(MipsAssembler.A3, 14)
    a.li(MipsAssembler.T0, 0xFF39D98A.toInt())
    a.syscall(PspHleKernel.SYS_GE_FILL_RECT)

    // Draw Player Starfighter
    a.label("draw_ship")
    // Wings
    a.lw(MipsAssembler.A0, 0, MipsAssembler.S7)
    a.lw(MipsAssembler.A1, 4, MipsAssembler.S7)
    a.addi(MipsAssembler.A1, MipsAssembler.A1, 6)
    a.li(MipsAssembler.A2, 24)
    a.li(MipsAssembler.A3, 10)
    a.li(MipsAssembler.T0, 0xFF4FD1FF.toInt())
    a.syscall(PspHleKernel.SYS_GE_FILL_RECT)
    // Fuselage nose
    a.lw(MipsAssembler.A0, 0, MipsAssembler.S7)
    a.addi(MipsAssembler.A0, MipsAssembler.A0, 8)
    a.lw(MipsAssembler.A1, 4, MipsAssembler.S7)
    a.li(MipsAssembler.A2, 8)
    a.li(MipsAssembler.A3, 16)
    a.li(MipsAssembler.T0, 0xFFFFFFFF.toInt())
    a.syscall(PspHleKernel.SYS_GE_FILL_RECT)

    // Score bar pips (up to 16 pips)
    a.lw(MipsAssembler.S5, 32, MipsAssembler.S7)
    a.li(MipsAssembler.S6, 0)
    a.label("pip_loop")
    a.bge(MipsAssembler.S6, MipsAssembler.S5, "pip_done")
    a.li(MipsAssembler.T0, 18)
    a.bge(MipsAssembler.S6, MipsAssembler.T0, "pip_done")
    a.sll(MipsAssembler.A0, MipsAssembler.S6, 4)
    a.addi(MipsAssembler.A0, MipsAssembler.A0, 220)
    a.li(MipsAssembler.A1, 10)
    a.li(MipsAssembler.A2, 10)
    a.li(MipsAssembler.A3, 8)
    a.li(MipsAssembler.T0, 0xFF39D98A.toInt())
    a.syscall(PspHleKernel.SYS_GE_FILL_RECT)
    a.addi(MipsAssembler.S6, MipsAssembler.S6, 1)
    a.j("pip_loop")
    a.label("pip_done")

    // VBlank present
    a.syscall(PspHleKernel.SYS_DISPLAY_WAIT_VBLANK)
    a.j("loop")

    return a.build()
  }

  /**
   * Real MIPS R4000 Cyber Paddle Rally!
   * RAM State Base ($s7 = 0x08900000):
   *   0: paddleX (200)
   *   4: ballX (240)
   *   8: ballY (100)
   *  12: ballVx (+4)
   *  16: ballVy (+3)
   *  20: hits (0)
   */
  private fun buildCyberPaddleMips(): ByteArray {
    val a = MipsAssembler()
    a.li(MipsAssembler.S7, 0x08900000)
    a.li(MipsAssembler.T0, 200)
    a.sw(MipsAssembler.T0, 0, MipsAssembler.S7)
    a.li(MipsAssembler.T0, 240)
    a.sw(MipsAssembler.T0, 4, MipsAssembler.S7)
    a.li(MipsAssembler.T0, 80)
    a.sw(MipsAssembler.T0, 8, MipsAssembler.S7)
    a.li(MipsAssembler.T0, 4)
    a.sw(MipsAssembler.T0, 12, MipsAssembler.S7)
    a.li(MipsAssembler.T0, 3)
    a.sw(MipsAssembler.T0, 16, MipsAssembler.S7)
    a.sw(MipsAssembler.ZERO, 20, MipsAssembler.S7)

    a.label("loop")
    a.addi(MipsAssembler.A0, MipsAssembler.S7, 128)
    a.syscall(PspHleKernel.SYS_CTRL_READ_BUFFER)
    a.lw(MipsAssembler.S0, 132, MipsAssembler.S7)

    // Move paddle
    a.lw(MipsAssembler.S1, 0, MipsAssembler.S7)
    a.andi(MipsAssembler.T0, MipsAssembler.S0, PspButtons.LEFT or PspButtons.L_TRIGGER)
    a.beq(MipsAssembler.T0, MipsAssembler.ZERO, "p_right")
    a.addi(MipsAssembler.S1, MipsAssembler.S1, -7)
    a.label("p_right")
    a.andi(MipsAssembler.T0, MipsAssembler.S0, PspButtons.RIGHT or PspButtons.R_TRIGGER)
    a.beq(MipsAssembler.T0, MipsAssembler.ZERO, "p_clamp")
    a.addi(MipsAssembler.S1, MipsAssembler.S1, 7)
    a.label("p_clamp")
    a.li(MipsAssembler.T0, 12)
    a.bge(MipsAssembler.S1, MipsAssembler.T0, "p_max")
    a.li(MipsAssembler.S1, 12)
    a.label("p_max")
    a.li(MipsAssembler.T0, 388)
    a.blt(MipsAssembler.S1, MipsAssembler.T0, "p_save")
    a.li(MipsAssembler.S1, 388)
    a.label("p_save")
    a.sw(MipsAssembler.S1, 0, MipsAssembler.S7)

    // Update ball
    a.lw(MipsAssembler.S2, 4, MipsAssembler.S7)  // bx
    a.lw(MipsAssembler.S3, 8, MipsAssembler.S7)  // by
    a.lw(MipsAssembler.S4, 12, MipsAssembler.S7) // vx
    a.lw(MipsAssembler.S5, 16, MipsAssembler.S7) // vy
    a.add(MipsAssembler.S2, MipsAssembler.S2, MipsAssembler.S4)
    a.add(MipsAssembler.S3, MipsAssembler.S3, MipsAssembler.S5)

    // Wall X bounce
    a.li(MipsAssembler.T0, 14)
    a.bge(MipsAssembler.S2, MipsAssembler.T0, "bx_max")
    a.li(MipsAssembler.S2, 14)
    a.sub(MipsAssembler.S4, MipsAssembler.ZERO, MipsAssembler.S4)
    a.label("bx_max")
    a.li(MipsAssembler.T0, 466)
    a.blt(MipsAssembler.S2, MipsAssembler.T0, "by_top")
    a.li(MipsAssembler.S2, 466)
    a.sub(MipsAssembler.S4, MipsAssembler.ZERO, MipsAssembler.S4)

    // Top bounce
    a.label("by_top")
    a.li(MipsAssembler.T0, 34)
    a.bge(MipsAssembler.S3, MipsAssembler.T0, "by_paddle")
    a.li(MipsAssembler.S3, 34)
    a.sub(MipsAssembler.S5, MipsAssembler.ZERO, MipsAssembler.S5)
    a.li(MipsAssembler.A0, 620)
    a.li(MipsAssembler.A1, 30)
    a.syscall(PspHleKernel.SYS_AUDIO_BEEP)

    // Paddle bounce (y in 236..250, x in paddleX..paddleX+80)
    a.label("by_paddle")
    a.li(MipsAssembler.T0, 236)
    a.blt(MipsAssembler.S3, MipsAssembler.T0, "by_floor")
    a.li(MipsAssembler.T0, 250)
    a.bge(MipsAssembler.S3, MipsAssembler.T0, "by_floor")
    a.blt(MipsAssembler.S2, MipsAssembler.S1, "by_floor")
    a.addi(MipsAssembler.T1, MipsAssembler.S1, 82)
    a.bge(MipsAssembler.S2, MipsAssembler.T1, "by_floor")
    a.li(MipsAssembler.S3, 235)
    a.li(MipsAssembler.S5, -4)
    a.lw(MipsAssembler.T2, 20, MipsAssembler.S7)
    a.addi(MipsAssembler.T2, MipsAssembler.T2, 1)
    a.sw(MipsAssembler.T2, 20, MipsAssembler.S7)
    a.li(MipsAssembler.A0, 960)
    a.li(MipsAssembler.A1, 40)
    a.syscall(PspHleKernel.SYS_AUDIO_BEEP)
    a.j("save_ball")

    // Missed floor -> reset
    a.label("by_floor")
    a.li(MipsAssembler.T0, 270)
    a.blt(MipsAssembler.S3, MipsAssembler.T0, "save_ball")
    a.li(MipsAssembler.S2, 240)
    a.li(MipsAssembler.S3, 70)
    a.li(MipsAssembler.S5, 3)
    a.sw(MipsAssembler.ZERO, 20, MipsAssembler.S7)

    a.label("save_ball")
    a.sw(MipsAssembler.S2, 4, MipsAssembler.S7)
    a.sw(MipsAssembler.S3, 8, MipsAssembler.S7)
    a.sw(MipsAssembler.S4, 12, MipsAssembler.S7)
    a.sw(MipsAssembler.S5, 16, MipsAssembler.S7)

    // Render
    a.li(MipsAssembler.A0, 0xFF071614.toInt())
    a.syscall(PspHleKernel.SYS_GE_CLEAR)

    // Arena border top
    a.li(MipsAssembler.A0, 0)
    a.li(MipsAssembler.A1, 22)
    a.li(MipsAssembler.A2, 480)
    a.li(MipsAssembler.A3, 4)
    a.li(MipsAssembler.T0, 0xFF39D98A.toInt())
    a.syscall(PspHleKernel.SYS_GE_FILL_RECT)

    // Decorative target bricks row
    a.li(MipsAssembler.S6, 0)
    a.label("brick_loop")
    a.li(MipsAssembler.T0, 8)
    a.bge(MipsAssembler.S6, MipsAssembler.T0, "bricks_done")
    a.sll(MipsAssembler.A0, MipsAssembler.S6, 5)
    a.sll(MipsAssembler.T1, MipsAssembler.S6, 4)
    a.add(MipsAssembler.A0, MipsAssembler.A0, MipsAssembler.T1)
    a.addi(MipsAssembler.A0, MipsAssembler.A0, 52)
    a.li(MipsAssembler.A1, 44)
    a.li(MipsAssembler.A2, 40)
    a.li(MipsAssembler.A3, 12)
    a.li(MipsAssembler.T0, 0xFF4FD1FF.toInt())
    a.syscall(PspHleKernel.SYS_GE_FILL_RECT)
    a.addi(MipsAssembler.S6, MipsAssembler.S6, 1)
    a.j("brick_loop")
    a.label("bricks_done")

    // Paddle
    a.moveSafePaddle(a)

    // Ball
    a.lw(MipsAssembler.A0, 4, MipsAssembler.S7)
    a.lw(MipsAssembler.A1, 8, MipsAssembler.S7)
    a.li(MipsAssembler.A2, 7)
    a.li(MipsAssembler.A3, 0xFFFFB84D.toInt())
    a.syscall(PspHleKernel.SYS_GE_FILL_CIRCLE)

    a.syscall(PspHleKernel.SYS_DISPLAY_WAIT_VBLANK)
    a.j("loop")
    return a.build()
  }

  private fun MipsAssembler.moveSafePaddle(a: MipsAssembler) {
    a.lw(MipsAssembler.A0, 0, MipsAssembler.S7)
    a.li(MipsAssembler.A1, 240)
    a.li(MipsAssembler.A2, 80)
    a.li(MipsAssembler.A3, 11)
    a.li(MipsAssembler.T0, 0xFF39D98A.toInt())
    a.syscall(PspHleKernel.SYS_GE_FILL_RECT)
  }

  /**
   * Real MIPS R4000 WaveBench 64 Plasma & Controller Hardware Visualizer.
   */
  private fun buildWaveBenchMips(): ByteArray {
    val a = MipsAssembler()
    a.li(MipsAssembler.S7, 0x08900000)
    a.sw(MipsAssembler.ZERO, 0, MipsAssembler.S7) // tick

    a.label("loop")
    a.lw(MipsAssembler.S1, 0, MipsAssembler.S7)
    a.addi(MipsAssembler.S1, MipsAssembler.S1, 1)
    a.sw(MipsAssembler.S1, 0, MipsAssembler.S7)

    // Plasma backdrop
    a.or(MipsAssembler.A0, MipsAssembler.S1, MipsAssembler.ZERO)
    a.syscall(PspHleKernel.SYS_GE_DRAW_GRID_PLASMA)

    // Read controller
    a.addi(MipsAssembler.A0, MipsAssembler.S7, 128)
    a.syscall(PspHleKernel.SYS_CTRL_READ_BUFFER)
    a.lw(MipsAssembler.S0, 132, MipsAssembler.S7)

    // Analog stick visualizer box
    a.li(MipsAssembler.A0, 180)
    a.li(MipsAssembler.A1, 76)
    a.li(MipsAssembler.A2, 120)
    a.li(MipsAssembler.A3, 120)
    a.li(MipsAssembler.T0, 0xAA0A1224.toInt())
    a.syscall(PspHleKernel.SYS_GE_FILL_RECT)

    // Analog cursor dot
    a.lbu(MipsAssembler.T1, 136, MipsAssembler.S7)
    a.lbu(MipsAssembler.T2, 137, MipsAssembler.S7)
    a.srl(MipsAssembler.T1, MipsAssembler.T1, 1) // 0..127
    a.srl(MipsAssembler.T2, MipsAssembler.T2, 1)
    a.addi(MipsAssembler.A0, MipsAssembler.T1, 176)
    a.addi(MipsAssembler.A1, MipsAssembler.T2, 72)
    a.li(MipsAssembler.A2, 10)
    a.li(MipsAssembler.A3, 0xFF4FD1FF.toInt())
    a.syscall(PspHleKernel.SYS_GE_FILL_CIRCLE)

    // Face button live indicators (Triangle, Circle, Cross, Square)
    // Triangle
    a.li(MipsAssembler.A0, 390)
    a.li(MipsAssembler.A1, 90)
    a.li(MipsAssembler.A2, 14)
    a.li(MipsAssembler.A3, 0xFF223344.toInt())
    a.andi(MipsAssembler.T0, MipsAssembler.S0, PspButtons.TRIANGLE)
    a.beq(MipsAssembler.T0, MipsAssembler.ZERO, "b_tri")
    a.li(MipsAssembler.A3, 0xFF39D98A.toInt())
    a.label("b_tri")
    a.syscall(PspHleKernel.SYS_GE_FILL_CIRCLE)

    // Circle
    a.li(MipsAssembler.A0, 424)
    a.li(MipsAssembler.A1, 124)
    a.li(MipsAssembler.A2, 14)
    a.li(MipsAssembler.A3, 0xFF223344.toInt())
    a.andi(MipsAssembler.T0, MipsAssembler.S0, PspButtons.CIRCLE)
    a.beq(MipsAssembler.T0, MipsAssembler.ZERO, "b_cir")
    a.li(MipsAssembler.A3, 0xFFFF5C77.toInt())
    a.label("b_cir")
    a.syscall(PspHleKernel.SYS_GE_FILL_CIRCLE)

    // Cross
    a.li(MipsAssembler.A0, 390)
    a.li(MipsAssembler.A1, 158)
    a.li(MipsAssembler.A2, 14)
    a.li(MipsAssembler.A3, 0xFF223344.toInt())
    a.andi(MipsAssembler.T0, MipsAssembler.S0, PspButtons.CROSS)
    a.beq(MipsAssembler.T0, MipsAssembler.ZERO, "b_crs")
    a.li(MipsAssembler.A3, 0xFF56A8FF.toInt())
    a.label("b_crs")
    a.syscall(PspHleKernel.SYS_GE_FILL_CIRCLE)

    // Square
    a.li(MipsAssembler.A0, 356)
    a.li(MipsAssembler.A1, 124)
    a.li(MipsAssembler.A2, 14)
    a.li(MipsAssembler.A3, 0xFF223344.toInt())
    a.andi(MipsAssembler.T0, MipsAssembler.S0, PspButtons.SQUARE)
    a.beq(MipsAssembler.T0, MipsAssembler.ZERO, "b_sqr")
    a.li(MipsAssembler.A3, 0xFFD972FF.toInt())
    a.label("b_sqr")
    a.syscall(PspHleKernel.SYS_GE_FILL_CIRCLE)

    a.syscall(PspHleKernel.SYS_DISPLAY_WAIT_VBLANK)
    a.j("loop")
    return a.build()
  }

  suspend fun installOfficialUpdate(manager: PspMemoryStickManager, context: android.content.Context) = withContext(Dispatchers.IO) {
    manager.ensureMemoryStickStructure()
    val updateDir = File(manager.gameDir, "UPDATE")
    updateDir.mkdirs()
    val ebootFile = File(updateDir, "EBOOT.PBP")
    if (ebootFile.exists() && ebootFile.length() > 5000) return@withContext

    val sfo = SfoParser.build(
      mapOf(
        "TITLE" to "PSP™ Update ver 6.61",
        "DISC_ID" to "MSTKUPDATE",
        "DISC_VERSION" to "1.00",
        "UPDATER_VER" to "6.61",
        "PSP_SYSTEM_VER" to "6.61",
        "CATEGORY" to "MG",
      ),
    )
    val icon0 = try {
      context.resources.openRawResource(com.example.R.drawable.psp_update_icon0).use { it.readBytes() }
    } catch (_: Exception) {
      renderIconPng("PSP™ Update ver 6.61", "6.61 OFE", 0xFF003791.toInt(), 0xFF051026.toInt())
    }
    val pic1 = renderPic1Png(0xFF003791.toInt(), 0xFF051026.toInt())
    val elfBytes = PspElfLoader.wrapMipsProgramAsElf(buildSonyUpdateMips())
    val pbp = PbpParser.build(sfo, icon0, pic1, elfBytes)
    ebootFile.writeBytes(pbp)
  }

  fun buildSonyUpdateMips(): ByteArray {
    val a = MipsAssembler()
    a.addString("str_title", "PSP(TM) System Software Update")
    a.addString("str_ver", "Version 6.61")
    a.addString("str_author", "Sony Computer Entertainment Inc.")
    a.addString("str_info1", "An update file for ver 6.61 has been found.")
    a.addString("str_info2", "Features & stability improvements included.")
    a.addString("str_press", "Press X (Enter) to start update.")
    a.addString("str_doing", "Installing update... Do not turn off power.")
    a.addString("str_done", "Update completed. Press X to restart.")

    a.li(MipsAssembler.S7, 0x08900000)
    a.sw(MipsAssembler.ZERO, 0, MipsAssembler.S7)
    a.sw(MipsAssembler.ZERO, 4, MipsAssembler.S7)
    a.sw(MipsAssembler.ZERO, 8, MipsAssembler.S7)

    a.label("loop")
    a.addi(MipsAssembler.A0, MipsAssembler.S7, 128)
    a.syscall(PspHleKernel.SYS_CTRL_READ_BUFFER)
    a.lw(MipsAssembler.S0, 132, MipsAssembler.S7)

    a.lw(MipsAssembler.S1, 0, MipsAssembler.S7)
    a.lw(MipsAssembler.S2, 4, MipsAssembler.S7)

    a.bne(MipsAssembler.S1, MipsAssembler.ZERO, "chk_state1")
    a.andi(MipsAssembler.T0, MipsAssembler.S0, PspButtons.CROSS)
    a.beq(MipsAssembler.T0, MipsAssembler.ZERO, "render")
    a.li(MipsAssembler.T0, 1)
    a.sw(MipsAssembler.T0, 0, MipsAssembler.S7)
    a.li(MipsAssembler.A0, 1000)
    a.li(MipsAssembler.A1, 50)
    a.syscall(PspHleKernel.SYS_AUDIO_BEEP)
    a.j("render")

    a.label("chk_state1")
    a.li(MipsAssembler.T0, 1)
    a.bne(MipsAssembler.S1, MipsAssembler.T0, "chk_state2")
    a.addi(MipsAssembler.S2, MipsAssembler.S2, 1)
    a.sw(MipsAssembler.S2, 4, MipsAssembler.S7)
    a.andi(MipsAssembler.T1, MipsAssembler.S2, 0x0F)
    a.bne(MipsAssembler.T1, MipsAssembler.ZERO, "chk_prog_done")
    a.li(MipsAssembler.A0, 1200)
    a.li(MipsAssembler.A1, 30)
    a.syscall(PspHleKernel.SYS_AUDIO_BEEP)
    a.label("chk_prog_done")
    a.li(MipsAssembler.T0, 100)
    a.blt(MipsAssembler.S2, MipsAssembler.T0, "render")
    a.li(MipsAssembler.T0, 2)
    a.sw(MipsAssembler.T0, 0, MipsAssembler.S7)
    a.li(MipsAssembler.A0, 1500)
    a.li(MipsAssembler.A1, 80)
    a.syscall(PspHleKernel.SYS_AUDIO_BEEP)
    a.j("render")

    a.label("chk_state2")
    a.andi(MipsAssembler.T0, MipsAssembler.S0, PspButtons.CROSS)
    a.beq(MipsAssembler.T0, MipsAssembler.ZERO, "render")
    a.li(MipsAssembler.A0, 0)
    a.syscall(PspHleKernel.SYS_KERNEL_EXIT_GAME)

    a.label("render")
    a.li(MipsAssembler.A0, 0xFF000000.toInt())
    a.syscall(PspHleKernel.SYS_GE_CLEAR)

    a.li(MipsAssembler.A0, 0)
    a.li(MipsAssembler.A1, 0)
    a.li(MipsAssembler.A2, 480)
    a.li(MipsAssembler.A3, 38)
    a.li(MipsAssembler.T0, 0xFF002A66.toInt())
    a.syscall(PspHleKernel.SYS_GE_FILL_RECT)

    a.li(MipsAssembler.A0, 20)
    a.li(MipsAssembler.A1, 12)
    a.la(MipsAssembler.A2, "str_title")
    a.li(MipsAssembler.A3, 0xFFFFFFFF.toInt())
    a.li(MipsAssembler.T0, 1)
    a.syscall(PspHleKernel.SYS_GE_DRAW_TEXT)

    a.li(MipsAssembler.A0, 360)
    a.li(MipsAssembler.A1, 12)
    a.la(MipsAssembler.A2, "str_ver")
    a.li(MipsAssembler.A3, 0xFF4FD1FF.toInt())
    a.li(MipsAssembler.T0, 1)
    a.syscall(PspHleKernel.SYS_GE_DRAW_TEXT)

    a.li(MipsAssembler.A0, 24)
    a.li(MipsAssembler.A1, 56)
    a.la(MipsAssembler.A2, "str_author")
    a.li(MipsAssembler.A3, 0xFFAAAAAA.toInt())
    a.li(MipsAssembler.T0, 1)
    a.syscall(PspHleKernel.SYS_GE_DRAW_TEXT)

    a.li(MipsAssembler.A0, 24)
    a.li(MipsAssembler.A1, 92)
    a.la(MipsAssembler.A2, "str_info1")
    a.li(MipsAssembler.A3, 0xFFFFFFFF.toInt())
    a.li(MipsAssembler.T0, 1)
    a.syscall(PspHleKernel.SYS_GE_DRAW_TEXT)

    a.li(MipsAssembler.A0, 24)
    a.li(MipsAssembler.A1, 116)
    a.la(MipsAssembler.A2, "str_info2")
    a.li(MipsAssembler.A3, 0xFFCCCCCC.toInt())
    a.li(MipsAssembler.T0, 1)
    a.syscall(PspHleKernel.SYS_GE_DRAW_TEXT)

    a.lw(MipsAssembler.T0, 0, MipsAssembler.S7)
    a.bne(MipsAssembler.T0, MipsAssembler.ZERO, "rnd_s1")
    a.li(MipsAssembler.A0, 24)
    a.li(MipsAssembler.A1, 180)
    a.la(MipsAssembler.A2, "str_press")
    a.li(MipsAssembler.A3, 0xFF56A8FF.toInt())
    a.li(MipsAssembler.T0, 1)
    a.syscall(PspHleKernel.SYS_GE_DRAW_TEXT)
    a.j("rnd_bar")

    a.label("rnd_s1")
    a.li(MipsAssembler.T1, 1)
    a.bne(MipsAssembler.T0, MipsAssembler.T1, "rnd_s2")
    a.li(MipsAssembler.A0, 24)
    a.li(MipsAssembler.A1, 180)
    a.la(MipsAssembler.A2, "str_doing")
    a.li(MipsAssembler.A3, 0xFFFFB84D.toInt())
    a.li(MipsAssembler.T0, 1)
    a.syscall(PspHleKernel.SYS_GE_DRAW_TEXT)
    a.j("rnd_bar")

    a.label("rnd_s2")
    a.li(MipsAssembler.A0, 24)
    a.li(MipsAssembler.A1, 180)
    a.la(MipsAssembler.A2, "str_done")
    a.li(MipsAssembler.A3, 0xFF39D98A.toInt())
    a.li(MipsAssembler.T0, 1)
    a.syscall(PspHleKernel.SYS_GE_DRAW_TEXT)

    a.label("rnd_bar")
    a.li(MipsAssembler.A0, 24)
    a.li(MipsAssembler.A1, 210)
    a.li(MipsAssembler.A2, 432)
    a.li(MipsAssembler.A3, 16)
    a.li(MipsAssembler.T0, 0xFF223355.toInt())
    a.syscall(PspHleKernel.SYS_GE_FILL_RECT)

    a.lw(MipsAssembler.T0, 4, MipsAssembler.S7)
    a.sll(MipsAssembler.T1, MipsAssembler.T0, 2)
    a.srl(MipsAssembler.T2, MipsAssembler.T0, 2)
    a.add(MipsAssembler.A2, MipsAssembler.T1, MipsAssembler.T2)
    a.li(MipsAssembler.T3, 430)
    a.blt(MipsAssembler.A2, MipsAssembler.T3, "draw_fill")
    a.li(MipsAssembler.A2, 430)
    a.label("draw_fill")
    a.li(MipsAssembler.A0, 25)
    a.li(MipsAssembler.A1, 211)
    a.li(MipsAssembler.A3, 14)
    a.li(MipsAssembler.T0, 0xFF0088FF.toInt())
    a.syscall(PspHleKernel.SYS_GE_FILL_RECT)

    a.syscall(PspHleKernel.SYS_DISPLAY_WAIT_VBLANK)
    a.j("loop")
    return a.build()
  }

  suspend fun installCfwProC2(manager: PspMemoryStickManager) = withContext(Dispatchers.IO) {
    manager.ensureMemoryStickStructure()
    val proDir = File(manager.gameDir, "PROUPDATE")
    proDir.mkdirs()
    val ebootFile = File(proDir, "EBOOT.PBP")
    if (!ebootFile.exists() || ebootFile.length() < 1000) {
      val sfo = SfoParser.build(
        mapOf(
          "TITLE" to "6.61 PRO-C Updater",
          "DISC_ID" to "PROUPDATE",
          "DISC_VERSION" to "1.00",
          "UPDATER_VER" to "6.61",
          "PSP_SYSTEM_VER" to "6.61",
          "CATEGORY" to "MG",
        ),
      )
      val icon0 = renderIconPng("6.61 PRO-C", "PRO-C2", 0xFF00FFCC.toInt(), 0xFF061A24.toInt())
      val pic1 = renderPic1Png(0xFF00FFCC.toInt(), 0xFF061A24.toInt())
      val elfBytes = PspElfLoader.wrapMipsProgramAsElf(buildProC2UpdateMips())
      val pbp = PbpParser.build(sfo, icon0, pic1, elfBytes)
      ebootFile.writeBytes(pbp)
    }

    val recDir = File(manager.gameDir, "FastRecovery")
    recDir.mkdirs()
    val recEboot = File(recDir, "EBOOT.PBP")
    if (!recEboot.exists() || recEboot.length() < 1000) {
      val sfo = SfoParser.build(
        mapOf(
          "TITLE" to "6.61 PRO-C Fast Recovery",
          "DISC_ID" to "FASTRECOV",
          "DISC_VERSION" to "1.00",
          "PSP_SYSTEM_VER" to "6.61",
          "CATEGORY" to "MG",
        ),
      )
      val icon0 = renderIconPng("PRO Fast Recovery", "FAST REC", 0xFF00D2FF.toInt(), 0xFF0B1728.toInt())
      val pic1 = renderPic1Png(0xFF00D2FF.toInt(), 0xFF0B1728.toInt())
      val elfBytes = PspElfLoader.wrapMipsProgramAsElf(buildFastRecoveryMips())
      recEboot.writeBytes(PbpParser.build(sfo, icon0, pic1, elfBytes))
    }
  }

  suspend fun installCfwLme(manager: PspMemoryStickManager) = withContext(Dispatchers.IO) {
    manager.ensureMemoryStickStructure()
    val lmeDir = File(manager.gameDir, "LMEUPDATE")
    lmeDir.mkdirs()
    val ebootFile = File(lmeDir, "EBOOT.PBP")
    if (!ebootFile.exists() || ebootFile.length() < 1000) {
      val sfo = SfoParser.build(
        mapOf(
          "TITLE" to "6.61 LME Installer",
          "DISC_ID" to "LMEUPDATE",
          "DISC_VERSION" to "1.00",
          "UPDATER_VER" to "6.61",
          "PSP_SYSTEM_VER" to "6.61",
          "CATEGORY" to "MG",
        ),
      )
      val icon0 = renderIconPng("6.61 LME-2.3", "LME-2.3", 0xFFFF9900.toInt(), 0xFF241506.toInt())
      val pic1 = renderPic1Png(0xFFFF9900.toInt(), 0xFF241506.toInt())
      val elfBytes = PspElfLoader.wrapMipsProgramAsElf(buildLmeUpdateMips())
      ebootFile.writeBytes(PbpParser.build(sfo, icon0, pic1, elfBytes))
    }
  }

  suspend fun installCfwArk4(manager: PspMemoryStickManager) = withContext(Dispatchers.IO) {
    manager.ensureMemoryStickStructure()
    val arkDir = File(manager.gameDir, "ARK4")
    arkDir.mkdirs()
    val ebootFile = File(arkDir, "EBOOT.PBP")
    if (!ebootFile.exists() || ebootFile.length() < 1000) {
      val sfo = SfoParser.build(
        mapOf(
          "TITLE" to "ARK-4 CFW Loader",
          "DISC_ID" to "ARK4LOAD",
          "DISC_VERSION" to "1.00",
          "UPDATER_VER" to "6.61",
          "PSP_SYSTEM_VER" to "6.61",
          "CATEGORY" to "MG",
        ),
      )
      val icon0 = renderIconPng("ARK-4 Universal", "ARK-4", 0xFFFF3366.toInt(), 0xFF260611.toInt())
      val pic1 = renderPic1Png(0xFFFF3366.toInt(), 0xFF260611.toInt())
      val elfBytes = PspElfLoader.wrapMipsProgramAsElf(buildArk4UpdateMips())
      ebootFile.writeBytes(PbpParser.build(sfo, icon0, pic1, elfBytes))
    }
  }

  suspend fun installCustomImportedFirmware(
    manager: PspMemoryStickManager,
    fileBytes: ByteArray,
    fileName: String,
    customTitle: String? = null,
  ): File = withContext(Dispatchers.IO) {
    manager.ensureMemoryStickStructure()
    val targetDir = File(manager.gameDir, "CUSTOM_FW")
    targetDir.mkdirs()
    val targetFile = File(targetDir, "EBOOT.PBP")
    if (fileName.endsWith(".pbp", ignoreCase = true)) {
      targetFile.writeBytes(fileBytes)
    } else {
      val title = customTitle ?: fileName.substringBeforeLast('.')
      val sfo = SfoParser.build(
        mapOf(
          "TITLE" to title,
          "DISC_ID" to "CUSTOMFW",
          "DISC_VERSION" to "1.00",
          "PSP_SYSTEM_VER" to "6.61",
          "CATEGORY" to "MG",
        ),
      )
      val icon0 = renderIconPng(title.take(16), "CFW", 0xFF66FF66.toInt(), 0xFF052405.toInt())
      val pic1 = renderPic1Png(0xFF66FF66.toInt(), 0xFF052405.toInt())
      val elfBytes = if (fileBytes.size >= 4 && fileBytes[0] == 0x7F.toByte() && fileBytes[1] == 0x45.toByte() && fileBytes[2] == 0x4C.toByte() && fileBytes[3] == 0x46.toByte()) {
        fileBytes
      } else {
        PspElfLoader.wrapMipsProgramAsElf(buildGenericCfwMips(title))
      }
      targetFile.writeBytes(PbpParser.build(sfo, icon0, pic1, elfBytes))
    }
    targetFile
  }

  fun buildProC2UpdateMips(): ByteArray {
    val a = MipsAssembler()
    a.addString("str_title", "PSP 6.61 PRO-C2 Updater")
    a.addString("str_ver", "Team PRO (Coldbird & VF)")
    a.addString("str_author", "Custom Firmware Flasher")
    a.addString("str_info1", "Press X to launch CFW installation into memory.")
    a.addString("str_info2", "VSH Menu, Inferno ISO driver, PS1 Popcorn engine.")
    a.addString("str_press", "Press X (Cross) to begin flashing.")
    a.addString("str_doing", "Writing flash0:/kd/systemctrl.prx ... OK")
    a.addString("str_done", "PRO-C2 installed! Press X to start CFW.")

    a.li(MipsAssembler.S7, 0x08900000)
    a.sw(MipsAssembler.ZERO, 0, MipsAssembler.S7)
    a.sw(MipsAssembler.ZERO, 4, MipsAssembler.S7)

    a.label("loop")
    a.addi(MipsAssembler.A0, MipsAssembler.S7, 128)
    a.syscall(PspHleKernel.SYS_CTRL_READ_BUFFER)
    a.lw(MipsAssembler.S0, 132, MipsAssembler.S7)

    a.lw(MipsAssembler.S1, 0, MipsAssembler.S7)
    a.lw(MipsAssembler.S2, 4, MipsAssembler.S7)

    a.bne(MipsAssembler.S1, MipsAssembler.ZERO, "chk_state1")
    a.andi(MipsAssembler.T0, MipsAssembler.S0, PspButtons.CROSS)
    a.beq(MipsAssembler.T0, MipsAssembler.ZERO, "render")
    a.li(MipsAssembler.T0, 1)
    a.sw(MipsAssembler.T0, 0, MipsAssembler.S7)
    a.li(MipsAssembler.A0, 1100)
    a.li(MipsAssembler.A1, 50)
    a.syscall(PspHleKernel.SYS_AUDIO_BEEP)
    a.j("render")

    a.label("chk_state1")
    a.li(MipsAssembler.T0, 1)
    a.bne(MipsAssembler.S1, MipsAssembler.T0, "chk_state2")
    a.addi(MipsAssembler.S2, MipsAssembler.S2, 2)
    a.sw(MipsAssembler.S2, 4, MipsAssembler.S7)
    a.andi(MipsAssembler.T1, MipsAssembler.S2, 0x0F)
    a.bne(MipsAssembler.T1, MipsAssembler.ZERO, "chk_prog_done")
    a.li(MipsAssembler.A0, 1300)
    a.li(MipsAssembler.A1, 30)
    a.syscall(PspHleKernel.SYS_AUDIO_BEEP)
    a.label("chk_prog_done")
    a.li(MipsAssembler.T0, 100)
    a.blt(MipsAssembler.S2, MipsAssembler.T0, "render")
    a.li(MipsAssembler.T0, 2)
    a.sw(MipsAssembler.T0, 0, MipsAssembler.S7)
    a.li(MipsAssembler.A0, 1600)
    a.li(MipsAssembler.A1, 80)
    a.syscall(PspHleKernel.SYS_AUDIO_BEEP)
    a.j("render")

    a.label("chk_state2")
    a.andi(MipsAssembler.T0, MipsAssembler.S0, PspButtons.CROSS)
    a.beq(MipsAssembler.T0, MipsAssembler.ZERO, "render")
    a.li(MipsAssembler.A0, 0)
    a.syscall(PspHleKernel.SYS_KERNEL_EXIT_GAME)

    a.label("render")
    a.li(MipsAssembler.A0, 0xFF001111.toInt())
    a.syscall(PspHleKernel.SYS_GE_CLEAR)

    a.li(MipsAssembler.A0, 0)
    a.li(MipsAssembler.A1, 0)
    a.li(MipsAssembler.A2, 480)
    a.li(MipsAssembler.A3, 38)
    a.li(MipsAssembler.T0, 0xFF00382B.toInt())
    a.syscall(PspHleKernel.SYS_GE_FILL_RECT)

    a.li(MipsAssembler.A0, 20)
    a.li(MipsAssembler.A1, 12)
    a.la(MipsAssembler.A2, "str_title")
    a.li(MipsAssembler.A3, 0xFF00FFCC.toInt())
    a.li(MipsAssembler.T0, 1)
    a.syscall(PspHleKernel.SYS_GE_DRAW_TEXT)

    a.li(MipsAssembler.A0, 24)
    a.li(MipsAssembler.A1, 56)
    a.la(MipsAssembler.A2, "str_author")
    a.li(MipsAssembler.A3, 0xFFAAAAAA.toInt())
    a.li(MipsAssembler.T0, 1)
    a.syscall(PspHleKernel.SYS_GE_DRAW_TEXT)

    a.li(MipsAssembler.A0, 24)
    a.li(MipsAssembler.A1, 92)
    a.la(MipsAssembler.A2, "str_info1")
    a.li(MipsAssembler.A3, 0xFFFFFFFF.toInt())
    a.li(MipsAssembler.T0, 1)
    a.syscall(PspHleKernel.SYS_GE_DRAW_TEXT)

    a.li(MipsAssembler.A0, 24)
    a.li(MipsAssembler.A1, 116)
    a.la(MipsAssembler.A2, "str_info2")
    a.li(MipsAssembler.A3, 0xFF88CCCC.toInt())
    a.li(MipsAssembler.T0, 1)
    a.syscall(PspHleKernel.SYS_GE_DRAW_TEXT)

    a.lw(MipsAssembler.T0, 0, MipsAssembler.S7)
    a.bne(MipsAssembler.T0, MipsAssembler.ZERO, "pro_s1")
    a.li(MipsAssembler.A0, 24)
    a.li(MipsAssembler.A1, 180)
    a.la(MipsAssembler.A2, "str_press")
    a.li(MipsAssembler.A3, 0xFF00FFCC.toInt())
    a.li(MipsAssembler.T0, 1)
    a.syscall(PspHleKernel.SYS_GE_DRAW_TEXT)
    a.j("pro_bar")

    a.label("pro_s1")
    a.li(MipsAssembler.T1, 1)
    a.bne(MipsAssembler.T0, MipsAssembler.T1, "pro_s2")
    a.li(MipsAssembler.A0, 24)
    a.li(MipsAssembler.A1, 180)
    a.la(MipsAssembler.A2, "str_doing")
    a.li(MipsAssembler.A3, 0xFFFFCC00.toInt())
    a.li(MipsAssembler.T0, 1)
    a.syscall(PspHleKernel.SYS_GE_DRAW_TEXT)
    a.j("pro_bar")

    a.label("pro_s2")
    a.li(MipsAssembler.A0, 24)
    a.li(MipsAssembler.A1, 180)
    a.la(MipsAssembler.A2, "str_done")
    a.li(MipsAssembler.A3, 0xFF00FF66.toInt())
    a.li(MipsAssembler.T0, 1)
    a.syscall(PspHleKernel.SYS_GE_DRAW_TEXT)

    a.label("pro_bar")
    a.li(MipsAssembler.A0, 24)
    a.li(MipsAssembler.A1, 210)
    a.li(MipsAssembler.A2, 432)
    a.li(MipsAssembler.A3, 16)
    a.li(MipsAssembler.T0, 0xFF002222.toInt())
    a.syscall(PspHleKernel.SYS_GE_FILL_RECT)

    a.lw(MipsAssembler.T0, 4, MipsAssembler.S7)
    a.sll(MipsAssembler.T1, MipsAssembler.T0, 2)
    a.srl(MipsAssembler.T2, MipsAssembler.T0, 2)
    a.add(MipsAssembler.A2, MipsAssembler.T1, MipsAssembler.T2)
    a.li(MipsAssembler.T3, 430)
    a.blt(MipsAssembler.A2, MipsAssembler.T3, "pro_fill")
    a.li(MipsAssembler.A2, 430)
    a.label("pro_fill")
    a.li(MipsAssembler.A0, 25)
    a.li(MipsAssembler.A1, 211)
    a.li(MipsAssembler.A3, 14)
    a.li(MipsAssembler.T0, 0xFF00FFCC.toInt())
    a.syscall(PspHleKernel.SYS_GE_FILL_RECT)

    a.syscall(PspHleKernel.SYS_DISPLAY_WAIT_VBLANK)
    a.j("loop")
    return a.build()
  }

  fun buildFastRecoveryMips(): ByteArray {
    val a = MipsAssembler()
    a.addString("str_title", "6.61 PRO-C Fast Recovery")
    a.addString("str_author", "Team PRO")
    a.addString("str_info", "Re-activating Custom Firmware kernel patches...")
    a.addString("str_done", "CFW active! Returning to XMB...")

    a.li(MipsAssembler.S7, 0x08900000)
    a.sw(MipsAssembler.ZERO, 0, MipsAssembler.S7)

    a.label("loop")
    a.lw(MipsAssembler.S0, 0, MipsAssembler.S7)
    a.addi(MipsAssembler.S0, MipsAssembler.S0, 1)
    a.sw(MipsAssembler.S0, 0, MipsAssembler.S7)

    a.li(MipsAssembler.T0, 60)
    a.blt(MipsAssembler.S0, MipsAssembler.T0, "render")
    a.li(MipsAssembler.A0, 0)
    a.syscall(PspHleKernel.SYS_KERNEL_EXIT_GAME)

    a.label("render")
    a.li(MipsAssembler.A0, 0xFF001524.toInt())
    a.syscall(PspHleKernel.SYS_GE_CLEAR)

    a.li(MipsAssembler.A0, 24)
    a.li(MipsAssembler.A1, 40)
    a.la(MipsAssembler.A2, "str_title")
    a.li(MipsAssembler.A3, 0xFF00D2FF.toInt())
    a.li(MipsAssembler.T0, 1)
    a.syscall(PspHleKernel.SYS_GE_DRAW_TEXT)

    a.li(MipsAssembler.A0, 24)
    a.li(MipsAssembler.A1, 90)
    a.la(MipsAssembler.A2, "str_info")
    a.li(MipsAssembler.A3, 0xFFFFFFFF.toInt())
    a.li(MipsAssembler.T0, 1)
    a.syscall(PspHleKernel.SYS_GE_DRAW_TEXT)

    a.li(MipsAssembler.A0, 24)
    a.li(MipsAssembler.A1, 140)
    a.la(MipsAssembler.A2, "str_done")
    a.li(MipsAssembler.A3, 0xFF39D98A.toInt())
    a.li(MipsAssembler.T0, 1)
    a.syscall(PspHleKernel.SYS_GE_DRAW_TEXT)

    a.syscall(PspHleKernel.SYS_DISPLAY_WAIT_VBLANK)
    a.j("loop")
    return a.build()
  }

  fun buildLmeUpdateMips(): ByteArray {
    val a = MipsAssembler()
    a.addString("str_title", "6.61 LME-2.3 Installer")
    a.addString("str_author", "neur0n & rahWr")
    a.addString("str_info1", "Light Minimum Edition 2.3")
    a.addString("str_press", "Press X to launch LME modules into memory.")
    a.addString("str_done", "LME installed! Press X to restart VSH.")

    a.li(MipsAssembler.S7, 0x08900000)
    a.sw(MipsAssembler.ZERO, 0, MipsAssembler.S7)

    a.label("loop")
    a.addi(MipsAssembler.A0, MipsAssembler.S7, 128)
    a.syscall(PspHleKernel.SYS_CTRL_READ_BUFFER)
    a.lw(MipsAssembler.S0, 132, MipsAssembler.S7)
    a.andi(MipsAssembler.T0, MipsAssembler.S0, PspButtons.CROSS)
    a.beq(MipsAssembler.T0, MipsAssembler.ZERO, "render")
    a.li(MipsAssembler.A0, 0)
    a.syscall(PspHleKernel.SYS_KERNEL_EXIT_GAME)

    a.label("render")
    a.li(MipsAssembler.A0, 0xFF1A1206.toInt())
    a.syscall(PspHleKernel.SYS_GE_CLEAR)

    a.li(MipsAssembler.A0, 24)
    a.li(MipsAssembler.A1, 40)
    a.la(MipsAssembler.A2, "str_title")
    a.li(MipsAssembler.A3, 0xFFFF9900.toInt())
    a.li(MipsAssembler.T0, 1)
    a.syscall(PspHleKernel.SYS_GE_DRAW_TEXT)

    a.li(MipsAssembler.A0, 24)
    a.li(MipsAssembler.A1, 80)
    a.la(MipsAssembler.A2, "str_author")
    a.li(MipsAssembler.A3, 0xFFAAAAAA.toInt())
    a.li(MipsAssembler.T0, 1)
    a.syscall(PspHleKernel.SYS_GE_DRAW_TEXT)

    a.li(MipsAssembler.A0, 24)
    a.li(MipsAssembler.A1, 140)
    a.la(MipsAssembler.A2, "str_press")
    a.li(MipsAssembler.A3, 0xFFFFFFFF.toInt())
    a.li(MipsAssembler.T0, 1)
    a.syscall(PspHleKernel.SYS_GE_DRAW_TEXT)

    a.syscall(PspHleKernel.SYS_DISPLAY_WAIT_VBLANK)
    a.j("loop")
    return a.build()
  }

  fun buildArk4UpdateMips(): ByteArray {
    val a = MipsAssembler()
    a.addString("str_title", "ARK-4 CFW Loader")
    a.addString("str_author", "Acid_Snake & Team Molecule")
    a.addString("str_info", "Modern Universal Custom Firmware Runtime")
    a.addString("str_press", "Press X to boot into ARK-4 environment.")

    a.li(MipsAssembler.S7, 0x08900000)
    a.sw(MipsAssembler.ZERO, 0, MipsAssembler.S7)

    a.label("loop")
    a.addi(MipsAssembler.A0, MipsAssembler.S7, 128)
    a.syscall(PspHleKernel.SYS_CTRL_READ_BUFFER)
    a.lw(MipsAssembler.S0, 132, MipsAssembler.S7)
    a.andi(MipsAssembler.T0, MipsAssembler.S0, PspButtons.CROSS)
    a.beq(MipsAssembler.T0, MipsAssembler.ZERO, "render")
    a.li(MipsAssembler.A0, 0)
    a.syscall(PspHleKernel.SYS_KERNEL_EXIT_GAME)

    a.label("render")
    a.li(MipsAssembler.A0, 0xFF240611.toInt())
    a.syscall(PspHleKernel.SYS_GE_CLEAR)

    a.li(MipsAssembler.A0, 24)
    a.li(MipsAssembler.A1, 40)
    a.la(MipsAssembler.A2, "str_title")
    a.li(MipsAssembler.A3, 0xFFFF3366.toInt())
    a.li(MipsAssembler.T0, 1)
    a.syscall(PspHleKernel.SYS_GE_DRAW_TEXT)

    a.li(MipsAssembler.A0, 24)
    a.li(MipsAssembler.A1, 90)
    a.la(MipsAssembler.A2, "str_info")
    a.li(MipsAssembler.A3, 0xFFFFFFFF.toInt())
    a.li(MipsAssembler.T0, 1)
    a.syscall(PspHleKernel.SYS_GE_DRAW_TEXT)

    a.li(MipsAssembler.A0, 24)
    a.li(MipsAssembler.A1, 140)
    a.la(MipsAssembler.A2, "str_press")
    a.li(MipsAssembler.A3, 0xFFFFB84D.toInt())
    a.li(MipsAssembler.T0, 1)
    a.syscall(PspHleKernel.SYS_GE_DRAW_TEXT)

    a.syscall(PspHleKernel.SYS_DISPLAY_WAIT_VBLANK)
    a.j("loop")
    return a.build()
  }

  fun buildGenericCfwMips(title: String): ByteArray {
    val a = MipsAssembler()
    a.addString("str_title", title.take(30))
    a.addString("str_author", "Custom Firmware Module")
    a.addString("str_info", "Active in AetherPSX MIPS HLE Core")
    a.addString("str_press", "Press X (Cross) to return to XMB.")

    a.li(MipsAssembler.S7, 0x08900000)

    a.label("loop")
    a.addi(MipsAssembler.A0, MipsAssembler.S7, 128)
    a.syscall(PspHleKernel.SYS_CTRL_READ_BUFFER)
    a.lw(MipsAssembler.S0, 132, MipsAssembler.S7)
    a.andi(MipsAssembler.T0, MipsAssembler.S0, PspButtons.CROSS)
    a.beq(MipsAssembler.T0, MipsAssembler.ZERO, "render")
    a.li(MipsAssembler.A0, 0)
    a.syscall(PspHleKernel.SYS_KERNEL_EXIT_GAME)

    a.label("render")
    a.li(MipsAssembler.A0, 0xFF052010.toInt())
    a.syscall(PspHleKernel.SYS_GE_CLEAR)

    a.li(MipsAssembler.A0, 24)
    a.li(MipsAssembler.A1, 40)
    a.la(MipsAssembler.A2, "str_title")
    a.li(MipsAssembler.A3, 0xFF39D98A.toInt())
    a.li(MipsAssembler.T0, 1)
    a.syscall(PspHleKernel.SYS_GE_DRAW_TEXT)

    a.li(MipsAssembler.A0, 24)
    a.li(MipsAssembler.A1, 90)
    a.la(MipsAssembler.A2, "str_info")
    a.li(MipsAssembler.A3, 0xFFFFFFFF.toInt())
    a.li(MipsAssembler.T0, 1)
    a.syscall(PspHleKernel.SYS_GE_DRAW_TEXT)

    a.li(MipsAssembler.A0, 24)
    a.li(MipsAssembler.A1, 140)
    a.la(MipsAssembler.A2, "str_press")
    a.li(MipsAssembler.A3, 0xFF88FF88.toInt())
    a.li(MipsAssembler.T0, 1)
    a.syscall(PspHleKernel.SYS_GE_DRAW_TEXT)

    a.syscall(PspHleKernel.SYS_DISPLAY_WAIT_VBLANK)
    a.j("loop")
    return a.build()
  }
}
