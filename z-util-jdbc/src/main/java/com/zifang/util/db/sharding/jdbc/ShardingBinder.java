package com.zifang.util.db.sharding.jdbc;

import com.zifang.util.db.sharding.sql.ParameterBinder;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * JDBC 侧参数绑定器：按 {@code ?} 位置（0 起）或 {@code :name} 命名取值。
 */
public final class ShardingBinder implements ParameterBinder {

    private final List<Object> positional = new ArrayList<Object>();
    private final Map<String, Object> named = new LinkedHashMap<String, Object>();

    public ShardingBinder set(int index, Object value) {
        while (positional.size() <= index) {
            positional.add(null);
        }
        positional.set(index, value);
        return this;
    }

    public ShardingBinder set(String name, Object value) {
        named.put(name, value);
        return this;
    }

    public ShardingBinder add(Object value) {
        positional.add(value);
        return this;
    }

    public List<Object> positionalValues() {
        return Collections.unmodifiableList(positional);
    }

    public int size() {
        return positional.size();
    }

    public void clear() {
        positional.clear();
        named.clear();
    }

    /** 复制当前绑定快照（批处理 addBatch 时使用）。 */
    public ShardingBinder copy() {
        ShardingBinder copy = new ShardingBinder();
        copy.positional.addAll(positional);
        copy.named.putAll(named);
        return copy;
    }

    @Override
    public Object valueAt(int index) {
        return index >= 0 && index < positional.size() ? positional.get(index) : null;
    }

    @Override
    public boolean hasValueAt(int index) {
        return index >= 0 && index < positional.size();
    }

    @Override
    public Object valueOf(String name) {
        return named.get(name);
    }

    @Override
    public boolean hasValueOf(String name) {
        return named.containsKey(name);
    }
}
