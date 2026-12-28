package com.example.psp.emu

import java.io.DataInputStream
import java.io.DataOutputStream

/**
 * 32-bit little-endian MIPS R4000 (Allegrex) interpreter with branch delay slots.
 */
class MipsCpu(
  val memory: PspMemory,
  private val onSyscall: (code: Int, cpu: MipsCpu) -> Unit,
) {
  val gpr = IntArray(32)
  var hi: Int = 0
  var lo: Int = 0
  var pc: Int = 0x08800000
  var nextPc: Int = pc + 4
  var inDelaySlot: Boolean = false
  var totalInstructions: Long = 0L
  var halted: Boolean = false

  fun reset(entryPc: Int = 0x08800000, stackPointer: Int = 0x08FF0000) {
    gpr.fill(0)
    hi = 0
    lo = 0
    pc = entryPc
    nextPc = entryPc + 4
    inDelaySlot = false
    totalInstructions = 0L
    halted = false
    gpr[29] = stackPointer // $sp
    gpr[31] = 0x00000000   // $ra
  }

  fun step(): Boolean {
    if (halted) return false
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
      0x1C -> { // SPECIAL2 (Allegrex MUL / CLZ / CLO)
        if (funct == 0x02) { // MUL
          setReg(rd, gpr[rs] * gpr[rt])
        } else if (funct == 0x20) { // CLZ
          setReg(rd, Integer.numberOfLeadingZeros(gpr[rs]))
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
      0x23 -> setReg(rt, memory.readWord(gpr[rs] + simm)) // LW
      0x24 -> setReg(rt, memory.readByte(gpr[rs] + simm)) // LBU
      0x25 -> setReg(rt, memory.readHalf(gpr[rs] + simm)) // LHU
      0x28 -> memory.writeByte(gpr[rs] + simm, gpr[rt]) // SB
      0x29 -> memory.writeHalf(gpr[rs] + simm, gpr[rt]) // SH
      0x2B -> memory.writeWord(gpr[rs] + simm, gpr[rt]) // SW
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

  private fun setReg(reg: Int, value: Int) {
    if (reg != 0) gpr[reg] = value
  }

  fun serializeInto(dos: DataOutputStream) {
    for (i in 0 until 32) dos.writeInt(gpr[i])
    dos.writeInt(hi)
    dos.writeInt(lo)
    dos.writeInt(pc)
    dos.writeInt(nextPc)
    dos.writeBoolean(inDelaySlot)
    dos.writeLong(totalInstructions)
  }

  fun deserializeFrom(dis: DataInputStream) {
    for (i in 0 until 32) gpr[i] = dis.readInt()
    hi = dis.readInt()
    lo = dis.readInt()
    pc = dis.readInt()
    nextPc = dis.readInt()
    inDelaySlot = dis.readBoolean()
    totalInstructions = dis.readLong()
    halted = false
  }
}
