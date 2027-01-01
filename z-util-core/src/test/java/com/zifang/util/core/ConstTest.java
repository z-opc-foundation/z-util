package com.zifang.util.core;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/**
 * ConstTest类。
 */
public class ConstTest {

    @Test
    public void testOperateSystemClassInitializesSafely() {
        assertNotNull(Const.OperateSystem.LOCAL_OPERATE_SYSTEM);
        assertNotNull(Const.OperateSystem.LOCAL_OPERATE_SYSTEM.getSystem());
        assertNotNull(Const.OperateSystem.LOCAL_OPERATE_SYSTEM.getLowerSystem());
    }

    @Test
    public void testGetListReturnsAllSystems() {
        List<Const.OperateSystem> list = Const.OperateSystem.WINDOWS.getList();
        assertNotNull(list);
        assertTrue(list.size() >= 7);
        assertTrue(list.contains(Const.OperateSystem.WINDOWS));
        assertTrue(list.contains(Const.OperateSystem.Mac));
        assertTrue(list.contains(Const.OperateSystem.LINUX));
        assertTrue(list.contains(Const.OperateSystem.UnKnown));
    }

    @Test
    public void testGetOperateSystemMapsOsName() {
        assertEquals(Const.OperateSystem.WINDOWS,
                Const.OperateSystem.UnKnown.getOperateSystem("Windows 11"));
        assertEquals(Const.OperateSystem.Mac,
                Const.OperateSystem.UnKnown.getOperateSystem("Mac OS X"));
        assertEquals(Const.OperateSystem.LINUX,
                Const.OperateSystem.UnKnown.getOperateSystem("Linux 6.1"));
        assertEquals(Const.OperateSystem.UnKnown,
                Const.OperateSystem.UnKnown.getOperateSystem("SomeUnknownSystem"));
        assertEquals(Const.OperateSystem.UnKnown,
                Const.OperateSystem.UnKnown.getOperateSystem(null));
    }

    @Test
    public void testCanInstantiateOperateSystem() {
        Const.OperateSystem custom = new Const.OperateSystem("Custom", "custom");
        assertEquals("Custom", custom.getSystem());
        assertEquals("custom", custom.getLowerSystem());
    }
}
