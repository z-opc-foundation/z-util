package com.zifang.util.bc.compile;


import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import javax.tools.*;
import java.io.StringWriter;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * CFJavaCompiler类。
 */
public class CFJavaCompiler {
    private static final Logger log = LoggerFactory.getLogger(CFJavaCompiler.class);

    /** 编译结果：成功标志 + 产物 + 诊断文本（失败时调用方可直接展示给用户） */
    public record CompileResult(boolean success, Map<String, BytesJavaFileObject> classes, String diagnostics) {
    }

    /**
     * 将javaCode 编译成为类
     */
    /**
     * compile方法。
     * * @param className String类型参数
     *
     * @param javaCode String类型参数
     * @return static Map<String, BytesJavaFileObject>类型返回值
     */
    public static Map<String, BytesJavaFileObject> compile(String className, String javaCode) throws Exception {
        return compile(className, javaCode, System.getProperty("java.class.path"));
    }

    /**
     * 将javaCode 编译成为类，显式指定编译类路径
     * <p>
     * surefire 等反射启动器下 java.class.path 只有 booter jar，编译引用工程内类型时
     * 需要按锚点类 codeSource 拼出的真实类路径。
     */
    public static Map<String, BytesJavaFileObject> compile(String className, String javaCode, String classpath) throws Exception {
        CompileResult result = compileDetailed(className, javaCode, classpath);
        return result.success() ? result.classes() : new HashMap<>(0);
    }

    /**
     * 带诊断输出的编译：成功返回产物，失败返回带行/列号的诊断文本。
     */
    public static CompileResult compileDetailed(String className, String javaCode, String classpath) {
        JavaCompiler compiler = ToolProvider.getSystemJavaCompiler();
        if (compiler == null) {
            return new CompileResult(false, new HashMap<>(0),
                    "当前 JVM 无 javac（ToolProvider.getSystemJavaCompiler() 为空，需用 JDK 运行）");
        }

        DiagnosticCollector<JavaFileObject> diagnostics = new DiagnosticCollector<>();

        CFJavaFileManager fileManager = JavaFileManagerFactory.getJavaFileManager(compiler.getStandardFileManager(diagnostics, null, null));

        List<JavaFileObject> javaFileObjects = new ArrayList<>();
        javaFileObjects.add(new StringJavaFileObject(className, javaCode));

        //使用编译选项可以改变默认编译行为。编译选项是一个元素为String类型的Iterable集合
        List<String> options = new ArrayList<>();
        options.add("-encoding");
        options.add("UTF-8");
        options.add("-classpath");
        options.add(classpath);


        StringWriter outWriter = new StringWriter();
        JavaCompiler.CompilationTask task = compiler.getTask(outWriter, fileManager, diagnostics, options, null, javaFileObjects);
        // 编译源代码
        boolean success = task.call();

        StringBuilder diagText = new StringBuilder();
        for (Diagnostic<? extends JavaFileObject> d : diagnostics.getDiagnostics()) {
            if (d.getKind() == Diagnostic.Kind.ERROR) {
                long line = d.getLineNumber();
                long col = d.getColumnNumber();
                diagText.append("行 ").append(line >= 0 ? line : "?").append(", 列 ")
                        .append(col >= 0 ? col : "?").append(": ")
                        .append(d.getMessage(null)).append('\n');
            }
        }

        if (success) {
            return new CompileResult(true, fileManager.getFileObjectHashMap(), diagText.toString());
        } else {
            log.info(javaCode);
            log.error("编译失败. \noutWriter:{} \ndiagnostics info:{}", outWriter.toString(), diagText);
            return new CompileResult(false, new HashMap<>(0), diagText.toString());
        }
    }
}
