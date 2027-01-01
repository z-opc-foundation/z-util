package com.zifang.util.bc.source.generator.diff;

import com.zifang.util.bc.source.generator.info.ClassInfo;
import com.zifang.util.bc.source.generator.info.FieldInfo;
import com.zifang.util.bc.source.generator.info.MethodInfo;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * ClassInfo差异比较器
 * <p>
 * 负责比较两个ClassInfo对象之间的完整差异，
 * 包括类的修饰符、包名、类名、父类、接口、字段、方法等所有属性的对比。
 * 常用于代码生成后的校验或版本对比场景。
 *
 * @author zifang
 * @version 1.0.0
 */
public class ClassInfoDiffer {

    /**
     * 比较两个类定义，返回差异描述列表；完全相同返回空列表。
     */
    public static List<String> diff(ClassInfo left, ClassInfo right) {
        List<String> diffs = new ArrayList<>();
        if (left == null && right == null) {
            return diffs;
        }
        if (left == null) {
            diffs.add("类型仅右侧存在: " + right.getName());
            return diffs;
        }
        if (right == null) {
            diffs.add("类型仅左侧存在: " + left.getName());
            return diffs;
        }
        if (!equal(left.getSimpleClassName(), right.getSimpleClassName())) {
            diffs.add("类名不同: " + left.getSimpleClassName() + " -> " + right.getSimpleClassName());
        }
        if (!equal(left.getPackageName(), right.getPackageName())) {
            diffs.add("包名不同: " + left.getPackageName() + " -> " + right.getPackageName());
        }
        if (left.getModifiers() != right.getModifiers()) {
            diffs.add("类修饰符不同: " + left.getModifiers() + " -> " + right.getModifiers());
        }
        if (!equal(left.getInterfaceType(), right.getInterfaceType())) {
            diffs.add("接口标记不同: " + left.getInterfaceType() + " -> " + right.getInterfaceType());
        }
        if (left.isAnnotationType() != right.isAnnotationType()) {
            diffs.add("注解类型标记不同: " + left.isAnnotationType() + " -> " + right.isAnnotationType());
        }
        if (left.isRecordType() != right.isRecordType()) {
            diffs.add("record标记不同: " + left.isRecordType() + " -> " + right.isRecordType());
        }
        String leftSuper = left.getSuperClass() == null ? null : left.getSuperClass().getName();
        String rightSuper = right.getSuperClass() == null ? null : right.getSuperClass().getName();
        if (!equal(leftSuper, rightSuper)) {
            diffs.add("父类不同: " + leftSuper + " -> " + rightSuper);
        }
        String leftIfaces = interfaceNames(left.getInterfaces());
        String rightIfaces = interfaceNames(right.getInterfaces());
        if (!leftIfaces.equals(rightIfaces)) {
            diffs.add("接口列表不同: [" + leftIfaces + "] -> [" + rightIfaces + "]");
        }
        if (!String.valueOf(left.getImports()).equals(String.valueOf(right.getImports()))) {
            diffs.add("import列表不同");
        }
        if (!String.valueOf(left.getComments()).equals(String.valueOf(right.getComments()))) {
            diffs.add("注释不同");
        }
        if (!String.valueOf(left.getAnnotations()).equals(String.valueOf(right.getAnnotations()))) {
            diffs.add("类注解不同");
        }
        diffFields(left.getFields(), right.getFields(), diffs);
        diffMethods(left.getMethods(), right.getMethods(), diffs);
        diffInnerClasses(left.getInnerClasses(), right.getInnerClasses(), diffs);
        return diffs;
    }

    /**
     * 差异描述拼成文本，无差异返回空串。
     */
    public static String diffToString(ClassInfo left, ClassInfo right) {
        return String.join("\n", diff(left, right));
    }

    public static boolean isEqual(ClassInfo left, ClassInfo right) {
        return diff(left, right).isEmpty();
    }

    public static boolean hasDiff(ClassInfo left, ClassInfo right) {
        return !isEqual(left, right);
    }

