package com.zifang.util.http.base.define;

import java.lang.annotation.Documented;
import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * Cookie值注解
 * <p>
 * 用于将请求中的Cookie值绑定到方法参数。
 * </p>
 *
 * @author zifang
 */
@Target({ElementType.TYPE, ElementType.METHOD, ElementType.PARAMETER})
@Retention(RetentionPolicy.RUNTIME)
@Documented
public @interface CookieValue {

    /**
     * Cookie 名称；缺省使用方法参数名。
     */
    String value() default "";

    /**
     * 缺失时是否视为必需。
     */
    boolean required() default true;

    /**
     * 缺失时的默认值。
     */
    String defaultValue() default "";
}
