package com.zifang.util.zlang.vm;

import com.zifang.util.zlang.bytecode.ZFunctionProto;

/** 运行期一等函数值：函数原型 + 捕获的词法作用域 */
public final class ZClosure {

    public final ZFunctionProto proto;
    public final ZScope closure;

    public ZClosure(ZFunctionProto proto, ZScope closure) {
        this.proto = proto;
        this.closure = closure;
    }

    public String name() {
        return proto.name;
    }

    public String params() {
        return String.join(", ", proto.params);
    }
}
