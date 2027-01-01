package com.zifang.util.ioc.context;

import com.zifang.util.ioc.Injector;
import com.zifang.util.ioc.Module;
import com.zifang.util.ioc.annotation.Bean;
import com.zifang.util.ioc.annotation.Component;
import com.zifang.util.ioc.annotation.Configuration;
import com.zifang.util.ioc.binder.AbstractModule;
import com.zifang.util.ioc.binder.DefaultBinder;
import com.zifang.util.ioc.core.DefaultInjector;
import com.zifang.util.ioc.exception.NoSuchBeanException;
import com.zifang.util.ioc.exception.ProvisionException;
import com.zifang.util.ioc.metadata.BeanDefinition;
import com.zifang.util.ioc.metadata.BindingKey;
import com.zifang.util.ioc.metadata.Scope;

import jakarta.inject.Named;
import jakarta.inject.Provider;
import jakarta.inject.Singleton;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/**
 * IOC 容器上下文（向后兼容入口）。
 *
 * <p>内部委托给新的 {@link DefaultInjector}。
 * 新代码建议直接使用 {@link Injector#createInjector(Module...)}。
 *
 * <h3>使用模式：</h3>
 * <pre>{@code
 * ClassPathApplicationContext ctx = new ClassPathApplicationContext("com.example");
 * ctx.registerBeanClass(MyService.class);
 * ctx.init();
 * MyService svc = ctx.getBean(MyService.class);
 * ctx.close();
 * }</pre>
 */
public class ClassPathApplicationContext {

    private final String basePackage;
    private final List<Class<?>> pendingRegistrations = new java.util.concurrent.CopyOnWriteArrayList<>();
    private DefaultInjector injector;
    private volatile boolean initialized = false;

    public ClassPathApplicationContext(String basePackage) {
        this.basePackage = basePackage;
    }

    /**
     * 手动注册一个类（延迟到 {@link #init()} 时生效）。
     */
    public ClassPathApplicationContext registerBeanClass(Class<?> clazz) {
        pendingRegistrations.add(clazz);
        return this;
    }

    /**
     * 触发容器初始化。
     */
    public synchronized void init() {
        if (initialized) return;
        final ClassPathApplicationContext self = this;
        final Set<Class<?>> beanClasses = new LinkedHashSet<>(pendingRegistrations);
        beanClasses.addAll(scanComponents(basePackage));
        final DefaultInjector[] injectorRef = new DefaultInjector[1];
        Module registrationModule = new AbstractModule() {
            @SuppressWarnings({"unchecked", "rawtypes"})
            @Override
            protected void configure() {
                DefaultBinder defaultBinder = (DefaultBinder) binder();
                for (Class<?> clazz : beanClasses) {
                    String name = self.resolveBeanName(clazz);
                    Scope scope = self.detectScope(clazz);
                    BindingKey key = BindingKey.of((Class) clazz, name);
                    BeanDefinition bd = new BeanDefinition(
                            key,
                            clazz,
                            scope,
                            BeanDefinition.BindingType.COMPONENT,
                            clazz.isAnnotationPresent(Configuration.class),
                            null,
                            null,
                            null,
                            false);
                    defaultBinder.registerBinding(bd);
                }
                for (Class<?> clazz : beanClasses) {
                    for (Method method : clazz.getDeclaredMethods()) {
                        if (!method.isAnnotationPresent(Bean.class)) {
                            continue;
                        }
                        Class<?> returnType = method.getReturnType();
                        String beanName = self.resolveBeanMethodName(method);
                        Scope scope = method.isAnnotationPresent(Singleton.class)
                                ? Scope.SINGLETON : Scope.DEFAULT;
                        method.setAccessible(true);
                        final boolean singleton = scope == Scope.SINGLETON;
                        Provider<Object> provider = new Provider<Object>() {
                            private volatile Object cached;

                            @Override
                            public Object get() {
                                if (singleton && cached != null) {
                                    return cached;
                                }
                                synchronized (this) {
                                    if (singleton && cached != null) {
                                        return cached;
                                    }
                                    Object value = invokeBeanMethod();
                                    if (singleton) {
                                        cached = value;
                                    }
                                    return value;
                                }
                            }

                            private Object invokeBeanMethod() {
                                DefaultInjector current = injectorRef[0];
                                if (current == null) {
                                    throw new ProvisionException("@Bean 方法 " + method.getName()
                                            + " 不能在容器初始化完成前调用");
                                }
                                Object configBean = current.getInstance(clazz);
                                Class<?>[] paramTypes = method.getParameterTypes();
                                Object[] args = new Object[paramTypes.length];
                                for (int i = 0; i < paramTypes.length; i++) {
                                    args[i] = current.getInstance(paramTypes[i]);
                                }
                                try {
                                    return method.invoke(configBean, args);
                                } catch (java.lang.reflect.InvocationTargetException e) {
                                    Throwable cause = e.getCause() == null ? e : e.getCause();
                                    throw new ProvisionException("@Bean 方法 " + method.getName()
                                            + " 执行失败: " + cause.getMessage(), cause);
                                } catch (ReflectiveOperationException e) {
                                    throw new ProvisionException("@Bean 方法 " + method.getName()
                                            + " 无法调用: " + e.getMessage(), e);
                                }
                            }
                        };
                        BindingKey key = BindingKey.of((Class) returnType, beanName);
                        BeanDefinition bd = BeanDefinition.provider(key, provider, scope, false);
                        defaultBinder.registerBinding(bd);
                    }
                }
            }
        };
        injector = new DefaultInjector(registrationModule);
        injectorRef[0] = injector;
        initialized = true;
    }

