package com.zifang.util.db.framework;

import com.zifang.util.db.define.Param;
import com.zifang.util.db.mapping.Configuration;
import com.zifang.util.db.session.SqlSession;
import com.zifang.util.db.session.SqlSessionFactory;
import com.zifang.util.db.session.SqlSessionFactoryBuilder;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import javax.sql.DataSource;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.fail;

/**
 * 进阶 XML 测试：foreach list/array/Map、trim 后缀覆盖、selectKey BEFORE、useGeneratedKeys、
 * ${} 替换、XML-only 语句、外部实体安全。
 */
public class FrameworkXmlAdvancedTest {

    private DataSource ds;
    private Configuration configuration;
    private SqlSessionFactory factory;

    public interface RawCollectionMapper {
        List<Long> listByList(List<Long> ids);

        List<Long> listByArray(Long[] ids);
    }

    public interface AdvanceXmlMapper {
        List<Long> listByList(@Param("ids") List<Long> ids);

        int insertPreKey(User user);

        int insertGenerated(User user);

        int trimUpdate(User user);
    }

    private static final String ADVANCED_XML = "<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n"
            + "<mapper namespace=\"com.zifang.util.db.framework.FrameworkXmlAdvancedTest$RawCollectionMapper\">\n"
            + "  <select id=\"listByList\" resultType=\"long\">\n"
            + "    SELECT id FROM t_user WHERE id IN\n"
            + "    <foreach collection=\"list\" item=\"id\" open=\"(\" separator=\",\" close=\")\">#{id}</foreach>\n"
            + "    ORDER BY id\n"
            + "  </select>\n"
            + "  <select id=\"listByArray\" resultType=\"long\">\n"
            + "    SELECT id FROM t_user WHERE id IN\n"
            + "    <foreach collection=\"array\" item=\"id\" open=\"(\" separator=\",\" close=\")\">#{id}</foreach>\n"
            + "    ORDER BY id\n"
            + "  </select>\n"
            + "</mapper>\n";

    private static final String ADVANCE_XML = "<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n"
            + "<mapper namespace=\"com.zifang.util.db.framework.FrameworkXmlAdvancedTest$AdvanceXmlMapper\">\n"
            + "  <select id=\"listByList\" resultType=\"long\">\n"
            + "    SELECT id FROM t_user WHERE id IN\n"
            + "    <foreach collection=\"ids\" item=\"item\" open=\"(\" separator=\",\" close=\")\">#{item}</foreach>\n"
            + "    ORDER BY id\n"
            + "  </select>\n"
            + "  <insert id=\"insertPreKey\">\n"
            + "    <selectKey keyProperty=\"id\" resultType=\"long\" order=\"BEFORE\">SELECT COALESCE(MAX(id), 0) + 100 FROM t_user</selectKey>\n"
            + "    INSERT INTO t_user(id, name, age, email) VALUES(#{id}, #{name}, #{age}, #{email})\n"
            + "  </insert>\n"
            + "  <insert id=\"insertGenerated\" useGeneratedKeys=\"true\" keyProperty=\"id\">\n"
            + "    INSERT INTO t_user(name, age, email) VALUES(#{name}, #{age}, #{email})\n"
            + "  </insert>\n"
            + "  <update id=\"trimUpdate\">\n"
            + "    UPDATE t_user\n"
            + "    <trim prefix=\"SET\" suffixOverrides=\",\">\n"
            + "      <if test=\"name != null\">name = #{name},</if>\n"
            + "      <if test=\"age != null\">age = #{age},</if>\n"
            + "      <if test=\"email != null\">email = #{email},</if>\n"
            + "    </trim>\n"
            + "    WHERE id = #{id}\n"
            + "  </update>\n"
            + "</mapper>\n";

    private static final String XML_ONLY = "<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n"
            + "<mapper namespace=\"xmlOnly\">\n"
            + "  <select id=\"listByIds\" resultType=\"com.zifang.util.db.framework.User\">\n"
            + "    SELECT id, name, age, email FROM t_user WHERE id IN\n"
            + "    <foreach collection=\"ids\" item=\"item\" open=\"(\" separator=\",\" close=\")\">#{item}</foreach>\n"
            + "    ORDER BY id\n"
            + "  </select>\n"
            + "  <select id=\"selectColumn\" resultType=\"string\">\n"
            + "    SELECT ${col} FROM t_user WHERE id = #{id}\n"
            + "  </select>\n"
            + "  <select id=\"mapForeach\" resultType=\"map\">\n"
            + "    <foreach collection=\"entries\" index=\"k\" item=\"v\" separator=\" UNION ALL \">\n"
            + "      SELECT CAST(#{k} AS VARCHAR) AS k, CAST(#{v} AS INT) AS v\n"
            + "    </foreach>\n"
            + "  </select>\n"
            + "</mapper>\n";

    @BeforeEach
    public void setUp() {
        ds = FrameworkTestSupport.newDataSource("framework_xml_advanced");
        FrameworkTestSupport.exec(ds, "DELETE FROM t_user", "ALTER TABLE t_user ALTER COLUMN id RESTART WITH 1");
        configuration = new Configuration();
        configuration.setDataSource(ds);
        configuration.addMapper(RawCollectionMapper.class);
        configuration.addMapper(AdvanceXmlMapper.class);
        configuration.parseMapperXml(ADVANCED_XML);
        configuration.parseMapperXml(ADVANCE_XML);
        configuration.parseMapperXml(XML_ONLY);
        factory = new SqlSessionFactoryBuilder().build(configuration);
        seed();
    }

