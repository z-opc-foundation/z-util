package com.zifang.util.aop.aspects;

import java.lang.reflect.Method;
import java.util.logging.Level;
import java.util.logging.Logger;

/**
 * 时间监听器：记录目标方法执行耗时。
 */
public class TimeRecordAspect implements Aspect {

    private static final Logger LOGGER = Logger.getLogger(TimeRecordAspect.class.getName());
    private final ThreadLocal<Long> startNanos = new ThreadLocal<>();

    @Override
    public boolean before(Object target, Method method, Object[] args) {
        startNanos.set(System.nanoTime());
        return true;
    }

    @Override
    public boolean after(Object target, Method method, Object[] args, Object returnVal) {
        logElapsed(target, method);
        return true;
    }

    @Override
    public boolean afterException(Object target, Method method, Object[] args, Throwable e) {
        logElapsed(target, method);
        return true;
    }

    private void logElapsed(Object target, Method method) {
        Long start = startNanos.get();
        startNanos.remove();
        if (start == null || method == null) {
            return;
        }
        long costNanos = System.nanoTime() - start;
        String targetName = target == null ? "null" : target.getClass().getName();
        LOGGER.log(Level.FINE, () -> targetName + "#" + method.getName() + " took " + costNanos + " ns");
    }
}
