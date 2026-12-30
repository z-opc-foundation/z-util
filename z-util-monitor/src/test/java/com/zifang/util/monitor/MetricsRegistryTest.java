package com.zifang.util.monitor;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * MetricsRegistry 注册语义与采集行为测试（单例状态下做隔离清理）。
 */
class MetricsRegistryTest {

    private static final String NAME_A = "__test_metric_a__";
    private static final String NAME_B = "__test_metric_b__";

    private MetricsRegistry registry;
    private boolean originalEnabled;

    @BeforeEach
    void setUp() {
        registry = MetricsRegistry.getInstance();
        originalEnabled = registry.isEnabled();
        registry.unregister(NAME_A);
        registry.unregister(NAME_B);
    }

    @AfterEach
    void tearDown() {
        registry.unregister(NAME_A);
        registry.unregister(NAME_B);
        registry.setEnabled(originalEnabled);
    }

    @Test
    void registerValidatesNameAndProvider() {
        assertThrows(IllegalArgumentException.class, () ->
                registry.register(null, MetricsSnapshot.Category.CUSTOM, () -> 1));
        assertThrows(IllegalArgumentException.class, () ->
                registry.register("  ", MetricsSnapshot.Category.CUSTOM, () -> 1));
        assertThrows(IllegalArgumentException.class, () ->
                registry.register(NAME_A, MetricsSnapshot.Category.CUSTOM, null));
    }

    @Test
    void registerAutoEnablesAndCollectsMetadata() {
        registry.setEnabled(false);
        registry.register(NAME_A, MetricsSnapshot.Category.CUSTOM, () -> 42, "回答数", "次");
        assertTrue(registry.isEnabled(), "注册指标后应自动启用采集");
        assertNotNull(registry.getEntry(NAME_A));
        assertEquals("回答数", registry.getEntry(NAME_A).getDescription());
        assertEquals("次", registry.getEntry(NAME_A).getUnit());

        List<MetricsSnapshot> snapshots = registry.collect(MetricsSnapshot.Category.CUSTOM);
        Map<String, MetricsSnapshot> byName = snapshots.stream()
                .collect(Collectors.toMap(MetricsSnapshot::getName, s -> s));
        MetricsSnapshot snapshot = byName.get(NAME_A);
        assertNotNull(snapshot);
        assertEquals(42, snapshot.getValue());
        assertEquals("回答数", snapshot.getDescription());
        assertEquals("次", snapshot.getUnit());
        assertEquals(MetricsSnapshot.Category.CUSTOM, snapshot.getCategory());
    }

    @Test
    void reRegisterPreservesDescriptionAndUnitWhenOmitted() {
        registry.register(NAME_A, MetricsSnapshot.Category.CUSTOM, () -> 1, "描述", "bytes");
        // 简化重载未提供 description/unit，应沿用已有元数据，同时替换采集器
        registry.register(NAME_A, MetricsSnapshot.Category.CUSTOM, () -> 2);
        MetricsRegistry.MetricEntry entry = registry.getEntry(NAME_A);
        assertEquals("描述", entry.getDescription());
        assertEquals("bytes", entry.getUnit());
        assertEquals(2, entry.getProvider().get());

        // 显式提供新描述只覆盖描述，单位沿用
        registry.register(NAME_A, MetricsSnapshot.Category.CUSTOM, () -> 3, "新描述");
        entry = registry.getEntry(NAME_A);
        assertEquals("新描述", entry.getDescription());
        assertEquals("bytes", entry.getUnit());
    }

    @Test
    void nullCategoryDefaultsToCustom() {
        registry.register(NAME_A, null, () -> 1);
        assertEquals(MetricsSnapshot.Category.CUSTOM, registry.getEntry(NAME_A).getCategory());
    }

    @Test
    void providerFailureKeepsMetadataAndReportsErrorValue() {
        registry.register(NAME_A, MetricsSnapshot.Category.CUSTOM, () -> {
            throw new IllegalStateException("boom");
        }, "错误指标", "ms");
        MetricsSnapshot snapshot = registry.collect(MetricsSnapshot.Category.CUSTOM).stream()
                .filter(s -> NAME_A.equals(s.getName()))
                .findFirst().orElse(null);
        assertNotNull(snapshot);
        assertEquals("ERROR: boom", snapshot.getValue());
        assertEquals("错误指标", snapshot.getDescription());
        assertEquals("ms", snapshot.getUnit());
        assertEquals(MetricsSnapshot.Category.CUSTOM, snapshot.getCategory());
    }

    @Test
    void disabledRegistryCollectsEmptyAndRegistrationReenables() {
        registry.setEnabled(false);
        assertTrue(registry.collect().isEmpty());
        assertTrue(registry.collect(MetricsSnapshot.Category.CUSTOM).isEmpty());
        assertFalse(registry.isEnabled());

        registry.register(NAME_A, MetricsSnapshot.Category.JVM, () -> 7);
        assertTrue(registry.isEnabled(), "注册新指标应重新启用采集");
        registry.register(NAME_B, MetricsSnapshot.Category.CUSTOM, () -> 8);

        List<MetricsSnapshot> jvm = registry.collect(MetricsSnapshot.Category.JVM);
        assertTrue(jvm.stream().anyMatch(s -> NAME_A.equals(s.getName())
                && Integer.valueOf(7).equals(s.getValue())));
        assertFalse(jvm.stream().anyMatch(s -> NAME_B.equals(s.getName())));
        List<MetricsSnapshot> custom = registry.collect(MetricsSnapshot.Category.CUSTOM);
        assertTrue(custom.stream().anyMatch(s -> NAME_B.equals(s.getName())
                && Integer.valueOf(8).equals(s.getValue())));
        assertTrue(registry.getMetricNames(MetricsSnapshot.Category.CUSTOM).contains(NAME_B));
    }
}
