package com.zifang.util.db.pool;

import com.alibaba.druid.pool.DruidDataSource;
import org.junit.jupiter.api.Test;

import javax.sql.DataSource;
import java.sql.Connection;
import java.sql.ResultSet;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 与 Alibaba Druid 的性能对比基准（H2 内存库）。
 * druid 与 HikariCP 一样仅作对照基准依赖（test scope），运行期零依赖。
 * 运行：mvn -o -pl z-util-jdbc test -Dtest=ZPoolVsDruidBenchmark
 */
public class ZPoolVsDruidBenchmark {

    private static final String URL = "jdbc:h2:mem:zpool_druid_bench;DB_CLOSE_DELAY=-1";

    private static ZPoolDataSource newZPool(String name) throws Exception {
        ZPoolConfig cfg = new ZPoolConfig(URL);
        cfg.setPoolName(name);
        cfg.setDriverClassName("org.h2.Driver");
        cfg.setUsername("sa");
        cfg.setPassword("");
        cfg.setMaximumPoolSize(10);
        cfg.setMinimumIdle(10);
        cfg.setConnectionTimeout(30_000L);
        cfg.setIdleTimeout(600_000L);
        cfg.setMaxLifetime(1_800_000L);
        cfg.setHousekeepingPeriodMs(30_000L);
        return new ZPoolDataSource(cfg);
    }

    private static DruidDataSource newDruid(String name) {
        DruidDataSource ds = new DruidDataSource();
        ds.setName(name);
        ds.setUrl(URL);
        ds.setDriverClassName("org.h2.Driver");
        ds.setUsername("sa");
        ds.setPassword("");
        ds.setInitialSize(10);
        ds.setMinIdle(10);
        ds.setMaxActive(10);
        ds.setMaxWait(30_000L);
        ds.setValidationQuery("SELECT 1");
        ds.setTestOnBorrow(false);
        ds.setTestOnReturn(false);
        ds.setTestWhileIdle(true);
        ds.setTimeBetweenEvictionRunsMillis(30_000L);
        ds.setMinEvictableIdleTimeMillis(600_000L);
        return ds;
    }

    private static void warmPool(DataSource ds) throws Exception {
        List<Connection> conns = new ArrayList<>();
        for (int i = 0; i < 10; i++) {
            conns.add(ds.getConnection());
        }
        for (Connection c : conns) {
            c.close();
        }
        for (int i = 0; i < 2000; i++) {
            try (Connection c = ds.getConnection()) {
                // no-op
            }
        }
    }

    private static double runBorrowClose(DataSource ds, int iterations) throws Exception {
        long start = System.nanoTime();
        for (int i = 0; i < iterations; i++) {
            try (Connection c = ds.getConnection()) {
                if (!c.getAutoCommit()) {
                    throw new IllegalStateException();
                }
            }
        }
        return iterations / ((System.nanoTime() - start) / 1_000_000_000.0);
    }

    private static double runQuery(DataSource ds, int iterations) throws Exception {
        long start = System.nanoTime();
        for (int i = 0; i < iterations; i++) {
            try (Connection c = ds.getConnection();
                 Statement st = c.createStatement();
                 ResultSet rs = st.executeQuery("SELECT 1")) {
                rs.next();
            }
        }
        return iterations / ((System.nanoTime() - start) / 1_000_000_000.0);
    }

    private static double runConcurrentBorrowClose(DataSource ds, int threads, int iterations) throws Exception {
        ExecutorService pool = Executors.newFixedThreadPool(threads);
        try {
            AtomicInteger errors = new AtomicInteger();
            long start = System.nanoTime();
            List<Future<?>> futures = new ArrayList<>();
            for (int t = 0; t < threads; t++) {
                futures.add(pool.submit(() -> {
                    for (int i = 0; i < iterations; i++) {
                        try (Connection c = ds.getConnection()) {
                            c.getAutoCommit();
                        } catch (Throwable e) {
                            errors.incrementAndGet();
                        }
                    }
                }));
            }
            for (Future<?> f : futures) {
                f.get();
            }
            if (errors.get() != 0) {
                throw new IllegalStateException("errors=" + errors.get());
            }
            return (threads * iterations) / ((System.nanoTime() - start) / 1_000_000_000.0);
        } finally {
            pool.shutdownNow();
        }
    }

