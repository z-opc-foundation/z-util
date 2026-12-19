package com.zifang.util.core.lang.collection;

import com.zifang.util.core.lang.Preconditions;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;

/**
 * 双向映射（对标 Guava BiMap）：key 与 value 都唯一，支持通过 value 反查 key。
 *
 * @param <K> key 类型
 * @param <V> value 类型
 */
public final class BiMap<K, V> {

    private final Map<K, V> forward = new LinkedHashMap<>();

    private final Map<V, K> backward = new LinkedHashMap<>();

    public static <K, V> BiMap<K, V> create() {
        return new BiMap<>();
    }

    public V put(K key, V value) {
        Preconditions.checkNotNull(key, "key");
        Preconditions.checkNotNull(value, "value");
        K existingKey = backward.get(value);
        if (existingKey != null && !existingKey.equals(key)) {
            throw new IllegalArgumentException("value already present: " + value);
        }
        V oldValue = forward.get(key);
        if (oldValue != null && !oldValue.equals(value)) {
            backward.remove(oldValue);
        }
        forward.put(key, value);
        backward.put(value, key);
        return oldValue;
    }

    public V get(K key) {
        return forward.get(key);
    }

    public K inverseGet(V value) {
        return backward.get(value);
    }

    public V remove(K key) {
        V value = forward.remove(key);
        if (value != null) {
            backward.remove(value);
        }
        return value;
    }

    public boolean containsKey(K key) {
        return forward.containsKey(key);
    }

    public boolean containsValue(V value) {
        return backward.containsKey(value);
    }

    public Set<K> keySet() {
        return Collections.unmodifiableSet(forward.keySet());
    }

    public Set<V> values() {
        return Collections.unmodifiableSet(backward.keySet());
    }

    public Map<K, V> asMap() {
        return Collections.unmodifiableMap(forward);
    }

    public BiMap<V, K> inverse() {
        BiMap<V, K> inv = new BiMap<>();
        for (Map.Entry<K, V> e : forward.entrySet()) {
            inv.put(e.getValue(), e.getKey());
        }
        return inv;
    }

    public int size() {
        return forward.size();
    }

    public boolean isEmpty() {
        return forward.isEmpty();
    }

    public void clear() {
        forward.clear();
        backward.clear();
    }

    @Override
    public String toString() {
        return forward.toString();
    }
}
