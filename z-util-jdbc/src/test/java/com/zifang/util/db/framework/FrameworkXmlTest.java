package com.zifang.util.db.framework;

import com.zifang.util.db.mapping.Configuration;
import com.zifang.util.db.session.SqlSession;
import com.zifang.util.db.session.SqlSessionFactory;
import com.zifang.util.db.session.SqlSessionFactoryBuilder;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import javax.sql.DataSource;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;

public class FrameworkXmlTest {

    private DataSource ds;
    private SqlSessionFactory factory;

    @BeforeEach
    public void setUp() {
        ds = FrameworkTestSupport.newDataSource("framework_xml");
        FrameworkTestSupport.exec(ds,
                "DELETE FROM t_user", "ALTER TABLE t_user ALTER COLUMN id RESTART WITH 1", "DELETE FROM t_post", "DELETE FROM t_blog", "DELETE FROM t_author");
        Configuration configuration = new Configuration();
        configuration.setDataSource(ds);
        configuration.parseMapperXml(FrameworkTestSupport.XML_MAPPER);
        factory = new SqlSessionFactoryBuilder().build(configuration);
    }

    private void seedUsers() {
        try (SqlSession session = factory.openSession(true)) {
            XmlUserMapper mapper = session.getMapper(XmlUserMapper.class);
            mapper.insertSelectKey(new User("alice", 28, "alice@example.com"));
            mapper.insertSelectKey(new User("bob", 30, "bob@example.com"));
            mapper.insertSelectKey(new User("carol", 22, "carol@example.com"));
            mapper.insertSelectKey(new User("david", 35, "david@example.com"));
        }
    }

    @Test
    public void selectKeyAndSqlInclude() {
        try (SqlSession session = factory.openSession(true)) {
            XmlUserMapper mapper = session.getMapper(XmlUserMapper.class);
            User u = new User("selectKey", 20, "sk@example.com");
            assertEquals(1, mapper.insertSelectKey(u));
            assertNotNull( u.getId(), "selectKey AFTER 应回填主键");
            User found = mapper.findById(u.getId());
            assertNotNull(found);
            assertEquals("selectKey", found.getName());
            assertEquals(1, mapper.count());
            List<User> all = mapper.findAll();
            assertEquals(1, all.size());
        }
    }

    @Test
    public void whereIfForeachAndChoose() {
        seedUsers();
        try (SqlSession session = factory.openSession(true)) {
            XmlUserMapper mapper = session.getMapper(XmlUserMapper.class);

            List<User> byName = mapper.search("al", null, null);
            assertEquals(1, byName.size());
            assertEquals("alice", byName.get(0).getName());

            List<User> byAge = mapper.search(null, 30, null);
            assertEquals(2, byAge.size());

            List<User> byIds = mapper.search(null, null, Arrays.asList(1L, 3L));
            assertEquals(2, byIds.size());

            List<User> all = mapper.search(null, null, null);
            assertEquals(4, all.size());

            User byId = mapper.findOne(2L, null);
            assertEquals("bob", byId.getName());
            User byNameOnly = mapper.findOne(null, "carol");
            assertEquals("carol", byNameOnly.getName());
        }
    }

    @Test
    public void bindAndTrimWithMapParameter() {
        seedUsers();
        try (SqlSession session = factory.openSession(true)) {
            XmlUserMapper mapper = session.getMapper(XmlUserMapper.class);
            Map<String, Object> params = new HashMap<>();
            params.put("name", "a");
            params.put("minAge", 25);
            List<User> rows = mapper.findByMap(params);
            assertEquals(2, rows.size());
            assertEquals("alice", rows.get(0).getName());
            assertEquals("david", rows.get(1).getName());
        }
    }

    @Test
    public void setDynamicUpdate() {
        seedUsers();
        try (SqlSession session = factory.openSession(true)) {
            XmlUserMapper mapper = session.getMapper(XmlUserMapper.class);
            List<User> all = mapper.findAll();
            User target = all.get(0);
            User patch = new User();
            patch.setId(target.getId());
            patch.setAge(29);
            assertEquals(1, mapper.updateSelective(patch));
            User after = mapper.findById(target.getId());
            assertEquals("alice", after.getName());
            assertEquals(Integer.valueOf(29), after.getAge());
            assertEquals("alice@example.com", after.getEmail());
        }
    }

    @Test
    public void nestedSelectAssociationAndCollection() {
        FrameworkTestSupport.exec(ds,
                "INSERT INTO t_author(id, name) VALUES(1, 'author-a')",
                "INSERT INTO t_blog(id, title, author_id) VALUES(10, 'hello mybatis', 1)",
                "INSERT INTO t_post(id, blog_id, title) VALUES(100, 10, 'part-1')",
                "INSERT INTO t_post(id, blog_id, title) VALUES(101, 10, 'part-2')");
        try (SqlSession session = factory.openSession(true)) {
            XmlUserMapper mapper = session.getMapper(XmlUserMapper.class);
            Blog blog = mapper.findBlog(10L);
            assertNotNull(blog);
            assertEquals("hello mybatis", blog.getTitle());
            assertNotNull(blog.getAuthor());
            assertEquals("author-a", blog.getAuthor().getName());
            assertNotNull(blog.getPosts());
            assertEquals(2, blog.getPosts().size());
            assertEquals("part-1", blog.getPosts().get(0).getTitle());
            assertNull(mapper.findBlog(999L));
        }
    }
}
