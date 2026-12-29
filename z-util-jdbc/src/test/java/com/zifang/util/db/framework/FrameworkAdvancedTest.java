package com.zifang.util.db.framework;

import com.zifang.util.db.define.Delete;
import com.zifang.util.db.define.Insert;
import com.zifang.util.db.define.Many;
import com.zifang.util.db.define.MapKey;
import com.zifang.util.db.define.One;
import com.zifang.util.db.define.Param;
import com.zifang.util.db.define.Result;
import com.zifang.util.db.define.ResultMap;
import com.zifang.util.db.define.Results;
import com.zifang.util.db.define.Select;
import com.zifang.util.db.define.Update;
import com.zifang.util.db.mapping.Configuration;
import com.zifang.util.db.session.PersistenceException;
import com.zifang.util.db.session.RowBounds;
import com.zifang.util.db.session.SqlSession;
import com.zifang.util.db.session.SqlSessionFactory;
import com.zifang.util.db.session.SqlSessionFactoryBuilder;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import javax.sql.DataSource;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.fail;

/**
 * 进阶注解测试：script 动态 SQL、返回类型变体、RowBounds、嵌套 @One/@Many、@ResultMap 复用 XML resultMap。
 */
public class FrameworkAdvancedTest {

    private DataSource ds;
    private Configuration configuration;
    private SqlSessionFactory factory;

    public interface ScriptMapper {
        @Select("<script>SELECT id, name, age, email FROM t_user"
                + "<where>"
                + "<if test=\"minAge != null\">AND age &gt;= #{minAge}</if>"
                + "<if test=\"ids != null and ids.size() > 0\">AND id IN "
                + "<foreach collection=\"ids\" item=\"it\" open=\"(\" separator=\",\" close=\")\">#{it}</foreach>"
                + "</if>"
                + "</where> ORDER BY id</script>")
        List<User> search(@Param("minAge") Integer minAge, @Param("ids") List<Long> ids);

        @Update("<script>UPDATE t_user <set>"
                + "<if test=\"name != null\">name = #{name},</if>"
                + "<if test=\"age != null\">age = #{age},</if>"
                + "</set> WHERE id = #{id}</script>")
        int patch(@Param("id") long id, @Param("name") String name, @Param("age") Integer age);

        @Select("SELECT id, name, age, email FROM t_user WHERE id = #{id}")
        User findById(long id);
    }

    public interface ReturnMapper {
        @Insert("INSERT INTO t_user(name, age, email) VALUES(#{name}, #{age}, #{email})")
        int insert(User user);

        @Select("SELECT id, name, age, email FROM t_user ORDER BY id")
        User[] findAllArray();

        @Select("SELECT id, name, age, email FROM t_user ORDER BY id")
        Set<User> findAllSet();

        @MapKey("id")
        @Select("SELECT id, name, age, email FROM t_user ORDER BY id")
        Map<Long, User> mapById();

        @MapKey("name")
        @Select("SELECT id, name, age, email FROM t_user ORDER BY id")
        Map<String, User> mapByName();

        @Select("SELECT age FROM t_user WHERE id = #{id}")
        int ageOf(long id);

        @Select("SELECT COUNT(*) FROM t_user WHERE id = #{id}")
        boolean exists(long id);

        @Select("SELECT id, name, age, email FROM t_user ORDER BY id")
        List<User> page(RowBounds rowBounds);

        @Select("SELECT COUNT(*) FROM t_user")
        long countAll();

        @Update("UPDATE t_user SET age = #{age} WHERE id = #{id}")
        boolean updateAge(@Param("id") long id, @Param("age") int age);

        @Delete("DELETE FROM t_user WHERE id = #{id}")
        void deleteVoid(long id);

        @Select("SELECT id, name, age, email FROM t_user ORDER BY id")
        User tooMany();

        default long countTwice() {
            return countAll() * 2;
        }
    }

    public interface BrokenMapper {
        @Select("SELECT id FROM t_missing_table")
        List<User> broken();
    }

    public interface BlogAnnotationMapper {
        @Select("SELECT id, name FROM t_author WHERE id = #{id}")
        Author findAuthor(long id);

        @Select("SELECT id, blog_id, title FROM t_post WHERE blog_id = #{id} ORDER BY id")
        List<Post> findPosts(long id);

