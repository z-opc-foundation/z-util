package com.zifang.util.db.sharding.sql;

import java.util.ArrayList;
import java.util.List;

/**
 * 分片路由所需的 SQL 语句模型：保留 SQL 类型、主表、列名、WHERE 树、排序/分页与参数引用。
 */
public final class SqlStatement {

    public enum Type {
        SELECT, INSERT, UPDATE, DELETE, DDL, OTHER
    }

    public enum ConditionKind {
        VALUE, RANGE, IN, LOGICAL, OTHER
    }

    /** 占位符未绑定或表达式无法静态求值时的哨兵值。 */
    public static final Object UNRESOLVED = new Object() {
        @Override
        public String toString() {
            return "UNRESOLVED";
        }
    };

    public static final class Condition {
        private final ConditionKind kind;
        private final String column;
        private final SqlToken operator;
        private final List<Object> values = new ArrayList<Object>();
        private final Object rangeLower;
        private final Object rangeUpper;
        private final boolean lowerInclusive;
        private final boolean upperInclusive;
        private final boolean negated;
        private final List<Condition> children = new ArrayList<Condition>();
        private final String logical; // AND / OR

        private Condition(ConditionKind kind, String column, SqlToken operator, Object rangeLower,
                          Object rangeUpper, boolean lowerInclusive, boolean upperInclusive,
                          boolean negated, String logical) {
            this.kind = kind;
            this.column = column;
            this.operator = operator;
            this.rangeLower = rangeLower;
            this.rangeUpper = rangeUpper;
            this.lowerInclusive = lowerInclusive;
            this.upperInclusive = upperInclusive;
            this.negated = negated;
            this.logical = logical;
        }

        public static Condition value(String column, String operator, Object value) {
            Condition c = new Condition(ConditionKind.VALUE, column, null, null, null, false, false, false, null);
            c.values.add(value);
            c.operatorText = operator;
            return c;
        }

        public static Condition range(String column, String lowerOp, Object lower, String upperOp, Object upper) {
            boolean lowerInc = ">=".equals(lowerOp);
            boolean upperInc = "<=".equals(upperOp);
            return new Condition(ConditionKind.RANGE, column, null, lower, upper, lowerInc, upperInc, false, null);
        }

        public static Condition in(String column, List<Object> values, boolean negated) {
            Condition c = new Condition(ConditionKind.IN, column, null, null, null, false, false, negated, null);
            c.values.addAll(values);
            return c;
        }

        public static Condition logical(String logical, List<Condition> children) {
            Condition c = new Condition(ConditionKind.LOGICAL, null, null, null, null, false, false, false, logical);
            c.children.addAll(children);
            return c;
        }

        public static Condition other() {
            return new Condition(ConditionKind.OTHER, null, null, null, null, false, false, false, null);
        }

        private String operatorText;
        private boolean unresolved;

        public ConditionKind getKind() {
            return kind;
        }

        public String getColumn() {
            return column;
        }

        public SqlToken getOperator() {
            return operator;
        }

        public String getOperatorText() {
            return operatorText;
        }

        public List<Object> getValues() {
            return values;
        }

        public Object getRangeLower() {
            return rangeLower;
        }

        public Object getRangeUpper() {
            return rangeUpper;
        }

        public boolean isLowerInclusive() {
            return lowerInclusive;
        }

        public boolean isUpperInclusive() {
            return upperInclusive;
        }

        public boolean isNegated() {
            return negated;
        }

        public List<Condition> getChildren() {
            return children;
        }

        public String getLogical() {
            return logical;
        }

        public boolean isUnresolved() {
            return unresolved;
        }

        public void setUnresolved(boolean unresolved) {
            this.unresolved = unresolved;
        }
    }

    public static final class OrderItem {
        private final String column;
        private final boolean descending;

        public OrderItem(String column, boolean descending) {
            this.column = column;
            this.descending = descending;
        }

        public String getColumn() {
            return column;
        }

        public boolean isDescending() {
            return descending;
        }
    }

    /** FROM 中的表引用：逻辑表名、别名与是否为子查询。 */
    public static final class TableRef {
        private final String tableName;
        private final String alias;
        private final boolean subquery;
        private final SqlToken tableToken;

        public TableRef(String tableName, String alias, boolean subquery, SqlToken tableToken) {
            this.tableName = tableName;
            this.alias = alias;
            this.subquery = subquery;
            this.tableToken = tableToken;
        }

        public String getTableName() {
            return tableName;
        }

        public String getAlias() {
            return alias;
        }

        public boolean isSubquery() {
            return subquery;
        }

        public SqlToken getTableToken() {
            return tableToken;
        }

