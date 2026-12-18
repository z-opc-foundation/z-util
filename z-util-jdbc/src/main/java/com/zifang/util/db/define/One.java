package com.zifang.util.db.define;

import java.lang.annotation.Documented;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;

/**
 * 一对一嵌套查询。
 */
@Retention(RetentionPolicy.RUNTIME)
@Documented
public @interface One {

    String select() default "";
}
