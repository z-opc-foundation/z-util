package com.zifang.util.db.scripting;

import java.lang.reflect.Array;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.List;
import java.util.Map;

/**
 * 动态 SQL 节点实现集合（静态文本 / if / choose / where / set / trim / foreach / bind / mixed）。
 */
public final class SqlNodeSupport {

    private SqlNodeSupport() {
    }

    /** 静态文本节点（已含占位符，不做 ${} 替换）。 */
    public static class StaticTextSqlNode implements SqlNode {
        private final String text;

        public StaticTextSqlNode(String text) {
            this.text = text;
        }

        @Override
        public boolean apply(DynamicContext context) {
            context.appendSql(text);
            return true;
        }
    }

    /** 含 ${} 的文本节点：每次求值做文本替换。 */
    public static class TextSqlNode implements SqlNode {
        private final String text;

        public TextSqlNode(String text) {
            this.text = text;
        }

        @Override
        public boolean apply(DynamicContext context) {
            context.appendSql(interpolate(text, context));
            return true;
        }
    }

    public static String interpolate(String text, DynamicContext context) {
        if (text == null || !text.contains("${")) return text;
        StringBuilder out = new StringBuilder();
        int i = 0;
        while (i < text.length()) {
            int start = text.indexOf("${", i);
            if (start < 0) {
                out.append(text, i, text.length());
                break;
            }
            out.append(text, i, start);
            int end = text.indexOf('}', start + 2);
            if (end < 0) {
                out.append(text, start, text.length());
                break;
            }
            String expr = text.substring(start + 2, end).trim();
            Object v = context.evalObject(expr);
            out.append(v == null ? "" : String.valueOf(v));
            i = end + 1;
        }
        return out.toString();
    }

    public static class IfSqlNode implements SqlNode {
        private final String test;
        private final SqlNode target;

        public IfSqlNode(String test, SqlNode target) {
            this.test = test;
            this.target = target;
        }

        @Override
        public boolean apply(DynamicContext context) {
            if (context.evalBoolean(test)) return target.apply(context);
            return false;
        }
    }

    public static class ChooseSqlNode implements SqlNode {
        private final List<WhenSqlNode> whens;
        private final SqlNode otherwise;

        public ChooseSqlNode(List<WhenSqlNode> whens, SqlNode otherwise) {
            this.whens = whens;
            this.otherwise = otherwise;
        }

        @Override
        public boolean apply(DynamicContext context) {
            for (WhenSqlNode w : whens) {
                if (context.evalBoolean(w.test)) return w.target.apply(context);
            }
            return otherwise != null && otherwise.apply(context);
        }
    }

    public static class WhenSqlNode {
        final String test;
        final SqlNode target;

        public WhenSqlNode(String test, SqlNode target) {
            this.test = test;
            this.target = target;
        }
    }

    /** where：内部内容非空时加 WHERE 前缀，并去掉首个 AND/OR。 */
    public static class WhereSqlNode extends TrimSqlNode {
        public WhereSqlNode(SqlNode contents) {
            super(contents, "WHERE", null, "AND |OR |AND\n|OR\n", null);
        }
    }

    /** set：内部内容非空时加 SET 前缀，并去掉末尾逗号。 */
    public static class SetSqlNode extends TrimSqlNode {
        public SetSqlNode(SqlNode contents) {
            super(contents, "SET", null, null, ",");
        }
    }

    public static class TrimSqlNode implements SqlNode {
        private final SqlNode contents;
        private final String prefix;
        private final String suffix;
        private final String prefixOverrides;
        private final String suffixOverrides;

        public TrimSqlNode(SqlNode contents, String prefix, String suffix, String prefixOverrides, String suffixOverrides) {
            this.contents = contents;
            this.prefix = prefix;
            this.suffix = suffix;
            this.prefixOverrides = prefixOverrides;
            this.suffixOverrides = suffixOverrides;
        }

