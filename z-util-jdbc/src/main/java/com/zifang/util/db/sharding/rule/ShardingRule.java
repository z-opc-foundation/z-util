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
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * 运行期分片规则：由 {@link ShardingRuleConfiguration} 构建，负责查逻辑表、绑定表与广播表。
 */
public final class ShardingRule {

    private final List<String> dataSourceNames;
    private final Map<String, TableRule> tables;
    private final Map<String, TableRule> tableLookup;
    private final Map<String, List<String>> bindingMap;
    private final Map<String, List<String>> bindingLookup;
    private final Set<String> broadcastTables;
    private final Set<String> broadcastLookup;

    private ShardingRule(List<String> dataSourceNames, Map<String, TableRule> tables,
                         Map<String, List<String>> bindingMap, Set<String> broadcastTables) {
        this.dataSourceNames = Collections.unmodifiableList(dataSourceNames);
        this.tables = Collections.unmodifiableMap(tables);
        Map<String, TableRule> byName = new LinkedHashMap<String, TableRule>();
        for (Map.Entry<String, TableRule> e : tables.entrySet()) {
            byName.put(normalize(e.getKey()), e.getValue());
        }
        this.tableLookup = Collections.unmodifiableMap(byName);
        this.bindingMap = Collections.unmodifiableMap(bindingMap);
        Map<String, List<String>> bindingByName = new LinkedHashMap<String, List<String>>();
        for (Map.Entry<String, List<String>> e : bindingMap.entrySet()) {
            bindingByName.put(normalize(e.getKey()), e.getValue());
        }
        this.bindingLookup = Collections.unmodifiableMap(bindingByName);
        this.broadcastTables = Collections.unmodifiableSet(broadcastTables);
        Set<String> broadcastByName = new LinkedHashSet<String>();
        for (String t : broadcastTables) {
            broadcastByName.add(normalize(t));
        }
        this.broadcastLookup = Collections.unmodifiableSet(broadcastByName);
    }

    private static String normalize(String name) {
        return name == null ? null : name.trim().toLowerCase(Locale.ROOT);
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

    /** 逻辑表名匹配大小写不敏感（SQL 中常见大写表名 T_ORDER）。 */
    public TableRule findTableRule(String logicTable) {
        return logicTable == null ? null : tableLookup.get(normalize(logicTable));
    }

    public boolean hasTableRule(String logicTable) {
        return logicTable != null && tableLookup.containsKey(normalize(logicTable));
    }

    public boolean isBroadcastTable(String logicTable) {
        return logicTable != null && broadcastLookup.contains(normalize(logicTable));
    }

    /**
     * 是否为显式配置的广播表，或未配置表规则的表。
     * 注意：路由写操作不会把未配置表当作广播表，仅显式广播表才全数据源执行。
     */
    public boolean isBroadcastTableOrNoRule(String logicTable) {
        return isBroadcastTable(logicTable) || !hasTableRule(logicTable);
    }

    /** 绑定表的同伴（同组分片键路由一致）。 */
    public List<String> getBindingTables(String logicTable) {
        List<String> peers = logicTable == null ? null : bindingLookup.get(normalize(logicTable));
        return peers == null ? Collections.<String>emptyList() : Collections.unmodifiableList(peers);
    }

    public boolean isBindingTable(String logicTable) {
        List<String> peers = logicTable == null ? null : bindingLookup.get(normalize(logicTable));
        return peers != null && !peers.isEmpty();
    }
}
