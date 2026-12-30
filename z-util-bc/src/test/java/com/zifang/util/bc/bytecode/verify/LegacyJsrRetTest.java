package com.zifang.util.bc.bytecode.verify;

import com.zifang.util.bc.bytecode.model.attribute.Code;
import com.zifang.util.bc.bytecode.model.constantpool.AbstractConstantPool;
import com.zifang.util.bc.bytecode.model.instruction.Opcodes;
import com.zifang.util.bc.bytecode.model.readtype.U2;
import com.zifang.util.bc.bytecode.model.readtype.U4;
import com.zifang.util.bc.bytecode.writer.ClassWriter;
import com.zifang.util.bc.bytecode.writer.ConstantPoolBuilder;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 老字节码里的 jsr/ret 无法用当前栈帧模型表达，必须报出明确错误而不是静默算错。
 */
class LegacyJsrRetTest {

    private static Code code(byte... bytes) {
        List<AbstractConstantPool> pool = new ArrayList<>();
        Code code = new Code(new U2(0), new U4(0), new U2(4), new U2(4), pool);
        ClassWriter.setCodeBytes(code, bytes);
        return code;
    }

    private static void assertRejected(String expectedMnemonic, byte... bytes) {
        ClassVerifyException ex = assertThrows(ClassVerifyException.class, () ->
                FrameComputer.compute(code(bytes), "()V", true, false, -1,
                        new ArrayList<AbstractConstantPool>(), new ConstantPoolBuilder()));
        assertTrue(ex.getMessage().contains("jsr/ret"), ex.getMessage());
        assertTrue(ex.getMessage().contains(expectedMnemonic), ex.getMessage());
    }

    @Test
    void jsrIsRejectedWithExplicitMessage() {
        assertRejected("jsr", (byte) Opcodes.JSR, (byte) 0, (byte) 3);
    }

    @Test
    void retIsRejectedWithExplicitMessage() {
        assertRejected("ret", (byte) Opcodes.RET, (byte) 0);
    }

    @Test
    void wideRetIsRejectedWithExplicitMessage() {
        assertRejected("wide ret", (byte) Opcodes.WIDE, (byte) Opcodes.RET, (byte) 0, (byte) 0);
    }
}