    private void seed() {
        try (SqlSession session = factory.openSession(true)) {
            AdvanceXmlMapper mapper = session.getMapper(AdvanceXmlMapper.class);
            mapper.insertGenerated(new User("alice", 20, "a@example.com"));
            mapper.insertGenerated(new User("bob", 30, "b@example.com"));
            mapper.insertGenerated(new User("carol", 40, "c@example.com"));
        }
    }

    @Test
    public void foreachRawListAndArrayParameters() {
        try (SqlSession session = factory.openSession(true)) {
            RawCollectionMapper mapper = session.getMapper(RawCollectionMapper.class);
            assertEquals(Arrays.asList(1L, 3L), mapper.listByList(Arrays.asList(1L, 3L)));
            assertEquals(Arrays.asList(2L, 3L), mapper.listByArray(new Long[]{2L, 3L}));
            assertTrue(mapper.listByList(java.util.Collections.emptyList()).isEmpty());
        }
    }

    @Test
    public void selectKeyBeforeAndGeneratedKeys() {
        try (SqlSession session = factory.openSession(true)) {
            AdvanceXmlMapper mapper = session.getMapper(AdvanceXmlMapper.class);
            User pre = new User("pre-key", 50, "p@example.com");
            assertEquals(1, mapper.insertPreKey(pre));
            assertNotNull(pre.getId());
            assertEquals(Long.valueOf(103L), pre.getId());
            List<User> found = session.selectList("xmlOnly.listByIds",
                    java.util.Collections.singletonMap("ids", java.util.Collections.singletonList(103L)));
            assertEquals(1, found.size());
            assertEquals("pre-key", found.get(0).getName());

            User generated = new User("gen-key", 51, "g@example.com");
            assertEquals(1, mapper.insertGenerated(generated));
            assertNotNull( generated.getId(), "useGeneratedKeys 应回填主键");
            List<User> generatedFound = session.selectList("xmlOnly.listByIds",
                    java.util.Collections.singletonMap("ids", java.util.Collections.singletonList(generated.getId())));
            assertEquals(1, generatedFound.size());
            assertEquals("gen-key", generatedFound.get(0).getName());
        }
    }

    @Test
    public void trimSuffixOverridesDynamicUpdate() {
        try (SqlSession session = factory.openSession(true)) {
            AdvanceXmlMapper mapper = session.getMapper(AdvanceXmlMapper.class);
            User patch = new User();
            patch.setId(1L);
            patch.setAge(21);
            assertEquals(1, mapper.trimUpdate(patch));
            List<User> afterList = session.selectList("xmlOnly.listByIds",
                    java.util.Collections.singletonMap("ids", java.util.Collections.singletonList(1L)));
            User after = afterList.get(0);
            assertEquals("alice", after.getName());
            assertEquals(Integer.valueOf(21), after.getAge());
            assertEquals("a@example.com", after.getEmail());

            User patch2 = new User();
            patch2.setId(2L);
            patch2.setEmail("bob2@example.com");
            assertEquals(1, mapper.trimUpdate(patch2));
            User after2 = session.<User>selectList("xmlOnly.listByIds",
                    java.util.Collections.singletonMap("ids", java.util.Collections.singletonList(2L))).get(0);
            assertEquals("bob", after2.getName());
            assertEquals(Integer.valueOf(30), after2.getAge());
            assertEquals("bob2@example.com", after2.getEmail());
        }
    }

    @Test
    public void xmlOnlyStatementsInterpolationAndMapForeach() {
        try (SqlSession session = factory.openSession(true)) {
            List<User> users = session.selectList("xmlOnly.listByIds",
                    java.util.Collections.singletonMap("ids", Arrays.asList(1L, 2L)));
            assertEquals(2, users.size());
            assertEquals("alice", users.get(0).getName());

            Map<String, Object> params = new HashMap<>();
            params.put("col", "name");
            params.put("id", 2L);
            assertEquals("bob", session.selectOne("xmlOnly.selectColumn", params));

            Map<String, Integer> entries = new LinkedHashMap<>();
            entries.put("x", 1);
            entries.put("y", 2);
            List<Map<String, Object>> rows = session.selectList("xmlOnly.mapForeach",
                    java.util.Collections.singletonMap("entries", entries));
            assertEquals(2, rows.size());
            assertEquals("x", rows.get(0).get("K"));
            assertEquals(1, ((Number) rows.get(0).get("V")).intValue());
            assertEquals("y", rows.get(1).get("K"));
            assertEquals(2, ((Number) rows.get(1).get("V")).intValue());
        }
    }

    @Test
    public void externalEntityIsNotResolved() throws Exception {
        Path secret = Files.createTempFile("z_jdbc_xxe_", ".txt");
        Files.write(secret, "SECRET_XXE_MARKER".getBytes(StandardCharsets.UTF_8));
        String xml = "<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n"
                + "<!DOCTYPE mapper [<!ENTITY xxe SYSTEM \"" + secret.toUri() + "\">]>\n"
                + "<mapper namespace=\"xxeProbe\">\n"
                + "  <select id=\"probe\" resultType=\"string\">SELECT '&xxe;'</select>\n"
                + "</mapper>\n";
        Configuration cfg = new Configuration();
        cfg.setDataSource(ds);
        try {
            cfg.parseMapperXml(xml);
            try (SqlSession session = new SqlSessionFactoryBuilder().build(cfg).openSession(true)) {
                String value = session.selectOne("xxeProbe.probe");
                assertNotNull(value);
                assertFalse( value.contains("SECRET_XXE_MARKER"), "外部实体内容不得被解析读入: " + value);
            }
        } catch (RuntimeException parseError) {
            // 解析器直接拒绝外部实体同样视为安全
            assertFalse(String.valueOf(parseError.getMessage()).contains("SECRET_XXE_MARKER"));
        } finally {
            Files.deleteIfExists(secret);
        }
    }
}
