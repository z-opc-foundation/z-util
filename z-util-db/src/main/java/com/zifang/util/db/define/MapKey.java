package com.zifang.util.db.define;

import java.lang.annotation.*;

/**
 * 指定多行结果聚合为 Map 时的键属性名。
 * <p>
 * 标注在返回 {@code Map<K, V>} 的查询方法上，值为作为键的结果列/属性名；缺省时以第一列作为键。
 *
 * @see Select
 */
@Retention(RetentionPolicy.RUNTIME)
@Target(ElementType.METHOD)
@Documented
public @interface MapKey {
    /**
     * 作为 Map 键的列名/属性名。
     */
    String value();
}
