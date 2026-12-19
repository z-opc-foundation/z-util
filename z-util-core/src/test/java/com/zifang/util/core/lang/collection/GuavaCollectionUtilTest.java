package com.zifang.util.core.lang.collection;

import org.junit.jupiter.api.Test;

import java.util.Arrays;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class GuavaCollectionUtilTest {

    @Test
    void 区间支持开闭边界包含与交集跨度() {
        Range<Integer> closed = Range.closed(1, 5);
        Range<Integer> open = Range.open(1, 5);
        assertTrue(closed.contains(1));
        assertTrue(closed.contains(5));
        assertFalse(open.contains(1));
        assertFalse(open.contains(5));
        assertTrue(open.contains(3));
        assertTrue(Range.closed(1, 1).contains(1));
        assertTrue(Range.atLeast(2).contains(100));
        assertFalse(Range.atLeast(2).contains(1));
        assertTrue(Range.lessThan(2).contains(-100));
        assertFalse(Range.lessThan(2).contains(2));
        assertTrue(Range.all().contains(Integer.MIN_VALUE));
        assertTrue(Range.atMost(3).contains(3));
        assertTrue(Range.greaterThan(3).contains(4));
        assertFalse(Range.greaterThan(3).contains(3));
        assertTrue(Range.singleton("x").contains("x"));

        assertTrue(Range.closed(1, 3).isConnected(Range.closed(3, 5)));
        assertFalse(Range.closed(1, 3).isConnected(Range.open(3, 5)));
        assertFalse(Range.closedOpen(1, 3).isConnected(Range.closed(3, 5)));

        assertTrue(Range.closed(1, 5).encloses(Range.open(2, 4)));
        assertFalse(Range.open(1, 5).encloses(Range.closed(1, 5)));
        assertTrue(Range.closed(1, 5).encloses(Range.closed(1, 5)));
        assertTrue(Range.all().encloses(Range.closed(1, 5)));

        assertEquals(Range.closed(2, 3), Range.closed(1, 3).intersection(Range.closed(2, 5)));
        assertEquals(Range.closedOpen(2, 3), Range.closed(1, 3).intersection(Range.closedOpen(2, 3)));
        assertEquals(Range.open(2, 3), Range.closedOpen(2, 3).intersection(Range.openClosed(2, 3)));
        assertThrows(IllegalArgumentException.class, () -> Range.closed(1, 2).intersection(Range.closed(3, 4)));

        assertEquals(Range.closed(1, 5), Range.closed(1, 3).span(Range.closed(3, 5)));
        assertEquals(Range.open(1, 5), Range.open(1, 3).span(Range.open(3, 5)));
        assertEquals(Range.atMost(5), Range.closed(1, 3).span(Range.atMost(5)));
        assertFalse(Range.closed(1, 1).isEmpty());

        assertEquals("[1..5]", Range.closed(1, 5).toString());
        assertEquals("(1..5)", Range.open(1, 5).toString());
        assertEquals("(1..5]", Range.openClosed(1, 5).toString());
        assertEquals(Range.closed(1, 5), Range.range(1, BoundType.CLOSED, 5, BoundType.CLOSED));
        assertThrows(IllegalArgumentException.class, () -> Range.closed(5, 1));
        assertThrows(IllegalArgumentException.class, () -> Range.open(1, 1));
    }

    @Test
    void 多重集合计数与增删() {
        Multiset<String> ms = Multiset.create(Arrays.asList("a", "b", "a"));
        assertEquals(3, ms.size());
        assertEquals(2, ms.count("a"));
        assertEquals(1, ms.add("b"));
        assertEquals(2, ms.count("b"));
        assertEquals(2, ms.remove("a"));
        assertEquals(1, ms.count("a"));
        assertEquals(1, ms.remove("a"));
        assertEquals(0, ms.count("a"));
        assertEquals(2, ms.setCount("b", 5));
        assertEquals(5, ms.count("b"));
        assertEquals(5, ms.setCount("b", 0));
        assertFalse(ms.contains("b"));
        ms.add("x", 3);
        assertTrue(ms.contains("x"));
        assertTrue(ms.elementSet().contains("x"));
        assertEquals(1, ms.entrySet().size());
        assertFalse(ms.isEmpty());
        ms.clear();
        assertTrue(ms.isEmpty());
        assertThrows(IllegalArgumentException.class, () -> ms.add("z", -1));
    }

    @Test
    void 多值映射按key聚合与删除() {
        Multimap<String, Integer> mm = Multimap.create();
        assertTrue(mm.put("a", 1));
        mm.put("a", 2);
        mm.putAll("b", Arrays.asList(3, 4));
        assertEquals(4, mm.size());
        assertEquals(Arrays.asList(1, 2), mm.get("a"));
        assertTrue(mm.get("missing").isEmpty());
        assertTrue(mm.containsKey("a"));
        assertTrue(mm.containsEntry("a", 2));
        assertTrue(mm.containsValue(4));
        assertEquals(4, mm.entries().size());
        assertTrue(mm.remove("a", 1));
        assertEquals(3, mm.size());
        assertEquals(Arrays.asList(2), mm.removeAll("a"));
        assertFalse(mm.containsKey("a"));
        assertEquals(1, mm.keySet().size());
        assertEquals(2, mm.asMap().get("b").size());
        assertFalse(mm.putAll("c", Arrays.asList()));
        assertFalse(mm.containsKey("c"));
        mm.clear();
        assertTrue(mm.isEmpty());
    }

    @Test
    void 双向映射保证value唯一并支持反向查询() {
        BiMap<String, Integer> bimap = BiMap.create();
        bimap.put("a", 1);
        bimap.put("b", 2);
        assertEquals(Integer.valueOf(1), bimap.get("a"));
        assertEquals("a", bimap.inverseGet(1));
        assertTrue(bimap.containsKey("b"));
        assertTrue(bimap.containsValue(2));
        assertEquals(2, bimap.size());
        assertEquals(1, bimap.put("a", 3));
        assertEquals("a", bimap.inverseGet(3));
        assertEquals(null, bimap.inverseGet(1));
        assertThrows(IllegalArgumentException.class, () -> bimap.put("c", 2));
        assertEquals(Integer.valueOf(3), bimap.remove("a"));
        assertFalse(bimap.containsValue(3));
        BiMap<Integer, String> inverse = bimap.inverse();
        assertEquals("b", inverse.get(2));
        assertTrue(bimap.asMap().containsKey("b"));
        bimap.clear();
        assertTrue(bimap.isEmpty());
        assertThrows(NullPointerException.class, () -> bimap.put(null, 1));
    }

    @Test
    void 表格支持行列索引与视图() {
        Table<String, String, Integer> table = Table.create();
        table.put("r1", "c1", 1);
        table.put("r1", "c2", 2);
        table.put("r2", "c1", 3);
        assertEquals(Integer.valueOf(1), table.get("r1", "c1"));
        assertEquals(Integer.valueOf(3), table.get("r2", "c1"));
        assertEquals(3, table.size());
        assertTrue(table.contains("r1", "c2"));
        assertFalse(table.contains("r2", "c2"));
        assertTrue(table.containsRow("r2"));
        assertTrue(table.containsColumn("c2"));
        assertTrue(table.containsValue(2));
        assertEquals(2, table.row("r1").size());
        assertEquals(2, table.column("c1").size());
        assertEquals(2, table.rowKeySet().size());
        assertEquals(2, table.columnKeySet().size());
        assertEquals(2, table.rowMap().size());
        assertEquals(Integer.valueOf(2), table.remove("r1", "c2"));
        assertFalse(table.contains("r1", "c2"));
        assertEquals(2, table.size());
        table.remove("r2", "c1");
        assertFalse(table.containsRow("r2"));
        table.clear();
        assertTrue(table.isEmpty());
        assertTrue(table.row("missing").isEmpty());
        assertThrows(NullPointerException.class, () -> table.put(null, "c", 1));
    }
}
