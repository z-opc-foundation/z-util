package com.zifang.util.bc.bytecode.verify;

import com.zifang.util.bc.bytecode.ModernJavaFeatureFixtures;
import com.zifang.util.bc.bytecode.model.ClassFile;
import com.zifang.util.bc.bytecode.model.ConstantPoolHelper;
import com.zifang.util.bc.bytecode.model.attribute.AbstractAttribute;
import com.zifang.util.bc.bytecode.model.attribute.Code;
import com.zifang.util.bc.bytecode.model.attribute.StackMapTableAttribute;
import com.zifang.util.bc.bytecode.model.constantpool.AbstractConstantPool;
import com.zifang.util.bc.bytecode.model.constantpool.ClassInfo;
import com.zifang.util.bc.bytecode.model.constantpool.ConstantDynamicInfo;
import com.zifang.util.bc.bytecode.model.constantpool.ConstantMethodHandleInfo;
import com.zifang.util.bc.bytecode.model.constantpool.ConstantMethodTypeInfo;
import com.zifang.util.bc.bytecode.model.constantpool.ConstantNameAndTypeInfo;
import com.zifang.util.bc.bytecode.model.constantpool.Utf8Info;
import com.zifang.util.bc.bytecode.model.method.MethodInfo;
import com.zifang.util.bc.bytecode.model.readtype.U1;
import com.zifang.util.bc.bytecode.model.readtype.U2;
import com.zifang.util.bc.bytecode.model.readtype.U4;
import com.zifang.util.bc.bytecode.resolver.ByteCodeResolver;
import com.zifang.util.bc.bytecode.writer.ClassWriter;
import com.zifang.util.bc.bytecode.writer.ConstantPoolBuilder;
import com.zifang.util.bc.compile.MapClassLoader;
import org.junit.jupiter.api.Test;

import java.io.ByteArrayInputStream;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;

/**
 * P1-3 / P1-4 回归：ldc Class/condy/MethodHandle/MethodType 类型推导与 aaload 组件类型。
 */
public class FrameComputerAuditTest {

    private static final String SOURCE = String.join("\n",
            "package verify;",
            "public class LdcArrayFixture {",
            "    public static Class<?> type() { return String.class; }",
            "    public static String[] pick(String[][] grid) { return grid[0]; }",
            "    public static String pickDeep(String[][][] cube) { return cube[0][0][0]; }",
            "    public static int pickPrim(int[][] grid) { return grid[0][0]; }",
            "}");

    private static Map<String, byte[]> fixture() {
        return ModernJavaFeatureFixtures.compile("verify.LdcArrayFixture", SOURCE);
    }

    private static ClassFile parse() {
        return ByteCodeResolver.parseFromStream(
                new ByteArrayInputStream(fixture().get("verify.LdcArrayFixture")));
    }

    private static Code codeOf(ClassFile classFile, String name, String descriptor) {
        MethodInfo method = classFile.findMethod(name, descriptor);
        assertNotNull(method, "找不到方法 " + name + descriptor);
        for (AbstractAttribute a : method.getAttributes()) {
            if (a instanceof Code) {
                return (Code) a;
            }
        }
        throw new AssertionError("方法 " + name + " 没有 Code 属性");
    }

    private static int addClass(List<AbstractConstantPool> pool, String internal) {
        pool.add(new Utf8Info(internal));
        int utfIndex = pool.size();
        ClassInfo info = new ClassInfo(AbstractConstantPool.CONSTANT_CLASS_INFO);
        info.setNameIndex(new U2(utfIndex));
        pool.add(info);
        return pool.size();
    }

