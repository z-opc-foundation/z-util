package com.zifang.util.db.framework;

import com.zifang.util.db.define.Isolation;
import com.zifang.util.db.define.Propagation;
import com.zifang.util.db.mapping.Configuration;
import com.zifang.util.db.session.SqlSession;
import com.zifang.util.db.session.SqlSessionFactory;
import com.zifang.util.db.session.SqlSessionFactoryBuilder;
import com.zifang.util.db.transaction.TransactionManager;
import com.zifang.util.db.transaction.TransactionManager.TransactionException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import javax.sql.DataSource;
import java.sql.Connection;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.fail;

/**
 * 事务传播/隔离/回滚标记进阶测试。每个操作使用独立 SqlSession，
 * 与 Spring SqlSessionTemplate 的每操作会话语义一致，便于验证嵌套传播切换连接。
 */
public class FrameworkTransactionAdvancedTest {

    private DataSource ds;
    private SqlSessionFactory factory;
    private TransactionManager txManager;

    @BeforeEach
    public void setUp() {
        ds = FrameworkTestSupport.newDataSource("framework_tx_advanced");
        FrameworkTestSupport.exec(ds, "DELETE FROM t_user", "ALTER TABLE t_user ALTER COLUMN id RESTART WITH 1");
        Configuration configuration = new Configuration();
        configuration.setDataSource(ds);
        configuration.addMapper(UserMapper.class);
        factory = new SqlSessionFactoryBuilder().build(configuration);
        txManager = new TransactionManager(ds);
    }

    private void txInsert(String name, int age) {
        try (SqlSession session = factory.openSession(false)) {
            session.getMapper(UserMapper.class).insert(new User(name, age, name + "@example.com"));
        }
    }

    private long countInTx() {
        try (SqlSession session = factory.openSession(false)) {
            return session.getMapper(UserMapper.class).count();
        }
    }

    @Test
    public void requiresNewRollbackDoesNotAffectOuter() {
        txManager.begin();
        txInsert("outer", 20);
        txManager.begin(Propagation.REQUIRES_NEW, Isolation.DEFAULT, false);
        txInsert("inner-new", 21);
        txManager.rollback();
        assertEquals(1, txManager.getDepth());
        txManager.commit();

        try (SqlSession verify = factory.openSession(true)) {
            UserMapper vm = verify.getMapper(UserMapper.class);
            assertEquals(1L, vm.count());
            assertEquals("outer", vm.findAll().get(0).getName());
        }
    }

    @Test
    public void requiresNewCommitSurvivesOuterRollback() {
        txManager.begin();
        txInsert("outer", 20);
        txManager.begin(Propagation.REQUIRES_NEW, Isolation.DEFAULT, false);
        txInsert("inner-new", 21);
        txManager.commit();
        assertEquals(1, txManager.getDepth());
        txManager.rollback();

        try (SqlSession verify = factory.openSession(true)) {
            UserMapper vm = verify.getMapper(UserMapper.class);
            assertEquals(1L, vm.count());
            assertEquals("inner-new", vm.findAll().get(0).getName());
        }
    }

    @Test
    public void nestedCommitKeepsChangesUntilOuterRollback() {
        txManager.begin();
        txInsert("outer", 20);
        txManager.begin(Propagation.NESTED, Isolation.DEFAULT, false);
        txInsert("inner", 21);
        txManager.commit(); // 释放 savepoint，变更并入外层
        assertEquals(1, txManager.getDepth());
        assertEquals(2L, countInTx());
        txManager.rollback();
        assertFalse(txManager.isActive());

        try (SqlSession verify = factory.openSession(true)) {
            assertEquals(0L, verify.getMapper(UserMapper.class).count());
        }
    }

    @Test
    public void nestedRollbackThenOuterCommitKeepsOnlyOuter() {
        txManager.begin();
        txInsert("outer", 20);
        txManager.begin(Propagation.NESTED, Isolation.DEFAULT, false);
        txInsert("inner", 21);
        txManager.rollback(); // 回滚到 savepoint
        assertEquals(1, txManager.getDepth());
        assertEquals(1L, countInTx());
        txManager.commit();

        try (SqlSession verify = factory.openSession(true)) {
            UserMapper vm = verify.getMapper(UserMapper.class);
            assertEquals(1L, vm.count());
            assertEquals("outer", vm.findAll().get(0).getName());
        }
    }

    @Test
    public void rollbackOnlyCommitRollsBackAndClearsContext() {
        txManager.begin();
        txInsert("rb-only", 22);
        txManager.setRollbackOnly();
        assertTrue(txManager.isRollbackOnly());
        Map<String, Object> desc = txManager.describe();
        assertEquals(1, desc.get("depth"));
        assertEquals(Boolean.TRUE, desc.get("rollbackOnly"));
        txManager.commit();
        assertFalse(txManager.isActive());
        assertNull(txManager.currentConnection());

        try (SqlSession verify = factory.openSession(true)) {
            assertEquals(0L, verify.getMapper(UserMapper.class).count());
        }
    }

    @Test
    public void propagationGuards() {
        try {
            txManager.begin(Propagation.MANDATORY, Isolation.DEFAULT, false);
            fail("无事务时 MANDATORY 应失败");
        } catch (TransactionException expected) {
            assertTrue(expected.getMessage().contains("MANDATORY"));
        }

        txManager.begin(Propagation.REQUIRED, Isolation.DEFAULT, false);
        Connection outer = txManager.currentConnection();
        assertNotNull(outer);

        try {
            txManager.begin(Propagation.NEVER, Isolation.DEFAULT, false);
            fail("已有事务时 NEVER 应失败");
        } catch (TransactionException expected) {
            assertTrue(expected.getMessage().contains("NEVER"));
        }

        txManager.begin(Propagation.MANDATORY, Isolation.DEFAULT, false);
        txManager.begin(Propagation.SUPPORTS, Isolation.DEFAULT, false);
        txManager.begin(Propagation.REQUIRED, Isolation.DEFAULT, false);
        assertEquals(1, txManager.getDepth());
        assertSame(outer, txManager.currentConnection());
        txManager.commit();
        assertFalse(txManager.isActive());
    }

    @Test
    public void isolationAppliedToConnection() throws Exception {
        txManager.begin(Propagation.REQUIRED, Isolation.SERIALIZABLE, true);
        Connection conn = txManager.currentConnection();
        assertNotNull(conn);
        assertEquals(Connection.TRANSACTION_SERIALIZABLE, conn.getTransactionIsolation());
        txManager.rollback();

        txManager.begin(Propagation.REQUIRED, Isolation.READ_COMMITTED, false);
        Connection conn2 = txManager.currentConnection();
        assertEquals(Connection.TRANSACTION_READ_COMMITTED, conn2.getTransactionIsolation());
        assertFalse(conn2.isReadOnly());
        txManager.rollback();
    }

    @Test
    public void commitAndRollbackWithoutTransactionThrow() {
        assertEquals(0, txManager.getDepth());
        assertFalse(txManager.isActive());
        try {
            txManager.commit();
            fail("无事务提交应失败");
        } catch (TransactionException expected) {
            assertTrue(expected.getMessage().contains("没有活动事务"));
        }
        try {
            txManager.rollback();
            fail("无事务回滚应失败");
        } catch (TransactionException expected) {
            assertTrue(expected.getMessage().contains("没有活动事务"));
        }
    }
}
