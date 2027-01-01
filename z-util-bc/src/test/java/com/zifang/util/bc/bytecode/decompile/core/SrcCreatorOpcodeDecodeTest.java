package com.zifang.util.bc.bytecode.decompile.core;

import com.zifang.util.bc.bytecode.model.ClassFile;
import com.zifang.util.bc.bytecode.model.attribute.AbstractAttribute;
import com.zifang.util.bc.bytecode.model.attribute.Code;
import com.zifang.util.bc.bytecode.model.instruction.Opcodes;
import com.zifang.util.bc.bytecode.model.method.MethodInfo;
import com.zifang.util.bc.bytecode.resolver.ByteCodeResolver;
import org.junit.jupiter.api.Test;

import java.io.InputStream;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 反编译指令解码表测试：真实 class 里的分支、iinc、invokedynamic、
 * tableswitch / lookupswitch、isub / lsub，解码后指令序列不再错位。
 */
public class SrcCreatorOpcodeDecodeTest {

    private static ClassFile fixture() {
        InputStream is = SrcCreatorOpcodeDecodeTest.class
                .getResourceAsStream("/testclass/OpcodeDecodeFixture.class");
        assertNotNull(is, "夹具字节码资源未找到");
        return ByteCodeResolver.parseFromStream(is);
    }

    private static Code codeOf(ClassFile classFile, String methodName) {
        for (MethodInfo method : classFile.getMethods()) {
            if (methodName.equals(method.getName())) {
                for (AbstractAttribute attribute : method.getAttributes()) {
                    if (attribute instanceof Code) {
                        return (Code) attribute;
                    }
                }
            }
        }
        throw new AssertionError("找不到方法或其 Code 属性: " + methodName);
    }

    private static List<SrcCreator.DecompilerInstruction> decode(ClassFile classFile, String methodName) {
        Code code = codeOf(classFile, methodName);
        return SrcCreator.decodeInstructions(code.getCode(), classFile.poolInfo.getPoolList());
    }

    private static List<String> opcodes(List<SrcCreator.DecompilerInstruction> instructions) {
        List<String> names = new ArrayList<>();
        for (SrcCreator.DecompilerInstruction instruction : instructions) {
            names.add(instruction.opcode);
        }
        return names;
    }

    @Test
    public void codeConvertorMatchesJvmMnemonicTable() {
        for (int opcode = 0; opcode <= 0xc9; opcode++) {
            String hex = String.format("%02x", opcode);
            assertEquals(Opcodes.mnemonic(opcode), CodeConvertor.codeConvertor(hex),
                    "操作码 0x" + hex + " 的助记符应与 JVM 指令表一致");
        }
        assertEquals("isub", CodeConvertor.codeConvertor("64"));
        assertEquals("lsub", CodeConvertor.codeConvertor("65"));
        assertEquals("fsub", CodeConvertor.codeConvertor("66"));
        assertEquals("dsub", CodeConvertor.codeConvertor("67"));
        assertEquals("invokedynamic", CodeConvertor.codeConvertor("ba"));
    }

    @Test
    public void operandBytesJudgeCoversJvmOperandLengths() {
        assertEquals(2, OperandBytesJudge.operandBytesCount("ifeq"));
        assertEquals(2, OperandBytesJudge.operandBytesCount("ifne"));
        assertEquals(2, OperandBytesJudge.operandBytesCount("if_icmpeq"));
        assertEquals(2, OperandBytesJudge.operandBytesCount("if_icmpge"));
        assertEquals(2, OperandBytesJudge.operandBytesCount("if_acmpeq"));
        assertEquals(2, OperandBytesJudge.operandBytesCount("if_acmpne"));
        assertEquals(2, OperandBytesJudge.operandBytesCount("ifnull"));
        assertEquals(2, OperandBytesJudge.operandBytesCount("ifnonnull"));
        assertEquals(2, OperandBytesJudge.operandBytesCount("iinc"));
        assertEquals(1, OperandBytesJudge.operandBytesCount("newarray"));
        assertEquals(4, OperandBytesJudge.operandBytesCount("invokedynamic"));
        assertEquals(4, OperandBytesJudge.operandBytesCount("jsr_w"));
        assertEquals(2, OperandBytesJudge.operandBytesCount("jsr"));
        assertEquals(4, OperandBytesJudge.operandBytesCount("goto_w"));
        assertEquals(3, OperandBytesJudge.operandBytesCount("multianewarray"));
        assertTrue(OperandBytesJudge.operandBytesCount("tableswitch") < 0);
        assertTrue(OperandBytesJudge.operandBytesCount("lookupswitch") < 0);
        assertTrue(OperandBytesJudge.operandBytesCount("wide") < 0);
        assertEquals(0, OperandBytesJudge.operandBytesCount("no_such_opcode"));
    }

