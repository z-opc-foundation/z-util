package com.zifang.util.db.sharding.rule;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * 实际数据节点：{@code ds_name.table_name}，由 {@code actualDataNodes} 表达式展开得到。
 */
public final class ActualDataNode {

    private final String dataSourceName;
    private final String logicTable;
    private final String actualTable;

    public ActualDataNode(String dataSourceName, String logicTable, String actualTable) {
        this.dataSourceName = dataSourceName;
        this.logicTable = logicTable;
        this.actualTable = actualTable;
    }

    public String getDataSourceName() {
        return dataSourceName;
    }

    public String getLogicTable() {
        return logicTable;
    }

    public String getActualTable() {
        return actualTable;
    }

    @Override
    public String toString() {
        return dataSourceName + "." + actualTable;
    }

    /**
     * 解析 actualDataNodes 表达式：
     * <ul>
     *   <li>{@code ds_${0..1}.t_order_${0..3}} —— 数据源与表都带范围展开</li>
     *   <li>{@code ds0.t_order_0,ds0.t_order_1} —— 逗号分隔的节点列表</li>
     *   <li>{@code ds0.t_order} —— 单节点（不拆表）</li>
     * </ul>
     */
    public static List<ActualDataNode> parse(String logicTable, String expression) {
        if (expression == null || expression.trim().isEmpty()) {
            return Collections.emptyList();
        }
        List<ActualDataNode> result = new ArrayList<ActualDataNode>();
        for (String raw : expression.split(",")) {
            String node = raw.trim();
            if (node.isEmpty()) {
                continue;
            }
            int dot = topLevelDot(node);
            if (dot <= 0 || dot == node.length() - 1) {
                throw new IllegalArgumentException("actualDataNodes 节点必须是 ds.table 形式: " + node);
            }
            List<String> dsNames = expandRange(node.substring(0, dot).trim());
            List<String> tables = expandRange(node.substring(dot + 1).trim());
            for (String ds : dsNames) {
                for (String table : tables) {
                    result.add(new ActualDataNode(ds, logicTable, table));
                }
            }
        }
        return result;
    }

    /** 查找不在 ${...} 占位内的第一个 '.'（区分 ds_${0..1}.t_${0..2} 中的点）。 */
    private static int topLevelDot(String node) {
        int depth = 0;
        for (int i = 0; i < node.length(); i++) {
            char ch = node.charAt(i);
            if (ch == '$' && i + 1 < node.length() && node.charAt(i + 1) == '{') {
                depth++;
                i++;
            } else if (ch == '}' && depth > 0) {
                depth--;
            } else if (ch == '.' && depth == 0) {
                return i;
            }
        }
        return -1;
    }

    /**
     * 展开 {@code ds_${0..1}} 这类范围占位；无占位时原样返回。
     */
    static List<String> expandRange(String template) {
        int start = template.indexOf("${");
        if (start < 0) {
            return Collections.singletonList(template);
        }
        int end = template.indexOf('}', start);
        if (end < 0) {
            throw new IllegalArgumentException("范围占位未闭合: " + template);
        }
        String prefix = template.substring(0, start);
        String suffix = template.substring(end + 1);
        String body = template.substring(start + 2, end).trim();
        int range = body.indexOf("..");
        if (range < 0) {
            throw new IllegalArgumentException("范围占位缺少 '..': " + template);
        }
        String from = body.substring(0, range).trim();
        String to = body.substring(range + 2).trim();
        List<String> values = new ArrayList<String>();
        int fromNum = Integer.parseInt(from);
        int toNum = Integer.parseInt(to);
        int width = Math.max(from.length(), to.length());
        boolean zeroPad = (from.length() > 1 && from.startsWith("0")) || (to.length() > 1 && to.startsWith("0"));
        for (int i = fromNum; i <= toNum; i++) {
            String num = zeroPad ? String.format("%0" + width + "d", i) : String.valueOf(i);
            for (String rest : expandRange(suffix)) {
                values.add(prefix + num + rest);
            }
        }
        return values;
    }
}
