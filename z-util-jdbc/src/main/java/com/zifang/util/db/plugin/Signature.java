package com.zifang.util.db.plugin;

import java.lang.annotation.Documented;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * 单个拦截签名：目标类型 + 方法名 + 参数类型。
 */
@Target({})
@Retention(RetentionPolicy.RUNTIME)
@Documented
public @interface Signature {
    Class<?> type();

    String method();

    Class<?>[] args();
}
