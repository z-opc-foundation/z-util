package com.zifang.util.db.pool;

import com.zaxxer.hikari.HikariConfig;
import com.zaxxer.hikari.HikariDataSource;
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
import java.util.function.Supplier;

import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 与 HikariCP 6.3.3 的性能对比基准（H2 内存库）。
 * 运行：mvn -o -pl z-util-jdbc test -Dtest=ZPoolVsHikariBenchmark
 */
public class ZPoolVsHikariBenchmark {

    private static final String URL = "jdbc:h2:mem:zpool_bench;DB_CLOSE_DELAY=-1";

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

    private static HikariDataSource newHikari(String name) {
        HikariConfig cfg = new HikariConfig();
        cfg.setPoolName(name);
        cfg.setJdbcUrl(URL);
        cfg.setDriverClassName("org.h2.Driver");
        cfg.setUsername("sa");
        cfg.setPassword("");
        cfg.setMaximumPoolSize(10);
        cfg.setMinimumIdle(10);
        cfg.setConnectionTimeout(30_000L);
        cfg.setIdleTimeout(600_000L);
        cfg.setMaxLifetime(1_800_000L);
        return new HikariDataSource(cfg);
    }

    private static void warmPool(DataSource ds) throws Exception {
        List<Connection> conns = new ArrayList<>();
        for (int i = 0; i < 10; i++) {
            conns.add(ds.getConnection());
        }
        for (Connection c : conns) {
            c.close();
        }
        // warm up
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

    private static void warmQueries(DataSource ds, int iterations) throws Exception {
        runQuery(ds, iterations);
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
        HikariDataSource h = newHikari("hbench");
        try {
            for (int i = 0; i < warm; i++) {
                try (Connection c = z.getConnection()) { c.getAutoCommit(); }
            }
            for (int i = 0; i < warm; i++) {
                try (Connection c = h.getConnection()) { c.getAutoCommit(); }
            }
            warmPool(z);
            warmPool(h);
            warmQueries(z, queryWarm);
            warmQueries(h, queryWarm);
            runConcurrentBorrowClose(z, concurrentThreads, 8_000);
            runConcurrentBorrowClose(h, concurrentThreads, 8_000);

            double[] zBorrow = new double[rounds];
            double[] hBorrow = new double[rounds];
            double[] zQuery = new double[rounds];
            double[] hQuery = new double[rounds];
            double[] zConc = new double[rounds];
            double[] hConc = new double[rounds];
            for (int round = 0; round < rounds; round++) {
                // 交替测量顺序，降低单侧偏向
                if ((round & 1) == 0) {
                    zBorrow[round] = runBorrowClose(z, borrowIter);
                    hBorrow[round] = runBorrowClose(h, borrowIter);
                    zQuery[round] = runQuery(z, queryIter);
                    hQuery[round] = runQuery(h, queryIter);
                    zConc[round] = runConcurrentBorrowClose(z, concurrentThreads, concurrentPerThread);
                    hConc[round] = runConcurrentBorrowClose(h, concurrentThreads, concurrentPerThread);
                } else {
                    hBorrow[round] = runBorrowClose(h, borrowIter);
                    zBorrow[round] = runBorrowClose(z, borrowIter);
                    hQuery[round] = runQuery(h, queryIter);
                    zQuery[round] = runQuery(z, queryIter);
                    hConc[round] = runConcurrentBorrowClose(h, concurrentThreads, concurrentPerThread);
                    zConc[round] = runConcurrentBorrowClose(z, concurrentThreads, concurrentPerThread);
                }
            }
            double mzBorrow = median(zBorrow), mhBorrow = median(hBorrow);
            double mzQuery = median(zQuery), mhQuery = median(hQuery);
            double mzConc = median(zConc), mhConc = median(hConc);
            System.out.printf("[BENCH] borrow/close   single: Z=%10.0f ops/s  Hikari=%10.0f ops/s  ratio(Z/H)=%.2f%n",
                    mzBorrow, mhBorrow, mzBorrow / mhBorrow);
            System.out.printf("[BENCH] borrow+SELECT1 single: Z=%10.0f ops/s  Hikari=%10.0f ops/s  ratio(Z/H)=%.2f%n",
                    mzQuery, mhQuery, mzQuery / mhQuery);
            System.out.printf("[BENCH] borrow/close  %d-thread: Z=%10.0f ops/s  Hikari=%10.0f ops/s  ratio(Z/H)=%.2f%n",
                    concurrentThreads, mzConc, mhConc, mzConc / mhConc);
            System.out.printf("[BENCH] Z metrics: %s%n", z.getMetrics());
            assertTrue(mzBorrow > 0 && mzQuery > 0 && mzConc > 0, "ZPool 基准吞吐必须为正");
            assertTrue(mhBorrow > 0 && mhQuery > 0 && mhConc > 0, "Hikari 基准吞吐必须为正");
        } finally {
            z.close();
            h.close();
        }
    }
}
