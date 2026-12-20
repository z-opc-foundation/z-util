package com.zifang.util.db.routing;

import com.zifang.util.db.transaction.TransactionManager;
import org.h2.jdbcx.JdbcDataSource;
import org.junit.Assert;
import org.junit.Test;

import java.sql.Connection;
import java.sql.Statement;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * 读写分离与分库分表路由：路由判定、轮询、回退、分片选择与逻辑表名改写。
 */
public class RoutingAndShardingTest {

    private static JdbcDataSource h2(String name) {
        JdbcDataSource ds = new JdbcDataSource();
        ds.setURL("jdbc:h2:mem:" + name + ";DB_CLOSE_DELAY=-1");
        ds.setUser("sa");
        ds.setPassword("");
        return ds;
    }

    @Test
    public void readWriteRoutesByContextAndFailsOver() throws Exception {
        JdbcDataSource master = h2("rw_master");
        JdbcDataSource slave1 = h2("rw_slave1");
        master.getConnection().createStatement().execute("CREATE TABLE IF NOT EXISTS t (v VARCHAR(16))");
        slave1.getConnection().createStatement().execute("CREATE TABLE IF NOT EXISTS t (v VARCHAR(16))");

        ReadWriteDataSource ds = ReadWriteDataSource.of(master, slave1);
        Assert.assertFalse(ds.routeToSlave());
        Assert.assertSame(master, ds.resolve());

        Assert.assertTrue(RoutingContext.withRead(() -> ds.routeToSlave()));
        try (Connection c = RoutingContext.withRead(() -> ds.getConnection())) {
            Assert.assertNotNull(c);
        }

        // 主库默认写；只读上下文走从库；从库不可用时回退主库
        ds.failoverToMaster(true);
        JdbcDataSource broken = new JdbcDataSource();
        broken.setURL("jdbc:h2:mem:missing;IFEXISTS=TRUE");
        ReadWriteDataSource failover = ReadWriteDataSource.of(master, broken);
        Assert.assertNotNull(RoutingContext.withRead(() -> failover.getConnection()));

        ds.close();
        Assert.assertSame(master, ds.master());
        Assert.assertEquals(1, ds.slaves().size());
    }

    @Test
    public void shardingSelectsShardAndRewritesSql() throws Exception {
        Map<String, javax.sql.DataSource> shards = new LinkedHashMap<>();
        shards.put("ds0", h2("shard0"));
        shards.put("ds1", h2("shard1"));
        ShardingDataSource ds = ShardingDataSource.hashMod(shards);
        Assert.assertEquals(2, ds.shardCount());
        Assert.assertEquals(0, ds.routeIndex());
        Assert.assertSame(ds.shard(0), ds.resolve());

        Object key = 42;
        int expected = Math.floorMod(key.hashCode(), 2);
        Assert.assertEquals(Integer.valueOf(expected), RoutingContext.withShardKey(key, ds::routeIndex));
        Assert.assertSame(ds.shard(expected), RoutingContext.withShardKey(key, ds::resolve));

        ShardingTableRouter router = new ShardingTableRouter(4);
        Assert.assertEquals("t_order_" + Math.floorMod(7, 4), router.physicalTable("t_order", 7));
        String sql = router.rewrite("SELECT * FROM t_order WHERE id = ?", "t_order", 7);
        Assert.assertTrue(sql.contains("t_order_" + Math.floorMod(7, 4)));
        // 已带后缀的物理表名不被误伤
        String kept = router.rewrite("SELECT * FROM t_order_1", "t_order", 7);
        Assert.assertEquals("SELECT * FROM t_order_1", kept);
        ds.close();
    }

    @Test
    public void transactionManagerOptionalReadOnlySlaveRouting() throws Exception {
        JdbcDataSource master = h2("tx_master");
        JdbcDataSource slave = h2("tx_slave");
        ReadWriteDataSource ds = ReadWriteDataSource.of(master, slave);
        TransactionManager tm = new TransactionManager(ds);
        Assert.assertFalse(tm.isRouteReadOnlyToSlave());
        tm.routeReadOnlyToSlave(true);
        Assert.assertTrue(tm.isRouteReadOnlyToSlave());

        tm.begin(com.zifang.util.db.define.Propagation.REQUIRED,
                com.zifang.util.db.define.Isolation.DEFAULT, true);
        try {
            Assert.assertNotNull(tm.currentConnection());
        } finally {
            tm.commit();
        }
    }
}
