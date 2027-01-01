package com.zifang.util.db.routing;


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

    /**
     * 把 SQL 中独立出现的逻辑表名替换为按分片键算出的物理表名。
     * 词法扫描跳过单引号字符串、双引号/反引号标识符中的字面内容以及注释，避免误改数据与注释。
     */
    public String rewrite(String sql, String logicalTable, Object shardKey) {
        if (sql == null || sql.isEmpty()) {
            return sql;
        }
        String physical = physicalTable(logicalTable, shardKey);
        int len = sql.length();
        int logicalLen = logicalTable.length();
        StringBuilder out = new StringBuilder(len + 8);
        int i = 0;
        while (i < len) {
            char c = sql.charAt(i);
            // 行注释 -- 与 #，块注释 /* */，原样保留
            if (c == '-' && i + 1 < len && sql.charAt(i + 1) == '-') {
                int end = sql.indexOf('\n', i);
                if (end < 0) {
                    out.append(sql, i, len);
                    break;
                }
                out.append(sql, i, end + 1);
                i = end + 1;
                continue;
            }
            if (c == '#') {
                int end = sql.indexOf('\n', i);
                if (end < 0) {
                    out.append(sql, i, len);
                    break;
                }
                out.append(sql, i, end + 1);
                i = end + 1;
                continue;
            }
            if (c == '/' && i + 1 < len && sql.charAt(i + 1) == '*') {
                int end = sql.indexOf("*/", i + 2);
                int stop = end < 0 ? len : end + 2;
                out.append(sql, i, stop);
                i = stop;
                continue;
            }
            // 字符串/引用标识符：原样保留（引号内表名不做替换，保持字符串语义）
            if (c == '\'' || c == '"' || c == '`') {
                int j = i + 1;
                while (j < len) {
                    char cj = sql.charAt(j);
                    if (cj == c) {
                        if (j + 1 < len && sql.charAt(j + 1) == c) {
                            j += 2;
                            continue;
                        }
                        j++;
                        break;
                    }
                    if (c == '\'' && cj == '\\' && j + 1 < len) {
                        j += 2;
                        continue;
                    }
                    j++;
                }
                out.append(sql, i, j);
                i = j;
                continue;
            }
            if (isIdentChar(c)) {
                int j = i;
                while (j < len && isIdentChar(sql.charAt(j))) {
                    j++;
                }
                String word = sql.substring(i, j);
                if (word.length() == logicalLen && word.equalsIgnoreCase(logicalTable)) {
                    out.append(physical);
                } else {
                    out.append(word);
                }
                i = j;
                continue;
            }
            out.append(c);
            i++;
        }
        return out.toString();
    }

    private static boolean isIdentChar(char c) {
        return Character.isLetterOrDigit(c) || c == '_' || c == '$';
    }
}
