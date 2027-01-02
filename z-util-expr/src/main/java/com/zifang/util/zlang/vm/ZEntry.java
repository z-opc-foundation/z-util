package com.zifang.util.zlang.vm;

/** Map 迭代条目的自有包装（getKey/getValue 公开可反射，避开 JDK 内部类 JPMS 封锁） */
public final class ZEntry {

    public final Object key;
    public final Object value;

    public ZEntry(Object key, Object value) {
        this.key = key;
        this.value = value;
    }

    public Object getKey() {
        return key;
    }

    public Object getValue() {
        return value;
    }
}
