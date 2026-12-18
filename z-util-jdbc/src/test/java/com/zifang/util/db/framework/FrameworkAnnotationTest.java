package com.zifang.util.db.framework;

import com.zifang.util.db.mapping.Configuration;
import com.zifang.util.db.session.SqlSession;
import com.zifang.util.db.session.SqlSessionFactory;
import com.zifang.util.db.session.SqlSessionFactoryBuilder;
import org.junit.Before;
import org.junit.Test;

import javax.sql.DataSource;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

public class FrameworkAnnotationTest {

    private DataSource ds;
    private SqlSessionFactory factory;

    @Before
    public void setUp() {
        ds = FrameworkTestSupport.newDataSource("framework_annotation");
        FrameworkTestSupport.exec(ds, "DELETE FROM t_user", "ALTER TABLE t_user ALTER COLUMN id RESTART WITH 1");
        Configuration configuration = new Configuration();
        configuration.setDataSource(ds);
        configuration.addMapper(UserMapper.class);
        factory = new SqlSessionFactoryBuilder().build(configuration);
    }

    @Test
    public void insertAndGeneratedKeyBackfill() {
        try (SqlSession session = factory.openSession(true)) {
            UserMapper mapper = session.getMapper(UserMapper.class);
            User user = new User("alice", 28, "alice@example.com");
            assertEquals(1, mapper.insert(user));
            assertNotNull("自增主键应回填到实体", user.getId());
            assertEquals(1L, mapper.insertWithParams("bob", 30, "bob@example.com"));
            assertEquals(2L, mapper.count());
        }
    }

    @Test
    public void selectVariants() {
        try (SqlSession session = factory.openSession(true)) {
            UserMapper mapper = session.getMapper(UserMapper.class);
            User alice = new User("alice", 28, "alice@example.com");
            User bob = new User("bob", 30, "bob@example.com");
            mapper.insert(alice);
            mapper.insert(bob);

            User found = mapper.findById(alice.getId());
            assertNotNull(found);
            assertEquals("alice", found.getName());
            assertEquals(Integer.valueOf(28), found.getAge());

            List<User> byNameAge = mapper.findByNameAndAge("alice", 28);
            assertEquals(1, byNameAge.size());

            List<User> all = mapper.findAll();
            assertEquals(2, all.size());

            Optional<User> present = mapper.findOptional(alice.getId());
            assertTrue(present.isPresent());
            Optional<User> absent = mapper.findOptional(99999L);
            assertFalse(absent.isPresent());

            assertEquals("alice", mapper.findName(alice.getId()));

            Map<String, Object> row = mapper.findMap(alice.getId());
            assertEquals("alice", row.get("NAME"));
            assertEquals(28, ((Number) row.get("AGE")).intValue());

            List<User> singles = mapper.findBySingleSimple("bob");
            assertEquals(1, singles.size());
            assertEquals("bob", singles.get(0).getName());

            assertEquals(4L, mapper.countTwice());
        }
    }

    @Test
    public void explicitResultsMapping() {
        try (SqlSession session = factory.openSession(true)) {
            UserMapper mapper = session.getMapper(UserMapper.class);
            User user = new User("carol", 22, "carol@example.com");
            mapper.insert(user);
            User mapped = mapper.findMapped(user.getId());
            assertNotNull(mapped);
            assertEquals(user.getId(), mapped.getId());
            assertEquals("carol", mapped.getName());
            assertEquals(Integer.valueOf(22), mapped.getAge());
            assertEquals("carol@example.com", mapped.getEmail());
        }
    }

    @Test
    public void updateAndDelete() {
        try (SqlSession session = factory.openSession(true)) {
            UserMapper mapper = session.getMapper(UserMapper.class);
            User user = new User("dave", 40, "dave@example.com");
            mapper.insert(user);
            assertEquals(1, mapper.update(user.getId(), "david", 41));
            User updated = mapper.findById(user.getId());
            assertEquals("david", updated.getName());
            assertEquals(Integer.valueOf(41), updated.getAge());

            assertEquals(1, mapper.deleteById(user.getId()));
            assertNull(mapper.findById(user.getId()));
        }
    }

    @Test
    public void manualCommitAndRollback() {
        try (SqlSession session = factory.openSession(false)) {
            UserMapper mapper = session.getMapper(UserMapper.class);
            mapper.insert(new User("tmp", 18, "tmp@example.com"));
            session.rollback();
            assertEquals(0L, mapper.count());

            mapper.insert(new User("keep", 19, "keep@example.com"));
            session.commit();
            assertEquals(1L, mapper.count());
        }
    }

    @Test
    public void mybatisNativeAnnotationsWorkUnchanged() {
        Configuration configuration = new Configuration();
        configuration.setDataSource(ds);
        configuration.addMapper(MyBatisCompatMapper.class);
        SqlSessionFactory compatFactory = new SqlSessionFactoryBuilder().build(configuration);
        try (SqlSession session = compatFactory.openSession(true)) {
            MyBatisCompatMapper mapper = session.getMapper(MyBatisCompatMapper.class);
            User user = new User("eric", 33, "eric@example.com");
            assertEquals(1, mapper.insert(user));
            assertNotNull("MyBatis @Options(useGeneratedKeys) 主键回填", user.getId());
            User loaded = mapper.findById(user.getId());
            assertEquals("eric", loaded.getName());
            assertEquals(1, mapper.count());
        }
    }
}
