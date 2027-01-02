package com.zifang.util.zlang.bytecode;

import java.util.Collections;
import java.util.List;

/**
 * 函数原型：编译期产出的函数体执行码与常量池，闭包（ZClosure）据此与词法环境绑定。
 */
public final class ZFunctionProto {

    public final String name;
    public final List<String> params;
    public final ZChunk body;
    /** 前置契约（require 条件表达式文本，函数入口求值） */
    public final List<String> requires;
    /** 后置契约（ensure 条件表达式文本，所有函数出口求值） */
    public final List<String> ensures;
    /** 函数源码行号（-1=未知；lambda 为表达式所在行） */
    public final int line;

    public ZFunctionProto(String name, List<String> params, ZChunk body) {
        this(name, params, body, Collections.emptyList(), Collections.emptyList(), -1);
    }

    public ZFunctionProto(String name, List<String> params, ZChunk body,
                          List<String> requires, List<String> ensures) {
        this(name, params, body, requires, ensures, -1);
    }

    public ZFunctionProto(String name, List<String> params, ZChunk body,
                          List<String> requires, List<String> ensures, int line) {
        this.name = name;
        this.params = params == null ? Collections.emptyList() : Collections.unmodifiableList(params);
        this.body = body;
        this.requires = requires == null ? Collections.emptyList() : Collections.unmodifiableList(requires);
        this.ensures = ensures == null ? Collections.emptyList() : Collections.unmodifiableList(ensures);
        this.line = line;
    }

    @Override
    public String toString() {
        return "fn " + name + "(" + String.join(", ", params) + "): " + body.code.size() + " insns";
    }
}