    private static double median(double[] values) {
        double[] copy = values.clone();
        java.util.Arrays.sort(copy);
        return copy[copy.length / 2];
    }

    @Test
    public void benchmark() throws Exception {
        int warm = 20_000;
        int queryWarm = 8_000;
        int borrowIter = 200_000;
        int queryIter = 25_000;
        int concurrentThreads = 4;
        int concurrentPerThread = 40_000;
        int rounds = 3;

        ZPoolDataSource z = newZPool("zbench");
        DruidDataSource d = newDruid("druidbench");
        try {
            for (int i = 0; i < warm; i++) {
                try (Connection c = z.getConnection()) { c.getAutoCommit(); }
            }
            for (int i = 0; i < warm; i++) {
                try (Connection c = d.getConnection()) { c.getAutoCommit(); }
            }
            warmPool(z);
            warmPool(d);
            runConcurrentBorrowClose(z, concurrentThreads, 8_000);
            runConcurrentBorrowClose(d, concurrentThreads, 8_000);

            double[] zBorrow = new double[rounds];
            double[] dBorrow = new double[rounds];
            double[] zQuery = new double[rounds];
            double[] dQuery = new double[rounds];
            double[] zConc = new double[rounds];
            double[] dConc = new double[rounds];
            for (int round = 0; round < rounds; round++) {
                // 交替测量顺序，降低单侧偏向
                if ((round & 1) == 0) {
                    zBorrow[round] = runBorrowClose(z, borrowIter);
                    dBorrow[round] = runBorrowClose(d, borrowIter);
                    zQuery[round] = runQuery(z, queryIter);
                    dQuery[round] = runQuery(d, queryIter);
                    zConc[round] = runConcurrentBorrowClose(z, concurrentThreads, concurrentPerThread);
                    dConc[round] = runConcurrentBorrowClose(d, concurrentThreads, concurrentPerThread);
                } else {
                    dBorrow[round] = runBorrowClose(d, borrowIter);
                    zBorrow[round] = runBorrowClose(z, borrowIter);
                    dQuery[round] = runQuery(d, queryIter);
                    zQuery[round] = runQuery(z, queryIter);
                    dConc[round] = runConcurrentBorrowClose(d, concurrentThreads, concurrentPerThread);
                    zConc[round] = runConcurrentBorrowClose(z, concurrentThreads, concurrentPerThread);
                }
            }
            double mzBorrow = median(zBorrow), mdBorrow = median(dBorrow);
            double mzQuery = median(zQuery), mdQuery = median(dQuery);
            double mzConc = median(zConc), mdConc = median(dConc);
            System.out.printf("[BENCH] borrow/close   single: Z=%10.0f ops/s  Druid=%10.0f ops/s  ratio(Z/D)=%.2f%n",
                    mzBorrow, mdBorrow, mzBorrow / mdBorrow);
            System.out.printf("[BENCH] borrow+SELECT1 single: Z=%10.0f ops/s  Druid=%10.0f ops/s  ratio(Z/D)=%.2f%n",
                    mzQuery, mdQuery, mzQuery / mdQuery);
            System.out.printf("[BENCH] borrow/close  %d-thread: Z=%10.0f ops/s  Druid=%10.0f ops/s  ratio(Z/D)=%.2f%n",
                    concurrentThreads, mzConc, mdConc, mzConc / mdConc);
            System.out.printf("[BENCH] Z metrics: %s%n", z.getMetrics());
            assertTrue(mzBorrow > 0 && mzQuery > 0 && mzConc > 0, "ZPool 基准吞吐必须为正");
            assertTrue(mdBorrow > 0 && mdQuery > 0 && mdConc > 0, "Druid 基准吞吐必须为正");
        } finally {
            z.close();
            d.close();
        }
    }
}
