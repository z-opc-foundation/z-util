package com.zifang.util.zlang.vm;

import com.zifang.util.zlang.ZLangException;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * 词法作用域链：首次赋值即声明（lua 风格）——链上已存在则就地覆盖，
 * 否则在当前作用域定义。只有函数调用建新作用域，块不建新作用域。
 */
public final class ZScope {

    private final ZScope parent;
    private final Map<String, Object> values = new LinkedHashMap<>();

    public ZScope(ZScope parent) {
        this.parent = parent;
    }

    public Object get(String name, int line) {
        for (ZScope scope = this; scope != null; scope = scope.parent) {
            if (scope.values.containsKey(name)) {
                return scope.values.get(name);
            }
        }
        throw new ZLangException("未定义变量: " + name, line);
    }

    public boolean has(String name) {
        for (ZScope scope = this; scope != null; scope = scope.parent) {
            if (scope.values.containsKey(name)) {
                return true;
            }
        }
        return false;
    }

    public void assign(String name, Object value) {
        for (ZScope scope = this; scope != null; scope = scope.parent) {
            if (scope.values.containsKey(name)) {
                scope.values.put(name, value);
                return;
            }
        }
        values.put(name, value);
    }

    public void define(String name, Object value) {
        values.put(name, value);
    }

    /** 自外到内合并的可见变量快照（调试器查看变量用） */
    public Map<String, Object> snapshot() {
        Map<String, Object> out = new LinkedHashMap<>();
        java.util.List<ZScope> chain = new java.util.ArrayList<>();
        for (ZScope scope = this; scope != null; scope = scope.parent) {
            chain.add(scope);
        }
        for (int i = chain.size() - 1; i >= 0; i--) {
            out.putAll(chain.get(i).values);
        }
        return out;
    }

    /** 当前作用域自身的变量快照（不含父链；模块导出用） */
    public Map<String, Object> ownSnapshot() {
        return new LinkedHashMap<>(values);
    }

    public void putAll(Map<String, Object> source) {
        if (source != null) {
            values.putAll(source);
        }
    }
}
