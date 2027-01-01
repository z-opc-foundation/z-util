package com.zifang.util.bc.bytecode.decompile.core;

import java.util.ArrayList;
import java.util.List;

/**
 * 把 .class 的 Signature 字符串按 JVM 规范（4.7.9）渲染为 Java 源码形态的泛型类型名。
 * <p>
 * 当前覆盖：L 类型带或不带泛型参数、数组、嵌套泛型。
 */
public final class SignatureRenderer {

    private SignatureRenderer() {
    }

    /**
     * 字段类型的签名渲染。
     *
     * @param signature            例如 "Ljava/util/Map<Ljava/lang/String;Ljava/lang/Integer;>;"
     * @param descriptorSimpleName 例如从 descriptor 得到的简单名 "Map"
     * @return 例如 "Map<String, Integer>"
     */
    public static String renderFieldType(String signature, String descriptorSimpleName) {
        if (signature == null) {
            return descriptorSimpleName;
        }
        int lt = signature.indexOf('<');
        if (lt < 0) {
            return descriptorSimpleName;
        }
        int gt = matchingGt(signature, lt);
        String inner = signature.substring(lt + 1, gt);
        return descriptorSimpleName + "<" + splitAndRender(inner) + ">";
    }

    /**
     * 把方法返回类型签名渲染：{@code descriptor ("[Ljava/util/List<Ljava/lang/String;>;")}
     * → {@code List<String>[]}（数组 + 泛型）。
     */
    public static String renderReturnType(String descriptor, String signature) {
        int dims = 0;
        String d = descriptor;
        while (d.startsWith("[")) {
            dims++;
            d = d.substring(1);
        }
        if (signature == null) {
            return descriptor;
        }
        int sigDims = 0;
        String s = signature;
        while (s.startsWith("[")) {
            sigDims++;
            s = s.substring(1);
        }
        String base = renderSingleType(s);
        if (base == null) {
            return descriptor;
        }
        StringBuilder sb = new StringBuilder(base);
        for (int i = 0; i < Math.max(dims, sigDims); i++) {
            sb.append("[]");
        }
        return sb.toString();
    }

    private static String renderSingleType(String s) {
        if (s == null || s.isEmpty()) {
            return null;
        }
        int[] pos = {0};
        return renderAt(s, pos);
    }

    /** 从 pos 开始渲染一个签名字段类型，并推进 pos */
    private static String renderAt(String s, int[] pos) {
        if (pos[0] >= s.length()) {
            return null;
        }
        char c = s.charAt(pos[0]);
        if (c == '*') {
            pos[0]++;
            return "?";
        }
        if (c == '+' || c == '-') {
            pos[0]++;
            String base = renderAt(s, pos);
            if (base == null) {
                return null;
            }
            return c == '+' ? "? extends " + base : "? super " + base;
        }
        if (c == '[') {
            int dims = 0;
            while (pos[0] < s.length() && s.charAt(pos[0]) == '[') {
                dims++;
                pos[0]++;
            }
            String base = renderAt(s, pos);
            if (base == null) {
                return null;
            }
            StringBuilder sb = new StringBuilder(base);
            for (int i = 0; i < dims; i++) {
                sb.append("[]");
            }
            return sb.toString();
        }
        switch (c) {
            case 'B': pos[0]++; return "byte";
            case 'C': pos[0]++; return "char";
            case 'D': pos[0]++; return "double";
            case 'F': pos[0]++; return "float";
            case 'I': pos[0]++; return "int";
            case 'J': pos[0]++; return "long";
            case 'S': pos[0]++; return "short";
            case 'Z': pos[0]++; return "boolean";
            case 'V': pos[0]++; return "void";
            case 'T': {
                int semi = s.indexOf(';', pos[0] + 1);
                if (semi < 0) {
                    return null;
                }
                String variable = s.substring(pos[0] + 1, semi);
                pos[0] = semi + 1;
                return variable;
            }
            case 'L': {
                int start = pos[0] + 1;
                int angle = s.indexOf('<', start);
                int semi = s.indexOf(';', start);
                if (angle >= 0 && (semi < 0 || angle < semi)) {
                    int gt = matchingGt(s, angle);
                    String internal = s.substring(start, angle);
                    String simple = internal.substring(internal.lastIndexOf('/') + 1);
                    String inner = s.substring(angle + 1, gt);
                    pos[0] = Math.min(gt + 1, s.length());
                    if (pos[0] < s.length() && s.charAt(pos[0]) == ';') {
                        pos[0]++;
                    }
                    return simple + "<" + splitAndRender(inner) + ">";
                }
                if (semi < 0) {
                    return null;
                }
                String internal = s.substring(start, semi);
                pos[0] = semi + 1;
                return internal.substring(internal.lastIndexOf('/') + 1);
            }
            default:
                return null;
        }
    }

    private static String splitAndRender(String inner) {
        List<String> args = new ArrayList<>();
        int i = 0;
        while (i < inner.length()) {
            int[] pos = {i};
            String rendered = renderAt(inner, pos);
            if (rendered == null || pos[0] <= i) {
                break;
            }
            args.add(rendered);
            i = pos[0];
        }
        return String.join(", ", args);
    }

    private static int matchingGt(String s, int openIdx) {
        int depth = 0;
        for (int i = openIdx; i < s.length(); i++) {
            char c = s.charAt(i);
            if (c == '<') {
                depth++;
            } else if (c == '>') {
                depth--;
                if (depth == 0) {
                    return i;
                }
            }
        }
        return s.length() - 1;
    }
}