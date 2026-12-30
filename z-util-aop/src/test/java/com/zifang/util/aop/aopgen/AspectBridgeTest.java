package com.zifang.util.aop.aopgen;

import org.junit.jupiter.api.Test;

import java.util.Arrays;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 把既有的 {@link com.zifang.util.aop.aspects.Aspect} 抽象接上
 * SourceProxyFactory 的字节码代理链路——端到端验证 "aop 模块的切面可以直接复用
 * 我们造的字节码代理"，并钉住 before/after 布尔返回值语义。
 */
public class AspectBridgeTest {

    @Test
    public void realAspectFiresOnEveryInvocation() {
        EchoService target = new EchoService();
        CountingAspect aspect = new CountingAspect();
        EchoService proxy = SourceProxyFactory.proxy(target, new AspectToHookAdapter(aspect, target));

        assertNotNull(proxy);
        assertTrue(proxy instanceof EchoService, "代理应能转型回目标类型");

        assertEquals("echo:hi", proxy.echo("hi"));
        assertEquals(3, proxy.len("abc"));
        proxy.run();

        assertEquals(Arrays.asList("echo", "len", "run"), aspect.beforeLog);
        assertEquals(Arrays.asList("echo=echo:hi", "len=3", "run=null"), aspect.afterLog);
        assertEquals(0, aspect.afterExceptionLog.size());
    }

    @Test
    public void beforeFalseBlocksTargetAndAfter() {
        CountingAspect aspect = new CountingAspect();
        EchoService target = new EchoService();
        EchoService proxy = SourceProxyFactory.proxy(target, new AspectToHookAdapter(aspect, target) {
            @Override
            public boolean before(String method, Object[] args) {
                super.before(method, args);
                return false;
            }
        });

        org.junit.jupiter.api.Assertions.assertNull(proxy.echo("hi"));
        assertEquals(0, proxy.len("abc"));
        assertEquals(java.util.Arrays.asList("echo", "len"), aspect.beforeLog);
        assertEquals(0, aspect.afterLog.size());
        assertEquals(0, aspect.afterExceptionLog.size());
    }

    @Test
    public void afterFalseSuppressesTargetResult() {
        CountingAspect aspect = new CountingAspect();
        EchoService target = new EchoService();
        EchoService proxy = SourceProxyFactory.proxy(target, new AspectToHookAdapter(aspect, target) {
            @Override
            public boolean after(String method, Object result) {
                super.after(method, result);
                return false;
            }
        });

        org.junit.jupiter.api.Assertions.assertNull(proxy.echo("hi"));
        assertEquals(0, proxy.len("abc"));
        proxy.run();
        assertEquals(java.util.Arrays.asList("echo", "len", "run"), aspect.beforeLog);
        assertEquals(java.util.Arrays.asList("echo=echo:hi", "len=3", "run=null"), aspect.afterLog);
    }

    @Test
    public void bridgePropagatesExceptionAndFiresAfterException() {
        CountingAspect aspect = new CountingAspect();
        EchoService proxy = SourceProxyFactory.proxy(new EchoService(), new AspectToHookAdapter(aspect, new EchoService()));
        try {
            proxy.explode();
            throw new AssertionError("期望 explode 抛 IllegalStateException");
        } catch (IllegalStateException expected) {
            assertEquals("boom", expected.getMessage());
        }
        // 异常路径：before + afterException 触发，after 不触发
        assertEquals(java.util.Arrays.asList("explode"), aspect.beforeLog);
        assertEquals(0, aspect.afterLog.size());
        assertEquals(java.util.Arrays.asList("explode:boom"), aspect.afterExceptionLog);
    }
}