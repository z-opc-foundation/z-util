package com.zifang.util.aop.aopgen;

/**
 * 源码级代理的方法钩子契约：织入生成子类的每个可覆写方法前后。
 * <p>
 * 返回值语义与 {@link com.zifang.util.aop.aspects.Aspect} 保持一致：
 * <ul>
 *   <li>{@link #before}：{@code true} 继续执行目标方法；{@code false} 拦截，跳过目标方法且不触发 after
 *       （引用类型返回 {@code null}，基本类型返回零值）。</li>
 *   <li>{@link #after}：{@code true} 放行目标方法返回值；{@code false} 抑制返回值
 *       （引用类型返回 {@code null}，基本类型返回零值）。</li>
 *   <li>{@link #afterException}：仅做异常通知，目标方法异常始终向调用方重抛。</li>
 * </ul>
 */
public interface MethodHook {

    boolean before(String method, Object[] args);

    boolean after(String method, Object result);

    /**
     * 在 {@link #after} 放行后决定最终返回值：默认原样返回；需要改写返回值的钩子可覆写。
     */
    default Object afterResult(String method, Object result) {
        return result;
    }

    /**
     * 目标方法抛异常时的回调（默认 no-op，向后兼容）；返回值保留扩展，当前不影响异常传播。
     */
    default boolean afterException(String method, Throwable t) {
        return true;
    }
}
