package com.zifang.util.zlang.vm;

import com.zifang.util.zlang.ZLangException;
import com.zifang.util.zlang.ZLang;

import java.util.List;

/** 内置高阶函数（map/filter/reduce/sort）回调脚本函数值的通道 */
@FunctionalInterface
public interface ZCaller {

    Object call(Object fnValue, List<Object> args, int line);

    /** 当前脚本是否允许宿主 Java 互操作（声明 caps 且不含 host 时为 false） */
    default boolean hostAllowed() {
        return true;
    }

    /** 脚本 print 输出通道（默认写 stdout；会话模式可重定向到会话日志） */
    default void output(String text, int line) {
        System.out.println(text);
    }

    /** 统一入口：确保 fnValue 是闭包，否则报「期望函数值」 */
    static Object invoke(ZCaller caller, Object fnValue, List<Object> args, int line) {
        if (!(fnValue instanceof ZClosure)) {
            throw new ZLangException("期望函数值，实际 " + ZRuntime.typeName(fnValue), line);
        }
        return caller.call(fnValue, args, line);
    }
}
