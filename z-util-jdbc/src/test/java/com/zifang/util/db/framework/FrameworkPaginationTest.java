package com.zifang.util.db.framework;

import com.zifang.util.db.mapping.Configuration;
import com.zifang.util.db.plugin.PageContext;
import com.zifang.util.db.plugin.PaginationInterceptor;
import com.zifang.util.db.session.SqlSession;
import com.zifang.util.db.session.SqlSessionFactory;
import com.zifang.util.db.session.SqlSessionFactoryBuilder;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import javax.sql.DataSource;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;

public class FrameworkPaginationTest {

    private SqlSessionFactory factory;

    @BeforeEach
    public void setUp() {
        DataSource ds = FrameworkTestSupport.newDataSource("framework_page");
        FrameworkTestSupport.exec(ds, "DELETE FROM t_user", "ALTER TABLE t_user ALTER COLUMN id RESTART WITH 1");
        Configuration configuration = new Configuration();
        configuration.setDataSource(ds);
        configuration.addInterceptor(new PaginationInterceptor());
        configuration.addMapper(UserMapper.class);
        factory = new SqlSessionFactoryBuilder().build(configuration);
        try (SqlSession session = factory.openSession(true)) {
            UserMapper mapper = session.getMapper(UserMapper.class);
            for (int i = 1; i <= 25; i++) {
                mapper.insert(new User("u" + i, 20 + (i % 5), "u" + i + "@example.com"));
            }
        }
    }

    @Test
    public void physicalPaginationWithCountAndParameters() {
        try (SqlSession session = factory.openSession(true)) {
            UserMapper mapper = session.getMapper(UserMapper.class);

            List<User> all = mapper.findAll();
            assertEquals(25, all.size());

            PageContext.PageParam param = PageContext.start(2, 10);
            List<User> page2;
            try {
                page2 = mapper.findAll();
            } finally {
                PageContext.clear();
            }
            assertEquals(10, page2.size());
            assertEquals(Integer.valueOf(25), Integer.valueOf(param.getTotal().intValue()));
            assertEquals("u11", page2.get(0).getName());
            assertEquals("u20", page2.get(9).getName());

            // 无分页上下文时恢复全量
            assertEquals(25, mapper.findAll().size());
        }
    }

    @Test
    public void countQueryBindsConditionParameters() {
        try (SqlSession session = factory.openSession(true)) {
            UserMapper mapper = session.getMapper(UserMapper.class);
            // age = 20 + (i % 5): ages 20..24 各 5 条；age >= 23 → 10 条
            PageContext.PageParam param = PageContext.start(1, 5);
            List<User> firstPage;
            try {
                firstPage = mapper.findByMinAge(23);
            } finally {
                PageContext.clear();
            }
            assertEquals(5, firstPage.size());
            assertEquals(Long.valueOf(10L), param.getTotal());
            for (User u : firstPage) {
                assertEquals(true, u.getAge() >= 23);
            }
        }
    }
}
