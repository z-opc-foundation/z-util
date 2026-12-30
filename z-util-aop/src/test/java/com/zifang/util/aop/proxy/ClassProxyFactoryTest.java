package com.zifang.util.aop.proxy;

import com.zifang.util.aop.aspects.Aspect;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Method;
import static org.junit.jupiter.api.Assertions.*;


/**
 * ClassProxyFactoryTest：自研子类代理（SourceProxyFactory 内存编译链路）的行为面，
 * 覆盖旧 CglibInterceptorTest 仍适用的场景。
 * <p>
 * 返回值语义与 JDK 拦截器统一：before=false 拦截调用（目标方法与 after 均不触发），
 * after=false 抑制返回值（引用类型返回 null，基本类型返回零值），异常始终重抛。
 */
public class ClassProxyFactoryTest {

    @Test
    /**
     * 正常路径：before/after 依次触发，返回值原样透传。
     */
    public void testProxyBeforeAfterCalled() {
        TestTarget target = new TestTarget();
        RecordingAspect aspect = new RecordingAspect();

        TestTarget proxy = new ClassProxyFactory().proxy(target, aspect);

        assertEquals("Hello", proxy.sayHello());
        assertTrue(aspect.beforeCalled);
        assertTrue(aspect.afterCalled);
        assertFalse(aspect.exceptionCalled);
    }

    @Test
    /**
     * 异常路径：afterException 触发、after 不触发，原始异常向调用方重抛。
     */
    public void testProxyAfterExceptionCalledAndRethrown() {
        TestTarget target = new TestTarget();
        RecordingAspect aspect = new RecordingAspect();

        TestTarget proxy = new ClassProxyFactory().proxy(target, aspect);

        RuntimeException thrown = assertThrows(RuntimeException.class, proxy::throwException);
        assertEquals("test", thrown.getMessage());
        assertTrue(aspect.beforeCalled);
        assertTrue(aspect.exceptionCalled);
        assertFalse(aspect.afterCalled);
    }

    @Test
    /**
     * 参数透传：切面拿到与方法实参一致的 Object[]。
     */
    public void testProxyPassesArgsThrough() {
        TestTarget target = new TestTarget();
        RecordingAspect aspect = new RecordingAspect();

        TestTarget proxy = new ClassProxyFactory().proxy(target, aspect);

        assertEquals("hi, z-util", proxy.greet("z-util"));
        assertArrayEquals(new Object[]{"z-util"}, aspect.lastArgs);
    }

    @Test
    /**
     * before 返回 false：目标方法不执行、after 不触发，引用类型返回 null。
     */
    public void testBeforeFalseBlocksInvocation() {
        TestTarget target = new TestTarget();
        RecordingAspect aspect = new RecordingAspect();
        aspect.beforeResult = false;

        TestTarget proxy = new ClassProxyFactory().proxy(target, aspect);

        assertNull(proxy.sayHello());
        assertEquals(0, proxy.count());
        assertTrue(aspect.beforeCalled);
        assertFalse(aspect.afterCalled);
        assertFalse(aspect.exceptionCalled);
    }

    @Test
    /**
     * after 返回 false：目标方法正常执行，但返回值被抑制（String -> null，int -> 0）。
     */
    public void testAfterFalseSuppressesResult() {
        TestTarget target = new TestTarget();
        RecordingAspect aspect = new RecordingAspect();
        aspect.afterResult = false;

        TestTarget proxy = new ClassProxyFactory().proxy(target, aspect);

        assertNull(proxy.sayHello());
        assertEquals(0, proxy.count());
        assertTrue(aspect.beforeCalled);
        assertTrue(aspect.afterCalled);
        assertFalse(aspect.exceptionCalled);
    }

    // --- Test Fixtures ---

    public static class TestTarget {
        public String sayHello() {
            return "Hello";
        }

        public String greet(String who) {
            return "hi, " + who;
        }

        public void throwException() {
            throw new RuntimeException("test");
        }

        public int count() {
            return 7;
        }
    }

    public static class RecordingAspect implements Aspect {
        private boolean beforeCalled = false;
        private boolean afterCalled = false;
        private boolean exceptionCalled = false;
        private Object[] lastArgs;
        private boolean beforeResult = true;
        private boolean afterResult = true;

        @Override
        public boolean before(Object target, Method method, Object[] args) {
            beforeCalled = true;
            lastArgs = args;
            return beforeResult;
        }

        @Override
        public boolean after(Object target, Method method, Object[] args, Object returnVal) {
            afterCalled = true;
            return afterResult;
        }

        @Override
        public boolean afterException(Object target, Method method, Object[] args, Throwable e) {
            exceptionCalled = true;
            return true;
        }
    }
}
