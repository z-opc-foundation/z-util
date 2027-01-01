package com.zifang.util.db.lock;

import com.zifang.util.core.lock.DistributedLock;

import javax.sql.DataSource;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;

/**
 * 基于关系型数据库的分布式锁（自研，对标 Redisson Lock 的"DB 锁"思路）。
 * <p>
 * 原理：每把锁对应一行 {@code (lock_key, token, expire_at)}。
 * <ul>
 *   <li>获取：查询现有 row；不存在则 INSERT；存在但已过期则 CAS UPDATE 抢锁；
 *       存在且未过期则失败（除非是自己续期）。</li>
 *   <li>释放：{@code DELETE WHERE token = ?}（CAS 释放，删错就是别人）。</li>
 * </ul>
 * <p>
 * 注意：使用方负责建表：
 * <pre>{@code
 *   CREATE TABLE distributed_lock (
 *       lock_key VARCHAR(128) PRIMARY KEY,
 *       token    VARCHAR(64) NOT NULL,
 *       expire_at BIGINT NOT NULL
 *   );
 * }</pre>
 *
 * <h3>位置说明</h3>
 * 本类归属 z-util-jdbc 模块：DB 锁天然依赖 DataSource / Connection 生命周期，
 * 与 z-util-jdbc 的 connection pool / transaction 管理同源。z-util-lock 只保留
 * 不依赖数据源的文件锁 / 进程锁实现。
 */
public class DbDistributedLock implements DistributedLock {

    /**
     * MySQL / H2 / PostgreSQL 通用实现（DELETE WHERE 跨库兼容）。
     */
    public static final Dialect STANDARD = new Dialect() {
        @Override
        public String releaseSql() {
            return "DELETE FROM distributed_lock WHERE lock_key = ? AND token = ?";
        }
    };
    private final DataSource ds;
    private final String key;
    private final long expireMillis;
    private final Dialect dialect;
    /**
     * 当前进程持有的 token（用于 release 时校验）
     */
    private final ConcurrentMap<String, String> tokens = new ConcurrentHashMap<>();
    /**
     * 当前进程持有的 token -> 过期时间（毫秒时间戳），用于惰性清理与续期。
     */
    private final ConcurrentMap<String, Long> tokenExpiry = new ConcurrentHashMap<>();
    private static final int MAX_DUPLICATE_RETRIES = 3;

    public DbDistributedLock(DataSource ds, String lockKey, long expireMs) {
        this(ds, lockKey, expireMs, STANDARD);
    }

    public DbDistributedLock(DataSource ds, String lockKey, long expireMs, Dialect dialect) {
        if (ds == null) throw new NullPointerException("ds");
        if (lockKey == null || lockKey.isEmpty()) throw new IllegalArgumentException("lockKey");
        if (expireMs <= 0) throw new IllegalArgumentException("expireMs must be > 0");
        this.ds = ds;
        this.key = lockKey;
        this.expireMillis = expireMs;
        this.dialect = dialect;
    }

    @Override
    public String tryLock() {
        return tryLock(0L);
    }

    @Override
    public String tryLock(long waitNanos) {
        pruneExpiredTokens();
        long deadline = waitNanos > 0 ? System.nanoTime() + waitNanos : 0L;
        String token = UUID.randomUUID().toString();
        while (true) {
            long expireAt = System.currentTimeMillis() + expireMillis;
            if (acquire(token, expireAt)) {
                tokens.put(token, key);
                tokenExpiry.put(token, expireAt);
                return token;
            }
            if (deadline == 0L) return null;
            if (System.nanoTime() >= deadline) return null;
            try {
                Thread.sleep(50);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                return null;
            }
        }
    }

    /**
     * 续期当前进程持有的锁（仅当 token 仍匹配数据库行）。
     *
     * @return true 表示续期成功；false 表示锁已不属于该 token
     */
    public boolean renew(String token) {
        if (token == null) return false;
        long expireAt = System.currentTimeMillis() + expireMillis;
        try (Connection c = ds.getConnection();
             PreparedStatement ps = c.prepareStatement(
                     "UPDATE distributed_lock SET expire_at = ? WHERE lock_key = ? AND token = ?")) {
            ps.setLong(1, expireAt);
            ps.setString(2, key);
            ps.setString(3, token);
            int affected = ps.executeUpdate();
            if (affected > 0) {
                tokenExpiry.put(token, expireAt);
                return true;
            }
            return false;
        } catch (SQLException e) {
            throw new LockException("续期分布式锁失败: key=" + key, e);
        }
    }