        @Override
        public boolean apply(DynamicContext context) {
            DynamicContext sub = new DynamicContext(context.getParameterObject());
            sub.getVariables().putAll(context.getVariables());
            contents.apply(sub);
            // 向上传播子节点新增的变量（foreach 唯一绑定、bind 声明），供最终参数解析使用
            for (Map.Entry<String, Object> e : sub.getVariables().entrySet()) {
                if (!context.getVariables().containsKey(e.getKey())) {
                    context.bind(e.getKey(), e.getValue());
                }
            }
            String text = sub.getSql().trim();
            if (text.isEmpty()) return false;
            String lower = text.toLowerCase();
            if (prefixOverrides != null) {
                for (String ov : prefixOverrides.split("\\|")) {
                    String o = ov.trim();
                    if (!o.isEmpty() && lower.startsWith(o.toLowerCase()) && startsWithWord(text, o)) {
                        text = text.substring(o.length()).trim();
                        break;
                    }
                }
            }
            if (suffixOverrides != null) {
                for (String ov : suffixOverrides.split("\\|")) {
                    String o = ov.trim();
                    if (!o.isEmpty() && text.toLowerCase().endsWith(o.toLowerCase())) {
                        text = text.substring(0, text.length() - o.length()).trim();
                        break;
                    }
                }
            }
            if (prefix != null && !prefix.isEmpty()) {
                String current = context.getSql();
                if (!current.isEmpty() && !Character.isWhitespace(current.charAt(current.length() - 1))) {
                    context.appendSql(" ");
                }
                context.appendSql(prefix + " ");
            }
            context.appendSql(text);
            if (suffix != null && !suffix.isEmpty()) context.appendSql(" " + suffix);
            context.appendSql(" ");
            return true;
        }

        private static boolean startsWithWord(String text, String prefix) {
            if (text.length() == prefix.length()) return true;
            char last = prefix.charAt(prefix.length() - 1);
            if (!Character.isLetterOrDigit(last) && last != '_') return true;
            char next = text.charAt(prefix.length());
            return !Character.isLetterOrDigit(next) && next != '_';
        }
    }

    /** foreach：遍历集合/数组/Map，替换 item/index 变量。 */
    public static class ForeachSqlNode implements SqlNode {
        private static final java.util.concurrent.atomic.AtomicLong SEQ = new java.util.concurrent.atomic.AtomicLong();

        private final String collection;
        private final String item;
        private final String index;
        private final String open;
        private final String close;
        private final String separator;
        private final SqlNode contents;

        public ForeachSqlNode(String collection, String item, String index, String open, String close, String separator, SqlNode contents) {
            this.collection = collection;
            this.item = item;
            this.index = index;
            this.open = open;
            this.close = close;
            this.separator = separator;
            this.contents = contents;
        }

        @Override
        public boolean apply(DynamicContext context) {
            Object value = context.evalObject(collection);
            List<Item> items = toItems(value);
            if (items == null) return false;
            if (items.isEmpty()) {
                if (open != null) context.appendSql(open);
                if (close != null) context.appendSql(close);
                return true;
            }
            if (open != null && !open.isEmpty()) context.appendSql(open);
            String itemName = item != null && !item.isEmpty() ? item : "__item";
            boolean hasIndex = index != null && !index.isEmpty();
            boolean first = true;
            int i = 0;
            for (Item element : items) {
                if (!first && separator != null) context.appendSql(separator);
                first = false;
                long seq = SEQ.incrementAndGet();
                String itemKey = "__fr_" + seq + "_item";
                String indexKey = "__fr_" + seq + "_index";
                Object idx = element.key != null ? element.key : i;
                Map<String, Object> local = new java.util.HashMap<>(context.getVariables());
                local.put(itemName, element.value);
                if (hasIndex) local.put(index, idx);
                DynamicContext sub = new DynamicContext(context.getParameterObject());
                sub.getVariables().putAll(local);
                contents.apply(sub);
                // 把内层 foreach 产生的唯一变量提升到当前上下文，供后续参数绑定使用
                for (Map.Entry<String, Object> e : sub.getVariables().entrySet()) {
                    if (e.getKey().startsWith("__fr_") && !context.getVariables().containsKey(e.getKey())) {
                        context.bind(e.getKey(), e.getValue());
                    }
                }
                context.bind(itemKey, element.value);
                if (hasIndex) context.bind(indexKey, idx);
                Map<String, String> rename = new java.util.HashMap<>();
                rename.put(itemName, itemKey);
                if (hasIndex) rename.put(index, indexKey);
                context.appendSql(rewritePlaceholders(sub.getSql(), rename));
                i++;
            }
            if (close != null && !close.isEmpty()) context.appendSql(close);
            return true;
        }

