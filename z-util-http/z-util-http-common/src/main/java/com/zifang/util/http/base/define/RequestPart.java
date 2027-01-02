package com.zifang.util.http.base.define;

import java.lang.annotation.Documented;
import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * 请求部分注解
 * <p>
 * 用于处理 multipart/form-data 请求中的文件上传或文本部分。
 * </p>
 *
 * @author zifang
 */
@Target({ElementType.TYPE, ElementType.METHOD, ElementType.PARAMETER})
@Retention(RetentionPolicy.RUNTIME)
@Documented
public @interface RequestPart {

    /**
     * part 名称；缺省使用方法参数名。
     */
    String value() default "";

    /**
     * 缺失时是否视为必需。
     */
    boolean required() default true;
}
