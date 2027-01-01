package com.zifang.util.bc.source.generator.diff;

import com.zifang.util.bc.source.generator.info.FieldInfo;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/**
 * 字段差异比较器
 * <p>
 * 负责比较两个FieldInfo对象之间的差异，
 * 支持字段的类型、值、修饰符、初始化器等属性的对比。
 *
 * @author zifang
 * @version 1.0.0
 */
public class FieldDiffer {

    /**
     * 比较两个字段，返回差异描述列表；完全相同返回空列表。
     */
    public static List<String> diff(FieldInfo left, FieldInfo right) {
        List<String> diffs = new ArrayList<>();
        if (left == null && right == null) {
            return diffs;
        }
        if (left == null) {
            diffs.add("字段仅右侧存在: " + right.getValue());
            return diffs;
        }
        if (right == null) {
            diffs.add("字段仅左侧存在: " + left.getValue());
            return diffs;
        }
        if (!equal(left.getType(), right.getType())) {
            diffs.add("字段类型不同: " + left.getValue() + " " + left.getType()
                    + " -> " + right.getType());
        }
        if (!equal(left.getValue(), right.getValue())) {
            diffs.add("字段名不同: " + left.getValue() + " -> " + right.getValue());
        }
        if (!Arrays.equals(left.getModifiers(), right.getModifiers())) {
            diffs.add("字段修饰符不同: " + left.getValue() + " "
                    + Arrays.toString(left.getModifiers()) + " -> "
                    + Arrays.toString(right.getModifiers()));
        }
        if (!equal(left.getInitializer(), right.getInitializer())) {
            diffs.add("字段初始值不同: " + left.getValue() + " "
                    + left.getInitializer() + " -> " + right.getInitializer());
        }
        if (!String.valueOf(left.getAnnotations()).equals(String.valueOf(right.getAnnotations()))) {
            diffs.add("字段注解不同: " + left.getValue());
        }
        return diffs;
    }

    /**
     * 差异描述拼成文本，无差异返回空串。
     */
    public static String diffToString(FieldInfo left, FieldInfo right) {
        return String.join("\n", diff(left, right));
    }

    public static boolean isEqual(FieldInfo left, FieldInfo right) {
        return diff(left, right).isEmpty();
    }

    public static boolean hasDiff(FieldInfo left, FieldInfo right) {
        return !isEqual(left, right);
    }

    private static boolean equal(Object a, Object b) {
        return a == null ? b == null : a.equals(b);
    }
}
