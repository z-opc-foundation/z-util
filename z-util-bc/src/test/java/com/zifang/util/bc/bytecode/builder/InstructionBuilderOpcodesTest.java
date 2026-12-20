package com.zifang.util.bc.bytecode.builder;

import com.zifang.util.bc.bytecode.model.instruction.Instruction;
import com.zifang.util.bc.bytecode.model.instruction.InstructionSequence;
import com.zifang.util.bc.bytecode.model.instruction.Opcodes;
import com.zifang.util.bc.bytecode.writer.ConstantPoolBuilder;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 指令操作数编码回归：本地变量槽位与局部变量 *_n 系列的操作码值必须严格对齐 JVMS §6.5，
 * 一个字节的偏差就会把值存进错误的槽位（历史上 astore_0..3 曾整体偏移 +1）。
 */
class InstructionBuilderOpcodesTest {

    private static Instruction first(byte[] code) {
        return new InstructionSequence(code).at(0);
    }

    @Test
    void astoreSlotEncodingsMatchJVMS() {
        InstructionBuilder ib = new InstructionBuilder();
        ib.astore(0);
        ib.astore(1);
        ib.astore(2);
        ib.astore(3);
        ib.astore(5);
        byte[] code = ib.toByteArray();
        assertEquals(0x4b, code[0] & 0xFF, "astore_0 应为 0x4b");
        assertEquals(0x4c, code[1] & 0xFF, "astore_1 应为 0x4c");
        assertEquals(0x4d, code[2] & 0xFF, "astore_2 应为 0x4d");
        assertEquals(0x4e, code[3] & 0xFF, "astore_3 应为 0x4e");
        Instruction wide = new InstructionSequence(new byte[]{code[4], code[5]}).at(0);
        assertEquals(Opcodes.ASTORE, wide.getOpcode(), "槽位 >3 应落到带操作数的 astore");
        assertEquals(5, wide.u1Operand());
    }

    @Test
    void aloadAndLoadFamilyEncodingsMatchJVMS() {
        InstructionBuilder ib = new InstructionBuilder();
        ib.aload(0);
        ib.iload(2);
        ib.lload(1);
        ib.dup2();
        byte[] code = ib.toByteArray();
        assertEquals(0x2a, code[0] & 0xFF);
        assertEquals(0x1c, code[1] & 0xFF, "iload_2 应为 0x1c");
        assertEquals(0x1f, code[2] & 0xFF, "lload_1 应为 0x1f");
        assertEquals(Opcodes.DUP2, code[3] & 0xFF);
    }

    @Test
    void anewarrayEmitsComponentClassConstant() {
        ConstantPoolBuilder pool = new ConstantPoolBuilder();
        InstructionBuilder ib = new InstructionBuilder();
        ib.anewarray("java/lang/Object", pool);
        byte[] code = ib.toByteArray();
        Instruction insn = first(code);
        assertEquals(Opcodes.ANEWARRAY, insn.getOpcode());
        assertTrue(insn.u2Operand() > 0);
    }
}
