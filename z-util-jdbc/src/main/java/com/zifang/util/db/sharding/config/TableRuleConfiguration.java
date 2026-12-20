package com.zifang.util.db.sharding.config;

/**
 * 逻辑表分片规则配置。
 */
public final class TableRuleConfiguration {

    private final String logicTable;
    private String actualDataNodes;
    private ShardingStrategyConfiguration databaseStrategy = ShardingStrategyConfiguration.none();
    private ShardingStrategyConfiguration tableStrategy = ShardingStrategyConfiguration.none();
    private KeyGenerateStrategyConfiguration keyGenerateStrategy;

    public TableRuleConfiguration(String logicTable) {
        if (logicTable == null || logicTable.trim().isEmpty()) {
            throw new IllegalArgumentException("逻辑表名不能为空");
        }
        this.logicTable = logicTable.trim();
    }

    public String getLogicTable() {
        return logicTable;
    }

    public String getActualDataNodes() {
        return actualDataNodes;
    }

    public TableRuleConfiguration actualDataNodes(String actualDataNodes) {
        this.actualDataNodes = actualDataNodes;
        return this;
    }

    /** 单库多表简写：等价于 {@code ds.t_0,ds.t_1,...}。 */
    public TableRuleConfiguration tableSuffixes(String dataSourceName, String logicTable, int count) {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < count; i++) {
            if (i > 0) {
                sb.append(',');
            }
            sb.append(dataSourceName).append('.').append(logicTable).append('_').append(i);
        }
        this.actualDataNodes = sb.toString();
        return this;
    }

    public ShardingStrategyConfiguration getDatabaseStrategy() {
        return databaseStrategy;
    }

    public TableRuleConfiguration databaseStrategy(ShardingStrategyConfiguration databaseStrategy) {
        this.databaseStrategy = databaseStrategy == null ? ShardingStrategyConfiguration.none() : databaseStrategy;
        return this;
    }

    public ShardingStrategyConfiguration getTableStrategy() {
        return tableStrategy;
    }

    public TableRuleConfiguration tableStrategy(ShardingStrategyConfiguration tableStrategy) {
        this.tableStrategy = tableStrategy == null ? ShardingStrategyConfiguration.none() : tableStrategy;
        return this;
    }

    public KeyGenerateStrategyConfiguration getKeyGenerateStrategy() {
        return keyGenerateStrategy;
    }

    public TableRuleConfiguration keyGenerateStrategy(KeyGenerateStrategyConfiguration keyGenerateStrategy) {
        this.keyGenerateStrategy = keyGenerateStrategy;
        return this;
    }
}