    /**
     * 扫描 basePackage 下带 {@link Component} / {@link Configuration} 的具体类。
     */
    static Set<Class<?>> scanComponents(String basePackage) {
        Set<Class<?>> result = new LinkedHashSet<>();
        if (basePackage == null || basePackage.isBlank()) {
            return result;
        }
        String path = basePackage.replace('.', '/');
        ClassLoader cl = Thread.currentThread().getContextClassLoader();
        if (cl == null) {
            cl = ClassPathApplicationContext.class.getClassLoader();
        }
        try {
            java.util.Enumeration<java.net.URL> resources = cl.getResources(path);
            while (resources.hasMoreElements()) {
                java.net.URL url = resources.nextElement();
                if ("file".equals(url.getProtocol())) {
                    java.io.File dir = new java.io.File(url.toURI());
                    scanDir(dir, basePackage, cl, result);
                } else if ("jar".equals(url.getProtocol())) {
                    String spec = url.getPath();
                    int bang = spec.indexOf('!');
                    String jarPath = spec.substring(0, bang);
                    String prefix = spec.substring(bang + 2);
                    try (java.util.jar.JarFile jar = new java.util.jar.JarFile(
                            new java.io.File(java.net.URI.create(jarPath)))) {
                        java.util.Enumeration<java.util.jar.JarEntry> entries = jar.entries();
                        while (entries.hasMoreElements()) {
                            String name = entries.nextElement().getName();
                            if (name.startsWith(prefix) && name.endsWith(".class") && !name.contains("$")) {
                                tryLoadComponent(name.substring(0, name.length() - 6).replace('/', '.'), cl, result);
                            }
                        }
                    }
                }
            }
        } catch (Exception e) {
            throw new IllegalStateException("扫描 IOC 包失败: " + basePackage, e);
        }
        return result;
    }

    private static void scanDir(java.io.File dir, String pkg, ClassLoader cl, Set<Class<?>> result) {
        java.io.File[] files = dir.listFiles();
        if (files == null) {
            return;
        }
        for (java.io.File file : files) {
            if (file.isDirectory()) {
                scanDir(file, pkg + "." + file.getName(), cl, result);
            } else if (file.getName().endsWith(".class") && !file.getName().contains("$")) {
                String simple = file.getName().substring(0, file.getName().length() - 6);
                tryLoadComponent(pkg + "." + simple, cl, result);
            }
        }
    }

