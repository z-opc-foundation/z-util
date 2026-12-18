package com.zifang.util.db.define;

import java.lang.annotation.Documented;
import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * 语句选项（对标 MyBatis @Options）。
 */
@Target(ElementType.METHOD)
@Retention(RetentionPolicy.RUNTIME)
@Documented
public @interface Options {

    boolean useGeneratedKeys() default false;

    String keyProperty() default "";

    String keyColumn() default "";

    int timeout() default -1;
}
