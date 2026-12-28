package com.zifang.util.bc.weave;

import com.zifang.util.bc.bytecode.editor.ClassEditor;
import com.zifang.util.bc.bytecode.model.attribute.AbstractAttribute;
import com.zifang.util.bc.bytecode.model.attribute.Code;
import com.zifang.util.bc.bytecode.model.instruction.Opcodes;
import com.zifang.util.bc.bytecode.model.method.MethodInfo;

import java.io.ByteArrayOutputStream;
import java.io.IOException;

/**
 * 字节级入口织入：对既有 class 的每个具体实例方法入口插入静态钩子调用。
 * <p>
 * 钩子签名固定为 {@code public static void record(String owner, String method)}。
 * 与源码级代理（SourceProxyFactory）互补：不重新编译、final 方法也能织入。
 * <p>
 * 实现基于自研 ClassEditor/CodeShift：原方法体保留、头插钩子调用、栈帧表与
 * max 由输出前的 FrameComputer 重算；含 jsr/ret 的老方法（帧重算不支持）跳过不织。
 */
public class EntryWeaver {

    private static final String HOOK_DESC = "(Ljava/lang/String;Ljava/lang/String;)V";

    private static final int ACC_STATIC = 0x0008;
    private static final int ACC_NATIVE = 0x0100;
    private static final int ACC_ABSTRACT = 0x0400;

    private EntryWeaver() {
    }

    /**
     * @param original       原始 class 字节码
     * @param hookClass      钩子所在类（record 方法定义处）
     * @param hookMethodName 钩子静态方法名
     * @return 织入后的 class 字节码
     */
    public static byte[] weave(byte[] original, Class<?> hookClass, String hookMethodName) throws IOException {
        String hookOwner = hookClass.getName().replace('.', '/');
        ClassEditor editor = ClassEditor.of(original);
        String owner = editor.classFile().getClassName();
        for (MethodInfo method : editor.classFile().getMethods()) {
            int access = method.getAccessFlags().intValue();
            String name = method.getName();
            boolean concrete = (access & ACC_ABSTRACT) == 0 && (access & ACC_NATIVE) == 0;
            boolean weavable = !name.startsWith("<") && (access & ACC_STATIC) == 0
                    && concrete && hasCode(method);
            if (weavable) {
                editor.insertAtMethodStart(name, method.getDescriptor(),
                        hookCall(editor, owner, name, hookOwner, hookMethodName));
            }
        }
        return editor.toBytes();
    }

    private static boolean hasCode(MethodInfo method) {
        for (AbstractAttribute a : method.getAttributes()) {
            if (a instanceof Code) {
                return true;
            }
        }
        return false;
    }

    /** 生成 ldc owner / ldc method / invokestatic hook 三条指令的字节 */
    private static byte[] hookCall(ClassEditor editor, String owner, String method,
                                   String hookOwner, String hookMethodName) {
        int idxOwner = editor.pool().string(owner);
        int idxName = editor.pool().string(method);
        int idxHook = editor.pool().methodRef(hookOwner, hookMethodName, HOOK_DESC);
        ByteArrayOutputStream out = new ByteArrayOutputStream(9);
        emitLdc(out, idxOwner);
        emitLdc(out, idxName);
        out.write(Opcodes.INVOKESTATIC);
        out.write(idxHook >>> 8);
        out.write(idxHook);
        return out.toByteArray();
    }

    private static void emitLdc(ByteArrayOutputStream out, int poolIndex) {
        if (poolIndex < 0 || poolIndex > 0xFF) {
            out.write(Opcodes.LDC_W);
            out.write(poolIndex >>> 8);
            out.write(poolIndex);
        } else {
            out.write(Opcodes.LDC);
            out.write(poolIndex);
        }
    }
}
