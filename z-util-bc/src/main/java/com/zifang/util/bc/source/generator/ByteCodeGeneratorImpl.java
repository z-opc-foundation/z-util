package com.zifang.util.bc.source.generator;

import com.zifang.util.bc.compile.BytesJavaFileObject;
import com.zifang.util.bc.compile.CFJavaCompiler;
import com.zifang.util.bc.source.define.ByteCodeGenerator;
import com.zifang.util.bc.source.generator.info.AnnotationInfo;
import com.zifang.util.bc.source.generator.info.ClassInfo;
import com.zifang.util.bc.source.generator.info.FieldInfo;
import com.zifang.util.bc.source.generator.info.MethodInfo;
import com.zifang.util.bc.source.generator.info.MethodParameterPair;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.lang.reflect.Modifier;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * ClassInfo -> Java 源码 -> 内存编译 -> 类文件字节码。
 */
public class ByteCodeGeneratorImpl implements ByteCodeGenerator {

    private static final Logger log = LoggerFactory.getLogger(ByteCodeGeneratorImpl.class);

    private static final Set<String> JAVA_LANG = new HashSet<>(java.util.Arrays.asList(
            "Object", "String", "CharSequence", "Comparable", "Iterable", "Number", "Class",
            "Boolean", "Byte", "Short", "Integer", "Long", "Float", "Double", "Character",
            "Void", "Throwable", "Exception", "RuntimeException", "Error", "Runnable",
            "AutoCloseable", "StringBuilder", "StringBuffer", "Math", "System", "Thread",
            "Enum", "Record", "Cloneable", "Deprecated", "Override", "SuppressWarnings",
            "FunctionalInterface", "SafeVarargs", "ClassLoader", "Module"));

    public ByteCodeGeneratorImpl() {
    }

    public byte[] generate(ClassInfo classInfo) {
        if (classInfo == null) {
            throw new IllegalArgumentException("classInfo 不能为 null");
        }
        String simpleName = classInfo.getSimpleClassName();
        if (simpleName == null || simpleName.trim().isEmpty()) {
            throw new IllegalArgumentException("classInfo.simpleClassName 不能为空");
        }
        String fqn = classInfo.getName();
        log.debug("生成字节码: className={}", fqn);

        String classpath = System.getProperty("java.class.path");
        String source = renderSource(classInfo, false);
        CFJavaCompiler.CompileResult result = CFJavaCompiler.compileDetailed(fqn, source, classpath);
        if (!result.success()) {
            // 解析自真实 class 的反编译语句/字面量未必是可编译源码，退化到仅保留签名
            source = renderSource(classInfo, true);
            result = CFJavaCompiler.compileDetailed(fqn, source, classpath);
        }
        if (!result.success()) {
            throw new IllegalArgumentException("生成源码编译失败: " + fqn + "\n" + result.diagnostics()
                    + "\n源码:\n" + source);
        }
        BytesJavaFileObject out = result.classes().get(fqn);
        if (out == null) {
            for (Map.Entry<String, BytesJavaFileObject> e : result.classes().entrySet()) {
                if (e.getKey().equals(fqn) || e.getKey().endsWith("." + simpleName)) {
                    out = e.getValue();
                    break;
                }
            }
        }
        if (out == null) {
            throw new IllegalStateException("编译未产出目标类字节码: " + fqn);
        }
        return out.getBytes();
    }

    private String renderSource(ClassInfo classInfo, boolean metadataOnly) {
        Map<String, String> qualifiers = collectQualifiers(classInfo);
        StringBuilder sb = new StringBuilder(512);
        String pkg = classInfo.getPackageName();
        if (pkg != null && !pkg.isEmpty()) {
            sb.append("package ").append(pkg).append(";\n\n");
        }
        if (classInfo.getImports() != null) {
            Set<String> emitted = new HashSet<>();
            for (String imp : classInfo.getImports()) {
                if (imp == null || imp.trim().isEmpty()) {
                    continue;
                }
                String trimmed = imp.trim();
                if (trimmed.startsWith("import ")) {
                    if (emitted.add(trimmed)) {
                        sb.append(trimmed).append(";\n");
                    }
                    continue;
                }
                int lastDot = trimmed.lastIndexOf('.');
                String simple = lastDot > 0 ? trimmed.substring(lastDot + 1) : trimmed;
                boolean staticImport = !simple.isEmpty() && Character.isLowerCase(simple.charAt(0));
                String line = (staticImport ? "import static " : "import ") + trimmed;
                if (emitted.add(line)) {
                    sb.append(line).append(";\n");
                }
            }
            sb.append("\n");
        }
        renderClass(sb, classInfo, qualifiers, 0, metadataOnly);
        return sb.toString();
    }

