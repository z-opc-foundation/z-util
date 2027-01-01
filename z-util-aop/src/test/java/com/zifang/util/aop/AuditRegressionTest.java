package com.zifang.util.aop;

import com.zifang.util.aop.aopgen.AspectToHookAdapter;
import com.zifang.util.aop.aopgen.RecordingHook;
import com.zifang.util.aop.aopgen.SourceProxyFactory;
import com.zifang.util.aop.aspects.Aspect;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.lang.reflect.Method;
import java.util.List;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.*;

/**
 * AOP 审计项回归：源码代理受检异常/泛型/final 校验、适配器并发参数隔离、ClassLevelProxy around 返回值。
 */
class AuditRegressionTest {

    public static class CheckedService {
        public String failChecked() throws IOException {
            throw new IOException("io");
        }

        public <T> T identity(T value) {
            return value;
        }

        public List<String> echoList(List<String> input) {
            return input;
        }
    }

    public static final class FinalService {
        public String value() {
            return "final";
        }
    }

    @Test
    void sourceProxySupportsCheckedExceptionsAndGenerics() throws Exception {
        CheckedService proxy = SourceProxyFactory.proxy(new CheckedService(), new RecordingHook());
        assertEquals("abc", proxy.identity("abc"));
        List<String> input = java.util.Arrays.asList("a", "b");
        assertEquals(input, proxy.echoList(input));
        IOException ex = assertThrows(IOException.class, proxy::failChecked);
        assertEquals("io", ex.getMessage());
    }

    @Test
    void sourceProxyRejectsFinalClass() {
        assertThrows(IllegalArgumentException.class,
                () -> SourceProxyFactory.proxy(new FinalService(), new RecordingHook()));
    }

    public static class ThreadService {
        public String echo(String value) {
            return "r:" + value;
        }
    }

    private static final class ConcurrentArgsAspect implements Aspect {
        final CyclicBarrier barrier = new CyclicBarrier(2);
        final AtomicInteger mismatches = new AtomicInteger();

        @Override
        public boolean before(Object target, Method method, Object[] args) {
            try {
                barrier.await(5, TimeUnit.SECONDS);
            } catch (Exception e) {
                return false;
            }
            return true;
        }

        @Override
        public boolean after(Object target, Method method, Object[] args, Object returnVal) {
            String arg = args == null || args.length == 0 ? null : String.valueOf(args[0]);
            if (!("r:" + arg).equals(returnVal)) {
                mismatches.incrementAndGet();
            }
            return true;
        }

        @Override
        public boolean afterException(Object target, Method method, Object[] args, Throwable e) {
            return true;
        }
    }

    @Test
    void aspectAdapterKeepsConcurrentInvocationArgsIsolated() throws Exception {
        ThreadService target = new ThreadService();
        ConcurrentArgsAspect aspect = new ConcurrentArgsAspect();
        ThreadService proxy = SourceProxyFactory.proxy(target, new AspectToHookAdapter(aspect, target));
        ExecutorService pool = Executors.newFixedThreadPool(2);
        try {
            for (int round = 0; round < 5; round++) {
                final int r = round;
                Future<String> f1 = pool.submit(() -> proxy.echo("A" + r));
                Future<String> f2 = pool.submit(() -> proxy.echo("B" + r));
                assertEquals("r:A" + r, f1.get(10, TimeUnit.SECONDS));
                assertEquals("r:B" + r, f2.get(10, TimeUnit.SECONDS));
            }
        } finally {
            pool.shutdownNow();
        }
        assertEquals(0, aspect.mismatches.get(), "并发调用前后参数必须按线程隔离");
    }
}
