package com.example.psp.emu

import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

/**
 * DuckStation-aligned PlayStation 1 (PSX) Hardware Subsystem in pure Kotlin:
 * - 1024x512 15-bit RGB555 software VRAM with GP0/GP1 command FIFO
 * - Flat & Gouraud triangle/quad rasterizer + rectangles + VRAM Fill/Load/Readback
 * - Interrupt Controller (I_STAT / I_MASK), Timers (0..2), Joypad SIO0, CD-ROM status
 * - HLE BIOS Vector handlers for 0xA0 / 0xB0 / 0xC0
 */
class PsxSubsystem(
  private val memory: PspMemory,
  private val kernel: PspHleKernel,
) : PsxMmioBridge {
  companion object {
    const val VRAM_WIDTH = 1024
    const val VRAM_HEIGHT = 512

    // MMIO physical addresses
    const val ADDR_JOY_DATA = 0x1F801040
    const val ADDR_JOY_STAT = 0x1F801044
    const val ADDR_JOY_MODE = 0x1F801048
    const val ADDR_JOY_CTRL = 0x1F80104A
    const val ADDR_JOY_BAUD = 0x1F80104E

    const val ADDR_I_STAT = 0x1F801070
    const val ADDR_I_MASK = 0x1F801074

    const val ADDR_TMR_BASE = 0x1F801100
    const val ADDR_TMR_END = 0x1F80112F

    const val ADDR_CDROM_BASE = 0x1F801800
    const val ADDR_CDROM_END = 0x1F801803

    const val ADDR_GP0_READ = 0x1F801810
    const val ADDR_GP1_STAT = 0x1F801814

    const val IRQ_VBLANK = 1 shl 0
    const val IRQ_GPU = 1 shl 1
    const val IRQ_CDROM = 1 shl 2
    const val IRQ_TMR0 = 1 shl 4
    const val IRQ_TMR1 = 1 shl 5
    const val IRQ_TMR2 = 1 shl 6
  }

  // 1024x512 15-bit RGB555 VRAM
  val vram16 = ShortArray(VRAM_WIDTH * VRAM_HEIGHT)

  // GPU state
  private var dispX: Int = 0
  private var dispY: Int = 0
  private var dispW: Int = 320
  private var dispH: Int = 240
  private var displayDisabled: Boolean = false
  private var color24Bit: Boolean = false
  private var drawOffsetX: Int = 0
  private var drawOffsetY: Int = 0
  private var clipX1: Int = 0
  private var clipY1: Int = 0
  private var clipX2: Int = VRAM_WIDTH - 1
  private var clipY2: Int = VRAM_HEIGHT - 1
  private var gpuReadLatch: Int = 0
  private var gpuFieldBit: Int = 0
  private var hasGpuDrawActivity: Boolean = false
  private var dmaDir: Int = 0

  // GP0 FIFO
  private val cmdFifo = IntArray(32)
  private var cmdLen: Int = 0
  private var cmdExpected: Int = 0
  private var activeCmd: Int = 0

  // CPU <-> VRAM image transfer state (GP0 0xA0 / 0xC0)
  private var vramWriteActive: Boolean = false
  private var vramReadActive: Boolean = false
  private var xferX: Int = 0
  private var xferY: Int = 0
  private var xferW: Int = 0
  private var xferH: Int = 0
  private var xferCurX: Int = 0
  private var xferCurY: Int = 0

  // Hardware registers
  @Volatile var iStat: Int = 0
  @Volatile var iMask: Int = 0
  private val timerVal = IntArray(3)
  private val timerMode = IntArray(3)
  private val timerTarget = IntArray(3)
  private var cdromIndex: Int = 0
  private var joyCtrl: Int = 0
  private var joyMode: Int = 0
  private var joyBaud: Int = 0
  private var randState: Int = 0x12345678

  // BIOS Event Table (minimal)
  private data class BiosEvent(var classId: Int, var spec: Int, var mode: Int, var handler: Int, var enabled: Boolean, var fired: Boolean)
  private val events = mutableMapOf<Int, BiosEvent>()
  private var nextEventId = 0xF1000001.toInt()
  private var customExitHandler = 0

  // Live BIOS console output buffer (printf/puts/putchar)
  private val currentLine = StringBuilder()
  private val _consoleLines = mutableListOf<String>()
  val consoleLines: List<String> get() = synchronized(_consoleLines) { _consoleLines.toList() }

  fun reset() {
    vram16.fill(0)
    dispX = 0
    dispY = 0
    dispW = 320
    dispH = 240
    displayDisabled = false
    color24Bit = false
    drawOffsetX = 0
    drawOffsetY = 0
    clipX1 = 0
    clipY1 = 0
    clipX2 = VRAM_WIDTH - 1
    clipY2 = VRAM_HEIGHT - 1
    gpuReadLatch = 0
    gpuFieldBit = 0
    hasGpuDrawActivity = false
    dmaDir = 0
    cmdLen = 0
    cmdExpected = 0
    activeCmd = 0
    vramWriteActive = false
    vramReadActive = false
    iStat = 0
    iMask = 0
    timerVal.fill(0)
    timerMode.fill(0)
    timerTarget.fill(0)
    cdromIndex = 0
    joyCtrl = 0
    joyMode = 0
    joyBaud = 0
    randState = 0x12345678
    events.clear()
    nextEventId = 0xF1000001.toInt()
    customExitHandler = 0
    synchronized(_consoleLines) {
      currentLine.clear()
      _consoleLines.clear()
    }
    installBiosTrampolines()
  }

  private fun installBiosTrampolines() {
    // Write safe JR $ra + NOP stubs at A0/B0/C0 in case guest code reads them as data
    val trampolines = intArrayOf(0x000000A0, 0x000000B0, 0x000000C0)
    for (addr in trampolines) {
      memory.writeWord(addr, 0x03E00008) // JR $ra
      memory.writeWord(addr + 4, 0x00000000) // NOP
    }
  }

  fun tickVBlank() {
    gpuFieldBit = gpuFieldBit xor 1
    iStat = iStat or IRQ_VBLANK
    for (i in 0 until 3) {
      timerVal[i] = (timerVal[i] + 263) and 0xFFFF
      if (timerTarget[i] in 1..timerVal[i]) {
        timerVal[i] = 0
        iStat = iStat or (1 shl (4 + i))
      }
    }
    events.values.forEach { ev ->
      if (ev.enabled && (ev.spec and 0x0002) != 0) {
        ev.fired = true
      }
    }
    kernel.frameReady = true
  }

  fun readConsoleSummary(): String = synchronized(_consoleLines) {
    val tail = _consoleLines.takeLast(6).toMutableList()
    if (currentLine.isNotEmpty()) tail.add(currentLine.toString())
    tail.joinToString("\n")
  }

  // ---- PsxMmioBridge ----

  override fun readByte(physAddr: Int): Int {
    return when {
      physAddr in ADDR_CDROM_BASE..ADDR_CDROM_END -> when (physAddr) {
        0x1F801800 -> (cdromIndex and 3) or 0x18 // ADPBUSY=0, PRMEMPT=1, PRMWRDY=1
        else -> 0
      }
      physAddr in ADDR_JOY_DATA..0x1F80104F -> (readWord(physAddr and 3.inv()) ushr ((physAddr and 3) * 8)) and 0xFF
      else -> (readWord(physAddr and 3.inv()) ushr ((physAddr and 3) * 8)) and 0xFF
    }
  }

  override fun readHalf(physAddr: Int): Int {
    return when (physAddr) {
      ADDR_I_STAT -> iStat and 0xFFFF
      ADDR_I_MASK -> iMask and 0xFFFF
      ADDR_JOY_STAT -> 0x0005 // TX ready & empty
      ADDR_JOY_MODE -> joyMode and 0xFFFF
      ADDR_JOY_CTRL -> joyCtrl and 0xFFFF
      ADDR_JOY_BAUD -> joyBaud and 0xFFFF
      in ADDR_TMR_BASE..ADDR_TMR_END -> {
        val idx = ((physAddr - ADDR_TMR_BASE) ushr 4).coerceIn(0, 2)
        when (physAddr and 0xF) {
          0 -> timerVal[idx] and 0xFFFF
          4 -> timerMode[idx] and 0xFFFF
          8 -> timerTarget[idx] and 0xFFFF
          else -> 0
        }
      }
      else -> (readWord(physAddr and 3.inv()) ushr ((physAddr and 2) * 8)) and 0xFFFF
    }
  }

  override fun readWord(physAddr: Int): Int {
    return when (physAddr) {
      ADDR_GP0_READ -> {
        if (vramReadActive) {
          val p0 = readVramPixel16(xferCurX, xferCurY)
          advanceXferCoord()
          val p1 = if (vramReadActive) readVramPixel16(xferCurX, xferCurY) else 0
          if (vramReadActive) advanceXferCoord()
          (p0 and 0xFFFF) or ((p1 and 0xFFFF) shl 16)
        } else {
          gpuReadLatch
        }
      }
      ADDR_GP1_STAT -> buildGpuStat()
      ADDR_I_STAT -> iStat
      ADDR_I_MASK -> iMask
      ADDR_JOY_DATA -> buildPs1ControllerWord()
      ADDR_JOY_STAT -> 0x0005
      in ADDR_TMR_BASE..ADDR_TMR_END -> readHalf(physAddr)
      else -> 0
    }
  }

  override fun writeByte(physAddr: Int, value: Int) {
    if (physAddr == 0x1F801800) {
      cdromIndex = value and 3
    } else if (physAddr == ADDR_JOY_CTRL || physAddr == ADDR_JOY_CTRL + 1) {
      joyCtrl = value and 0xFFFF
    }
  }

  override fun writeHalf(physAddr: Int, value: Int) {
    when (physAddr) {
      ADDR_I_STAT -> iStat = iStat and (value and 0xFFFF)
      ADDR_I_MASK -> iMask = value and 0xFFFF
      ADDR_JOY_MODE -> joyMode = value and 0xFFFF
      ADDR_JOY_CTRL -> joyCtrl = value and 0xFFFF
      ADDR_JOY_BAUD -> joyBaud = value and 0xFFFF
      in ADDR_TMR_BASE..ADDR_TMR_END -> {
        val idx = ((physAddr - ADDR_TMR_BASE) ushr 4).coerceIn(0, 2)
        when (physAddr and 0xF) {
          0 -> timerVal[idx] = value and 0xFFFF
          4 -> timerMode[idx] = value and 0xFFFF
          8 -> timerTarget[idx] = value and 0xFFFF
        }
      }
    }
  }

  override fun writeWord(physAddr: Int, value: Int) {
    when (physAddr) {
      ADDR_GP0_READ -> pushGp0(value)
      ADDR_GP1_STAT -> executeGp1(value)
      ADDR_I_STAT -> iStat = iStat and value
      ADDR_I_MASK -> iMask = value
      in ADDR_TMR_BASE..ADDR_TMR_END -> writeHalf(physAddr, value)
    }
  }

  private fun buildGpuStat(): Int {
    // Ready to receive cmd (26), ready to send VRAM (27), ready to receive DMA (28)
    var stat = (1 shl 26) or (1 shl 27) or (1 shl 28)
    stat = stat or ((dmaDir and 3) shl 29)
    if (displayDisabled) stat = stat or (1 shl 23)
    if (color24Bit) stat = stat or (1 shl 21)
    stat = stat or ((gpuFieldBit and 1) shl 31)
    return stat
  }

  private fun buildPs1ControllerWord(): Int {
    // Active-low standard PS1 Digital Pad mapping
    val b = kernel.pressedButtons
    var pad = 0xFFFF
    if ((b and PspButtons.SELECT) != 0) pad = pad and (1 shl 0).inv()
    if ((b and PspButtons.START) != 0) pad = pad and (1 shl 3).inv()
    if ((b and PspButtons.UP) != 0) pad = pad and (1 shl 4).inv()
    if ((b and PspButtons.RIGHT) != 0) pad = pad and (1 shl 5).inv()
    if ((b and PspButtons.DOWN) != 0) pad = pad and (1 shl 6).inv()
    if ((b and PspButtons.LEFT) != 0) pad = pad and (1 shl 7).inv()
    if ((b and PspButtons.L_TRIGGER) != 0) pad = pad and (1 shl 10).inv()
    if ((b and PspButtons.R_TRIGGER) != 0) pad = pad and (1 shl 11).inv()
    if ((b and PspButtons.TRIANGLE) != 0) pad = pad and (1 shl 12).inv()
    if ((b and PspButtons.CIRCLE) != 0) pad = pad and (1 shl 13).inv()
    if ((b and PspButtons.CROSS) != 0) pad = pad and (1 shl 14).inv()
    if ((b and PspButtons.SQUARE) != 0) pad = pad and (1 shl 15).inv()
    return pad
  }

  // ---- GP1 Display Control ----

  private fun executeGp1(word: Int) {
    val cmd = (word ushr 24) and 0xFF
    val param = word and 0x00FFFFFF
    when (cmd) {
      0x00 -> { // Reset GPU
        dispX = 0
        dispY = 0
        dispW = 320
        dispH = 240
        displayDisabled = false
        color24Bit = false
        cmdLen = 0
        cmdExpected = 0
        vramWriteActive = false
        vramReadActive = false
        dmaDir = 0
      }
      0x01 -> { // Reset command buffer
        cmdLen = 0
        cmdExpected = 0
        vramWriteActive = false
        vramReadActive = false
      }
      0x02 -> iStat = iStat and IRQ_GPU.inv()
      0x03 -> displayDisabled = (param and 1) != 0
      0x04 -> dmaDir = param and 3
      0x05 -> { // Display area start
        dispX = param and 0x3FF
        dispY = (param ushr 10) and 0x1FF
      }
      0x08 -> { // Display mode
        dispW = when (param and 3) {
          0 -> 256
          1 -> 320
          2 -> 512
          else -> 640
        }
        if ((param and 0x40) != 0) dispW = 368
        dispH = if ((param and 0x04) != 0) 480 else 240
        color24Bit = (param and 0x10) != 0
      }
      0x10 -> { // Get GPU info
        gpuReadLatch = when (param and 0x7) {
          3 -> (clipX1 and 0x3FF) or ((clipY1 and 0x3FF) shl 10)
          4 -> (clipX2 and 0x3FF) or ((clipY2 and 0x3FF) shl 10)
          5 -> (drawOffsetX and 0x7FF) or ((drawOffsetY and 0x7FF) shl 11)
          else -> 0x00000002
        }
      }
    }
  }

  // ---- GP0 Rendering Commands ----

  private fun pushGp0(word: Int) {
    if (vramWriteActive) {
      writeVramPixel16(xferCurX, xferCurY, (word and 0xFFFF).toShort())
      advanceXferCoord()
      if (vramWriteActive) {
        writeVramPixel16(xferCurX, xferCurY, ((word ushr 16) and 0xFFFF).toShort())
        advanceXferCoord()
      }
      hasGpuDrawActivity = true
      return
    }

    if (cmdLen == 0) {
      activeCmd = (word ushr 24) and 0xFF
      cmdExpected = gp0CommandLength(activeCmd)
      if (cmdExpected <= 0) return
    }

    if (cmdLen < cmdFifo.size) {
      cmdFifo[cmdLen++] = word
    }

    if (cmdLen >= cmdExpected) {
      executeGp0(activeCmd, cmdFifo)
      cmdLen = 0
      cmdExpected = 0
    }
  }

  private fun gp0CommandLength(cmd: Int): Int = when (cmd) {
    0x00, 0x01, 0xE1, 0xE2, 0xE3, 0xE4, 0xE5, 0xE6 -> 1
    0x02 -> 3 // Quick rect fill
    0x20, 0x22 -> 4 // Mono tri
    0x28, 0x2A -> 5 // Mono quad
    0x30, 0x32 -> 6 // Shaded tri
    0x38, 0x3A -> 8 // Shaded quad
    0x60, 0x62 -> 3 // Variable rect
    0x68, 0x6A, 0x70, 0x72, 0x78, 0x7A -> 2 // 1x1, 8x8, 16x16 rect
    0xA0, 0xC0 -> 3 // VRAM image transfer
    else -> 1
  }

  private fun executeGp0(cmd: Int, args: IntArray) {
    when (cmd) {
      0x02 -> { // Quick Fill Rectangle (unclipped in VRAM)
        val col15 = bgr24ToRgb555(args[0])
        val x0 = args[1] and 0x3F0
        val y0 = (args[1] ushr 16) and 0x1FF
        val w = ((args[2] and 0x3FF) + 0xF) and 0x3F0
        val h = (args[2] ushr 16) and 0x1FF
        for (y in y0 until min(VRAM_HEIGHT, y0 + h)) {
          val row = y * VRAM_WIDTH
          val endX = min(VRAM_WIDTH, x0 + w)
          for (x in x0 until endX) vram16[row + x] = col15
        }
        hasGpuDrawActivity = true
      }
      0x20, 0x22 -> { // Mono Triangle
        val c = args[0]
        val x0 = signExt11(args[1] and 0xFFFF) + drawOffsetX
        val y0 = signExt11(args[1] ushr 16) + drawOffsetY
        val x1 = signExt11(args[2] and 0xFFFF) + drawOffsetX
        val y1 = signExt11(args[2] ushr 16) + drawOffsetY
        val x2 = signExt11(args[3] and 0xFFFF) + drawOffsetX
        val y2 = signExt11(args[3] ushr 16) + drawOffsetY
        drawShadedTriangle(x0, y0, c, x1, y1, c, x2, y2, c)
        hasGpuDrawActivity = true
      }
      0x28, 0x2A -> { // Mono Quad
        val c = args[0]
        val x0 = signExt11(args[1] and 0xFFFF) + drawOffsetX
        val y0 = signExt11(args[1] ushr 16) + drawOffsetY
        val x1 = signExt11(args[2] and 0xFFFF) + drawOffsetX
        val y1 = signExt11(args[2] ushr 16) + drawOffsetY
        val x2 = signExt11(args[3] and 0xFFFF) + drawOffsetX
        val y2 = signExt11(args[3] ushr 16) + drawOffsetY
        val x3 = signExt11(args[4] and 0xFFFF) + drawOffsetX
        val y3 = signExt11(args[4] ushr 16) + drawOffsetY
        drawShadedTriangle(x0, y0, c, x1, y1, c, x2, y2, c)
        drawShadedTriangle(x1, y1, c, x3, y3, c, x2, y2, c)
        hasGpuDrawActivity = true
      }
      0x30, 0x32 -> { // Shaded Triangle
        val c0 = args[0]
        val x0 = signExt11(args[1] and 0xFFFF) + drawOffsetX
        val y0 = signExt11(args[1] ushr 16) + drawOffsetY
        val c1 = args[2]
        val x1 = signExt11(args[3] and 0xFFFF) + drawOffsetX
        val y1 = signExt11(args[3] ushr 16) + drawOffsetY
        val c2 = args[4]
        val x2 = signExt11(args[5] and 0xFFFF) + drawOffsetX
        val y2 = signExt11(args[5] ushr 16) + drawOffsetY
        drawShadedTriangle(x0, y0, c0, x1, y1, c1, x2, y2, c2)
        hasGpuDrawActivity = true
      }
      0x38, 0x3A -> { // Shaded Quad
        val c0 = args[0]
        val x0 = signExt11(args[1] and 0xFFFF) + drawOffsetX
        val y0 = signExt11(args[1] ushr 16) + drawOffsetY
        val c1 = args[2]
        val x1 = signExt11(args[3] and 0xFFFF) + drawOffsetX
        val y1 = signExt11(args[3] ushr 16) + drawOffsetY
        val c2 = args[4]
        val x2 = signExt11(args[5] and 0xFFFF) + drawOffsetX
        val y2 = signExt11(args[5] ushr 16) + drawOffsetY
        val c3 = args[6]
        val x3 = signExt11(args[7] and 0xFFFF) + drawOffsetX
        val y3 = signExt11(args[7] ushr 16) + drawOffsetY
        drawShadedTriangle(x0, y0, c0, x1, y1, c1, x2, y2, c2)
        drawShadedTriangle(x1, y1, c1, x3, y3, c3, x2, y2, c2)
        hasGpuDrawActivity = true
      }
      0x60, 0x62, 0x68, 0x6A, 0x70, 0x72, 0x78, 0x7A -> {
        val col15 = bgr24ToRgb555(args[0])
        val x0 = signExt11(args[1] and 0xFFFF) + drawOffsetX
        val y0 = signExt11(args[1] ushr 16) + drawOffsetY
        val (w, h) = when (cmd) {
          0x60, 0x62 -> (args[2] and 0x3FF) to ((args[2] ushr 16) and 0x1FF)
          0x68, 0x6A -> 1 to 1
          0x70, 0x72 -> 8 to 8
          else -> 16 to 16
        }
        val minX = max(clipX1, x0).coerceIn(0, VRAM_WIDTH - 1)
        val maxX = min(clipX2, x0 + w - 1).coerceIn(0, VRAM_WIDTH - 1)
        val minY = max(clipY1, y0).coerceIn(0, VRAM_HEIGHT - 1)
        val maxY = min(clipY2, y0 + h - 1).coerceIn(0, VRAM_HEIGHT - 1)
        for (y in minY..maxY) {
          val row = y * VRAM_WIDTH
          for (x in minX..maxX) vram16[row + x] = col15
        }
        hasGpuDrawActivity = true
      }
      0xA0 -> { // CPU -> VRAM transfer
        xferX = args[1] and 0x3FF
        xferY = (args[1] ushr 16) and 0x1FF
        xferW = args[2] and 0x3FF
        xferH = (args[2] ushr 16) and 0x1FF
        if (xferW == 0) xferW = 1024
        if (xferH == 0) xferH = 512
        xferCurX = 0
        xferCurY = 0
        vramWriteActive = true
        vramReadActive = false
      }
      0xC0 -> { // VRAM -> CPU transfer
        xferX = args[1] and 0x3FF
        xferY = (args[1] ushr 16) and 0x1FF
        xferW = args[2] and 0x3FF
        xferH = (args[2] ushr 16) and 0x1FF
        if (xferW == 0) xferW = 1024
        if (xferH == 0) xferH = 512
        xferCurX = 0
        xferCurY = 0
        vramReadActive = true
        vramWriteActive = false
      }
      0xE3 -> { // Draw area top-left
        clipX1 = (args[0] and 0x3FF).coerceIn(0, VRAM_WIDTH - 1)
        clipY1 = ((args[0] ushr 10) and 0x3FF).coerceIn(0, VRAM_HEIGHT - 1)
      }
      0xE4 -> { // Draw area bottom-right
        clipX2 = (args[0] and 0x3FF).coerceIn(0, VRAM_WIDTH - 1)
        clipY2 = ((args[0] ushr 10) and 0x3FF).coerceIn(0, VRAM_HEIGHT - 1)
      }
      0xE5 -> { // Draw offset
        drawOffsetX = signExt11(args[0] and 0x7FF)
        drawOffsetY = signExt11((args[0] ushr 11) and 0x7FF)
      }
    }
  }

  private fun advanceXferCoord() {
    xferCurX++
    if (xferCurX >= xferW) {
      xferCurX = 0
      xferCurY++
      if (xferCurY >= xferH) {
        vramWriteActive = false
        vramReadActive = false
      }
    }
  }

  private fun writeVramPixel16(relX: Int, relY: Int, val16: Short) {
    val px = (xferX + relX) and 0x3FF
    val py = (xferY + relY) and 0x1FF
    vram16[py * VRAM_WIDTH + px] = val16
  }

  private fun readVramPixel16(relX: Int, relY: Int): Int {
    val px = (xferX + relX) and 0x3FF
    val py = (xferY + relY) and 0x1FF
    return vram16[py * VRAM_WIDTH + px].toInt() and 0xFFFF
  }

  private fun drawShadedTriangle(
    x0: Int, y0: Int, c0: Int,
    x1: Int, y1: Int, c1: Int,
    x2: Int, y2: Int, c2: Int,
  ) {
    val minX = max(clipX1, min(x0, min(x1, x2))).coerceIn(0, VRAM_WIDTH - 1)
    val maxX = min(clipX2, max(x0, max(x1, x2))).coerceIn(0, VRAM_WIDTH - 1)
    val minY = max(clipY1, min(y0, min(y1, y2))).coerceIn(0, VRAM_HEIGHT - 1)
    val maxY = min(clipY2, max(y0, max(y1, y2))).coerceIn(0, VRAM_HEIGHT - 1)
    val area = (x1 - x0) * (y2 - y0) - (x2 - x0) * (y1 - y0)
    if (area == 0) return

    val r0 = c0 and 0xFF
    val g0 = (c0 ushr 8) and 0xFF
    val b0 = (c0 ushr 16) and 0xFF
    val r1 = c1 and 0xFF
    val g1 = (c1 ushr 8) and 0xFF
    val b1 = (c1 ushr 16) and 0xFF
    val r2 = c2 and 0xFF
    val g2 = (c2 ushr 8) and 0xFF
    val b2 = (c2 ushr 16) and 0xFF
    val absArea = abs(area)
    val sign = if (area > 0) 1 else -1

    for (y in minY..maxY) {
      val row = y * VRAM_WIDTH
      for (x in minX..maxX) {
        val w0 = ((x1 - x) * (y2 - y) - (x2 - x) * (y1 - y)) * sign
        val w1 = ((x2 - x) * (y0 - y) - (x0 - x) * (y2 - y)) * sign
        val w2 = ((x0 - x) * (y1 - y) - (x1 - x) * (y0 - y)) * sign
        if (w0 >= 0 && w1 >= 0 && w2 >= 0) {
          val r = ((w0 * r0 + w1 * r1 + w2 * r2) / absArea) ushr 3
          val g = ((w0 * g0 + w1 * g1 + w2 * g2) / absArea) ushr 3
          val b = ((w0 * b0 + w1 * b1 + w2 * b2) / absArea) ushr 3
          vram16[row + x] = ((r and 0x1F) or ((g and 0x1F) shl 5) or ((b and 0x1F) shl 10)).toShort()
        }
      }
    }
  }

  private fun bgr24ToRgb555(bgr: Int): Short {
    val r = (bgr ushr 3) and 0x1F
    val g = (bgr ushr 11) and 0x1F
    val b = (bgr ushr 19) and 0x1F
    return (r or (g shl 5) or (b shl 10)).toShort()
  }

  private fun signExt11(v: Int): Int {
    val masked = v and 0x7FF
    return if ((masked and 0x400) != 0) masked or 0xFFFFF800.toInt() else masked
  }

  // ---- Display Blit to ARGB8888 Emulator Framebuffer ----

  fun blitToArgbFramebuffer(dest: IntArray, width: Int = PspHleKernel.SCREEN_WIDTH, height: Int = PspHleKernel.SCREEN_HEIGHT) {
    if (displayDisabled) {
      dest.fill(0xFF000000.toInt())
      return
    }
    if (!hasGpuDrawActivity) {
      val lines = consoleLines
      if (lines.isNotEmpty() || currentLine.isNotEmpty()) {
        dest.fill(0xFF0A1020.toInt())
        drawConsoleLines(dest, width, height)
        return
      }
    }

    val srcW = dispW.coerceIn(64, VRAM_WIDTH)
    val srcH = dispH.coerceIn(64, VRAM_HEIGHT)
    for (y in 0 until height) {
      val sy = (dispY + (y * srcH) / height).coerceIn(0, VRAM_HEIGHT - 1)
      val srcRow = sy * VRAM_WIDTH
      val dstRow = y * width
      for (x in 0 until width) {
        val sx = (dispX + (x * srcW) / width).coerceIn(0, VRAM_WIDTH - 1)
        val c15 = vram16[srcRow + sx].toInt() and 0xFFFF
        val r = ((c15 and 0x1F) shl 3) or ((c15 and 0x1F) ushr 2)
        val g = (((c15 ushr 5) and 0x1F) shl 3) or (((c15 ushr 5) and 0x1F) ushr 2)
        val b = (((c15 ushr 10) and 0x1F) shl 3) or (((c15 ushr 10) and 0x1F) ushr 2)
        dest[dstRow + x] = (0xFF shl 24) or (r shl 16) or (g shl 8) or b
      }
    }
  }

  private fun drawConsoleLines(dest: IntArray, width: Int, height: Int) {
    val lines = synchronized(_consoleLines) {
      val list = mutableListOf("DUCKSTATION-HLE PS1 BIOS CONSOLE", "--------------------------------")
      list.addAll(_consoleLines.takeLast(18))
      if (currentLine.isNotEmpty()) list.add(currentLine.toString())
      list
    }
    var py = 16
    for (line in lines) {
      if (py + 10 >= height) break
      var px = 16
      for (ch in line.take(70)) {
        val glyph = PspHleKernel.glyph5x7(ch)
        for (row in 0 until 7) {
          val bits = glyph[row]
          val outY = py + row
          if (outY !in 0 until height) continue
          val rowOff = outY * width
          for (col in 0 until 5) {
            if ((bits and (1 shl (4 - col))) != 0 && px + col in 0 until width) {
              dest[rowOff + px + col] = if (py == 16) 0xFF64B5F6.toInt() else 0xFFE8EEF5.toInt()
            }
          }
        }
        px += 6
      }
      py += 11
    }
  }

  // ---- HLE BIOS Vectors (0xA0 / 0xB0 / 0xC0) ----

  fun handleBiosCall(vector: Int, cpu: MipsCpu): Boolean {
    val func = cpu.gpr[9] and 0xFF // $t1
    when (vector) {
      0xA0 -> handleBiosA0(func, cpu)
      0xB0 -> handleBiosB0(func, cpu)
      0xC0 -> handleBiosC0(func, cpu)
      else -> return false
    }
    return true
  }

  private fun handleBiosA0(func: Int, cpu: MipsCpu) {
    when (func) {
      0x13 -> cpu.gpr[2] = 0 // setjmp
      0x17 -> { // strcmp
        val a = memory.readAsciiString(cpu.gpr[4], 256)
        val b = memory.readAsciiString(cpu.gpr[5], 256)
        cpu.gpr[2] = a.compareTo(b)
      }
      0x18 -> { // strncmp
        val n = cpu.gpr[6].coerceIn(0, 256)
        val a = memory.readAsciiString(cpu.gpr[4], n)
        val b = memory.readAsciiString(cpu.gpr[5], n)
        cpu.gpr[2] = a.compareTo(b)
      }
      0x19 -> { // strcpy
        val dst = cpu.gpr[4]
        val src = cpu.gpr[5]
        var i = 0
        while (i < 512) {
          val ch = memory.readByte(src + i)
          memory.writeByte(dst + i, ch)
          if (ch == 0) break
          i++
        }
        cpu.gpr[2] = dst
      }
      0x1B -> cpu.gpr[2] = memory.readAsciiString(cpu.gpr[4], 1024).length // strlen
      0x28 -> { // bzero
        memory.zeroFill(cpu.gpr[4], cpu.gpr[5])
      }
      0x2A -> { // memcpy
        val dst = cpu.gpr[4]
        val src = cpu.gpr[5]
        val len = cpu.gpr[6].coerceIn(0, 256 * 1024)
        for (i in 0 until len) memory.writeByte(dst + i, memory.readByte(src + i))
        cpu.gpr[2] = dst
      }
      0x2B -> { // memset
        val dst = cpu.gpr[4]
        val value = cpu.gpr[5] and 0xFF
        val len = cpu.gpr[6].coerceIn(0, 256 * 1024)
        for (i in 0 until len) memory.writeByte(dst + i, value)
        cpu.gpr[2] = dst
      }
      0x2F -> { // rand
        randState = randState * 1103515245 + 12345
        cpu.gpr[2] = (randState ushr 16) and 0x7FFF
      }
      0x30 -> randState = cpu.gpr[4] // srand
      0x39 -> cpu.gpr[2] = 0 // InitHeap
      0x3C -> appendConsoleChar((cpu.gpr[4] and 0xFF).toChar()) // putchar
      0x3E -> appendConsoleLine(memory.readAsciiString(cpu.gpr[4], 256)) // puts
      0x3F -> { // printf (formatted basics)
        val fmt = memory.readAsciiString(cpu.gpr[4], 256)
        appendConsoleLine(fmt)
        cpu.gpr[2] = fmt.length
      }
      0x44 -> { /* FlushCache */ }
      0x70, 0x96, 0x9F -> cpu.gpr[2] = 1
      else -> cpu.gpr[2] = 0
    }
  }

  private fun handleBiosB0(func: Int, cpu: MipsCpu) {
    when (func) {
      0x07 -> { // DeliverEvent
        val cls = cpu.gpr[4]
        val spec = cpu.gpr[5]
        events.values.forEach { if (it.classId == cls && it.spec == spec && it.enabled) it.fired = true }
      }
      0x08 -> { // OpenEvent
        val id = nextEventId++
        events[id] = BiosEvent(cpu.gpr[4], cpu.gpr[5], cpu.gpr[6], cpu.gpr[7], enabled = false, fired = false)
        cpu.gpr[2] = id
      }
      0x09 -> { // CloseEvent
        events.remove(cpu.gpr[4])
        cpu.gpr[2] = 1
      }
      0x0A -> { // WaitEvent
        val ev = events[cpu.gpr[4]]
        if (ev != null) {
          ev.fired = false
          cpu.gpr[2] = 1
        } else cpu.gpr[2] = 0
      }
      0x0B -> { // TestEvent
        val ev = events[cpu.gpr[4]]
        val fired = ev?.fired == true
        if (ev != null) ev.fired = false
        cpu.gpr[2] = if (fired) 1 else 0
      }
      0x0C -> { // EnableEvent
        events[cpu.gpr[4]]?.enabled = true
        cpu.gpr[2] = 1
      }
      0x0D -> { // DisableEvent
        events[cpu.gpr[4]]?.enabled = false
        cpu.gpr[2] = 1
      }
      0x17 -> { // ReturnFromException
        cpu.gpr[2] = 0
      }
      0x18 -> customExitHandler = 0
      0x19 -> customExitHandler = cpu.gpr[4]
      0x3D -> appendConsoleChar((cpu.gpr[4] and 0xFF).toChar())
      0x3F -> appendConsoleLine(memory.readAsciiString(cpu.gpr[4], 256))
      0x5B -> cpu.gpr[2] = 0 // ChangeClearPad
      else -> cpu.gpr[2] = 0
    }
  }

  private fun handleBiosC0(func: Int, cpu: MipsCpu) {
    when (func) {
      0x0A, 0x0C, 0x12 -> cpu.gpr[2] = 1
      else -> cpu.gpr[2] = 0
    }
  }

  private fun appendConsoleChar(ch: Char) = synchronized(_consoleLines) {
    if (ch == '\n') {
      _consoleLines.add(currentLine.toString())
      currentLine.clear()
      if (_consoleLines.size > 64) _consoleLines.removeAt(0)
    } else if (ch != '\r' && ch.code in 0x20..0x7E) {
      currentLine.append(ch)
    }
  }

  private fun appendConsoleLine(text: String) {
    text.forEach { appendConsoleChar(it) }
    appendConsoleChar('\n')
  }
}