    @Test
    public void subtractionDecodesAsSubOpcodes() {
        assertEquals(Arrays.asList("iload_1", "iload_2", "isub", "ireturn"),
                opcodes(decode(fixture(), "sub")));
        assertEquals(Arrays.asList("lload_1", "lload_3", "lsub", "lreturn"),
                opcodes(decode(fixture(), "lsub")));
    }

    @Test
    public void iincConsumesTwoOperandBytes() {
        List<SrcCreator.DecompilerInstruction> instructions = decode(fixture(), "inc");
        List<String> names = opcodes(instructions);
        int index = names.indexOf("iinc");
        assertTrue(index >= 0, "应有 iinc 指令: " + names);
        assertFalse(names.contains("aconst_null"), "iinc 的第二操作数不应被拆成指令: " + names);
        assertEquals(257, ((Integer) instructions.get(index).operand).intValue(),
                "iinc 操作数应为 [index=1, const=1]");
        assertEquals(instructions.get(index).pc + 3, instructions.get(index + 1).pc,
                "iinc 指令长度应为 3 字节");
    }

    @Test
    public void ifIcmpBranchConsumesTwoOperandBytes() {
        List<SrcCreator.DecompilerInstruction> instructions = decode(fixture(), "branch");
        List<String> names = opcodes(instructions);
        assertEquals(Arrays.asList("iload_1", "iload_2", "if_icmpge",
                "iconst_m1", "ireturn", "iconst_1", "ireturn"), names);
        SrcCreator.DecompilerInstruction branch = instructions.get(2);
        assertTrue(branch.operand instanceof Integer, "跳转偏移应解析为整数: " + branch.operand);
        assertEquals(branch.pc + 3, instructions.get(3).pc, "条件跳转指令长度应为 3 字节");
    }

    @Test
    public void invokedynamicConsumesFourOperandBytes() {
        List<SrcCreator.DecompilerInstruction> instructions = decode(fixture(), "lambda");
        assertEquals(Arrays.asList("invokedynamic", "areturn"), opcodes(instructions));
        SrcCreator.DecompilerInstruction indy = instructions.get(0);
        assertNotNull(indy.operand);
        assertEquals(indy.pc + 5, instructions.get(1).pc, "invokedynamic 指令长度应为 5 字节");
    }

    @Test
    public void tableSwitchSkipsPaddingAndCaseTable() {
        List<SrcCreator.DecompilerInstruction> instructions = decode(fixture(), "tableSwitch");
        assertEquals(Arrays.asList("iload_1", "tableswitch",
                "bipush", "ireturn", "bipush", "ireturn", "bipush", "ireturn",
                "iconst_m1", "ireturn"), opcodes(instructions));
    }

    @Test
    public void lookupSwitchSkipsPaddingAndPairs() {
        List<SrcCreator.DecompilerInstruction> instructions = decode(fixture(), "lookupSwitch");
        assertEquals(Arrays.asList("iload_1", "lookupswitch",
                "iconst_1", "ireturn", "iconst_2", "ireturn", "iconst_0", "ireturn"),
                opcodes(instructions));
    }

    @Test
    public void decompiledSourceHasNoUnknownOpcode() {
        String src = SrcCreator.createJavaFileSrc(fixture());
        assertFalse(src.contains("unknown_"), "解码错位会产生 unknown_xx: " + src);
        assertTrue(src.contains("isub"), "应还原出 isub: " + src);
        assertTrue(src.contains("lsub"), "应还原出 lsub: " + src);
        assertTrue(src.contains("iinc"), "应还原出 iinc: " + src);
        assertTrue(src.contains("if_icmpge"), "应还原出 if_icmpge: " + src);
        assertTrue(src.contains("invokedynamic"), "应还原出 invokedynamic: " + src);
        assertTrue(src.contains("tableswitch"), "应还原出 tableswitch: " + src);
        assertTrue(src.contains("lookupswitch"), "应还原出 lookupswitch: " + src);
    }
}
