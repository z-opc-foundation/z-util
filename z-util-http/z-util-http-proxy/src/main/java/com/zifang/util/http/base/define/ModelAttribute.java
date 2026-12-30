package com.zifang.util.http.base.define;

import java.lang.annotation.Documented;
import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * 模型属性注解
 * <p>
 * 用于将请求参数（query / form）绑定到模型对象。
 * </p>
 *
 * @author zifang
 */
@Target({ElementType.TYPE, ElementType.METHOD, ElementType.PARAMETER})
@Retention(RetentionPolicy.RUNTIME)
@Documented
public @interface ModelAttribute {

    /**
     * 模型名称；缺省使用参数类型上的字段名绑定。
     */
    String value() default "";
}
