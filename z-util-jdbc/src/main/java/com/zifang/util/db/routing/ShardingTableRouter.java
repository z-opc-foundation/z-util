package com.zifang.util.db.routing;

import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 分表路由器：把逻辑表名改写为「逻辑表_分片号」物理表名，并负责 SQL 文本中的表名改写。
 * <p>
 * 分片号由 {@link ShardingStrategy} 按分片键计算；改写用词边界匹配，
 * 已经带后缀的物理表名（如 {@code t_order_3}）不会被 {@code t_order} 误伤，
 * 因为下划线属于正则的单词字符，{@code t_order} 与 {@code _} 之间没有边界。
 */
public class ShardingTableRouter {

    private final ShardingStrategy strategy;
    private final int shardCount;

    public ShardingTableRouter(ShardingStrategy strategy, int shardCount) {
        if (shardCount <= 0) {
            throw new IllegalArgumentException("shardCount 必须为正数: " + shardCount);
        }
        this.strategy = strategy == null ? ShardingStrategy.hashMod() : strategy;
        this.shardCount = shardCount;
    }

    public ShardingTableRouter(int shardCount) {
        this(ShardingStrategy.hashMod(), shardCount);
    }

    public int shardCount() {
        return shardCount;
    }

    public int shardIndex(Object shardKey) {
        return strategy.shardFor(shardKey, shardCount);
    }

    /** 物理表名：{@code logicalTable + "_" + index}。 */
    public String physicalTable(String logicalTable, Object shardKey) {
        if (logicalTable == null || logicalTable.isEmpty()) {
            throw new IllegalArgumentException("logicalTable 不能为空");
        }
        return logicalTable + "_" + shardIndex(shardKey);
    }

    /** 把 SQL 中所有独立出现的逻辑表名替换为按分片键算出的物理表名。 */
    public String rewrite(String sql, String logicalTable, Object shardKey) {
        if (sql == null || sql.isEmpty()) {
            return sql;
        }
        String physical = physicalTable(logicalTable, shardKey);
        Pattern pattern = Pattern.compile("(?<![A-Za-z0-9_])" + Pattern.quote(logicalTable) + "(?![A-Za-z0-9_])",
                Pattern.CASE_INSENSITIVE);
        return pattern.matcher(sql).replaceAll(Matcher.quoteReplacement(physical));
    }
}
