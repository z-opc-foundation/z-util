package com.zifang.util.db.plugin;

/**
 * 插件拦截器（对标 MyBatis Interceptor）。
 */
public interface Interceptor {

    Object intercept(Invocation invocation) throws Throwable;

    default Object plugin(Object target) {
        return Plugin.wrap(target, this);
    }
}
