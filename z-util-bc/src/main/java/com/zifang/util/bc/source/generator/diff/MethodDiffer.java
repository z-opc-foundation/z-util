package com.zifang.util.bc.source.generator.diff;

import com.zifang.util.bc.source.generator.info.MethodInfo;
import com.zifang.util.bc.source.generator.info.MethodParameterPair;

import java.util.ArrayList;
import java.util.List;

/**
 * 方法差异比较器
 * <p>
 * 负责比较两个MethodInfo对象之间的差异，
 * 包括方法名、返回类型、参数列表、修饰符、方法体等属性的对比。
 * 常用于代码生成后的校验或版本对比场景。
 *
 * @author zifang
 * @version 1.0.0
 */
public class MethodDiffer {

    /**
     * 比较两个方法，返回差异描述列表；完全相同返回空列表。
     */
    public static List<String> diff(MethodInfo left, MethodInfo right) {
        List<String> diffs = new ArrayList<>();
        if (left == null && right == null) {
            return diffs;
        }
        if (left == null) {
            diffs.add("方法仅右侧存在: " + right.getMethodName());
            return diffs;
        }
        if (right == null) {
            diffs.add("方法仅左侧存在: " + left.getMethodName());
            return diffs;
        }
        if (!equal(left.getMethodName(), right.getMethodName())) {
            diffs.add("方法名不同: " + left.getMethodName() + " -> " + right.getMethodName());
        }
        if (!equal(left.getReturnType(), right.getReturnType())) {
            diffs.add("返回类型不同: " + left.getMethodName() + " "
                    + left.getReturnType() + " -> " + right.getReturnType());
        }
        if (!equal(left.getModifier(), right.getModifier())) {
            diffs.add("方法修饰符不同: " + left.getMethodName() + " "
                    + left.getModifier() + " -> " + right.getModifier());
        }
        String leftParams = paramsText(left.getMethodParameterPairs());
        String rightParams = paramsText(right.getMethodParameterPairs());
        if (!leftParams.equals(rightParams)) {
            diffs.add("方法参数不同: " + left.getMethodName() + " ("
                    + leftParams + ") -> (" + rightParams + ")");
        }
        if (!String.valueOf(left.getStatements()).equals(String.valueOf(right.getStatements()))) {
            diffs.add("方法体不同: " + left.getMethodName());
        }
        if (!String.valueOf(left.getAnnotations()).equals(String.valueOf(right.getAnnotations()))) {
            diffs.add("方法注解不同: " + left.getMethodName());
        }
        return diffs;
    }

    /**
     * 差异描述拼成文本，无差异返回空串。
     */
    public static String diffToString(MethodInfo left, MethodInfo right) {
        return String.join("\n", diff(left, right));
    }

    public static boolean isEqual(MethodInfo left, MethodInfo right) {
        return diff(left, right).isEmpty();
    }

    public static boolean hasDiff(MethodInfo left, MethodInfo right) {
        return !isEqual(left, right);
    }

    private static String paramsText(List<MethodParameterPair> params) {
        if (params == null) {
            return "";
        }
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < params.size(); i++) {
            if (i > 0) {
                sb.append(", ");
            }
            sb.append(params.get(i).getParamType()).append(' ').append(params.get(i).getParamName());
        }
        return sb.toString();
    }

    private static boolean equal(Object a, Object b) {
        return a == null ? b == null : a.equals(b);
    }
}
