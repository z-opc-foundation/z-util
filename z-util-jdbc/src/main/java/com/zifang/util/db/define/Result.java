package com.zifang.util.db.define;

import java.lang.annotation.Documented;
import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * 单个列到属性的映射（对标 MyBatis @Result）。
 */
@Target({ElementType.METHOD, ElementType.TYPE})
@Retention(RetentionPolicy.RUNTIME)
@Documented
public @interface Result {

    String property() default "";

    String column() default "";

    boolean id() default false;

    Class<?> javaType() default void.class;

    Class<?> typeHandler() default void.class;

    One one() default @One;

    Many many() default @Many;
}
