package com.zifang.util.bc.bytecode.decompile.app;

import com.zifang.util.bc.bytecode.decompile.core.FileCreator;
import com.zifang.util.bc.bytecode.decompile.core.SrcCreator;
import com.zifang.util.bc.bytecode.model.ClassFile;
import com.zifang.util.bc.bytecode.resolver.ByteCodeResolver;

/**
 * 反编译器入口类
 * <p>
 * 两阶段架构：
 * 1. ByteCodeResolver 解析字节码 → ClassFile
 * 2. SrcCreator 生成 Java 源码
 */
public class App {

    /**
     * 反编译 class 文件
     *
     * @param classPath class 文件路径
     * @param outputDir 输出目录（可选，为 null 则只输出到控制台）
     */
    public static String decompile(String classPath, String outputDir) {
        return decompileFile(classPath, outputDir);
    }

    /**
     * 反编译 class 文件并可选写文件，返回生成源码；失败统一抛 RuntimeException。
     */
    private static String decompileFile(String classPath, String outputDir) {
        try {
            ClassFile classFile = ByteCodeResolver.parseFromFile(classPath);
            String src = SrcCreator.createJavaFileSrc(classFile);
            writeIfRequested(classFile, src, outputDir);
            return src;
        } catch (Exception e) {
            throw new RuntimeException("反编译失败: " + e.getMessage(), e);
        }
    }

    private static void writeIfRequested(ClassFile classFile, String src, String outputDir) {
        if (outputDir != null && !outputDir.isEmpty()) {
            String className = extractClassName(classFile.getClassName());
            FileCreator.createFile(className, src, outputDir);
        }
    }

    /**
     * 反编译 class 文件并返回源码。
     *
     * @param classPath class 文件路径
     * @return 生成的 Java 源码
     */
    public static String decompile(String classPath) {
        return decompile(classPath, null);
    }

    /**
     * 从 class 文件内容反编译
     *
     * @param classData class 文件字节数组
     * @return 生成的 Java 源码
     */
    public static String decompile(byte[] classData) {
        try {
            // 1. 使用 ByteCodeResolver 解析字节码
            ClassFile classFile = ByteCodeResolver.parseFromStream(
                    new java.io.ByteArrayInputStream(classData));

            // 2. 使用 SrcCreator 直接生成 Java 源码
            return SrcCreator.createJavaFileSrc(classFile);

        } catch (Exception e) {
            throw new RuntimeException("反编译失败", e);
        }
    }

    /**
     * 从输入流反编译
     *
     * @param inputStream class 文件输入流
     * @return 生成的 Java 源码
     */
    public static String decompile(java.io.InputStream inputStream) {
        try {
            // 1. 使用 ByteCodeResolver 解析字节码
            ClassFile classFile = ByteCodeResolver.parseFromStream(inputStream);

            // 2. 使用 SrcCreator 直接生成 Java 源码
            return SrcCreator.createJavaFileSrc(classFile);

        } catch (Exception e) {
            throw new RuntimeException("反编译失败", e);
        }
    }

    /**
     * 从类名获取 class 文件路径并反编译
     *
     * @param className   完整类名（如 com.example.MyClass）
     * @param classLoader 类加载器
     */
    public static String decompileByName(String className, ClassLoader classLoader) {
        String resourcePath = className.replace('.', '/') + ".class";
        try (java.io.InputStream is = classLoader.getResourceAsStream(resourcePath)) {
            if (is == null) {
                throw new IllegalArgumentException("找不到类: " + className);
            }
            return decompile(is);
        } catch (RuntimeException e) {
            throw e;
        } catch (Exception e) {
            throw new RuntimeException("反编译失败: " + e.getMessage(), e);
        }
    }

    /**
     * 从类名获取 class 文件路径并反编译（使用默认类加载器）
     *
     * @param className 完整类名（如 com.example.MyClass）
     */
    public static String decompileByName(String className) {
        return decompileByName(className, App.class.getClassLoader());
    }

    /**
     * 从 Class 对象反编译
     *
     * @param clazz Class 对象
     */
    public static String decompile(Class<?> clazz) {
        return decompileByName(clazz.getName(), clazz.getClassLoader());
    }

    /**
     * 提取类名（不带包路径）
     */
    private static String extractClassName(String fullClassName) {
        if (fullClassName == null) {
            return "Unknown";
        }
        int lastSlash = fullClassName.lastIndexOf('/');
        return lastSlash >= 0 ? fullClassName.substring(lastSlash + 1) : fullClassName;
    }

    /**
     * 主方法 - 命令行入口
     */
    public static void main(String[] args) {
        if (args.length == 0) {
            printUsage();
            return;
        }

        String classPath = args[0];
        String outputDir = args.length > 1 ? args[1] : null;

        String src = decompile(classPath, outputDir);
        System.out.println(src);
        if (outputDir != null && !outputDir.isEmpty()) {
            System.out.println("已生成文件: " + outputDir + "/" + extractClassName2(classPath) + ".java");
        }
    }

    private static String extractClassName2(String classPath) {
        int slash = Math.max(classPath.lastIndexOf('/'), classPath.lastIndexOf('\\'));
        String name = slash >= 0 ? classPath.substring(slash + 1) : classPath;
        if (name.endsWith(".class")) {
            name = name.substring(0, name.length() - ".class".length());
        }
        return name;
    }

    /**
     * 打印使用说明
     */
    private static void printUsage() {
        System.out.println("Java 反编译器");
        System.out.println("用法:");
        System.out.println("  java App <class文件路径> [输出目录]");
        System.out.println("示例:");
        System.out.println("  java App /path/to/MyClass.class");
        System.out.println("  java App /path/to/MyClass.class /output/dir");
    }
}
