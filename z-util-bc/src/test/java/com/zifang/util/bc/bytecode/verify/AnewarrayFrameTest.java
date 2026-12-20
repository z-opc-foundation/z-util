package com.zifang.util.bc.bytecode.verify;

import com.zifang.util.bc.bytecode.builder.InstructionBuilder;
import com.zifang.util.bc.bytecode.editor.ClassEditor;
import com.zifang.util.bc.bytecode.writer.ConstantPoolBuilder;
import com.zifang.util.bc.bytecode.model.attribute.Code;
import com.zifang.util.bc.bytecode.model.method.MethodInfo;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Method;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;

/**
 * anewarray 栈帧回归：ANEWARRAY 压栈的是「组件类型的数组」。
 * 曾经栈帧表错误地把组件类当作栈上类型，重算过帧的类一加载就 VerifyError。
 * 这里用真 JVM 定义加载来验证（JVMS 校验不过直接抛错）。
 */
class AnewarrayFrameTest {

    @Test
    void rewrittenMethodWithAnewarrayLoadsAndRuns() throws Exception {
        byte[] original = com.zifang.util.bc.compile.CFJavaCompiler.compile("AnewFix", """
                public class AnewFix {
                    public String keep() { return "untouched"; }
                }
                """, System.getProperty("java.class.path")).get("AnewFix").getBytes();

        ClassEditor editor = ClassEditor.of(original);
        ConstantPoolBuilder pool = editor.pool();
        InstructionBuilder body = new InstructionBuilder();
        body.iconst(1, pool);
        body.anewarray("java/lang/Object", pool);
        body.astore(1);
        body.aload(1);
        body.invokevirtual("java/lang/Object", "getClass", "()Ljava/lang/Class;", pool);
        body.invokevirtual("java/lang/Class", "getName", "()Ljava/lang/String;", pool);
        body.op(com.zifang.util.bc.bytecode.model.instruction.Opcodes.ARETURN);
        editor.addMethod(0x0001, "makeArray", "()Ljava/lang/String;", body);

        Class<?> type = editor.defineAndLoad();
        Object instance = type.getDeclaredConstructor().newInstance();
        Method makeArray = type.getMethod("makeArray");
        assertEquals("[Ljava.lang.Object;", makeArray.invoke(instance));
    }
}
