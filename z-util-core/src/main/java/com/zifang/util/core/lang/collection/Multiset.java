package com.zifang.util.core.lang.collection;

import com.zifang.util.core.lang.Preconditions;

import java.util.Collection;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;

/**
 * 多重集合（对标 Guava Multiset）：元素可重复出现，保留插入顺序并维护每个元素的出现次数。
 *
 * @param <E> 元素类型
 */
public final class Multiset<E> {

    private final Map<E, Integer> counts = new LinkedHashMap<>();

    public static <E> Multiset<E> create() {
        return new Multiset<>();
    }

    public static <E> Multiset<E> create(Iterable<? extends E> elements) {
        Multiset<E> multiset = new Multiset<>();
        multiset.addAll(elements);
        return multiset;
    }

    public int add(E element) {
        return add(element, 1);
    }

    public int add(E element, int occurrences) {
        Preconditions.checkNotNull(element, "element");
        Preconditions.checkArgument(occurrences >= 0, "occurrences must be >= 0: %s", occurrences);
        if (occurrences == 0) {
            return count(element);
        }
        int old = counts.getOrDefault(element, 0);
        counts.put(element, old + occurrences);
        return old;
    }

    public boolean addAll(Iterable<? extends E> elements) {
        Preconditions.checkNotNull(elements, "elements");
        boolean changed = false;
        for (E element : elements) {
            add(element);
            changed = true;
        }
        return changed;
    }

    public int remove(E element) {
        return remove(element, 1);
    }

    public int remove(E element, int occurrences) {
        Preconditions.checkNotNull(element, "element");
        Preconditions.checkArgument(occurrences >= 0, "occurrences must be >= 0: %s", occurrences);
        if (occurrences == 0) {
            return count(element);
        }
        int old = counts.getOrDefault(element, 0);
        if (old == 0) {
            return 0;
        }
        int newCount = old - occurrences;
        if (newCount <= 0) {
            counts.remove(element);
        } else {
            counts.put(element, newCount);
        }
        return old;
    }

    public int setCount(E element, int count) {
        Preconditions.checkNotNull(element, "element");
        Preconditions.checkArgument(count >= 0, "count must be >= 0: %s", count);
        int old = count(element);
        if (count == 0) {
            counts.remove(element);
        } else {
            counts.put(element, count);
        }
        return old;
    }

    public boolean contains(E element) {
        return count(element) > 0;
    }

    public int count(E element) {
        Integer c = counts.get(element);
        return c == null ? 0 : c;
    }

    public Set<E> elementSet() {
        return Collections.unmodifiableSet(counts.keySet());
    }

    public Set<Map.Entry<E, Integer>> entrySet() {
        return Collections.unmodifiableSet(counts.entrySet());
    }

    public int size() {
        long total = 0;
        for (Integer c : counts.values()) {
            total += c;
        }
        return (int) Math.min(total, Integer.MAX_VALUE);
    }

    public boolean isEmpty() {
        return counts.isEmpty();
    }

    public void clear() {
        counts.clear();
    }

    public Map<E, Integer> asMap() {
        return Collections.unmodifiableMap(counts);
    }

    @Override
    public String toString() {
        return counts.toString();
    }
}
