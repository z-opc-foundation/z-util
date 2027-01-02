package com.zifang.util.core.lang.reflect;

/**
 * 织入目标方法标识：内部名 + 方法名 + 描述符。
 */
public record MethodKey(String owner, String name, String descriptor) {

    public String display() {
        return owner.replace('/', '.') + "#" + name;
    }

    @Override
    public String toString() {
        return owner + "#" + name + descriptor;
    }
}
