package com.zifang.util.db.sharding.rule;

import com.zifang.util.db.sharding.config.KeyGenerateStrategyConfiguration;
import com.zifang.util.db.sharding.config.ShardingStrategyConfiguration;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * 运行期逻辑表规则：持有展开后的实际节点、分库/分表策略与主键策略。
 */
public final class TableRule {

    private final String logicTable;
    private final List<ActualDataNode> actualDataNodes;
    private final Map<String, List<String>> tablesByDataSource;
    private final ShardingStrategyConfiguration databaseStrategy;
    private final ShardingStrategyConfiguration tableStrategy;
    private final KeyGenerateStrategyConfiguration keyGenerateStrategy;

    public TableRule(String logicTable, List<ActualDataNode> actualDataNodes,
                     ShardingStrategyConfiguration databaseStrategy,
                     ShardingStrategyConfiguration tableStrategy,
                     KeyGenerateStrategyConfiguration keyGenerateStrategy) {
        this.logicTable = logicTable;
        this.actualDataNodes = Collections.unmodifiableList(new ArrayList<ActualDataNode>(actualDataNodes));
        Map<String, List<String>> byDs = new LinkedHashMap<String, List<String>>();
        for (ActualDataNode node : actualDataNodes) {
            List<String> tables = byDs.get(node.getDataSourceName());
            if (tables == null) {
                tables = new ArrayList<String>();
                byDs.put(node.getDataSourceName(), tables);
            }
            tables.add(node.getActualTable());
        }
        this.tablesByDataSource = Collections.unmodifiableMap(byDs);
        this.databaseStrategy = databaseStrategy == null ? ShardingStrategyConfiguration.none() : databaseStrategy;
        this.tableStrategy = tableStrategy == null ? ShardingStrategyConfiguration.none() : tableStrategy;
        this.keyGenerateStrategy = keyGenerateStrategy;
    }

    public String getLogicTable() {
        return logicTable;
    }

    public List<ActualDataNode> getActualDataNodes() {
        return actualDataNodes;
    }

    public List<String> getDataSourceNames() {
        return new ArrayList<String>(tablesByDataSource.keySet());
    }

    public List<String> getActualTables(String dataSourceName) {
        List<String> tables = tablesByDataSource.get(dataSourceName);
        return tables == null ? Collections.<String>emptyList() : Collections.unmodifiableList(tables);
    }

    public Set<String> allActualTables() {
        Set<String> set = new LinkedHashSet<String>();
        for (ActualDataNode node : actualDataNodes) {
            set.add(node.getActualTable());
        }
        return set;
    }

    public ShardingStrategyConfiguration getDatabaseStrategy() {
        return databaseStrategy;
    }

    public ShardingStrategyConfiguration getTableStrategy() {
        return tableStrategy;
    }

    public KeyGenerateStrategyConfiguration getKeyGenerateStrategy() {
        return keyGenerateStrategy;
    }

    public boolean isProper() {
        return !actualDataNodes.isEmpty();
    }
}