        public String getContextName() {
            return alias != null ? alias : tableName;
        }
    }

    /** SELECT 列表项：原文表达式、输出名与聚合函数信息（结果归并需要按列序对齐）。 */
    public static final class SelectItem {
        private final String expression;
        private final String outputName;
        private final String aggregate;
        private final String aggregateArg;
        private final boolean aggregateDistinct;
        private final boolean wildcard;
        private final int startToken;
        private final int endToken;

        public SelectItem(String expression, String outputName, String aggregate, String aggregateArg,
                          boolean aggregateDistinct, boolean wildcard, int startToken, int endToken) {
            this.expression = expression;
            this.outputName = outputName;
            this.aggregate = aggregate;
            this.aggregateArg = aggregateArg;
            this.aggregateDistinct = aggregateDistinct;
            this.wildcard = wildcard;
            this.startToken = startToken;
            this.endToken = endToken;
        }

        public String getExpression() {
            return expression;
        }

        public String getOutputName() {
            return outputName;
        }

        /** COUNT / SUM / AVG / MIN / MAX；非聚合项为 null。 */
        public String getAggregate() {
            return aggregate;
        }

        public String getAggregateArg() {
            return aggregateArg;
        }

        public boolean isAggregateDistinct() {
            return aggregateDistinct;
        }

        public boolean isWildcard() {
            return wildcard;
        }

        public int getStartToken() {
            return startToken;
        }

        public int getEndToken() {
            return endToken;
        }

        public boolean isAggregate() {
            return aggregate != null;
        }
    }

    private final String rawSql;
    private final List<SqlToken> tokens;
    private final Type type;
    private final List<TableRef> tableRefs = new ArrayList<TableRef>();
    private final List<SelectItem> selectItems = new ArrayList<SelectItem>();
    private final List<String> selectColumns = new ArrayList<String>();
    private final List<String> insertColumns = new ArrayList<String>();
    private final List<List<Object>> insertValues = new ArrayList<List<Object>>();
    private final List<String> updateColumns = new ArrayList<String>();
    private Condition where;
    private final List<String> groupBy = new ArrayList<String>();
    private final List<OrderItem> orderBy = new ArrayList<OrderItem>();
    private final List<String> aggregateFunctions = new ArrayList<String>();
    private boolean distinct;
    private boolean hasLimit;
    private Integer limit;
    private Integer offset;
    private boolean hasSubqueryInWhere;
    private boolean batchInsert;
    private ParameterBinder binder = ParameterBinder.EMPTY;
    private int whereStartToken = -1;
    private int whereEndToken = -1;
    private int insertColumnsOpenToken = -1;
    private int insertColumnsCloseToken = -1;
    private final List<int[]> insertValueSpans = new ArrayList<int[]>();
    private int fromStartToken = -1;
    private int fromEndToken = -1;
    private int valuesStartToken = -1;
    private int valuesEndToken = -1;
    private int setStartToken = -1;
    private int setEndToken = -1;
    private int orderStartToken = -1;
    private int orderEndToken = -1;
    private int limitStartToken = -1;
    private int limitEndToken = -1;

    public SqlStatement(String rawSql, List<SqlToken> tokens, Type type) {
        this.rawSql = rawSql;
        this.tokens = tokens;
        this.type = type;
    }

    public String getRawSql() {
        return rawSql;
    }

    public List<SqlToken> getTokens() {
        return tokens;
    }

    public Type getType() {
        return type;
    }

    public List<TableRef> getTableRefs() {
        return tableRefs;
    }

    public String getPrimaryTable() {
        return tableRefs.isEmpty() ? null : tableRefs.get(0).getTableName();
    }

    public TableRef getPrimaryTableRef() {
        return tableRefs.isEmpty() ? null : tableRefs.get(0);
    }

    public List<String> getSelectColumns() {
        return selectColumns;
    }

    public List<SelectItem> getSelectItems() {
        return selectItems;
    }

    public boolean hasAggregation() {
        if (!aggregateFunctions.isEmpty()) {
            return true;
        }
        for (SelectItem item : selectItems) {
            if (item.isAggregate()) {
                return true;
            }
        }
        return false;
    }

    public boolean hasOrderBy() {
        return !orderBy.isEmpty();
    }

    public boolean hasGroupBy() {
        return !groupBy.isEmpty();
    }

    public String columnLabel(int index) {
        if (index >= 0 && index < selectItems.size()) {
            return selectItems.get(index).getOutputName();
        }
        return null;
    }

    public List<String> getInsertColumns() {
        return insertColumns;
    }

    public List<List<Object>> getInsertValues() {
        return insertValues;
    }

