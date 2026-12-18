package com.zifang.util.db.define;

import java.lang.annotation.Documented;
import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * 主键生成语句（对标 MyBatis @SelectKey）。
 */
@Target(ElementType.METHOD)
@Retention(RetentionPolicy.RUNTIME)
@Documented
public @interface SelectKey {

    String[] statement();

    String keyProperty();

    String keyColumn() default "";

    boolean before() default false;

    Class<?> resultType();
}
