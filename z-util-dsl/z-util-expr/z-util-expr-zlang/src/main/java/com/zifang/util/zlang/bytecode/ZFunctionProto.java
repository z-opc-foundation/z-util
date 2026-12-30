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

    public ZFunctionProto(String name, List<String> params, ZChunk body) {
        this.name = name;
        this.params = params == null ? Collections.emptyList() : Collections.unmodifiableList(params);
        this.body = body;
    }

    @Override
    public String toString() {
        return "fn " + name + "(" + String.join(", ", params) + "): " + body.code.size() + " insns";
    }
}
