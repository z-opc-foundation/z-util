package com.zifang.util.db.framework;

import com.zifang.util.db.define.Isolation;
import com.zifang.util.db.define.Propagation;
import com.zifang.util.db.mapping.Configuration;
import com.zifang.util.db.query.DynamicQuery;
import com.zifang.util.db.query.SqlSpec;
import com.zifang.util.db.session.SqlSession;
import com.zifang.util.db.session.SqlSessionFactory;
import com.zifang.util.db.session.SqlSessionFactoryBuilder;
import com.zifang.util.db.transaction.TransactionManager;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import javax.sql.DataSource;
import java.util.Collections;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

public class FrameworkTransactionTest {

    private DataSource ds;
    private SqlSessionFactory factory;
    private TransactionManager txManager;
    private DynamicQuery dynamicQuery;

    @BeforeEach
    public void setUp() {
        ds = FrameworkTestSupport.newDataSource("framework_tx");
        FrameworkTestSupport.exec(ds, "DELETE FROM t_user", "ALTER TABLE t_user ALTER COLUMN id RESTART WITH 1");
        Configuration configuration = new Configuration();
        configuration.setDataSource(ds);
        configuration.addMapper(UserMapper.class);
        configuration.parseMapperXml(FrameworkTestSupport.XML_MAPPER);
        factory = new SqlSessionFactoryBuilder().build(configuration);
        txManager = new TransactionManager(ds);
        dynamicQuery = new DynamicQuery(ds);
    }

    @Test
    public void mapperAndDynamicQueryShareTransactionAndRollback() {
        txManager.begin();
        try (SqlSession session = factory.openSession(false)) {
            UserMapper mapper = session.getMapper(UserMapper.class);
            mapper.insert(new User("tx-rollback", 20, "tx@example.com"));
            // DynamicQuery 走事务绑定连接，可读到未提交数据
            List<Map<String, Object>> rows = dynamicQuery.list(
                    SqlSpec.of("SELECT name FROM t_user WHERE name = ?", "tx-rollback"));
            assertEquals(1, rows.size());
        }
        txManager.rollback();

        try (SqlSession session = factory.openSession(true)) {
            UserMapper mapper = session.getMapper(UserMapper.class);
            assertEquals(0L, mapper.count());
        }
    }

    @Test
    public void commitPersistsMapperAndDynamicQueryWrites() {
        txManager.begin(Propagation.REQUIRED, Isolation.READ_COMMITTED, false);
        try (SqlSession session = factory.openSession(false)) {
            UserMapper mapper = session.getMapper(UserMapper.class);
            mapper.insert(new User("tx-commit", 21, "c@example.com"));
            dynamicQuery.update("T_USER", Collections.singletonMap("AGE", 22),
                    com.zifang.util.db.query.Criteria.eq("NAME", "tx-commit"));
        }
        txManager.commit();

        try (SqlSession session = factory.openSession(true)) {
            UserMapper mapper = session.getMapper(UserMapper.class);
            User loaded = mapper.findByNameAndAge("tx-commit", 22).get(0);
            assertNotNull(loaded);
            assertNotNull(loaded.getId());
        }
    }

    @Test
    public void nestedRollbackKeepsOuterChanges() {
        txManager.begin();
        SqlSession session = factory.openSession(false);
        UserMapper mapper = session.getMapper(UserMapper.class);
        mapper.insert(new User("outer", 30, "o@example.com"));
        txManager.begin(Propagation.NESTED, Isolation.DEFAULT, false);
        mapper.insert(new User("inner", 31, "i@example.com"));
        txManager.rollback(); // 回滚到 savepoint
        assertNull(mapper.findByNameAndAge("inner", 31).isEmpty() ? null : "present");
        assertEquals(1, mapper.findByNameAndAge("outer", 30).size());
        txManager.commit();
        session.close();

        try (SqlSession verify = factory.openSession(true)) {
            UserMapper verifyMapper = verify.getMapper(UserMapper.class);
            assertEquals(1L, verifyMapper.count());
            assertEquals("outer", verifyMapper.findAll().get(0).getName());
        }
    }

    @Test
    public void transactionContextClearedAfterCompletion() {
        txManager.begin();
        assertTrue(txManager.isActive());
        assertNotNull(txManager.currentConnection());
        txManager.commit();
        assertEquals(0, txManager.getDepth());
        assertNull(txManager.currentConnection());
    }
}