    private void pruneExpiredTokens() {
        long now = System.currentTimeMillis();
        for (java.util.Map.Entry<String, Long> entry : tokenExpiry.entrySet()) {
            Long expiry = entry.getValue();
            if (expiry != null && expiry <= now) {
                tokenExpiry.remove(entry.getKey(), expiry);
                tokens.remove(entry.getKey());
            }
        }
    }

    private boolean acquire(String token, long expireAt) {
        long now = System.currentTimeMillis();
        for (int attempt = 0; ; attempt++) {
            try (Connection c = ds.getConnection()) {
                // 1) 查询现有持有者
                String currentToken;
                long currentExpire;
                try (PreparedStatement ps = c.prepareStatement(
                        "SELECT token, expire_at FROM distributed_lock WHERE lock_key = ?")) {
                    ps.setString(1, key);
                    try (ResultSet rs = ps.executeQuery()) {
                        if (rs.next()) {
                            currentToken = rs.getString(1);
                            currentExpire = rs.getLong(2);
                        } else {
                            currentToken = null;
                            currentExpire = 0L;
                        }
                    }
                }
                // 2) 决定是 INSERT 还是 UPDATE
                if (currentToken == null) {
                    try (PreparedStatement ps = c.prepareStatement(
                            "INSERT INTO distributed_lock (lock_key, token, expire_at) VALUES (?, ?, ?)")) {
                        ps.setString(1, key);
                        ps.setString(2, token);
                        ps.setLong(3, expireAt);
                        try {
                            ps.executeUpdate();
                            return true;
                        } catch (SQLException dup) {
                            // 仅唯一键冲突属于并发竞争，有限重试；其它数据库错误必须向上抛出
                            if (!isDuplicateKey(dup)) {
                                throw new LockException("获取分布式锁失败: key=" + key, dup);
                            }
                            if (attempt + 1 >= MAX_DUPLICATE_RETRIES) {
                                return false;
                            }
                        }
                    }
                    if (attempt + 1 >= MAX_DUPLICATE_RETRIES) {
                        return false;
                    }
                    continue;
                } else if (currentToken.equals(token)) {
                    // 自己持锁 → 续期
                    try (PreparedStatement ps = c.prepareStatement(
                            "UPDATE distributed_lock SET expire_at = ? WHERE lock_key = ? AND token = ?")) {
                        ps.setLong(1, expireAt);
                        ps.setString(2, key);
                        ps.setString(3, token);
                        ps.executeUpdate();
                        return true;
                    }
                } else if (currentExpire < now) {
                    // 别人持锁但已过期 → 抢（CAS）
                    try (PreparedStatement ps = c.prepareStatement(
                            "UPDATE distributed_lock SET token = ?, expire_at = ? " +
                                    "WHERE lock_key = ? AND token = ? AND expire_at < ?")) {
                        ps.setString(1, token);
                        ps.setLong(2, expireAt);
                        ps.setString(3, key);
                        ps.setString(4, currentToken);
                        ps.setLong(5, now);
                        return ps.executeUpdate() > 0;
                    }
                } else {
                    return false;
                }
            } catch (LockException e) {
                throw e;
            } catch (SQLException e) {
                throw new LockException("获取分布式锁失败: key=" + key, e);
            }
        }
    }

    private static boolean isDuplicateKey(SQLException e) {
        for (Throwable t = e; t != null; t = t.getCause()) {
            if (!(t instanceof SQLException)) continue;
            SQLException sql = (SQLException) t;
            String state = sql.getSQLState();
            if (state != null && state.startsWith("23")) {
                return true;
            }
            int code = sql.getErrorCode();
            if (code == 1062 || code == 23505) {
                return true;
            }
            String msg = sql.getMessage();
            if (msg != null) {
                String lower = msg.toLowerCase();
                if (lower.contains("duplicate") || lower.contains("unique constraint")) {
                    return true;
                }
            }
        }
        return false;
    }

    @Override
    public boolean unlock(String token) {
        if (token == null) return false;
        try (Connection c = ds.getConnection();
             PreparedStatement ps = c.prepareStatement(dialect.releaseSql())) {
            ps.setString(1, key);
            ps.setString(2, token);
            int affected = ps.executeUpdate();
            if (affected > 0) {
                tokens.remove(token);
                tokenExpiry.remove(token);
            }
            return affected > 0;
        } catch (SQLException e) {
            throw new LockException("释放分布式锁失败: key=" + key, e);
        }
    }

    /**
     * SQL 方言接口（释放时不同方言的占位符可能不同）。
     */
    /**
     * 分布式锁数据库操作失败（区别于正常竞争失败）。
     */
    public static class LockException extends RuntimeException {
        public LockException(String message, Throwable cause) {
            super(message, cause);
        }
    }

    public interface Dialect {
        /**
         * 释放 SQL：参数 lock_key, token。
         */
        String releaseSql();
    }
}