        private static final class Item {
            final Object value;
            final Object key;

            Item(Object value, Object key) {
                this.value = value;
                this.key = key;
            }
        }

        private static List<Item> toItems(Object value) {
            if (value == null) return Collections.emptyList();
            if (value instanceof Collection) {
                List<Item> l = new ArrayList<>();
                for (Object o : (Collection<?>) value) l.add(new Item(o, null));
                return l;
            }
            if (value instanceof Map) {
                List<Item> l = new ArrayList<>();
                for (Map.Entry<?, ?> e : ((Map<?, ?>) value).entrySet()) l.add(new Item(e.getValue(), e.getKey()));
                return l;
            }
            if (value.getClass().isArray()) {
                int len = Array.getLength(value);
                List<Item> l = new ArrayList<>(len);
                for (int i = 0; i < len; i++) l.add(new Item(Array.get(value, i), null));
                return l;
            }
            return null;
        }

        /** 把 #{item.xxx} 中的根变量替换为唯一绑定名 #{__fr_N_item.xxx}。 */
        private static String rewritePlaceholders(String sql, Map<String, String> rename) {
            if (sql == null || sql.indexOf("#{") < 0) return sql;
            StringBuilder out = new StringBuilder();
            int i = 0;
            while (i < sql.length()) {
                int start = sql.indexOf("#{", i);
                if (start < 0) {
                    out.append(sql, i, sql.length());
                    break;
                }
                out.append(sql, i, start);
                int end = sql.indexOf('}', start + 2);
                if (end < 0) {
                    out.append(sql, start, sql.length());
                    break;
                }
                String content = sql.substring(start + 2, end);
                int comma = content.indexOf(',');
                String propPart = comma >= 0 ? content.substring(0, comma) : content;
                String options = comma >= 0 ? content.substring(comma) : "";
                String trimmed = propPart.trim();
                String leading = propPart.substring(0, propPart.indexOf(trimmed.isEmpty() ? propPart : trimmed));
                int rootEnd = trimmed.length();
                int dot = trimmed.indexOf('.');
                int br = trimmed.indexOf('[');
                if (dot >= 0) rootEnd = Math.min(rootEnd, dot);
                if (br >= 0) rootEnd = Math.min(rootEnd, br);
                String root = trimmed.substring(0, rootEnd);
                String rest = trimmed.substring(rootEnd);
                String mapped = rename.get(root);
                if (mapped != null) {
                    out.append("#{").append(leading).append(mapped).append(rest).append(options).append("}");
                } else {
                    out.append(sql, start, end + 1);
                }
                i = end + 1;
            }
            return out.toString();
        }
    }

    public static class VarDeclSqlNode implements SqlNode {
        private final String name;
        private final String expression;

        public VarDeclSqlNode(String name, String expression) {
            this.name = name;
            this.expression = expression;
        }

        @Override
        public boolean apply(DynamicContext context) {
            context.bind(name, context.evalObject(expression));
            return true;
        }
    }

    public static class MixedSqlNode implements SqlNode {
        private final List<SqlNode> contents;

        public MixedSqlNode(List<SqlNode> contents) {
            this.contents = contents;
        }

        @Override
        public boolean apply(DynamicContext context) {
            for (SqlNode n : contents) n.apply(context);
            return true;
        }
    }
}
