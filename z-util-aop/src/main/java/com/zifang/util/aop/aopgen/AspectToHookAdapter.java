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

    protected final Aspect aspect;
    private final Object target;
    /**
     * 每线程参数栈：同一适配器单例可并发/嵌套调用，不能共享可变参数字段。
     */
    private final ThreadLocal<java.util.Deque<Object[]>> argsStack =
            ThreadLocal.withInitial(java.util.ArrayDeque::new);

    public AspectToHookAdapter(Aspect aspect, Object target) {
        this.aspect = aspect;
        this.target = target;
    }

    @Override
    public boolean before(String method, Object[] args) {
        Method m = resolve(method, args);
        boolean proceed = aspect.before(target, m, args);
        if (proceed) {
            argsStack.get().push(args == null ? new Object[0] : args);
        }
        return proceed;
    }

    @Override
    public boolean after(String method, Object result) {
        Object[] args = popArgs();
        Method m = resolve(method, args);
        return aspect.after(target, m, args, result);
    }

    @Override
    public boolean afterException(String method, Throwable t) {
        Object[] args = popArgs();
        Method m = resolve(method, args);
        return aspect.afterException(target, m, args, t);
    }

    private Object[] popArgs() {
        java.util.Deque<Object[]> stack = argsStack.get();
        if (stack.isEmpty()) {
            return null;
        }
        Object[] args = stack.pop();
        if (stack.isEmpty()) {
            argsStack.remove();
        }
        return args;
    }

    private Method resolve(String name, Object[] args) {
        int arity = args == null ? 0 : args.length;
        Method found = findMethod(target.getClass(), name, args, arity);
        if (found != null) {
            return found;
        }
        throw new IllegalStateException("无法为目标 " + target.getClass().getName()
                + " 解析 " + name + "/" + arity + "，多版本方法需要扩展解析");
    }

    private static Method findMethod(Class<?> clazz, String name, Object[] args, int arity) {
        for (Method candidate : clazz.getDeclaredMethods()) {
            if (candidate.getName().equals(name) && candidate.getParameterCount() == arity
                    && matches(candidate.getParameterTypes(), args)) {
                return candidate;
            }
        }
        for (Class<?> iface : clazz.getInterfaces()) {
            Method m = findMethod(iface, name, args, arity);
            if (m != null) {
                return m;
            }
        }
        Class<?> parent = clazz.getSuperclass();
        return parent == null ? null : findMethod(parent, name, args, arity);
    }

    private static boolean matches(Class<?>[] types, Object[] args) {
        if (args == null) {
            return types.length == 0;
        }
        for (int i = 0; i < types.length; i++) {
            Object arg = args[i];
            if (arg == null) {
                if (types[i].isPrimitive()) {
                    return false;
                }
            } else if (types[i].isPrimitive()) {
                if (!boxed(types[i]).isInstance(arg)) {
                    return false;
                }
            } else if (!types[i].isInstance(arg)) {
                return false;
            }
        }
        return true;
    }

    private static Class<?> boxed(Class<?> primitive) {
        if (primitive == int.class) return Integer.class;
        if (primitive == long.class) return Long.class;
        if (primitive == boolean.class) return Boolean.class;
        if (primitive == double.class) return Double.class;
        if (primitive == float.class) return Float.class;
        if (primitive == short.class) return Short.class;
        if (primitive == byte.class) return Byte.class;
        if (primitive == char.class) return Character.class;
        return primitive;
    }
}
