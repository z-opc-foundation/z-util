package com.zifang.util.db.framework;

import org.h2.jdbcx.JdbcDataSource;

import javax.sql.DataSource;
import java.sql.Connection;
import java.sql.SQLException;
import java.sql.Statement;

final class FrameworkTestSupport {

    private FrameworkTestSupport() {
    }

    static DataSource newDataSource(String name) {
        JdbcDataSource ds = new JdbcDataSource();
        ds.setURL("jdbc:h2:mem:" + name + ";DB_CLOSE_DELAY=-1");
        ds.setUser("sa");
        ds.setPassword("");
        initSchema(ds);
        return ds;
    }

    static void initSchema(DataSource ds) {
        try (Connection conn = ds.getConnection(); Statement st = conn.createStatement()) {
            st.execute("CREATE TABLE IF NOT EXISTS t_user(" +
                    "id BIGINT AUTO_INCREMENT PRIMARY KEY, " +
                    "name VARCHAR(64), age INT, email VARCHAR(128))");
            st.execute("CREATE TABLE IF NOT EXISTS t_author(id BIGINT PRIMARY KEY, name VARCHAR(64))");
            st.execute("CREATE TABLE IF NOT EXISTS t_blog(id BIGINT PRIMARY KEY, title VARCHAR(128), author_id BIGINT)");
            st.execute("CREATE TABLE IF NOT EXISTS t_post(id BIGINT PRIMARY KEY, blog_id BIGINT, title VARCHAR(128))");
        } catch (SQLException e) {
            throw new IllegalStateException(e);
        }
    }

    static void exec(DataSource ds, String... sqls) {
        try (Connection conn = ds.getConnection(); Statement st = conn.createStatement()) {
            for (String sql : sqls) st.execute(sql);
        } catch (SQLException e) {
            throw new IllegalStateException(e);
        }
    }

    static final String XML_MAPPER = "<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n"
            + "<!DOCTYPE mapper PUBLIC \"-//mybatis.org//DTD Mapper 3.0//EN\" \"http://mybatis.org/dtd/mybatis-3-mapper.dtd\">\n"
            + "<mapper namespace=\"com.zifang.util.db.framework.XmlUserMapper\">\n"
            + "  <sql id=\"cols\">${alias}.id, ${alias}.name, ${alias}.age, ${alias}.email</sql>\n"
            + "  <resultMap id=\"BlogMap\" type=\"com.zifang.util.db.framework.Blog\">\n"
            + "    <id property=\"id\" column=\"id\"/>\n"
            + "    <result property=\"title\" column=\"title\"/>\n"
            + "    <association property=\"author\" column=\"author_id\" select=\"selectAuthor\"/>\n"
            + "    <collection property=\"posts\" column=\"id\" select=\"selectPosts\" ofType=\"com.zifang.util.db.framework.Post\"/>\n"
            + "  </resultMap>\n"
            + "  <select id=\"selectAuthor\" resultType=\"com.zifang.util.db.framework.Author\">\n"
            + "    SELECT id, name FROM t_author WHERE id = #{id}\n"
            + "  </select>\n"
            + "  <select id=\"selectPosts\" resultType=\"com.zifang.util.db.framework.Post\">\n"
            + "    SELECT id, blog_id, title FROM t_post WHERE blog_id = #{id} ORDER BY id\n"
            + "  </select>\n"
            + "  <select id=\"findBlog\" resultMap=\"BlogMap\">\n"
            + "    SELECT id, title, author_id FROM t_blog WHERE id = #{id}\n"
            + "  </select>\n"
            + "  <select id=\"findAll\" resultType=\"com.zifang.util.db.framework.User\">\n"
            + "    SELECT <include refid=\"cols\"><property name=\"alias\" value=\"u\"/></include> FROM t_user u ORDER BY id\n"
            + "  </select>\n"
            + "  <select id=\"findById\" resultType=\"com.zifang.util.db.framework.User\">\n"
            + "    SELECT <include refid=\"cols\"><property name=\"alias\" value=\"u\"/></include> FROM t_user u WHERE u.id = #{id}\n"
            + "  </select>\n"
            + "  <select id=\"findOne\" resultType=\"com.zifang.util.db.framework.User\">\n"
            + "    SELECT id, name, age, email FROM t_user\n"
            + "    <choose>\n"
            + "      <when test=\"id != null\">WHERE id = #{id}</when>\n"
            + "      <otherwise>WHERE name = #{name}</otherwise>\n"
            + "    </choose>\n"
            + "  </select>\n"
            + "  <select id=\"search\" resultType=\"com.zifang.util.db.framework.User\">\n"
            + "    SELECT id, name, age, email FROM t_user\n"
            + "    <where>\n"
            + "      <if test=\"name != null and name != ''\">AND name LIKE CONCAT('%', #{name}, '%')</if>\n"
            + "      <if test=\"minAge != null\">AND age &gt;= #{minAge}</if>\n"
            + "      <if test=\"ids != null and ids.size() > 0\">\n"
            + "        AND id IN\n"
            + "        <foreach collection=\"ids\" item=\"item\" open=\"(\" separator=\",\" close=\")\">#{item}</foreach>\n"
            + "      </if>\n"
            + "    </where>\n"
            + "    ORDER BY id\n"
            + "  </select>\n"
            + "  <select id=\"findByMap\" resultType=\"com.zifang.util.db.framework.User\">\n"
            + "    <bind name=\"pattern\" value=\"'%' + name + '%'\"/>\n"
            + "    SELECT id, name, age, email FROM t_user\n"
            + "    <trim prefix=\"WHERE\" prefixOverrides=\"AND |OR \">\n"
            + "      <if test=\"name != null\">AND name LIKE #{pattern}</if>\n"
            + "      <if test=\"minAge != null\">AND age &gt;= #{minAge}</if>\n"
            + "    </trim>\n"
            + "    ORDER BY id\n"
            + "  </select>\n"
            + "  <update id=\"updateSelective\">\n"
            + "    UPDATE t_user\n"
            + "    <set>\n"
            + "      <if test=\"name != null\">name = #{name},</if>\n"
            + "      <if test=\"age != null\">age = #{age},</if>\n"
            + "      <if test=\"email != null\">email = #{email},</if>\n"
            + "    </set>\n"
            + "    WHERE id = #{id}\n"
            + "  </update>\n"
            + "  <insert id=\"insertSelectKey\">\n"
            + "    <selectKey keyProperty=\"id\" resultType=\"long\" order=\"AFTER\">SELECT MAX(id) FROM t_user</selectKey>\n"
            + "    INSERT INTO t_user(name, age, email) VALUES(#{name}, #{age}, #{email})\n"
            + "  </insert>\n"
            + "  <select id=\"count\" resultType=\"long\">SELECT COUNT(*) FROM t_user</select>\n"
            + "  <select id=\"findPaged\" resultType=\"com.zifang.util.db.framework.User\">\n"
            + "    SELECT id, name, age, email FROM t_user\n"
            + "    <where><if test=\"minAge != null\">AND age &gt;= #{minAge}</if></where>\n"
            + "    ORDER BY id\n"
            + "  </select>\n"
            + "</mapper>\n";
}
