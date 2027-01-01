package com.zifang.util.core.pattern.ioc;

import java.io.File;
import java.lang.annotation.Annotation;
import java.lang.reflect.Constructor;
import java.lang.reflect.Modifier;
import java.net.URI;
import java.net.URL;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.Enumeration;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.BiConsumer;
import java.util.function.Function;
import java.util.jar.JarEntry;
import java.util.jar.JarFile;

/**
 * 包扫描 + 构造器注入的实例化器，供 {@link AnnotationContext} 与
 * {@link AnnotationConfigApplicationContext} 共用。
 */
final class ClassPathBeanScanner {

    private static final Set<String> COMPONENT_ANNOTATIONS =
            Set.of("Component", "Configuration", "Service", "Repository", "Controller");

    private ClassPathBeanScanner() {
    }

    static void scan(String basePackage,
                     Function<Class<?>, Object> existingLookup,
                     BiConsumer<Class<?>, Object> registrar) {
        if (basePackage == null || basePackage.isBlank()) {
            return;
        }
        Set<Class<?>> componentClasses = scanComponents(basePackage);
        Map<Class<?>, Object> created = new LinkedHashMap<>();
        for (Class<?> type : componentClasses) {
            instantiate(type, componentClasses, existingLookup, registrar, created,
                    new LinkedHashSet<>());
        }
    }

    private static Object instantiate(Class<?> type, Set<Class<?>> componentClasses,
                                      Function<Class<?>, Object> existingLookup,
                                      BiConsumer<Class<?>, Object> registrar,
                                      Map<Class<?>, Object> created,
                                      Set<Class<?>> inProgress) {
        Object existing = created.get(type);
        if (existing == null && existingLookup != null) {
            existing = existingLookup.apply(type);
        }
        if (existing != null) {
            return existing;
        }
        if (!inProgress.add(type)) {
            throw new IllegalStateException("Bean 构造循环依赖: " + type.getName());
        }
        try {
            Constructor<?> ctor = resolveConstructor(type);
            ctor.setAccessible(true);
            Class<?>[] paramTypes = ctor.getParameterTypes();
            Object[] args = new Object[paramTypes.length];
            for (int i = 0; i < paramTypes.length; i++) {
                args[i] = resolveDependency(paramTypes[i], componentClasses, existingLookup,
                        registrar, created, inProgress);
            }
            Object instance = ctor.newInstance(args);
            created.put(type, instance);
            if (registrar != null) {
                registrar.accept(type, instance);
            }
            return instance;
        } catch (ReflectiveOperationException e) {
            Throwable cause = e.getCause() == null ? e : e.getCause();
            throw new IllegalStateException("实例化 Bean 失败: " + type.getName()
                    + " (" + cause.getMessage() + ")", cause);
        } finally {
            inProgress.remove(type);
        }
    }

    private static Object resolveDependency(Class<?> paramType, Set<Class<?>> componentClasses,
                                            Function<Class<?>, Object> existingLookup,
                                            BiConsumer<Class<?>, Object> registrar,
                                            Map<Class<?>, Object> created,
                                            Set<Class<?>> inProgress) {
        Object direct = created.get(paramType);
        if (direct == null && existingLookup != null) {
            direct = existingLookup.apply(paramType);
        }
        if (direct != null) {
            return direct;
        }
        for (Object bean : created.values()) {
            if (paramType.isInstance(bean)) {
                return bean;
            }
        }
        List<Class<?>> candidates = new ArrayList<>();
        for (Class<?> candidate : componentClasses) {
            if (paramType.isAssignableFrom(candidate)) {
                candidates.add(candidate);
            }
        }
        candidates.sort(Comparator.comparing(Class::getName));
        for (Class<?> candidate : candidates) {
            return instantiate(candidate, componentClasses, existingLookup, registrar,
                    created, inProgress);
        }
        throw new IllegalStateException("无法解析构造器依赖: " + paramType.getName());
    }

