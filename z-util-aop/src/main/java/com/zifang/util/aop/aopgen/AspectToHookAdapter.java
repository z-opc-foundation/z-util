package com.zifang.util.aop.aopgen;

import com.zifang.util.aop.aspects.Aspect;

import java.lang.reflect.Method;

/**
 * 把既有的 {@link Aspect} 契约适配成 {@link MethodHook}，让 SourceProxyFactory 生成的
 * 字节码代理可以直接复用 aop 模块的切面定义，而不必每个 Aspect 都重写一遍钩子接口。
 * <p>
 * 返回值语义与 {@link com.zifang.util.aop.interceptor.JdkInterceptor} 完全一致：
 * <ul>
 *   <li>{@code before} 返回 {@code false}：拦截调用，目标方法不执行、{@code after} 不触发；</li>
 *   <li>{@code after} 返回 {@code false}：抑制目标方法返回值（引用类型返回 {@code null}）；</li>
 *   <li>{@code afterException}：仅通知，异常始终重抛。</li>
 * </ul>
 * 缺点：方法按 obj 形参数查找（EchoService 这类无重载目标够用；多版本目标需要
 * 拓展解析）。
 */
public class AspectToHookAdapter implements MethodHook {

    private final Aspect aspect;
    private final Object target;
    private Object[] currentArgs;

    public AspectToHookAdapter(Aspect aspect, Object target) {
        this.aspect = aspect;
        this.target = target;
    }

    @Override
    public boolean before(String method, Object[] args) {
        this.currentArgs = args;
        Method m = resolve(method, args);
        return aspect.before(target, m, args);
    }

    @Override
    public boolean after(String method, Object result) {
        Method m = resolve(method, currentArgs);
        Object[] args = currentArgs;
        this.currentArgs = null;
        return aspect.after(target, m, args, result);
    }

    @Override
    public boolean afterException(String method, Throwable t) {
        Method m = resolve(method, currentArgs);
        Object[] args = currentArgs;
        this.currentArgs = null;
        return aspect.afterException(target, m, args, t);
    }

    private Method resolve(String name, Object[] args) {
        int arity = args == null ? 0 : args.length;
        for (Method candidate : target.getClass().getDeclaredMethods()) {
            if (candidate.getName().equals(name) && candidate.getParameterCount() == arity) {
                return candidate;
            }
        }
        throw new IllegalStateException("无法为目标 " + target.getClass().getName()
                + " 解析 " + name + "/" + arity + "，多版本方法需要扩展解析");
    }
}
