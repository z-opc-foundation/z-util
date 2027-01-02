package com.zifang.util.db.routing;

import javax.sql.DataSource;
import java.io.PrintWriter;
import java.sql.Connection;
import java.sql.SQLException;
import java.sql.SQLFeatureNotSupportedException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.logging.Logger;

/**
 * 读写分离 DataSource：一主多从，按 {@link RoutingContext#target()} 路由。
 * <p>
 * 默认走主库（安全优先）；仅当线程显式进入 {@link RoutingContext#withRead} 或
 * {@link com.zifang.util.db.transaction.TransactionManager} 以只读方式开启事务时，
 * 才按轮询挑一台从库。从库获取连接失败且开启 {@code failoverToMaster} 时回退主库，
 * 避免从库不可用拖垮读流量。
 */
public class ReadWriteDataSource implements DataSource {

    private final DataSource master;
    private final List<DataSource> slaves;
    private final AtomicInteger cursor = new AtomicInteger();
    private volatile boolean failoverToMaster = true;

    public ReadWriteDataSource(DataSource master, List<DataSource> slaves) {
        if (master == null) {
            throw new IllegalArgumentException("master 不能为空");
        }
        this.master = master;
        this.slaves = slaves == null ? Collections.emptyList() : Collections.unmodifiableList(new ArrayList<>(slaves));
    }

    public static ReadWriteDataSource of(DataSource master, DataSource... slaves) {
        List<DataSource> list = new ArrayList<>();
        if (slaves != null) {
            Collections.addAll(list, slaves);
        }
        return new ReadWriteDataSource(master, list);
    }

    public DataSource master() {
        return master;
    }

    public List<DataSource> slaves() {
        return slaves;
    }

    public ReadWriteDataSource failoverToMaster(boolean enabled) {
        this.failoverToMaster = enabled;
        return this;
    }

    public boolean isFailoverToMaster() {
        return failoverToMaster;
    }

    /** 当前线程的这次获取会路由到哪一侧。 */
    public boolean routeToSlave() {
        return RoutingContext.target() == RouteHint.SLAVE && !slaves.isEmpty();
    }

    /** 按轮询挑一台从库；不会返回 null（无从库时抛 IllegalStateException）。 */
    public DataSource nextSlave() {
        if (slaves.isEmpty()) {
            throw new IllegalStateException("没有可用的从库");
        }
        int index = Math.floorMod(cursor.getAndIncrement(), slaves.size());
        return slaves.get(index);
    }

    /** 根据当前路由上下文选出目标数据源。 */
    public DataSource resolve() {
        return routeToSlave() ? nextSlave() : master;
    }

    @Override
    public Connection getConnection() throws SQLException {
        return open(null, null);
    }

    @Override
    public Connection getConnection(String username, String password) throws SQLException {
        return open(username, password);
    }

    private Connection open(String username, String password) throws SQLException {
        if (!routeToSlave()) {
            return username == null ? master.getConnection() : master.getConnection(username, password);
        }
        DataSource slave = nextSlave();
        try {
            return username == null ? slave.getConnection() : slave.getConnection(username, password);
        } catch (SQLException e) {
            if (!failoverToMaster) {
                throw e;
            }
            return username == null ? master.getConnection() : master.getConnection(username, password);
        }
    }

    @Override
    public PrintWriter getLogWriter() throws SQLException {
        return master.getLogWriter();
    }

    @Override
    public void setLogWriter(PrintWriter out) throws SQLException {
        master.setLogWriter(out);
    }

    @Override
    public void setLoginTimeout(int seconds) throws SQLException {
        master.setLoginTimeout(seconds);
    }

    @Override
    public int getLoginTimeout() throws SQLException {
        return master.getLoginTimeout();
    }

    @Override
    public Logger getParentLogger() throws SQLFeatureNotSupportedException {
        return master.getParentLogger();
    }

    @Override
    public <T> T unwrap(Class<T> iface) throws SQLException {
        if (iface.isInstance(this)) {
            return iface.cast(this);
        }
        return master.unwrap(iface);
    }

    @Override
    public boolean isWrapperFor(Class<?> iface) throws SQLException {
        return iface.isInstance(this) || master.isWrapperFor(iface);
    }

    /** 关闭主库与全部从库（仅处理 AutoCloseable 实现）。 */
    public void close() {
        closeQuietly(master);
        for (DataSource slave : slaves) {
            closeQuietly(slave);
        }
    }

    private static void closeQuietly(DataSource dataSource) {
        if (dataSource instanceof AutoCloseable) {
            try {
                ((AutoCloseable) dataSource).close();
            } catch (Exception ignored) {
                // ignore
            }
        }
    }
}
