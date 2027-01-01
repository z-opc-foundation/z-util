package com.zifang.util.aop.proxy;

import com.zifang.util.aop.proxy.ProxyUtil;
import com.zifang.util.aop.aspects.Aspect;
import com.zifang.util.aop.interceptor.JdkInterceptor;

/**
 * JDK实现的切面代理
 */
public class JdkProxyFactory extends ProxyFactory {
    private static final long serialVersionUID = 1L;

    @Override
    @SuppressWarnings("unchecked")
    /**
     * proxy方法。
     *      * @param target T类型参数
     * @param aspect Aspect类型参数
     * @return <T> T类型返回值
     */
    public <T> T proxy(T target, Aspect aspect) {
        java.util.LinkedHashSet<Class<?>> interfaces = new java.util.LinkedHashSet<>();
        collectInterfaces(target.getClass(), interfaces);
        if (interfaces.isEmpty()) {
            throw new IllegalArgumentException(
                    "target must implement at least one interface (JDK Proxy limit): " + target.getClass());
        }
        return (T) ProxyUtil.newProxyInstance(//
                target.getClass().getClassLoader(), //
                new JdkInterceptor(target, aspect), //
                interfaces.toArray(new Class<?>[0]));
    }

    private static void collectInterfaces(Class<?> clazz, java.util.Set<Class<?>> out) {
        while (clazz != null) {
            for (Class<?> iface : clazz.getInterfaces()) {
                addInterfaceTree(iface, out);
            }
            clazz = clazz.getSuperclass();
        }
    }

    private static void addInterfaceTree(Class<?> iface, java.util.Set<Class<?>> out) {
        if (!out.add(iface)) {
            return;
        }
        for (Class<?> parent : iface.getInterfaces()) {
            addInterfaceTree(parent, out);
        }
    }
}
