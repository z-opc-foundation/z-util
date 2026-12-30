package com.zifang.util.aop.aopgen;

import org.junit.jupiter.api.Test;

import java.util.Arrays;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 源码级 AOP 代理端到端：织入 → 编译 → 定义 → 执行。
 */
public class SourceProxyFactoryTest {

    @Test
    public void proxyInterceptsBusinessMethodsAndKeepsSemantics() {
        RecordingHook hook = new RecordingHook();
        EchoService proxy = SourceProxyFactory.proxy(new EchoService(), hook);

        assertTrue( proxy instanceof EchoService, "代理应为目标类型");

        assertEquals("echo:hi", proxy.echo("hi"));
        assertEquals(3, proxy.len("abc"));
        proxy.run();

        List<String> expected = Arrays.asList(
                "before:echo:[hi]", "after:echo:echo:hi",
                "before:len:[abc]", "after:len:3",
                "before:run:[]", "after:run:null");
        assertEquals(expected, hook.events);
    }

    @Test
    public void finalAndStaticMethodsStayUnhooked() {
        RecordingHook hook = new RecordingHook();
        EchoService proxy = SourceProxyFactory.proxy(new EchoService(), hook);

        // final / static 不可覆写，走继承，钩子不应出现
        assertEquals("stable", proxy.stable());
        assertEquals("stat", EchoService.stat());
        for (String e : hook.events) {
            assertFalse(e.startsWith("before:stable"));
            assertFalse(e.startsWith("before:stat"));
        }
        assertTrue(hook.events.isEmpty());
    }

    @Test
    public void generatedSourceIsHumanReadable() {
        String source = SourceProxyFactory.buildSource(EchoService.class, "EchoService$SourceProxy1");
        assertTrue(source.contains("public class EchoService$SourceProxy1 extends com.zifang.util.aop.aopgen.EchoService"));
        assertTrue(source.contains("public java.lang.String echo(java.lang.String p0)"));
        assertTrue(source.contains("if (!hook.before(\"echo\", new Object[]{p0})) {"));
        assertTrue(source.contains("if (hook.after(\"echo\", r)) {"));
        assertTrue(source.contains("hook.after(\"run\", null);"));
        assertFalse(source.contains("stable("));
    }

    @Test
    public void beforeFalseSkipsTargetAndAfter() {
        RecordingHook hook = new RecordingHook();
        hook.beforeResult = false;
        EchoService proxy = SourceProxyFactory.proxy(new EchoService(), hook);

        assertNull(proxy.echo("hi"));
        assertEquals(0, proxy.len("abc"));
        proxy.run();

        List<String> expected = Arrays.asList(
                "before:echo:[hi]",
                "before:len:[abc]",
                "before:run:[]");
        assertEquals(expected, hook.events);
    }

    @Test
    public void afterFalseSuppressesReturnValue() {
        RecordingHook hook = new RecordingHook();
        hook.afterResult = false;
        EchoService proxy = SourceProxyFactory.proxy(new EchoService(), hook);

        assertNull(proxy.echo("hi"));
        assertEquals(0, proxy.len("abc"));
        // void 方法仍执行目标方法，after 的返回值无返回值可抑制
        proxy.run();

        List<String> expected = Arrays.asList(
                "before:echo:[hi]", "after:echo:echo:hi",
                "before:len:[abc]", "after:len:3",
                "before:run:[]", "after:run:null");
        assertEquals(expected, hook.events);
    }
}