    private Map<String, String> collectQualifiers(ClassInfo classInfo) {
        Map<String, String> map = new HashMap<>();
        if (classInfo.getImports() != null) {
            for (String imp : classInfo.getImports()) {
                if (imp == null) {
                    continue;
                }
                String fqn = imp.trim();
                if (fqn.startsWith("import ")) {
                    fqn = fqn.substring("import ".length()).replace("static ", "").trim();
                }
                if (fqn.endsWith(";")) {
                    fqn = fqn.substring(0, fqn.length() - 1).trim();
                }
                if (fqn.endsWith(".*")) {
                    continue;
                }
                int dot = fqn.lastIndexOf('.');
                if (dot > 0) {
                    String simple = fqn.substring(dot + 1);
                    if (!simple.isEmpty() && Character.isUpperCase(simple.charAt(0))) {
                        map.put(simple, fqn);
                    }
                }
            }
        }
        if (classInfo.getInnerClasses() != null) {
            for (ClassInfo inner : classInfo.getInnerClasses()) {
                if (inner.getSimpleClassName() != null) {
                    map.put(inner.getSimpleClassName(), classInfo.getName() + "." + inner.getSimpleClassName());
                }
            }
        }
        return map;
    }

    private void renderClass(StringBuilder sb, ClassInfo ci, Map<String, String> q, int depth, boolean metadataOnly) {
        String indent = "    ".repeat(depth);
        if (!metadataOnly) {
            for (AnnotationInfo annotation : safe(ci.getAnnotations())) {
                sb.append(indent).append(renderAnnotation(annotation, q)).append("\n");
            }
        }
        boolean isInterface = Boolean.TRUE.equals(ci.getInterfaceType());
        sb.append(indent).append(renderModifiers(ci.getModifiers(), isInterface, false));
        sb.append(isInterface ? "interface " : "class ").append(ci.getSimpleClassName());

        if (!isInterface && ci.getSuperClass() != null
                && ci.getSuperClass().getName() != null
                && !"Object".equals(ci.getSuperClass().getName())
                && !"java.lang.Object".equals(ci.getSuperClass().getName())) {
            sb.append(" extends ").append(renderType(ci.getSuperClass().getName(), q));
        }
        if (ci.getInterfaces() != null && !ci.getInterfaces().isEmpty()) {
            sb.append(isInterface ? " extends " : " implements ");
            for (int i = 0; i < ci.getInterfaces().size(); i++) {
                if (i > 0) {
                    sb.append(", ");
                }
                sb.append(renderType(ci.getInterfaces().get(i).getName(), q));
            }
        }
        sb.append(" {\n");

        boolean anyBody = false;
        for (FieldInfo field : safe(ci.getFields())) {
            if (!metadataOnly) {
                for (AnnotationInfo annotation : safe(field.getAnnotations())) {
                    sb.append(indent).append("    ").append(renderAnnotation(annotation, q)).append("\n");
                }
            }
            int[] mods = field.getModifiers() == null || field.getModifiers().length == 0
                    ? new int[]{0} : field.getModifiers();
            int mod = 0;
            for (int m : mods) {
                mod |= m;
            }
            sb.append(indent).append("    ");
            sb.append(renderModifiers(mod, isInterface, true));
            sb.append(renderType(field.getType(), q)).append(" ").append(field.getValue());
            String init = field.getInitializer();
            boolean needsDefault = Modifier.isFinal(mod)
                    && (init == null || init.isEmpty() || "null".equals(init));
            if (!metadataOnly && init != null && !init.isEmpty() && !"null".equals(init)) {
                sb.append(" = ").append(init);
            } else if (needsDefault && !isInterface) {
                sb.append(" = ").append(defaultLiteral(field.getType()));
            }
            sb.append(";\n");
            anyBody = true;
        }
        if (anyBody) {
            sb.append("\n");
        }

        for (MethodInfo method : safe(ci.getMethods())) {
            String methodName = method.getMethodName();
            List<String> statements = metadataOnly ? null : method.getStatements();
            if ("<clinit>".equals(methodName)) {
                sb.append(indent).append("    static {\n");
                if (statements != null) {
                    for (String stmt : statements) {
                        if (stmt != null && !stmt.trim().isEmpty()) {
                            sb.append(indent).append("        ").append(stmt).append("\n");
                        }
                    }
                }
                sb.append(indent).append("    }\n");
                continue;
            }
            if (!metadataOnly) {
                for (AnnotationInfo annotation : safe(method.getAnnotations())) {
                    sb.append(indent).append("    ").append(renderAnnotation(annotation, q)).append("\n");
                }
            }
            int mod = method.getModifier() == null ? 0 : method.getModifier();
            sb.append(indent).append("    ");
            sb.append(renderModifiers(mod, false, false));
            boolean constructor = "<init>".equals(methodName);
            if (constructor) {
                sb.append(ci.getSimpleClassName());
            } else {
                sb.append(renderType(method.getReturnType(), q)).append(" ");
                sb.append(methodName);
            }
            sb.append("(");
            List<MethodParameterPair> params = safe(method.getMethodParameterPairs());
            for (int i = 0; i < params.size(); i++) {
                if (i > 0) {
                    sb.append(", ");
                }
                String pname = sanitizeIdentifier(params.get(i).getParamName(), "arg" + (i + 1));
                sb.append(renderType(params.get(i).getParamType(), q)).append(" ").append(pname);
            }
            sb.append(")");
            boolean abstractOrIface = isInterface || Modifier.isAbstract(mod);
            if (abstractOrIface) {
                sb.append(";\n");
            } else if (statements != null && !statements.isEmpty()) {
                sb.append(" {\n");
                for (String stmt : statements) {
                    if (stmt != null && !stmt.trim().isEmpty()) {
                        sb.append(indent).append("        ").append(stmt).append("\n");
                    }
                }
                sb.append(indent).append("    }\n");
            } else {
                sb.append(" {\n");
                String ret = defaultReturn(method.getReturnType());
                if (!ret.isEmpty()) {
                    sb.append(indent).append("        ").append(ret).append("\n");
                }
                sb.append(indent).append("    }\n");
            }
        }

        for (ClassInfo inner : safe(ci.getInnerClasses())) {
            sb.append("\n");
            renderClass(sb, inner, q, depth + 1, metadataOnly);
        }
        sb.append(indent).append("}\n");
    }