    private static Constructor<?> resolveConstructor(Class<?> type) {
        Constructor<?>[] ctors = type.getDeclaredConstructors();
        Constructor<?> injected = null;
        Constructor<?> noArg = null;
        for (Constructor<?> ctor : ctors) {
            if (hasInjectAnnotation(ctor)) {
                injected = ctor;
            }
            if (ctor.getParameterCount() == 0) {
                noArg = ctor;
            }
        }
        if (injected != null) {
            return injected;
        }
        if (noArg != null) {
            return noArg;
        }
        if (ctors.length == 1) {
            return ctors[0];
        }
        throw new IllegalStateException("Bean 缺少可用构造器（需无参构造器或 @Inject）: " + type.getName());
    }

    private static boolean hasInjectAnnotation(Constructor<?> ctor) {
        for (Annotation annotation : ctor.getAnnotations()) {
            if ("Inject".equals(annotation.annotationType().getSimpleName())) {
                return true;
            }
        }
        return false;
    }

    private static boolean isComponent(Class<?> type) {
        for (Annotation annotation : type.getAnnotations()) {
            if (COMPONENT_ANNOTATIONS.contains(annotation.annotationType().getSimpleName())) {
                return true;
            }
        }
        return false;
    }

    static Set<Class<?>> scanComponents(String basePackage) {
        Set<Class<?>> result = new LinkedHashSet<>();
        String path = basePackage.replace('.', '/');
        ClassLoader cl = Thread.currentThread().getContextClassLoader();
        if (cl == null) {
            cl = ClassPathBeanScanner.class.getClassLoader();
        }
        try {
            Enumeration<URL> resources = cl.getResources(path);
            while (resources.hasMoreElements()) {
                URL url = resources.nextElement();
                if ("file".equals(url.getProtocol())) {
                    scanDir(new File(url.toURI()), basePackage, cl, result);
                } else if ("jar".equals(url.getProtocol())) {
                    String spec = url.getPath();
                    int bang = spec.indexOf('!');
                    if (bang < 0) {
                        continue;
                    }
                    String jarPath = spec.substring(0, bang);
                    String prefix = spec.substring(bang + 2);
                    try (JarFile jar = new JarFile(new File(URI.create(jarPath)))) {
                        Enumeration<JarEntry> entries = jar.entries();
                        while (entries.hasMoreElements()) {
                            String name = entries.nextElement().getName();
                            if (name.startsWith(prefix) && name.endsWith(".class")
                                    && !name.contains("$")) {
                                tryLoad(name.substring(0, name.length() - 6).replace('/', '.'),
                                        cl, result);
                            }
                        }
                    }
                }
            }
        } catch (Exception e) {
            throw new IllegalStateException("扫描包失败: " + basePackage, e);
        }
        return result;
    }

    private static void scanDir(File dir, String pkg, ClassLoader cl, Set<Class<?>> result) {
        File[] files = dir.listFiles();
        if (files == null) {
            return;
        }
        List<File> sorted = new ArrayList<>(List.of(files));
        sorted.sort(Comparator.comparing(File::getName));
        for (File file : sorted) {
            if (file.isDirectory()) {
                scanDir(file, pkg + "." + file.getName(), cl, result);
            } else if (file.getName().endsWith(".class") && !file.getName().contains("$")) {
                String simple = file.getName().substring(0, file.getName().length() - 6);
                tryLoad(pkg + "." + simple, cl, result);
            }
        }
    }

    private static void tryLoad(String className, ClassLoader cl, Set<Class<?>> result) {
        try {
            Class<?> type = Class.forName(className, false, cl);
            if (type.isInterface() || type.isAnnotation() || type.isEnum()
                    || Modifier.isAbstract(type.getModifiers()) || type.isAnonymousClass()
                    || type.isLocalClass() || type.isMemberClass()) {
                return;
            }
            if (isComponent(type)) {
                result.add(type);
            }
        } catch (Exception | LinkageError ignored) {
            // 扫描期加载失败的类不阻断容器启动
        }
    }
}
