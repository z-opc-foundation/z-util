package com.zifang.util.db.sharding.algorithm;

import com.zifang.util.db.sharding.ShardingException;

import java.math.BigDecimal;
import java.math.BigInteger;

/**
 * 轻量分片表达式求值：支持 {@code col % N}、{@code col / N}、纯数字、列值本身。
 */
final class ShardingExpression {

    private ShardingExpression() {
    }

    static Object evaluate(String expression, Object value) {
        String expr = expression.trim();
        int percent = expr.lastIndexOf('%');
        if (percent > 0) {
            long rhs = parseLong(expr.substring(percent + 1).trim());
            long lhs = parseLong(value);
            if (rhs == 0) {
                throw new ShardingException("分片表达式除数为 0: " + expr);
            }
            return Math.floorMod(lhs, rhs);
        }
        int div = expr.lastIndexOf('/');
        if (div > 0) {
            long rhs = parseLong(expr.substring(div + 1).trim());
            long lhs = parseLong(value);
            if (rhs == 0) {
                throw new ShardingException("分片表达式除数为 0: " + expr);
            }
            return Math.floorDiv(lhs, rhs);
        }
        if (expr.matches("-?\\d+")) {
            return Long.parseLong(expr);
        }
        return value;
    }

    static long parseLong(Object value) {
        if (value == null) {
            throw new ShardingException("分片值为空，无法求值");
        }
        if (value instanceof Number) {
            return ((Number) value).longValue();
        }
        String s = value.toString().trim();
        if (s.isEmpty()) {
            throw new ShardingException("分片值为空串，无法求值");
        }
        try {
            return new BigDecimal(s).longValueExact();
        } catch (ArithmeticException e) {
            try {
                return new BigInteger(s).longValue();
            } catch (NumberFormatException ex) {
                throw new ShardingException("分片值不是数字: " + value, ex);
            }
        } catch (NumberFormatException e) {
            throw new ShardingException("分片值不是数字: " + value, e);
        }
    }
}