    private static String renderType(String type, Map<String, String> q) {
        if (type == null || type.isEmpty()) {
            return "Object";
        }
        String dims = "";
        String base = type.trim();
        while (base.endsWith("[]")) {
            dims += "[]";
            base = base.substring(0, base.length() - 2).trim();
        }
        if (base.contains(".") || JAVA_LANG.contains(base) || isPrimitive(base)) {
            return base + dims;
        }
        String qualified = q.get(base);
        if (qualified != null) {
            return qualified + dims;
        }
        if (base.contains("<")) {
            return base + dims;
        }
        if (Character.isUpperCase(base.charAt(0)) && !q.containsKey(base)) {
            return "java.lang." + base + dims;
        }
        return base + dims;
    }

    private static final Set<String> KEYWORDS = Set.of(
            "abstract", "assert", "boolean", "break", "byte", "case", "catch", "char", "class",
            "const", "continue", "default", "do", "double", "else", "enum", "extends", "final",
            "finally", "float", "for", "goto", "if", "implements", "import", "instanceof", "int",
            "interface", "long", "native", "new", "package", "private", "protected", "public",
            "return", "short", "static", "strictfp", "super", "switch", "synchronized", "this",
            "throw", "throws", "transient", "try", "void", "volatile", "while", "true", "false",
            "null", "var", "record", "yield", "sealed", "permits", "non-sealed");

