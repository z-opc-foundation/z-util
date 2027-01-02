package com.zifang.util.db.sharding.config;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 分库分表规则总配置：数据源名清单、表规则、绑定表、广播表。
 */
public final class ShardingRuleConfiguration {

    private final List<String> dataSourceNames = new ArrayList<String>();
    private final Map<String, TableRuleConfiguration> tables = new LinkedHashMap<String, TableRuleConfiguration>();
    private final List<List<String>> bindingGroups = new ArrayList<List<String>>();
    private final List<String> broadcastTables = new ArrayList<String>();

    public ShardingRuleConfiguration dataSourceNames(Collection<String> names) {
        this.dataSourceNames.clear();
        if (names != null) {
            this.dataSourceNames.addAll(names);
        }
        return this;
    }

    public ShardingRuleConfiguration dataSourceNames(String... names) {
        this.dataSourceNames.clear();
        if (names != null) {
            this.dataSourceNames.addAll(Arrays.asList(names));
        }
        return this;
    }

    public ShardingRuleConfiguration addTable(TableRuleConfiguration table) {
        if (table == null) {
            throw new IllegalArgumentException("表规则不能为空");
        }
        tables.put(table.getLogicTable(), table);
        return this;
    }

    public ShardingRuleConfiguration bindingTables(String... logicTables) {
        if (logicTables != null && logicTables.length > 1) {
            bindingGroups.add(new ArrayList<String>(Arrays.asList(logicTables)));
        }
        return this;
    }

    public ShardingRuleConfiguration broadcastTables(String... tables) {
        if (tables != null) {
            this.broadcastTables.addAll(Arrays.asList(tables));
        }
        return this;
    }

    public List<String> getDataSourceNames() {
        return Collections.unmodifiableList(dataSourceNames);
    }

    public Map<String, TableRuleConfiguration> getTables() {
        return Collections.unmodifiableMap(tables);
    }

    public List<List<String>> getBindingGroups() {
        return Collections.unmodifiableList(bindingGroups);
    }

    public List<String> getBroadcastTables() {
        return Collections.unmodifiableList(broadcastTables);
    }
}
