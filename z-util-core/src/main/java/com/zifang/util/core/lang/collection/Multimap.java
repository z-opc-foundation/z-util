package com.zifang.util.core.lang.collection;

import com.zifang.util.core.lang.Preconditions;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * 多值映射（对标 Guava ArrayListMultimap）：一个 key 对应多个 value，保留插入顺序。
 *
 * @param <K> key 类型
 * @param <V> value 类型
 */
public final class Multimap<K, V> {

    private final Map<K, List<V>> map = new LinkedHashMap<>();

    public static <K, V> Multimap<K, V> create() {
        return new Multimap<>();
    }

    public boolean put(K key, V value) {
        Preconditions.checkNotNull(key, "key");
        return map.computeIfAbsent(key, k -> new ArrayList<>()).add(value);
    }

    public boolean putAll(K key, Iterable<? extends V> values) {
        Preconditions.checkNotNull(key, "key");
        Preconditions.checkNotNull(values, "values");
        List<V> list = map.computeIfAbsent(key, k -> new ArrayList<>());
        boolean changed = false;
        for (V value : values) {
            list.add(value);
            changed = true;
        }
        if (list.isEmpty()) {
            map.remove(key);
        }
        return changed;
    }

    public List<V> get(K key) {
        List<V> values = map.get(key);
        return values == null ? Collections.emptyList() : Collections.unmodifiableList(values);
    }

    public Set<K> keySet() {
        return Collections.unmodifiableSet(map.keySet());
    }

    public Collection<Map.Entry<K, V>> entries() {
        List<Map.Entry<K, V>> entries = new ArrayList<>();
        for (Map.Entry<K, List<V>> e : map.entrySet()) {
            for (V value : e.getValue()) {
                entries.add(new java.util.AbstractMap.SimpleImmutableEntry<>(e.getKey(), value));
            }
        }
        return Collections.unmodifiableList(entries);
    }

    public boolean remove(K key, V value) {
        List<V> values = map.get(key);
        if (values == null) {
            return false;
        }
        boolean removed = values.remove(value);
        if (values.isEmpty()) {
            map.remove(key);
        }
        return removed;
    }

    public List<V> removeAll(K key) {
        List<V> removed = map.remove(key);
        return removed == null ? Collections.emptyList() : Collections.unmodifiableList(removed);
    }

    public boolean containsKey(K key) {
        return map.containsKey(key);
    }

    public boolean containsEntry(K key, V value) {
        List<V> values = map.get(key);
        return values != null && values.contains(value);
    }

    public boolean containsValue(V value) {
        for (List<V> values : map.values()) {
            if (values.contains(value)) {
                return true;
            }
        }
        return false;
    }

    public int size() {
        int total = 0;
        for (List<V> values : map.values()) {
            total += values.size();
        }
        return total;
    }

    public boolean isEmpty() {
        return map.isEmpty();
    }

    public void clear() {
        map.clear();
    }

    public Map<K, Collection<V>> asMap() {
        Map<K, Collection<V>> result = new LinkedHashMap<>();
        for (Map.Entry<K, List<V>> e : map.entrySet()) {
            result.put(e.getKey(), Collections.unmodifiableList(e.getValue()));
        }
        return Collections.unmodifiableMap(result);
    }

    @Override
    public String toString() {
        return map.toString();
    }
}