    public List<String> getUpdateColumns() {
        return updateColumns;
    }

    public Condition getWhere() {
        return where;
    }

    public void setWhere(Condition where) {
        this.where = where;
    }

    public List<String> getGroupBy() {
        return groupBy;
    }

    public List<OrderItem> getOrderBy() {
        return orderBy;
    }

    public List<String> getAggregateFunctions() {
        return aggregateFunctions;
    }

    public boolean isDistinct() {
        return distinct;
    }

    public void setDistinct(boolean distinct) {
        this.distinct = distinct;
    }

    public boolean isHasLimit() {
        return hasLimit;
    }

    public void setHasLimit(boolean hasLimit) {
        this.hasLimit = hasLimit;
    }

    public Integer getLimit() {
        return limit;
    }

    public void setLimit(Integer limit) {
        this.limit = limit;
    }

    public Integer getOffset() {
        return offset;
    }

    public void setOffset(Integer offset) {
        this.offset = offset;
    }

    public boolean isHasSubqueryInWhere() {
        return hasSubqueryInWhere;
    }

    public void setHasSubqueryInWhere(boolean hasSubqueryInWhere) {
        this.hasSubqueryInWhere = hasSubqueryInWhere;
    }

    public boolean isBatchInsert() {
        return batchInsert;
    }

    public ParameterBinder getBinder() {
        return binder;
    }

    public void setBinder(ParameterBinder binder) {
        this.binder = binder == null ? ParameterBinder.EMPTY : binder;
    }

    public void setBatchInsert(boolean batchInsert) {
        this.batchInsert = batchInsert;
    }

    public int getWhereStartToken() {
        return whereStartToken;
    }

    public void setWhereStartToken(int whereStartToken) {
        this.whereStartToken = whereStartToken;
    }

    public int getWhereEndToken() {
        return whereEndToken;
    }

    public void setWhereEndToken(int whereEndToken) {
        this.whereEndToken = whereEndToken;
    }

    public int getFromStartToken() {
        return fromStartToken;
    }

    public void setFromStartToken(int fromStartToken) {
        this.fromStartToken = fromStartToken;
    }

    public int getFromEndToken() {
        return fromEndToken;
    }

    public void setFromEndToken(int fromEndToken) {
        this.fromEndToken = fromEndToken;
    }

    public int getValuesStartToken() {
        return valuesStartToken;
    }

    public void setValuesStartToken(int valuesStartToken) {
        this.valuesStartToken = valuesStartToken;
    }

    public int getValuesEndToken() {
        return valuesEndToken;
    }

    public int getInsertColumnsOpenToken() {
        return insertColumnsOpenToken;
    }

    public void setInsertColumnsOpenToken(int insertColumnsOpenToken) {
        this.insertColumnsOpenToken = insertColumnsOpenToken;
    }

    public int getInsertColumnsCloseToken() {
        return insertColumnsCloseToken;
    }

    public void setInsertColumnsCloseToken(int insertColumnsCloseToken) {
        this.insertColumnsCloseToken = insertColumnsCloseToken;
    }

    /** 每个 VALUES 行括号内部的 [start,end) token 下标区间。 */
    public List<int[]> getInsertValueSpans() {
        return insertValueSpans;
    }

    public void setValuesEndToken(int valuesEndToken) {
        this.valuesEndToken = valuesEndToken;
    }

    public int getSetStartToken() {
        return setStartToken;
    }

    public void setSetStartToken(int setStartToken) {
        this.setStartToken = setStartToken;
    }

    public int getSetEndToken() {
        return setEndToken;
    }

    public void setSetEndToken(int setEndToken) {
        this.setEndToken = setEndToken;
    }

    public int getOrderStartToken() {
        return orderStartToken;
    }

    public void setOrderStartToken(int orderStartToken) {
        this.orderStartToken = orderStartToken;
    }

    public int getOrderEndToken() {
        return orderEndToken;
    }

    public void setOrderEndToken(int orderEndToken) {
        this.orderEndToken = orderEndToken;
    }

    public int getLimitStartToken() {
        return limitStartToken;
    }

    public void setLimitStartToken(int limitStartToken) {
        this.limitStartToken = limitStartToken;
    }

    public int getLimitEndToken() {
        return limitEndToken;
    }

    public void setLimitEndToken(int limitEndToken) {
        this.limitEndToken = limitEndToken;
    }

    public boolean isSelect() {
        return type == Type.SELECT;
    }

    public boolean isInsert() {
        return type == Type.INSERT;
    }

    public boolean isUpdate() {
        return type == Type.UPDATE;
    }

    public boolean isDelete() {
        return type == Type.DELETE;
    }
}