    private static void tryLoadComponent(String className, ClassLoader cl, Set<Class<?>> result) {
        try {
            Class<?> type = Class.forName(className, false, cl);
            if (type.isInterface() || type.isAnnotation() || type.isEnum()
                    || java.lang.reflect.Modifier.isAbstract(type.getModifiers())) {
                return;
            }
            if (type.isAnnotationPresent(Component.class) || type.isAnnotationPresent(Configuration.class)) {
                result.add(type);
            }
        } catch (Exception | LinkageError ignored) {
            // 扫描期加载失败的类（缺依赖等）不阻断容器启动
        }
    }

    /**
     * 解析 Bean 名称，优先级：
     * <ol>
     *   <li>{@link Named#value()}</li>
     *   <li>{@link Component#value()}</li>
     *   <li>类名首字母小写</li>
     * </ol>
     */
    String resolveBeanName(Class<?> clazz) {
        Named named = clazz.getAnnotation(Named.class);
        if (named != null && !named.value().isEmpty()) {
            return named.value();
        }
        Component comp = clazz.getAnnotation(Component.class);
        if (comp != null && !comp.value().isEmpty()) {
            return comp.value();
        }
        return toLowerFirst(clazz.getSimpleName());
    }

    String resolveBeanMethodName(Method m) {
        Named named = m.getAnnotation(Named.class);
        if (named != null && !named.value().isEmpty()) {
            return named.value();
        }
        Bean bean = m.getAnnotation(Bean.class);
        if (bean != null && !bean.value().isEmpty()) {
            return bean.value();
        }
        return m.getName();
    }

    /**
     * 检测作用域。
     */
    Scope detectScope(Class<?> clazz) {
        if (clazz.isAnnotationPresent(Singleton.class)) {
            return Scope.SINGLETON;
        }
        Component comp = clazz.getAnnotation(Component.class);
        if (comp != null && "prototype".equals(comp.scope())) {
            return Scope.PROTOTYPE;
        }
        return Scope.DEFAULT;
    }

    private String toLowerFirst(String s) {
        if (s == null || s.isEmpty()) return s;
        return Character.toLowerCase(s.charAt(0)) + s.substring(1);
    }

    /**
     * 获取 Bean 实例（按类型）。
     */
    public <T> T getBean(Class<T> type) {
        checkInit();
        return injector.getInstance(type);
    }

    /**
     * 获取 Bean 实例（按名称）。
     */
    @SuppressWarnings("unchecked")
    public <T> T getBean(String name) {
        checkInit();
        for (BeanDefinition bd : injector.getAllBeanDefinitions()) {
            BindingKey<?> key = bd.getKey();
            if (name.equals(key.getName())) {
                return (T) resolveByKey(key);
            }
            if (name.equals(toLowerFirst(bd.getBeanClass().getSimpleName()))) {
                return (T) resolveByKey(key);
            }
        }
        throw new NoSuchBeanException("No bean named: " + name);
    }

    private Object resolveByKey(BindingKey<?> key) {
        if (key.getQualifier() != null) {
            return injector.getInstance(key.getType(), key.getQualifier());
        }
        if (key.getName() != null && !key.getName().isEmpty()) {
            return injector.getInstance(key.getType(), key.getName());
        }
        return injector.getInstance(key.getType());
    }

    public boolean containsBean(String name) {
        if (!initialized) return false;
        for (BeanDefinition bd : injector.getAllBeanDefinitions()) {
            BindingKey<?> key = bd.getKey();
            if (name.equals(key.getName())) {
                return true;
            }
            if (name.equals(toLowerFirst(bd.getBeanClass().getSimpleName()))) {
                return true;
            }
        }
        return false;
    }

    public Collection<BeanDefinition> getAllBeanDefinitions() {
        return initialized ? injector.getAllBeanDefinitions() : java.util.Collections.emptyList();
    }

    /**
     * 关闭容器：调用所有 PreDestroy（逆序）。
     */
    public synchronized void close() {
        if (injector != null) {
            injector.close();
        }
        initialized = false;
    }

    private void checkInit() {
        if (!initialized) {
            throw new IllegalStateException("Container not initialized. Call init() first.");
        }
    }
}
