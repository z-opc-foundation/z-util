package com.zifang.util.bc.bytecode.decompile.core;

import com.zifang.util.bc.bytecode.model.instruction.Opcodes;

import java.util.HashMap;
import java.util.Map;

/**
 * 操作数字节数判断器
 * <p>
 * 根据助记符判断操作数所占的字节数。整张表直接取自
 * {@link Opcodes#operandSize(int)}，避免助记符与操作数长度两头各维护一份而漂移。
 * 变长指令（tableswitch / lookupswitch / wide）返回负数占位：
 * {@code -1} 表示 switch 系列（操作数长度依赖 4 字节对齐与表项数），
 * {@code -2} 表示 wide（长度取决于被修饰的操作码）；实际解码由
 * {@link com.zifang.util.bc.bytecode.model.instruction.InstructionSequence} 按上下文展开。
 * 未知助记符返回 0。
 */
public class OperandBytesJudge {

    private static final Map<String, Integer> OPCODE_BY_NAME = new HashMap<>();

    static {
        for (int opcode = 0; opcode < 256; opcode++) {
            String mnemonic = Opcodes.mnemonic(opcode);
            if (mnemonic != null && !"unknown".equals(mnemonic)) {
                OPCODE_BY_NAME.put(mnemonic, opcode);
            }
        }
    }

    /**
     * 十六进制 和 字节码指令 转换
     *
     * @param opcode 指令助记符，如 ifeq / iinc / invokedynamic
     * @return 操作数字节数；变长指令返回 -1（switch）或 -2（wide）；未知返回 0
     */
    public static int operandBytesCount(String opcode) {
        Integer opcodeValue = OPCODE_BY_NAME.get(opcode);
        if (opcodeValue == null) {
            return 0;
        }
        return Opcodes.operandSize(opcodeValue);
    }

}
