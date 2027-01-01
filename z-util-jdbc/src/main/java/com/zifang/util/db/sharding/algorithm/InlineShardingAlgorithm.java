package com.zifang.util.db.sharding.algorithm;

import com.zifang.util.db.sharding.ShardingException;

import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashSet;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * INLINE 表达式分片算法：{@code ds_${order_id % 2}}、{@code t_order_${order_id % 4}}。
 * <p>
 * 支持 {@code ${列名 % 数}} 与 {@code ${列名} } 占位；表达式经 {@code ShardingExpression}
 * 求值，结果与候选目标名做精确匹配。
 */
public class InlineShardingAlgorithm implements ShardingAlgorithm {

    private static final Pattern PLACEHOLDER = Pattern.compile("\\$\\{([^}]+)}");

    private final String expression;
    private final String algorithmExpression;

    public InlineShardingAlgorithm(String expression) {
        this.expression = expression;
        this.algorithmExpression = expression;
    }

    public String getExpression() {
        return expression;
    }

    @Override
    public Collection<String> doSharding(Collection<String> availableTargetNames, ShardingValue shardingValue) {
        if (shardingValue.isRange()) {
            return new ArrayList<String>(availableTargetNames);
        }
        // IN 列表需汇总所有取值命中的目标，不能命中首个即返回（否则会漏掉其他分片）
        Set<String> matched = new LinkedHashSet<String>();
        for (Object value : shardingValue.getValues()) {
            String target = evaluate(value);
            for (String available : availableTargetNames) {
                if (available.equals(target)) {
                    matched.add(available);
                }
            }
        }
        if (matched.isEmpty()) {
            throw new ShardingException("INLINE 表达式 " + expression + " 未命中任何目标: " + availableTargetNames);
        }
        return new ArrayList<String>(matched);
    }

    private String evaluate(Object value) {
        Matcher m = PLACEHOLDER.matcher(algorithmExpression);
        StringBuffer sb = new StringBuffer();
        while (m.find()) {
            String expr = m.group(1).trim();
            Object result = ShardingExpression.evaluate(expr, value);
            m.appendReplacement(sb, Matcher.quoteReplacement(String.valueOf(result)));
        }
        m.appendTail(sb);
        return sb.toString();
    }
}