    private static void diffFields(List<FieldInfo> leftFields, List<FieldInfo> rightFields,
                                   List<String> diffs) {
        Map<String, FieldInfo> left = mapFields(leftFields);
        Map<String, FieldInfo> right = mapFields(rightFields);
        for (Map.Entry<String, FieldInfo> e : left.entrySet()) {
            FieldInfo other = right.get(e.getKey());
            if (other == null) {
                diffs.add("字段仅左侧存在: " + e.getKey());
            } else {
                diffs.addAll(FieldDiffer.diff(e.getValue(), other));
            }
        }
        for (String name : right.keySet()) {
            if (!left.containsKey(name)) {
                diffs.add("字段仅右侧存在: " + name);
            }
        }
    }

    private static void diffMethods(List<MethodInfo> leftMethods, List<MethodInfo> rightMethods,
                                    List<String> diffs) {
        Map<String, MethodInfo> left = mapMethods(leftMethods);
        Map<String, MethodInfo> right = mapMethods(rightMethods);
        for (Map.Entry<String, MethodInfo> e : left.entrySet()) {
            MethodInfo other = right.get(e.getKey());
            if (other == null) {
                diffs.add("方法仅左侧存在: " + e.getKey());
            } else {
                diffs.addAll(MethodDiffer.diff(e.getValue(), other));
            }
        }
        for (String key : right.keySet()) {
            if (!left.containsKey(key)) {
                diffs.add("方法仅右侧存在: " + key);
            }
        }
    }

    private static void diffInnerClasses(List<ClassInfo> leftInner, List<ClassInfo> rightInner,
                                         List<String> diffs) {
        Map<String, ClassInfo> left = new LinkedHashMap<>();
        if (leftInner != null) {
            for (ClassInfo inner : leftInner) {
                left.put(String.valueOf(inner.getSimpleClassName()), inner);
            }
        }
        Map<String, ClassInfo> right = new LinkedHashMap<>();
        if (rightInner != null) {
            for (ClassInfo inner : rightInner) {
                right.put(String.valueOf(inner.getSimpleClassName()), inner);
            }
        }
        for (Map.Entry<String, ClassInfo> e : left.entrySet()) {
            ClassInfo other = right.get(e.getKey());
            if (other == null) {
                diffs.add("内部类仅左侧存在: " + e.getKey());
            } else {
                for (String d : diff(e.getValue(), other)) {
                    diffs.add("内部类 " + e.getKey() + ": " + d);
                }
            }
        }
        for (String name : right.keySet()) {
            if (!left.containsKey(name)) {
                diffs.add("内部类仅右侧存在: " + name);
            }
        }
    }

    private static Map<String, FieldInfo> mapFields(List<FieldInfo> fields) {
        Map<String, FieldInfo> map = new LinkedHashMap<>();
        if (fields != null) {
            for (FieldInfo field : fields) {
                map.put(String.valueOf(field.getValue()), field);
            }
        }
        return map;
    }

    private static Map<String, MethodInfo> mapMethods(List<MethodInfo> methods) {
        Map<String, MethodInfo> map = new LinkedHashMap<>();
        if (methods != null) {
            for (MethodInfo method : methods) {
                StringBuilder key = new StringBuilder();
                key.append(method.getMethodName()).append('(');
                if (method.getMethodParameterPairs() != null) {
                    for (int i = 0; i < method.getMethodParameterPairs().size(); i++) {
                        if (i > 0) {
                            key.append(',');
                        }
                        key.append(method.getMethodParameterPairs().get(i).getParamType());
                    }
                }
                key.append(')');
                map.put(key.toString(), method);
            }
        }
        return map;
    }

    private static String interfaceNames(List<ClassInfo> interfaces) {
        StringBuilder sb = new StringBuilder();
        if (interfaces != null) {
            for (int i = 0; i < interfaces.size(); i++) {
                if (i > 0) {
                    sb.append(", ");
                }
                sb.append(interfaces.get(i).getName());
            }
        }
        return sb.toString();
    }

    private static boolean equal(Object a, Object b) {
        return a == null ? b == null : a.equals(b);
    }
}
