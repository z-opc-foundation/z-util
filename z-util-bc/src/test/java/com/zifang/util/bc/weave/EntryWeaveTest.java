package com.zifang.util.bc.weave;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.io.InputStream;
import java.util.Collections;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 自研字节级织入端到端：读既有 class → 织入入口钩子 → 定义 → 执行。
 * 覆盖普通方法、final、tableswitch、lookupswitch、try/catch、循环回边。
 */
public class EntryWeaveTest {

    private byte[] wovenBytes;

    @BeforeEach
    public void weaveEchoService() throws Exception {
        byte[] original;
        try (InputStream is = EchoService.class.getResourceAsStream("EchoService.class")) {
            assertTrue( is != null, "EchoService.class 资源未找到");
            original = readAll(is);
        }
        wovenBytes = EntryWeaver.weave(original, WeaveRecorder.class, "record");
        WeaveRecorder.clear();
    }

    private static String wovenClass() {
        // ByteCodeResolver 写入的 owner 是 class 内部名（斜杠分隔），与 Class#getName 的
        // 外部形式不同；测试断言必须按同一口径才能钉住织入是否真的发生。
        return EchoService.class.getName().replace('.', '/');
    }

    @Test
    public void wovenClassExecutesWithEntryHooks() throws Exception {
        ClassLoader childFirst = new ChildFirstClassLoader(
                Collections.singletonMap(EchoService.class.getName(), wovenBytes),
                getClass().getClassLoader());
        Class<?> woven = childFirst.loadClass(EchoService.class.getName());
        Object instance = woven.getDeclaredConstructor().newInstance();

        // 业务语义不变
        assertEquals("echo:hi", woven.getMethod("echo", String.class).invoke(instance, "hi"));
        assertEquals(3, woven.getMethod("len", String.class).invoke(instance, "abc"));

        // 入口钩子已记录（不含构造器）
        assertTrue(WeaveRecorder.ENTRIES.contains(wovenClass() + "#echo"));
        assertTrue(WeaveRecorder.ENTRIES.contains(wovenClass() + "#len"));
        for (String entry : WeaveRecorder.ENTRIES) {
            assertFalse( entry.contains("#<init>"), "构造器不应织入: " + entry);
        }
    }

    @Test
    public void finalMethodIsWeavableAtByteLevel() throws Exception {
        // final 方法在字节级照样可以织入口（源码级代理织不进，这正是两条路线的分界）
        ClassLoader childFirst = new ChildFirstClassLoader(
                Collections.singletonMap(EchoService.class.getName(), wovenBytes),
                getClass().getClassLoader());
        Class<?> woven = childFirst.loadClass(EchoService.class.getName());
        Object instance = woven.getDeclaredConstructor().newInstance();
        assertEquals("stable", woven.getMethod("stable").invoke(instance));
        assertTrue(WeaveRecorder.ENTRIES.contains(wovenClass() + "#stable"));
    }

    @Test
    public void switchAndExceptionAndLoopMethodsStayCorrect() throws Exception {
        // switch 的对齐 pad 头插后会重排，异常表与回边跳转要跟着平移：
        // 这些方法织入后必须语义不变且钩子齐全，是重排正确性的直接考验
        ClassLoader childFirst = new ChildFirstClassLoader(
                Collections.singletonMap(EchoService.class.getName(), wovenBytes),
                getClass().getClassLoader());
        Class<?> woven = childFirst.loadClass(EchoService.class.getName());
        Object instance = woven.getDeclaredConstructor().newInstance();

        assertEquals(30, woven.getMethod("grade", int.class).invoke(instance, 3));
        assertEquals(-1, woven.getMethod("grade", int.class).invoke(instance, 9));
        assertEquals(2, woven.getMethod("sparse", int.class).invoke(instance, 1000));
        assertEquals(0, woven.getMethod("sparse", int.class).invoke(instance, 42));
        assertEquals("npe", woven.getMethod("guarded", String.class).invoke(instance, (Object) null));
        assertEquals("ok:2", woven.getMethod("guarded", String.class).invoke(instance, "ab"));
        assertEquals(6, woven.getMethod("sum", int.class).invoke(instance, 4));

        assertTrue(WeaveRecorder.ENTRIES.contains(wovenClass() + "#grade"));
        assertTrue(WeaveRecorder.ENTRIES.contains(wovenClass() + "#sparse"));
        assertTrue(WeaveRecorder.ENTRIES.contains(wovenClass() + "#guarded"));
        assertTrue(WeaveRecorder.ENTRIES.contains(wovenClass() + "#sum"));
    }

    private static byte[] readAll(InputStream is) throws Exception {
        java.io.ByteArrayOutputStream bos = new java.io.ByteArrayOutputStream();
        byte[] buf = new byte[4096];
        int n;
        while ((n = is.read(buf)) != -1) {
            bos.write(buf, 0, n);
        }
        return bos.toByteArray();
    }
}
