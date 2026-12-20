package com.zifang.util.db.sharding.rule;

import com.zifang.util.db.sharding.config.KeyGenerateStrategyConfiguration;
import com.zifang.util.db.sharding.config.ShardingRuleConfiguration;
import com.zifang.util.db.sharding.config.ShardingStrategyConfiguration;
import com.zifang.util.db.sharding.config.TableRuleConfiguration;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * 运行期分片规则：由 {@link ShardingRuleConfiguration} 构建，负责查逻辑表、绑定表与广播表。
 */
public final class ShardingRule {

    private final List<String> dataSourceNames;
    private final Map<String, TableRule> tables;
    private final Map<String, List<String>> bindingMap;
    private final Set<String> broadcastTables;

    private ShardingRule(List<String> dataSourceNames, Map<String, TableRule> tables,
                         Map<String, List<String>> bindingMap, Set<String> broadcastTables) {
        this.dataSourceNames = Collections.unmodifiableList(dataSourceNames);
        this.tables = Collections.unmodifiableMap(tables);
        this.bindingMap = Collections.unmodifiableMap(bindingMap);
        this.broadcastTables = Collections.unmodifiableSet(broadcastTables);
    }

    public static ShardingRule build(ShardingRuleConfiguration configuration) {
        if (configuration == null) {
            throw new IllegalArgumentException("分片规则配置不能为空");
        }
        List<String> dsNames = new ArrayList<String>(configuration.getDataSourceNames());
        Map<String, TableRule> tables = new LinkedHashMap<String, TableRule>();
        for (TableRuleConfiguration cfg : configuration.getTables().values()) {
            List<ActualDataNode> nodes = ActualDataNode.parse(cfg.getLogicTable(), cfg.getActualDataNodes());
            for (ActualDataNode node : nodes) {
                if (!dsNames.contains(node.getDataSourceName())) {
                    dsNames.add(node.getDataSourceName());
                }
            }
            ShardingStrategyConfiguration db = cfg.getDatabaseStrategy();
            ShardingStrategyConfiguration table = cfg.getTableStrategy();
            KeyGenerateStrategyConfiguration keyGen = cfg.getKeyGenerateStrategy();
            TableRule rule = new TableRule(cfg.getLogicTable(), nodes, db, table, keyGen);
            tables.put(cfg.getLogicTable(), rule);
        }
        Map<String, List<String>> binding = new LinkedHashMap<String, List<String>>();
        for (List<String> group : configuration.getBindingGroups()) {
            for (String t : group) {
                List<String> peers = binding.get(t);
                if (peers == null) {
                    peers = new ArrayList<String>();
                    binding.put(t, peers);
                }
                for (String other : group) {
                    if (!other.equals(t) && !peers.contains(other)) {
                        peers.add(other);
                    }
                }
            }
        }
        Set<String> broadcast = new LinkedHashSet<String>(configuration.getBroadcastTables());
        return new ShardingRule(dsNames, tables, binding, broadcast);
    }

    public List<String> getDataSourceNames() {
        return dataSourceNames;
    }

    public Map<String, TableRule> getTables() {
        return tables;
    }

    public TableRule findTableRule(String logicTable) {
        return tables.get(logicTable);
    }

    public boolean hasTableRule(String logicTable) {
        return tables.containsKey(logicTable);
    }

    public boolean isBroadcastTable(String logicTable) {
        return broadcastTables.contains(logicTable);
    }

    public boolean isBroadcastTableOrNoRule(String logicTable) {
        return broadcastTables.contains(logicTable) || !tables.containsKey(logicTable);
    }

    /** 绑定表的同伴（同组分片键路由一致）。 */
    public List<String> getBindingTables(String logicTable) {
        List<String> peers = bindingMap.get(logicTable);
        return peers == null ? Collections.<String>emptyList() : Collections.unmodifiableList(peers);
    }

    public boolean isBindingTable(String logicTable) {
        List<String> peers = bindingMap.get(logicTable);
        return peers != null && !peers.isEmpty();
    }
}
