package com.zifang.util.aop.aspects;

import java.lang.reflect.Method;

/**
 * 切面接口。
 * <p>
 * 统一契约（{@link com.zifang.util.aop.interceptor.JdkInterceptor} 与
 * {@link com.zifang.util.aop.aopgen.AspectToHookAdapter} 行为一致）：
 * <ul>
 *   <li>{@link #before}：{@code true} 继续执行目标方法；{@code false} 拦截调用，
 *       目标方法不执行、{@code after} 不触发（引用类型返回 {@code null}，基本类型返回零值）。</li>
 *   <li>{@link #after}：{@code true} 放行目标方法返回值；{@code false} 抑制返回值。</li>
 *   <li>{@link #afterException}：异常路径回调，之后原始异常始终向调用方重抛，
 *       {@code after} 不触发；返回值保留扩展，当前不影响异常传播。</li>
 * </ul>
 */
public interface Aspect {

    /**
     * 目标方法执行前的操作
     *
     * @param target 目标对象
     * @param method 目标方法
     * @param args   参数
     * @return true 继续执行目标方法；false 拦截（不执行目标方法与 after）
     */
    boolean before(Object target, Method method, Object[] args);

    /**
     * 目标方法正常执行后的操作（异常路径不触发）
     *
     * @param target    目标对象
     * @param method    目标方法
     * @param args      参数
     * @param returnVal 目标方法执行返回值
     * @return true 放行返回值；false 抑制返回值（引用类型返回 null，基本类型返回零值）
     */
    boolean after(Object target, Method method, Object[] args, Object returnVal);

    /**
     * 目标方法抛出异常时的操作
     *
     * @param target 目标对象
     * @param method 目标方法
     * @param args   参数
     * @param e      异常
     * @return 保留扩展；当前实现始终重抛原异常，返回值不影响传播
     */
    boolean afterException(Object target, Method method, Object[] args, Throwable e);
}