        @Select("SELECT id, title, author_id FROM t_blog WHERE id = #{id}")
        @Results({
                @Result(property = "id", column = "id", id = true),
                @Result(property = "title", column = "title"),
                @Result(property = "author", column = "author_id", one = @One(select = "findAuthor")),
                @Result(property = "posts", column = "id", many = @Many(select = "findPosts"))
        })
        Blog findBlogNested(long id);
    }

    /** 验证 @ResultMap 引用 XML 中 resultMap（且注册顺序在 XML 解析之前也能延迟匹配）。 */
    public interface ResultMapMapper {
        @Select("SELECT id AS uid, name AS uname, age, email FROM t_user WHERE id = #{id}")
        @ResultMap("UserMap")
        User findAliased(long id);
    }

    private static final String RESULT_MAP_XML = "<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n"
            + "<mapper namespace=\"com.zifang.util.db.framework.FrameworkAdvancedTest$ResultMapMapper\">\n"
            + "  <resultMap id=\"UserMap\" type=\"com.zifang.util.db.framework.User\">\n"
            + "    <id property=\"id\" column=\"uid\"/>\n"
            + "    <result property=\"name\" column=\"uname\"/>\n"
            + "  </resultMap>\n"
            + "</mapper>\n";

    @BeforeEach
    public void setUp() {
        ds = FrameworkTestSupport.newDataSource("framework_advanced");
        FrameworkTestSupport.exec(ds,
                "DELETE FROM t_user", "ALTER TABLE t_user ALTER COLUMN id RESTART WITH 1",
                "DELETE FROM t_author", "DELETE FROM t_blog", "DELETE FROM t_post");
        configuration = new Configuration();
        configuration.setDataSource(ds);
        factory = new SqlSessionFactoryBuilder().build(configuration);
    }

    private void seed() {
        try (SqlSession session = factory.openSession(true)) {
            ReturnMapper mapper = session.getMapper(ReturnMapper.class);
            mapper.insert(new User("alice", 20, "a@example.com"));
            mapper.insert(new User("bob", 30, "b@example.com"));
            mapper.insert(new User("carol", 40, "c@example.com"));
        }
    }

    @Test
    public void scriptDynamicSqlInAnnotations() {
        Configuration cfg = new Configuration();
        cfg.setDataSource(ds);
        cfg.addMapper(ScriptMapper.class);
        SqlSessionFactory f = new SqlSessionFactoryBuilder().build(cfg);
        seed();
        try (SqlSession session = f.openSession(true)) {
            ScriptMapper mapper = session.getMapper(ScriptMapper.class);

            assertEquals(3, mapper.search(null, null).size());
            assertEquals(2, mapper.search(30, null).size());
            assertEquals(2, mapper.search(null, java.util.Arrays.asList(1L, 3L)).size());
            assertEquals(1, mapper.search(40, java.util.Collections.singletonList(3L)).size());

            assertEquals(1, mapper.patch(2L, "bobby", null));
            User updated = mapper.findById(2L);
            assertEquals("bobby", updated.getName());
            assertEquals(Integer.valueOf(30), updated.getAge());
        }
    }

    @Test
    public void returnTypeVariantsAndRowBounds() {
        Configuration cfg = new Configuration();
        cfg.setDataSource(ds);
        cfg.addMapper(ReturnMapper.class);
        SqlSessionFactory f = new SqlSessionFactoryBuilder().build(cfg);
        seed();
        try (SqlSession session = f.openSession(true)) {
            ReturnMapper mapper = session.getMapper(ReturnMapper.class);

            User[] array = mapper.findAllArray();
            assertEquals(3, array.length);
            assertEquals("alice", array[0].getName());

            Set<User> set = mapper.findAllSet();
            assertEquals(3, set.size());

            Map<Long, User> byId = mapper.mapById();
            assertEquals(3, byId.size());
            assertEquals("bob", byId.get(2L).getName());

            Map<String, User> byName = mapper.mapByName();
            assertEquals(3, byName.size());
            assertEquals("carol", byName.get("carol").getName());

            assertEquals(30, mapper.ageOf(2L));
            assertEquals(0, mapper.ageOf(99999L));
            assertTrue(mapper.exists(1L));
            assertFalse(mapper.exists(99999L));

            List<User> page = mapper.page(new RowBounds(1, 1));
            assertEquals(1, page.size());
            assertEquals("bob", page.get(0).getName());

            assertEquals(6L, mapper.countTwice());

            User u = mapper.findAllArray()[0];
            assertTrue(mapper.updateAge(u.getId(), 99));
            assertEquals(99, mapper.ageOf(u.getId()));
            mapper.deleteVoid(u.getId());
            assertEquals(2L, mapper.countAll());
            assertFalse(mapper.updateAge(99999L, 1));

            assertNotNull(mapper.toString());
            assertTrue(mapper.toString().contains("ReturnMapper"));
            assertTrue(mapper.hashCode() == mapper.hashCode());
            assertSame(mapper, mapper);
            assertFalse(mapper.equals(new Object()));

            try {
                mapper.tooMany();
                fail("多行返回单对象应抛出异常");
            } catch (PersistenceException expected) {
                assertTrue(expected.getMessage().contains("期望单条结果"));
            }
        }
    }

