package com.zifang.util.http.base.define;

import java.lang.annotation.*;

/**
 * 请求头注解
 * <p>
 * 用在类型/方法上时声明静态请求头（{@code key}/{@code value}）；
 * 用在参数上时把请求头绑定到方法参数（名称取 {@code value}，缺省取 {@code key}，再缺省取参数名）。
 * </p>
 */
@Target({ElementType.TYPE, ElementType.METHOD, ElementType.PARAMETER})
@Retention(RetentionPolicy.RUNTIME)
@Documented
public @interface RequestHeader {
    String key() default "";

    String value() default "";

    /**
     * 参数绑定时缺失是否必需。
     */
    boolean required() default true;

    /**
     * 参数绑定时缺失的默认值。
     */
    String defaultValue() default "";
}
