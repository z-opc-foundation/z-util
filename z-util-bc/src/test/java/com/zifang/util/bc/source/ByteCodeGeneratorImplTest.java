package com.zifang.util.bc.source;

import com.zifang.util.bc.bytecode.model.ClassFile;
import com.zifang.util.bc.bytecode.resolver.ByteCodeResolver;
import com.zifang.util.bc.compile.MapClassLoader;
import com.zifang.util.bc.source.generator.ByteCodeGeneratorImpl;
import com.zifang.util.bc.source.generator.info.ClassInfo;
import com.zifang.util.bc.source.generator.info.FieldInfo;
import com.zifang.util.bc.source.generator.info.MethodInfo;
import com.zifang.util.bc.source.generator.info.MethodParameterPair;
import com.zifang.util.bc.source.parser.ByteCodeParserImpl;
import org.junit.jupiter.api.Test;

import java.io.ByteArrayInputStream;
import java.lang.reflect.Modifier;
import java.util.Collections;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/**
 * ByteCodeGeneratorImpl 测试
 */

/**
 * ByteCodeGeneratorImplTest类。
 */
public class ByteCodeGeneratorImplTest {

    @Test
    /**
     * testGenerateNullClassInfo方法。
     */
    public void testGenerateNullClassInfo() {
        IllegalArgumentException ex = assertThrows(IllegalArgumentException.class, () -> {
        ByteCodeGeneratorImpl generator = new ByteCodeGeneratorImpl();
        generator.generate(null);
        });
    }

    @Test
    /**
     * 从 ClassInfo 生成可加载、可回读的字节码。
     */
    public void testGenerateProducesValidClassBytes() throws Exception {
        ClassInfo classInfo = new ClassInfo();
        classInfo.setSimpleClassName("GeneratedSample");
        classInfo.setPackageName("generated.fixture");
        classInfo.setModifiers(Modifier.PUBLIC);
        classInfo.setInterfaceType(false);

        FieldInfo field = new FieldInfo("java.lang.String", "name",
                new int[]{Modifier.PRIVATE}, "\"init\"");
        classInfo.setFields(List.of(field));

        MethodInfo getter = new MethodInfo();
        getter.setMethodName("getName");
        getter.setReturnType("java.lang.String");
        getter.setModifier(Modifier.PUBLIC);
        getter.setStatements(List.of("return this.name;"));
        classInfo.setMethods(List.of(getter));

        MethodInfo add = new MethodInfo();
        add.setMethodName("add");
        add.setReturnType("int");
        add.setModifier(Modifier.PUBLIC);
        MethodParameterPair a = new MethodParameterPair();
        a.setParamType("int");
        a.setParamName("a");
        MethodParameterPair b = new MethodParameterPair();
        b.setParamType("int");
        b.setParamName("b");
        add.setMethodParameterPairs(List.of(a, b));
        add.setStatements(List.of("return a + b;"));
        classInfo.setMethods(List.of(getter, add));

        byte[] bytes = new ByteCodeGeneratorImpl().generate(classInfo);
        assertEquals(0xCA, bytes[0] & 0xFF);
        assertEquals(0xFE, bytes[1] & 0xFF);
        assertEquals(0xBA, bytes[2] & 0xFF);
        assertEquals(0xBE, bytes[3] & 0xFF);

        ClassFile parsed = ByteCodeResolver.parseFromStream(new ByteArrayInputStream(bytes));
        assertEquals("generated/fixture/GeneratedSample", parsed.getClassName());
        assertNotNull(parsed.findMethod("getName", "()Ljava/lang/String;"));
        assertNotNull(parsed.findMethod("add", "(II)I"));
        assertEquals("name", parsed.findField("name").getName());

        ClassInfo reparsed = new ByteCodeParserImpl().parse(bytes);
        assertEquals("GeneratedSample", reparsed.getSimpleClassName());
        assertEquals(3, reparsed.getMethods().size());
        assertTrue(reparsed.getMethods().stream().anyMatch(m -> "<init>".equals(m.getMethodName())));

        Class<?> loaded = new MapClassLoader(
                Collections.singletonMap("generated.fixture.GeneratedSample", bytes))
                .loadClass("generated.fixture.GeneratedSample");
        Object instance = loaded.getDeclaredConstructor().newInstance();
        assertEquals("init", loaded.getMethod("getName").invoke(instance));
        assertEquals(5, loaded.getMethod("add", int.class, int.class).invoke(instance, 2, 3));
    }

    @Test
    public void testGenerateRoundTripParsedProjectClass() {
        ClassInfo info = new ByteCodeParserImpl().parse(
                com.zifang.util.bc.source.generator.info.MethodParameterPair.class);
        byte[] bytes = new ByteCodeGeneratorImpl().generate(info);
        ClassFile parsed = ByteCodeResolver.parseFromStream(new ByteArrayInputStream(bytes));
        assertEquals("com/zifang/util/bc/source/generator/info/MethodParameterPair",
                parsed.getClassName());
        assertNotNull(parsed.findMethod("getParamType", "()Ljava/lang/String;"));
        assertNotNull(parsed.findField("paramType"));
    }
}