package com.zifang.util.monitor;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Supplier;

/**
 * 指标注册表
 * 负责管理所有指标的注册和采集
 */
public class MetricsRegistry {

    private static final MetricsRegistry INSTANCE = new MetricsRegistry();
    private final Map<String, MetricEntry> entries = new ConcurrentHashMap<>();
    private volatile boolean enabled = false;

    private MetricsRegistry() {
    }

    /**
     * getInstance方法。
     *
     * @return static MetricsRegistry类型返回值
     */
    public static MetricsRegistry getInstance() {
        return INSTANCE;
    }

    /**
     * 注册一个指标。
     * <p>
     * 语义：
     * <ul>
     *   <li>名称/采集器不能为空，否则抛 {@link IllegalArgumentException}；category 为 null 时归入 CUSTOM；</li>
     *   <li>同名重复注册覆盖采集器与分类；本次未提供的 description/unit 沿用旧条目的元数据；</li>
     *   <li>注册即自动启用监控（{@code enabled = true}），保证自定义指标注册后可被采集。</li>
     * </ul>
     */
    public void register(String name, MetricsSnapshot.Category category, Supplier<Object> provider,
                         String description, String unit) {
        if (name == null || name.trim().isEmpty()) {
            throw new IllegalArgumentException("指标名称不能为空");
        }
        if (provider == null) {
            throw new IllegalArgumentException("指标采集器不能为空: " + name);
        }
        MetricsSnapshot.Category effectiveCategory = category != null ? category : MetricsSnapshot.Category.CUSTOM;
        MetricEntry existing = entries.get(name);
        String effectiveDescription = description != null ? description
                : (existing != null ? existing.getDescription() : null);
        String effectiveUnit = unit != null ? unit
                : (existing != null ? existing.getUnit() : null);
        entries.put(name, new MetricEntry(name, effectiveCategory, provider, effectiveDescription, effectiveUnit));
        enabled = true;
    }

    /**
     * 注册一个指标（简化版本：不提供描述和单位；同名重注册时沿用已有元数据）
     */
    public void register(String name, MetricsSnapshot.Category category, Supplier<Object> provider) {
        register(name, category, provider, null, null);
    }

    /**
     * 注册一个指标（带描述：不提供单位；同名重注册时沿用已有单位）
     */
    public void register(String name, MetricsSnapshot.Category category, Supplier<Object> provider, String description) {
        register(name, category, provider, description, null);
    }

    /**
     * 注销一个指标
     */
    public void unregister(String name) {
        entries.remove(name);
    }

    /**
     * 注销所有指标
     */
    public void clear() {
        entries.clear();
    }

    /**
     * 采集所有指标
     */
    public List<MetricsSnapshot> collect() {
        return collectInternal(null);
    }

    /**
     * 按分类采集指标
     */
    public List<MetricsSnapshot> collect(MetricsSnapshot.Category category) {
        return collectInternal(category);
    }

    private List<MetricsSnapshot> collectInternal(MetricsSnapshot.Category filter) {
        if (!enabled) {
            return Collections.emptyList();
        }
        List<MetricsSnapshot> snapshots = new ArrayList<>();
        for (MetricEntry entry : entries.values()) {
            if (filter != null && entry.getCategory() != filter) {
                continue;
            }
            snapshots.add(snapshotOf(entry));
        }
        return snapshots;
    }

    private MetricsSnapshot snapshotOf(MetricEntry entry) {
        try {
            Object value = entry.getProvider().get();
            return new MetricsSnapshot(
                    entry.getName(),
                    value,
                    entry.getDescription(),
                    entry.getUnit(),
                    entry.getCategory()
            );
        } catch (Exception e) {
            // 采集失败保留元数据，把错误文本作为值交给上层
            return new MetricsSnapshot(
                    entry.getName(),
                    "ERROR: " + e.getMessage(),
                    entry.getDescription(),
                    entry.getUnit(),
                    entry.getCategory()
            );
        }
    }

    /**
     * 获取所有指标名称
     */
    public List<String> getMetricNames() {
        return new ArrayList<>(entries.keySet());
    }

    /**
     * 获取所有指标名称（按分类）
     */
    public List<String> getMetricNames(MetricsSnapshot.Category category) {
        List<String> names = new ArrayList<>();
        for (MetricEntry entry : entries.values()) {
            if (entry.getCategory() == category) {
                names.add(entry.getName());
            }
        }
        return names;
    }

    /**
     * 是否启用
     */
    public boolean isEnabled() {
        return enabled;
    }

    /**
     * 启用/禁用监控
     */
    public void setEnabled(boolean enabled) {
        this.enabled = enabled;
    }

    /**
     * 获取指标条目
     */
    public MetricEntry getEntry(String name) {
        return entries.get(name);
    }

    /**
     * 单个指标的元数据和采集器
     */
    public static class MetricEntry {
        private final String name;
        private final MetricsSnapshot.Category category;
        private final Supplier<Object> provider;
        private final String description;
        private final String unit;

        /**
         * MetricEntry方法。
         * * @param name String类型参数
         *
         * @param category    MetricsSnapshot.Category类型参数
         * @param provider    SupplierObject类型参数
         * @param description String类型参数
         * @param unit        String类型参数
         */
        public MetricEntry(String name, MetricsSnapshot.Category category, Supplier<Object> provider,
                           String description, String unit) {
            this.name = name;
            this.category = category;
            this.provider = provider;
            this.description = description;
            this.unit = unit;
        }

        /**
         * getName方法。
         *
         * @return String类型返回值
         */
        public String getName() {
            return name;
        }

        /**
         * getCategory方法。
         *
         * @return MetricsSnapshot.Category类型返回值
         */
        public MetricsSnapshot.Category getCategory() {
            return category;
        }

        /**
         * getProvider方法。
         *
         * @return Supplier<Object>类型返回值
         */
        public Supplier<Object> getProvider() {
            return provider;
        }

        /**
         * getDescription方法。
         *
         * @return String类型返回值
         */
        public String getDescription() {
            return description;
        }

        /**
         * getUnit方法。
         *
         * @return String类型返回值
         */
        public String getUnit() {
            return unit;
        }
    }
}
