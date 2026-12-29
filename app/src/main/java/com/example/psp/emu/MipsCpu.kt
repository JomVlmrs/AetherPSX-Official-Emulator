package com.example.psp.emu

import java.io.DataInputStream
import java.io.DataOutputStream

/**
 * 32-bit little-endian MIPS R3000A (PS1 / DuckStation) & R4000 Allegrex (PSP / PPSSPP)
 * interpreter with branch delay slots, LWL/LWR/SWL/SWR, COP0 stubs, and PS1 BIOS traps.
 */
class MipsCpu(
  val memory: PspMemory,
  private val onSyscall: (code: Int, cpu: MipsCpu) -> Unit,
  private val onBiosCall: ((vector: Int, cpu: MipsCpu) -> Boolean)? = null,
) {
  val gpr = IntArray(32)
  val cp0 = IntArray(32)
  var hi: Int = 0
  var lo: Int = 0
  var pc: Int = 0x08800000
  var nextPc: Int = pc + 4
  var inDelaySlot: Boolean = false
  var totalInstructions: Long = 0L
  var halted: Boolean = false
  var unhandledOpcodes: Int = 0
  var lastUnhandledPc: Int = 0
  var lastUnhandledInstr: Int = 0

  fun reset(
    entryPc: Int = 0x08800000,
    stackPointer: Int = 0x08FF0000,
    globalPointer: Int = 0,
  ) {
    gpr.fill(0)
    cp0.fill(0)
    cp0[12] = 0x00000401 // SR: basic interrupt enable bits
    hi = 0
    lo = 0
    pc = entryPc
    nextPc = entryPc + 4
    inDelaySlot = false
    totalInstructions = 0L
    halted = false
    unhandledOpcodes = 0
    lastUnhandledPc = 0
    lastUnhandledInstr = 0
    gpr[28] = globalPointer // $gp
    gpr[29] = stackPointer  // $sp
    gpr[31] = 0x00000000    // $ra
  }

  fun step(): Boolean {
    if (halted) return false

    // DuckStation-style PS1 BIOS jump vector trap (A0 / B0 / C0)
    if (memory.ps1Mode && onBiosCall != null) {
      val physPc = pc and 0x1FFFFFFF
      if (physPc == 0x000000A0 || physPc == 0x000000B0 || physPc == 0x000000C0) {
        if (onBiosCall.invoke(physPc, this)) {
          gpr[0] = 0
          totalInstructions++
          pc = gpr[31]
          nextPc = pc + 4
          inDelaySlot = false
          if (pc == 0) {
            halted = true
            return false
          }
          return true
        }
      }
    }

    val instr = memory.readWord(pc)
    val curPc = pc
    val targetNextPc = nextPc
    var branchTaken = false
    var branchTarget = 0

    val op = (instr ushr 26) and 0x3F
    val rs = (instr ushr 21) and 0x1F
    val rt = (instr ushr 16) and 0x1F
    val rd = (instr ushr 11) and 0x1F
    val shamt = (instr ushr 6) and 0x1F
    val funct = instr and 0x3F
    val imm = instr and 0xFFFF
    val simm = (instr shl 16) shr 16
    val jTarget = ((curPc + 4) and 0xF0000000.toInt()) or ((instr and 0x03FFFFFF) shl 2)

    when (op) {
      0x00 -> { // SPECIAL
        when (funct) {
          0x00 -> if (instr != 0) setReg(rd, gpr[rt] shl shamt) // SLL
          0x02 -> setReg(rd, gpr[rt] ushr shamt) // SRL
          0x03 -> setReg(rd, gpr[rt] shr shamt) // SRA
          0x04 -> setReg(rd, gpr[rt] shl (gpr[rs] and 0x1F)) // SLLV
          0x06 -> setReg(rd, gpr[rt] ushr (gpr[rs] and 0x1F)) // SRLV
          0x07 -> setReg(rd, gpr[rt] shr (gpr[rs] and 0x1F)) // SRAV
          0x08 -> { // JR
            branchTaken = true
            branchTarget = gpr[rs]
          }
          0x09 -> { // JALR
            val ret = curPc + 8
            branchTaken = true
            branchTarget = gpr[rs]
            setReg(rd, ret)
          }
          0x0C -> { // SYSCALL
            val code = (instr ushr 6) and 0xFFFFF
            onSyscall(code, this)
          }
          0x0D -> { // BREAK
            // Non-fatal debug break stub
          }
          0x10 -> setReg(rd, hi) // MFHI
          0x11 -> hi = gpr[rs] // MTHI
          0x12 -> setReg(rd, lo) // MFLO
          0x13 -> lo = gpr[rs] // MTLO
          0x18 -> { // MULT
            val res = gpr[rs].toLong() * gpr[rt].toLong()
            lo = res.toInt()
            hi = (res ushr 32).toInt()
          }
          0x19 -> { // MULTU
            val a = gpr[rs].toLong() and 0xFFFFFFFFL
            val b = gpr[rt].toLong() and 0xFFFFFFFFL
            val res = a * b
            lo = res.toInt()
            hi = (res ushr 32).toInt()
          }
          0x1A -> { // DIV
            val denom = gpr[rt]
            if (denom != 0) {
              lo = gpr[rs] / denom
              hi = gpr[rs] % denom
            }
          }
          0x1B -> { // DIVU
            val denom = gpr[rt].toLong() and 0xFFFFFFFFL
            if (denom != 0L) {
              val num = gpr[rs].toLong() and 0xFFFFFFFFL
              lo = (num / denom).toInt()
              hi = (num % denom).toInt()
            }
          }
          0x20, 0x21 -> setReg(rd, gpr[rs] + gpr[rt]) // ADD / ADDU
          0x22, 0x23 -> setReg(rd, gpr[rs] - gpr[rt]) // SUB / SUBU
          0x24 -> setReg(rd, gpr[rs] and gpr[rt]) // AND
          0x25 -> setReg(rd, gpr[rs] or gpr[rt]) // OR
          0x26 -> setReg(rd, gpr[rs] xor gpr[rt]) // XOR
          0x27 -> setReg(rd, (gpr[rs] or gpr[rt]).inv()) // NOR
          0x2A -> setReg(rd, if (gpr[rs] < gpr[rt]) 1 else 0) // SLT
          0x2B -> { // SLTU
            val a = gpr[rs].toLong() and 0xFFFFFFFFL
            val b = gpr[rt].toLong() and 0xFFFFFFFFL
            setReg(rd, if (a < b) 1 else 0)
          }
        }
      }
      0x01 -> { // REGIMM
        val cond = when (rt) {
          0x00, 0x10 -> gpr[rs] < 0   // BLTZ / BLTZAL
          0x01, 0x11 -> gpr[rs] >= 0  // BGEZ / BGEZAL
          else -> false
        }
        if (rt == 0x10 || rt == 0x11) setReg(31, curPc + 8)
        if (cond) {
          branchTaken = true
          branchTarget = curPc + 4 + (simm shl 2)
        }
      }
      0x02 -> { // J
        branchTaken = true
        branchTarget = jTarget
      }
      0x03 -> { // JAL
        setReg(31, curPc + 8)
        branchTaken = true
        branchTarget = jTarget
      }
      0x04 -> if (gpr[rs] == gpr[rt]) { // BEQ
        branchTaken = true
        branchTarget = curPc + 4 + (simm shl 2)
      }
      0x05 -> if (gpr[rs] != gpr[rt]) { // BNE
        branchTaken = true
        branchTarget = curPc + 4 + (simm shl 2)
      }
      0x06 -> if (gpr[rs] <= 0) { // BLEZ
        branchTaken = true
        branchTarget = curPc + 4 + (simm shl 2)
      }
      0x07 -> if (gpr[rs] > 0) { // BGTZ
        branchTaken = true
        branchTarget = curPc + 4 + (simm shl 2)
      }
      0x08, 0x09 -> setReg(rt, gpr[rs] + simm) // ADDI / ADDIU
      0x0A -> setReg(rt, if (gpr[rs] < simm) 1 else 0) // SLTI
      0x0B -> { // SLTIU
        val a = gpr[rs].toLong() and 0xFFFFFFFFL
        val b = simm.toLong() and 0xFFFFFFFFL
        setReg(rt, if (a < b) 1 else 0)
      }
      0x0C -> setReg(rt, gpr[rs] and imm) // ANDI
      0x0D -> setReg(rt, gpr[rs] or imm) // ORI
      0x0E -> setReg(rt, gpr[rs] xor imm) // XORI
      0x0F -> setReg(rt, imm shl 16) // LUI
      0x10 -> { // COP0 (MFC0 / MTC0 / RFE)
        when (rs) {
          0x00 -> setReg(rt, cp0[rd]) // MFC0
          0x04 -> cp0[rd] = gpr[rt]   // MTC0
          0x10 -> if (funct == 0x10) { // RFE
            val sr = cp0[12]
            cp0[12] = (sr and 0x3F.inv()) or ((sr ushr 2) and 0x0F) or (sr and 0x30)
          }
        }
      }
      0x1C -> { // SPECIAL2 (Allegrex MUL / CLZ / CLO)
        when (funct) {
          0x02 -> setReg(rd, gpr[rs] * gpr[rt]) // MUL
          0x20 -> setReg(rd, Integer.numberOfLeadingZeros(gpr[rs])) // CLZ
          0x21 -> setReg(rd, Integer.numberOfLeadingZeros(gpr[rs].inv())) // CLO
        }
      }
      0x20 -> { // LB
        val b = memory.readByte(gpr[rs] + simm)
        setReg(rt, (b shl 24) shr 24)
      }
      0x21 -> { // LH
        val h = memory.readHalf(gpr[rs] + simm)
        setReg(rt, (h shl 16) shr 16)
      }
      0x22 -> { // LWL (little-endian)
        val addr = gpr[rs] + simm
        val aligned = addr and 3.inv()
        val mem = memory.readWord(aligned)
        val cur = gpr[rt]
        val res = when (addr and 3) {
          0 -> (cur and 0x00FFFFFF) or (mem shl 24)
          1 -> (cur and 0x0000FFFF) or (mem shl 16)
          2 -> (cur and 0x000000FF) or (mem shl 8)
          else -> mem
        }
        setReg(rt, res)
      }
      0x23 -> setReg(rt, memory.readWord(gpr[rs] + simm)) // LW
      0x24 -> setReg(rt, memory.readByte(gpr[rs] + simm)) // LBU
      0x25 -> setReg(rt, memory.readHalf(gpr[rs] + simm)) // LHU
      0x26 -> { // LWR (little-endian)
        val addr = gpr[rs] + simm
        val aligned = addr and 3.inv()
        val mem = memory.readWord(aligned)
        val cur = gpr[rt]
        val res = when (addr and 3) {
          0 -> mem
          1 -> (cur and 0xFF000000.toInt()) or (mem ushr 8)
          2 -> (cur and 0xFFFF0000.toInt()) or (mem ushr 16)
          else -> (cur and 0xFFFFFF00.toInt()) or (mem ushr 24)
        }
        setReg(rt, res)
      }
      0x28 -> memory.writeByte(gpr[rs] + simm, gpr[rt]) // SB
      0x29 -> memory.writeHalf(gpr[rs] + simm, gpr[rt]) // SH
      0x2A -> { // SWL (little-endian)
        val addr = gpr[rs] + simm
        val aligned = addr and 3.inv()
        val mem = memory.readWord(aligned)
        val value = gpr[rt]
        val res = when (addr and 3) {
          0 -> (mem and 0xFFFFFF00.toInt()) or (value ushr 24)
          1 -> (mem and 0xFFFF0000.toInt()) or (value ushr 16)
          2 -> (mem and 0xFF000000.toInt()) or (value ushr 8)
          else -> value
        }
        memory.writeWord(aligned, res)
      }
      0x2B -> memory.writeWord(gpr[rs] + simm, gpr[rt]) // SW
      0x2E -> { // SWR (little-endian)
        val addr = gpr[rs] + simm
        val aligned = addr and 3.inv()
        val mem = memory.readWord(aligned)
        val value = gpr[rt]
        val res = when (addr and 3) {
          0 -> value
          1 -> (mem and 0x000000FF) or (value shl 8)
          2 -> (mem and 0x0000FFFF) or (value shl 16)
          else -> (mem and 0x00FFFFFF) or (value shl 24)
        }
        memory.writeWord(aligned, res)
      }
      0x14 -> { // BEQL
        if (gpr[rs] == gpr[rt]) {
          branchTaken = true
          branchTarget = curPc + 4 + (simm shl 2)
        } else {
          // Nullify delay slot
          gpr[0] = 0
          totalInstructions++
          pc = targetNextPc + 4
          nextPc = pc + 4
          inDelaySlot = false
          return true
        }
      }
      0x15 -> { // BNEL
        if (gpr[rs] != gpr[rt]) {
          branchTaken = true
          branchTarget = curPc + 4 + (simm shl 2)
        } else {
          gpr[0] = 0
          totalInstructions++
          pc = targetNextPc + 4
          nextPc = pc + 4
          inDelaySlot = false
          return true
        }
      }
      0x16 -> { // BLEZL
        if (gpr[rs] <= 0) {
          branchTaken = true
          branchTarget = curPc + 4 + (simm shl 2)
        } else {
          gpr[0] = 0
          totalInstructions++
          pc = targetNextPc + 4
          nextPc = pc + 4
          inDelaySlot = false
          return true
        }
      }
      0x17 -> { // BGTZL
        if (gpr[rs] > 0) {
          branchTaken = true
          branchTarget = curPc + 4 + (simm shl 2)
        } else {
          gpr[0] = 0
          totalInstructions++
          pc = targetNextPc + 4
          nextPc = pc + 4
          inDelaySlot = false
          return true
        }
      }
      0x1F -> { // SPECIAL3 (Allegrex BSHFL: WSBH / SEB / SEH)
        if (funct == 0x20) {
          when (shamt) {
            0x02 -> { // WSBH
              val v = gpr[rt]
              val loSwap = ((v and 0x00FF) shl 8) or ((v ushr 8) and 0x00FF)
              val hiSwap = (((v ushr 16) and 0x00FF) shl 8) or ((v ushr 24) and 0x00FF)
              setReg(rd, (hiSwap shl 16) or loSwap)
            }
            0x10 -> setReg(rd, (gpr[rt] shl 24) shr 24) // SEB
            0x18 -> setReg(rd, (gpr[rt] shl 16) shr 16) // SEH
            else -> recordUnhandled(curPc, instr)
          }
        } else {
          recordUnhandled(curPc, instr)
        }
      }
      else -> {
        recordUnhandled(curPc, instr)
      }
    }

    gpr[0] = 0
    totalInstructions++

    pc = targetNextPc
    nextPc = if (branchTaken) branchTarget else targetNextPc + 4
    inDelaySlot = branchTaken

    if (pc == 0) {
      halted = true
      return false
    }
    return true
  }

  private fun recordUnhandled(curPc: Int, instr: Int) {
    unhandledOpcodes++
    lastUnhandledPc = curPc
    lastUnhandledInstr = instr
  }

  private fun setReg(reg: Int, value: Int) {
    if (reg != 0) gpr[reg] = value
  }

  fun serializeInto(dos: DataOutputStream) {
    for (i in 0 until 32) dos.writeInt(gpr[i])
    for (i in 0 until 32) dos.writeInt(cp0[i])
    dos.writeInt(hi)
    dos.writeInt(lo)
    dos.writeInt(pc)
    dos.writeInt(nextPc)
    dos.writeBoolean(inDelaySlot)
    dos.writeLong(totalInstructions)
  }

  fun deserializeFrom(dis: DataInputStream) {
    for (i in 0 until 32) gpr[i] = dis.readInt()
    for (i in 0 until 32) cp0[i] = dis.readInt()
    hi = dis.readInt()
    lo = dis.readInt()
    pc = dis.readInt()
    nextPc = dis.readInt()
    inDelaySlot = dis.readBoolean()
    totalInstructions = dis.readLong()
    halted = false
  }
}