    private static String sanitizeIdentifier(String name, String fallback) {
        if (name == null || name.isEmpty() || KEYWORDS.contains(name)) {
            return fallback;
        }
        if (!Character.isJavaIdentifierStart(name.charAt(0))) {
            return fallback;
        }
        for (int i = 1; i < name.length(); i++) {
            if (!Character.isJavaIdentifierPart(name.charAt(i))) {
                return fallback;
            }
        }
        return name;
    }

    private static boolean isPrimitive(String t) {
        return t.equals("void") || t.equals("boolean") || t.equals("byte") || t.equals("short")
                || t.equals("char") || t.equals("int") || t.equals("long") || t.equals("float")
                || t.equals("double");
    }

    private static String renderAnnotation(AnnotationInfo annotation, Map<String, String> q) {
        String type = annotation.getType();
        if (type == null || type.isEmpty()) {
            return "";
        }
        String rendered;
        if (type.contains(".")) {
            rendered = type;
        } else if (q.containsKey(type)) {
            rendered = q.get(type);
        } else if (JAVA_LANG.contains(type)) {
            rendered = "java.lang." + type;
        } else {
            rendered = type;
            if (!type.startsWith("@")) {
                rendered = "java.lang." + type;
            }
        }
        if (!annotation.getMembers().isEmpty()) {
            StringBuilder sb = new StringBuilder("@").append(rendered).append("(");
            for (int i = 0; i < annotation.getMembers().size(); i++) {
                if (i > 0) {
                    sb.append(", ");
                }
                AnnotationInfo.AnnotationMember m = annotation.getMembers().get(i);
                if (m.getName() != null && !m.getName().isEmpty()) {
                    sb.append(m.getName()).append(" = ");
                }
                sb.append(m.getValue());
            }
            sb.append(")");
            return sb.toString();
        }
        return "@" + rendered;
    }

    private static String renderModifiers(int mod, boolean isInterface, boolean field) {
        StringBuilder sb = new StringBuilder();
        if (Modifier.isPublic(mod)) sb.append("public ");
        if (Modifier.isProtected(mod)) sb.append("protected ");
        if (Modifier.isPrivate(mod)) sb.append("private ");
        if (Modifier.isStatic(mod)) sb.append("static ");
        if (Modifier.isFinal(mod)) sb.append("final ");
        if (!isInterface && Modifier.isAbstract(mod)) sb.append("abstract ");
        if (Modifier.isSynchronized(mod)) sb.append("synchronized ");
        if (field && Modifier.isVolatile(mod)) sb.append("volatile ");
        if (field && Modifier.isTransient(mod)) sb.append("transient ");
        if (Modifier.isNative(mod)) sb.append("native ");
        return sb.toString();
    }

    private static String defaultReturn(String returnType) {
        if (returnType == null || returnType.isEmpty() || "void".equals(returnType)) {
            return "";
        }
        String t = returnType.trim();
        if (t.endsWith("[]") || t.contains(".") || (!isPrimitive(t) && !JAVA_LANG.contains(t))) {
            return "return null;";
        }
        switch (t) {
            case "boolean": return "return false;";
            case "char": return "return '\\0';";
            case "byte": return "return (byte) 0;";
            case "short": return "return (short) 0;";
            case "int": return "return 0;";
            case "long": return "return 0L;";
            case "float": return "return 0.0f;";
            case "double": return "return 0.0d;";
            default: return "return null;";
        }
    }

    private static String defaultLiteral(String type) {
        String t = type == null ? "Object" : type.trim();
        if ("boolean".equals(t)) return "false";
        if ("char".equals(t)) return "'\\0'";
        if ("byte".equals(t)) return "(byte) 0";
        if ("short".equals(t)) return "(short) 0";
        if ("int".equals(t)) return "0";
        if ("long".equals(t)) return "0L";
        if ("float".equals(t)) return "0.0f";
        if ("double".equals(t)) return "0.0d";
        return "null";
    }

    private static <T> List<T> safe(List<T> list) {
        return list == null ? new ArrayList<>() : list;
    }
}
