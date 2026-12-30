package com.zifang.util.zlang.vm;

import com.zifang.util.zlang.bytecode.ZChunk;

import java.util.ArrayList;
import java.util.List;

/** VM 调用帧：执行码、词法作用域、操作数栈、隐式返回值与调试行状态 */
public final class ZFrame {

    public final String functionName;
    public final ZChunk chunk;
    public final ZScope scope;
    public final List<Object> stack = new ArrayList<>();
    public Object lastValue;
    int pc;
    int lastLine = -1;
    boolean flowBoundary;

    public ZFrame(String functionName, ZChunk chunk, ZScope scope) {
        this.functionName = functionName;
        this.chunk = chunk;
        this.scope = scope;
    }

    public void push(Object value) {
        stack.add(value);
    }

    public Object pop() {
        return stack.remove(stack.size() - 1);
    }

    public Object peek() {
        return stack.get(stack.size() - 1);
    }
}
