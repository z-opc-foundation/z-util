package com.zifang.util.core.lang.beans.tuples;


import com.zifang.util.core.lang.tuples.Pair;
import org.junit.jupiter.api.Test;

import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;

/**
 * UnitTest类。
 */
public class UnitTest {

    @Test
    /**
     * toMap方法。
     */
    public void toMap() {
        Pair<String, String> pair = new Pair<>("a", "b");
        Map<String, Object> map = pair.toMap();
        assertNotNull(map);
        assertEquals(2, map.size());
        assertEquals("a", map.get("a"));
        assertEquals("b", map.get("b"));
    }
}
