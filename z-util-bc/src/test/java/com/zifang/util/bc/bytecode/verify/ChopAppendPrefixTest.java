package com.zifang.util.bc.bytecode.verify;

import com.zifang.util.bc.bytecode.ModernJavaFeatureFixtures;
import com.zifang.util.bc.bytecode.model.ClassFile;
import com.zifang.util.bc.bytecode.model.ConstantPoolHelper;
import com.zifang.util.bc.bytecode.model.attribute.AbstractAttribute;
import com.zifang.util.bc.bytecode.model.attribute.Code;
import com.zifang.util.bc.bytecode.model.attribute.StackMapTableAttribute;
import com.zifang.util.bc.bytecode.model.method.MethodInfo;
import com.zifang.util.bc.bytecode.resolver.ByteCodeResolver;
import com.zifang.util.bc.bytecode.writer.ClassWriter;
import com.zifang.util.bc.bytecode.writer.ConstantPoolBuilder;
import com.zifang.util.bc.compile.MapClassLoader;
import org.junit.jupiter.api.Test;

import java.io.ByteArrayInputStream;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * chop/append 短编码的前缀一致性回归：前一帧与当前帧 locals 数量差在 1..3 时，
 * 只有「真前缀」才能用 chop/append，否则必须退回 full_frame。
 * <p>
 * 复现形状：循环头汇合帧的 locals 比 catch 处理器入口帧短，且类型并不构成前缀
 * （处理器入口带 Throwable 槽、循环头是 long/object 槽），旧编码器只比数量差会把它
 * 错编成 chop_frame，JVM 解码出的 locals 直接丢了已赋值槽 ⇒ VerifyError。
 */
class ChopAppendPrefixTest {

    private static final String SOURCE = String.join("\n",
            "package verify;",
            "public class Prefix {",
            "    public static long loop(int times) {",
            "        long seq = 0L;",
            "        while (times-- > 0) {",
            "            long t0 = System.nanoTime();",
            "            try {",
            "                seq++;",
            "                String s = \"v\" + seq;",
            "                seq += s.length();",
            "            } catch (RuntimeException e) {",
            "                seq += 2L;",
            "            }",
            "            seq += (System.nanoTime() - t0) >= 0 ? 1L : 0L;",
            "        }",
            "        return seq;",
            "    }",
            "}");

    @Test
    void loopWithCatchRecomputesFramesAcceptedByJvm() throws Exception {
        Map<String, byte[]> compiled = ModernJavaFeatureFixtures.compile("verify.Prefix", SOURCE);
        ClassFile classFile = ByteCodeResolver.parseFromStream(new ByteArrayInputStream(compiled.get("verify.Prefix")));
        ConstantPoolBuilder poolBuilder = new ConstantPoolBuilder().seed(classFile.getPoolInfo().getPoolList(),
                new ConstantPoolHelper(classFile.getPoolInfo().getPoolList()));
        int poolNameUtf8 = poolBuilder.utf8("StackMapTable");

        for (MethodInfo method : classFile.getMethods()) {
            Code code = null;
            for (AbstractAttribute a : method.getAttributes()) {
                if (a instanceof Code) {
                    code = (Code) a;
                }
            }
            if (code == null) {
                continue;
            }
            StackMapTableAttribute table = null;
            for (AbstractAttribute a : code.getAttributes()) {
                if (a instanceof StackMapTableAttribute) {
                    table = (StackMapTableAttribute) a;
                }
            }
            if (table == null) {
                table = new StackMapTableAttribute(new com.zifang.util.bc.bytecode.model.readtype.U2(poolNameUtf8),
                        new com.zifang.util.bc.bytecode.model.readtype.U4(0));
                code.getAttributes().add(table);
            }
            boolean isStatic = (method.getAccessFlags().intValue() & 0x0008) != 0;
            List<StackMapFrameEntry> frames = FrameComputer.compute(code, method.getDescriptor(), isStatic,
                    "<init>".equals(method.getName()), classFile.getClassIndex().intValue(),
                    classFile.getPoolInfo().getPoolList(), poolBuilder);
            table.setFrames(frames);
        }

        byte[] rewritten = new ClassWriter(classFile, poolBuilder).toByteArray();
        Map<String, byte[]> classes = new HashMap<>(compiled);
        classes.put("verify.Prefix", rewritten);
        Class<?> reloaded = new MapClassLoader(classes).loadClass("verify.Prefix");

        // 重点在类加载不抛 VerifyError；返回值为正值且逐次累加
        long result = (Long) reloaded.getMethod("loop", int.class).invoke(null, 5);
        assertEquals(true, result > 5, "result=" + result);
    }
}