    @Test
    public void errorsAreWrappedOrReported() {
        Configuration cfg = new Configuration();
        cfg.setDataSource(ds);
        cfg.addMapper(ReturnMapper.class);
        SqlSessionFactory f = new SqlSessionFactoryBuilder().build(cfg);
        try (SqlSession session = f.openSession(true)) {
            try {
                session.selectOne("com.zifang.util.db.framework.NotExists.nope", null);
                fail("未注册语句应抛出异常");
            } catch (IllegalArgumentException expected) {
                assertTrue(expected.getMessage().contains("未找到 MappedStatement"));
            }
            Configuration bad = new Configuration();
            bad.setDataSource(ds);
            bad.addMapper(BrokenMapper.class);
            SqlSessionFactory badFactory = new SqlSessionFactoryBuilder().build(bad);
            try (SqlSession s2 = badFactory.openSession(true)) {
                try {
                    s2.getMapper(BrokenMapper.class).broken();
                    fail("SQL 执行失败应抛出 PersistenceException");
                } catch (PersistenceException expected) {
                    assertNotNull(expected.getMessage());
                }
            }
        }
    }

    @Test
    public void nestedAnnotationOneMany() {
        Configuration cfg = new Configuration();
        cfg.setDataSource(ds);
        cfg.addMapper(BlogAnnotationMapper.class);
        SqlSessionFactory f = new SqlSessionFactoryBuilder().build(cfg);
        FrameworkTestSupport.exec(ds,
                "INSERT INTO t_author(id, name) VALUES(1, 'author-a')",
                "INSERT INTO t_blog(id, title, author_id) VALUES(10, 'nested blog', 1)",
                "INSERT INTO t_post(id, blog_id, title) VALUES(100, 10, 'part-1')",
                "INSERT INTO t_post(id, blog_id, title) VALUES(101, 10, 'part-2')");
        try (SqlSession session = f.openSession(true)) {
            BlogAnnotationMapper mapper = session.getMapper(BlogAnnotationMapper.class);
            Blog blog = mapper.findBlogNested(10L);
            assertNotNull(blog);
            assertEquals("nested blog", blog.getTitle());
            assertNotNull(blog.getAuthor());
            assertEquals("author-a", blog.getAuthor().getName());
            assertEquals(2, blog.getPosts().size());
            assertEquals("part-1", blog.getPosts().get(0).getTitle());
            assertNull(mapper.findBlogNested(999L));
        }
    }

    @Test
    public void resultMapAnnotationReferencesXmlResultMap() {
        Configuration cfg = new Configuration();
        cfg.setDataSource(ds);
        // 故意先注册 Mapper 再解析 XML，验证 @ResultMap 延迟定位
        cfg.addMapper(ResultMapMapper.class);
        cfg.parseMapperXml(RESULT_MAP_XML);
        SqlSessionFactory f = new SqlSessionFactoryBuilder().build(cfg);
        seed();
        try (SqlSession session = f.openSession(true)) {
            ResultMapMapper mapper = session.getMapper(ResultMapMapper.class);
            User user = mapper.findAliased(1L);
            assertNotNull(user);
            assertEquals(Long.valueOf(1L), user.getId());
            assertEquals("alice", user.getName());
            assertEquals(Integer.valueOf(20), user.getAge());
            assertEquals("a@example.com", user.getEmail());
        }
    }
}
