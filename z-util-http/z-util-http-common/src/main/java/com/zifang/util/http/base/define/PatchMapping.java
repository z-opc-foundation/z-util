package com.zifang.util.http.base.define;

import java.lang.annotation.Documented;
import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * PATCH请求映射注解
 * <p>
 * 用于将HTTP PATCH请求映射到控制器的处理方法。
 * </p>
 *
 * @author zifang
 */
@Target({ElementType.TYPE, ElementType.METHOD})
@Retention(RetentionPolicy.RUNTIME)
@Documented
public @interface PatchMapping {

    /**
     * 请求的URL路径。
     *
     * @return URL路径
     */
    String value() default "";
}
