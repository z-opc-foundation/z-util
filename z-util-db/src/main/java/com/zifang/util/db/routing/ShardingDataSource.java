package com.zifang.util.db.routing;

import javax.sql.DataSource;
import java.io.PrintWriter;
import java.sql.Connection;
import java.sql.SQLException;
import java.sql.SQLFeatureNotSupportedException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.logging.Logger;

/**
 * 分库数据源：按 {@link RoutingContext#shardKey()} 经 {@link ShardingStrategy} 选分片。
 * <p>
 * 分片以有序列表承载（下标即分片号），分片键为空时路由到 0 号分片；
 * 每个分片自身可以是 {@link ReadWriteDataSource}，从而组合「分库 + 读写分离」。
 * 物理表名后缀由 {@link ShardingTableRouter} 负责。
 */
public class ShardingDataSource implements DataSource {

    private final List<DataSource> shards;
    private final List<String> shardNames;
    private final ShardingStrategy strategy;

    public ShardingDataSource(Map<String, DataSource> shards, ShardingStrategy strategy) {
        if (shards == null || shards.isEmpty()) {
            throw new IllegalArgumentException("分片数据源不能为空");
        }
        this.shards = Collections.unmodifiableList(new ArrayList<>(shards.values()));
        this.shardNames = Collections.unmodifiableList(new ArrayList<>(shards.keySet()));
        this.strategy = strategy == null ? ShardingStrategy.hashMod() : strategy;
    }

    public static ShardingDataSource hashMod(Map<String, DataSource> shards) {
        return new ShardingDataSource(shards, ShardingStrategy.hashMod());
    }

    public int shardCount() {
        return shards.size();
    }

    public List<String> shardNames() {
        return shardNames;
    }

    public ShardingStrategy strategy() {
        return strategy;
    }

    /** 当前线程上下文下的分片下标（无分片键时为 0）。 */
    public int routeIndex() {
        return strategy.shardFor(RoutingContext.shardKey(), shards.size());
    }

    public DataSource shard(int index) {
        if (index < 0 || index >= shards.size()) {
            throw new IndexOutOfBoundsException("分片下标越界: " + index + " / " + shards.size());
        }
        return shards.get(index);
    }

    public DataSource shardFor(Object shardKey) {
        return shard(strategy.shardFor(shardKey, shards.size()));
    }

    /** 当前路由到的分片数据源。 */
    public DataSource resolve() {
        return shard(routeIndex());
    }

    @Override
    public Connection getConnection() throws SQLException {
        return resolve().getConnection();
    }

    @Override
    public Connection getConnection(String username, String password) throws SQLException {
        return resolve().getConnection(username, password);
    }

    @Override
    public PrintWriter getLogWriter() throws SQLException {
        return shards.get(0).getLogWriter();
    }

    @Override
    public void setLogWriter(PrintWriter out) throws SQLException {
        shards.get(0).setLogWriter(out);
    }

    @Override
    public void setLoginTimeout(int seconds) throws SQLException {
        shards.get(0).setLoginTimeout(seconds);
    }

    @Override
    public int getLoginTimeout() throws SQLException {
        return shards.get(0).getLoginTimeout();
    }

    @Override
    public Logger getParentLogger() throws SQLFeatureNotSupportedException {
        return shards.get(0).getParentLogger();
    }

    @Override
    public <T> T unwrap(Class<T> iface) throws SQLException {
        if (iface.isInstance(this)) {
            return iface.cast(this);
        }
        return shards.get(0).unwrap(iface);
    }

    @Override
    public boolean isWrapperFor(Class<?> iface) throws SQLException {
        return iface.isInstance(this) || shards.get(0).isWrapperFor(iface);
    }

    /** 关闭全部分片数据源（仅处理 AutoCloseable 实现）。 */
    public void close() {
        for (DataSource dataSource : shards) {
            if (dataSource instanceof AutoCloseable) {
                try {
                    ((AutoCloseable) dataSource).close();
                } catch (Exception ignored) {
                    // ignore
                }
            }
        }
    }

    /** 便于外部按名字取分片快照。 */
    public Map<String, DataSource> shardMap() {
        Map<String, DataSource> map = new LinkedHashMap<>();
        for (int i = 0; i < shards.size(); i++) {
            map.put(shardNames.get(i), shards.get(i));
        }
        return Collections.unmodifiableMap(map);
    }
}