    @Test
    public void recomputedFramesWithClassLiteralAndAaloadLoadInJvm() throws Exception {
        ClassFile classFile = parse();
        ConstantPoolBuilder poolBuilder = new ConstantPoolBuilder()
                .seed(classFile.getPoolInfo().getPoolList(),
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
            boolean isStatic = (method.getAccessFlags().value & 0x0008) != 0;
            List<StackMapFrameEntry> frames = FrameComputer.compute(code, method.getDescriptor(), isStatic,
                    "<init>".equals(method.getName()), classFile.getClassIndex().intValue(),
                    classFile.getPoolInfo().getPoolList(), poolBuilder);
            if (table == null) {
                table = new StackMapTableAttribute(new U2(poolNameUtf8), new U4(0));
                code.getAttributes().add(table);
            }
            table.setFrames(frames);
        }
        byte[] rewritten = new ClassWriter(classFile, poolBuilder).toByteArray();
        Map<String, byte[]> classes = new HashMap<>(fixture());
        classes.put("verify.LdcArrayFixture", rewritten);
        Class<?> reloaded = new MapClassLoader(classes).loadClass("verify.LdcArrayFixture");

        assertEquals(String.class, reloaded.getMethod("type").invoke(null));
        assertEquals("row", ((String[]) reloaded.getMethod("pick", String[][].class)
                .invoke(null, (Object) new String[][]{{"row"}}))[0]);
        assertEquals("deep", reloaded.getMethod("pickDeep", String[][][].class)
                .invoke(null, (Object) new String[][][]{{{"deep"}}}));
        assertEquals(7, reloaded.getMethod("pickPrim", int[][].class)
                .invoke(null, (Object) new int[][]{{7}}));
    }

    @Test
    public void ldcConstantTypesCoverClassMethodHandleMethodTypeAndCondy() throws Exception {
        ClassFile classFile = parse();
        List<AbstractConstantPool> pool = new ArrayList<>(classFile.getPoolInfo().getPoolList());
        Code code = codeOf(classFile, "type", "()Ljava/lang/Class;");
        FrameComputer computer = new FrameComputer(code, "()Ljava/lang/Class;", true, false,
                classFile.getClassIndex().intValue(), pool, null);

        int classIndex = addClass(pool, "java/lang/Class");
        int handleClassIndex = addClass(pool, "java/lang/invoke/MethodHandle");
        int typeClassIndex = addClass(pool, "java/lang/invoke/MethodType");

        ConstantMethodHandleInfo handle = new ConstantMethodHandleInfo(
                AbstractConstantPool.CONSTANT_METHODHANDLE_INFO);
        handle.setReferenceKind(new U1((byte) 6));
        handle.setReferenceIndex(new U2(1));
        pool.add(handle);
        int handleIndex = pool.size();

        ConstantMethodTypeInfo methodType = new ConstantMethodTypeInfo(
                AbstractConstantPool.CONSTANT_METHODTYPE_INFO);
        methodType.setDescriptorIndex(new U2(1));
        pool.add(methodType);
        int methodTypeIndex = pool.size();

        pool.add(new Utf8Info("value"));
        int nameIndex = pool.size();
        pool.add(new Utf8Info("Ljava/lang/String;"));
        int descIndex = pool.size();
        pool.add(new ConstantNameAndTypeInfo(new U2(nameIndex), new U2(descIndex)));
        int natIndex = pool.size();
        ConstantDynamicInfo condy = new ConstantDynamicInfo(AbstractConstantPool.CONSTANT_DYNAMIC_INFO);
        condy.setNameAndTypeIndex(new U2(natIndex));
        pool.add(condy);
        int condyIndex = pool.size();

        Method constantTypeOf = FrameComputer.class.getDeclaredMethod("constantTypeOf", int.class, int.class);
        constantTypeOf.setAccessible(true);
        VerificationType cls = (VerificationType) constantTypeOf.invoke(computer, classIndex, 0);
        VerificationType mh = (VerificationType) constantTypeOf.invoke(computer, handleIndex, 0);
        VerificationType mt = (VerificationType) constantTypeOf.invoke(computer, methodTypeIndex, 0);
        VerificationType dy = (VerificationType) constantTypeOf.invoke(computer, condyIndex, 0);

        assertEquals(VerificationType.OBJECT, cls.getTag());
        assertEquals(classIndex, cls.getValue());
        assertEquals(handleClassIndex, mh.getValue());
        assertEquals(typeClassIndex, mt.getValue());
        assertEquals("java/lang/String",
                new ConstantPoolHelper(pool).classInternalName(dy.getValue()));
    }
}
