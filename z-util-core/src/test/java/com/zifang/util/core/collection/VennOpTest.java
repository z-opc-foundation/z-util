package com.zifang.util.core.collection;

import com.zifang.util.core.lang.collection.Venn;
import org.junit.jupiter.api.Test;

import java.util.Arrays;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * VennOpTest类。
 */
public class VennOpTest {
    @Test
    /**
     * test0方法。
     */
    public void test0() {
        List<String> l1 = Arrays.asList("0", "1", "2", "3", "3");
        List<String> l2 = Arrays.asList("2", "3", "4", "4");

        Venn<String> venn = new Venn<>(l1, l2);

        assertEquals(5, venn.unionCount());
        assertEquals(5, venn.union().size());
        assertEquals(2, venn.intersection().size());
        assertEquals(2, venn.intersectionCount());
        assertEquals(2, venn.intersectionLeft().size());
        assertEquals(1, venn.intersectionRight().size());
    }
}
