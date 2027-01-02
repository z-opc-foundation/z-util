package com.zifang.util.db.plugin;

import java.lang.reflect.InvocationHandler;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.List;

/**
 * 插件代理包装：按 @Intercepts/@Signature 匹配后织入拦截器。
 */
public final class Plugin implements InvocationHandler {

    private final Object target;
    private final Interceptor interceptor;

    private Plugin(Object target, Interceptor interceptor) {
        this.target = target;
        this.interceptor = interceptor;
    }

    public static Object wrap(Object target, Interceptor interceptor) {
        if (target == null || interceptor == null) return target;
        Intercepts intercepts = interceptor.getClass().getAnnotation(Intercepts.class);
        if (intercepts == null) return target;
        boolean matched = false;
        for (Signature sig : intercepts.value()) {
            if (sig.type().isAssignableFrom(target.getClass())) {
                matched = true;
                break;
            }
        }
        if (!matched) {
            // 目标可能是别的插件包出来的代理，检查其接口
            for (Class<?> iface : target.getClass().getInterfaces()) {
                for (Signature sig : intercepts.value()) {
                    if (sig.type().isAssignableFrom(iface)) {
                        matched = true;
                        break;
                    }
                }
            }
        }
        if (!matched) return target;
        List<Class<?>> interfaces = new ArrayList<>();
        collectInterfaces(target.getClass(), interfaces);
        return Proxy.newProxyInstance(target.getClass().getClassLoader(),
                interfaces.toArray(new Class<?>[0]), new Plugin(target, interceptor));
    }

    private static void collectInterfaces(Class<?> type, List<Class<?>> out) {
        Class<?> c = type;
        while (c != null && c != Object.class) {
            for (Class<?> iface : c.getInterfaces()) {
                if (!out.contains(iface)) out.add(iface);
            }
            c = c.getSuperclass();
        }
        if (out.isEmpty()) {
            // 目标若本身是代理类，取其接口
            for (Class<?> iface : type.getInterfaces()) if (!out.contains(iface)) out.add(iface);
        }
    }

    @Override
    public Object invoke(Object proxy, Method method, Object[] args) throws Throwable {
        if (Object.class.equals(method.getDeclaringClass())) {
            try {
                return method.invoke(this, args);
            } catch (InvocationTargetException e) {
                throw e.getTargetException();
            }
        }
        Intercepts intercepts = interceptor.getClass().getAnnotation(Intercepts.class);
        if (intercepts != null) {
            for (Signature sig : intercepts.value()) {
                if (matches(sig, method)) {
                    return interceptor.intercept(new Invocation(target, method, args));
                }
            }
        }
        try {
            method.setAccessible(true);
            return method.invoke(target, args);
        } catch (InvocationTargetException e) {
            throw e.getTargetException();
        }
    }

    private static boolean matches(Signature sig, Method method) {
        if (!sig.method().equals(method.getName())) return false;
        if (sig.args().length != method.getParameterCount()) return false;
        Class<?>[] actual = method.getParameterTypes();
        for (int i = 0; i < actual.length; i++) {
            if (!sig.args()[i].isAssignableFrom(actual[i])) return false;
        }
        return true;
    }
}
