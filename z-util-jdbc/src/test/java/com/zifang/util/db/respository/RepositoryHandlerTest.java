package com.zifang.util.db.respository;

import com.zifang.util.db.context.DataSourceContext;
import com.zifang.util.db.context.DatasourceContextManager;
import com.zifang.util.db.define.Param;
import com.zifang.util.db.define.Select;
import com.zifang.util.db.transaction.TransactionManager;
import org.h2.jdbcx.JdbcDataSource;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import javax.sql.DataSource;
import java.lang.reflect.InvocationHandler;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.lang.reflect.Proxy;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Repository 代理 P0 回归：资源关闭与连接归属、非 @Select 方法显式报错、
 * :name 占位符边界/字符串字面量跳过/按 SQL 出现顺序绑定。
 */
public class RepositoryHandlerTest {

    private static TrackingDataSource tracking;
    private static DataSource dataSourceProxy;
    private static TransactionManager txManager;

    public interface Repo {

        @Select("SELECT id, name FROM repo_user WHERE id = :id AND user_id = :id2 AND name <> ':id'")
        List<Map<String, Object>> byId(@Param("id") Long id, @Param("id2") Long userId);

        @Select("SELECT id FROM repo_user WHERE name = ':id'")
        List<Map<String, Object>> literalPlaceholderName();

        @Select("SELECT id FROM repo_user WHERE id = :a AND name = :b")
        List<Map<String, Object>> ordered(@Param("b") String name, @Param("a") Long id);

        @Select("SELECT COUNT(*) AS cnt FROM repo_user")
        List<Map<String, Object>> countAll();

        List<Map<String, Object>> notAnnotated();
    }

    @BeforeAll
    static void setup() throws Exception {
        JdbcDataSource h2 = new JdbcDataSource();
        h2.setURL("jdbc:h2:mem:p0_repo;DB_CLOSE_DELAY=-1");
        h2.setUser("sa");
        h2.setPassword("");
        try (Connection c = h2.getConnection(); Statement st = c.createStatement()) {
            st.execute("CREATE TABLE IF NOT EXISTS repo_user (id BIGINT PRIMARY KEY, name VARCHAR(64), user_id BIGINT)");
            st.execute("DELETE FROM repo_user");
            st.execute("INSERT INTO repo_user (id, name, user_id) VALUES (1, 'alice', 100)");
            st.execute("INSERT INTO repo_user (id, name, user_id) VALUES (2, ':id', 200)");
            st.execute("INSERT INTO repo_user (id, name, user_id) VALUES (3, 'bob', 300)");
        }
        tracking = new TrackingDataSource(h2);
        dataSourceProxy = tracking.proxy();
        if (DatasourceContextManager.fetchContext(DatasourceContextManager.DEFAULT) == null) {
            DatasourceContextManager.register(DatasourceContextManager.DEFAULT, new DataSourceContext()
                    .scanPackage("com.zifang.util.db")
                    .dataSourceFactory(() -> dataSourceProxy)
                    .transationManager(new TransactionManager(dataSourceProxy)));
        }
        txManager = new TransactionManager(dataSourceProxy);
    }

    @Test
    public void placeholdersRespectBoundarySkipStringLiteralsAndBindInSqlOrder() throws Exception {
        Repo repo = RepositoryProxy.proxy(Repo.class);
        BaseRepositoryInvocationHandler handler = new BaseRepositoryInvocationHandler(Repo.class);

        // :id 不能误替换 :id2；字符串字面量 ':id' 保持不变；绑定顺序按 SQL 出现顺序
        Method byIdMethod = Repo.class.getMethod("byId", Long.class, Long.class);
        BoundSql byIdSql = handler.boundSql(byIdMethod, new Object[]{1L, 100L});
        Assertions.assertEquals(
                "SELECT id, name FROM repo_user WHERE id = ? AND user_id = ? AND name <> ':id'",
                byIdSql.getTransformSql());
        Assertions.assertEquals(new ArrayList<Object>(Arrays.<Object>asList(1L, 100L)),
                new ArrayList<Object>(byIdSql.getIndexValueInsert().values()));
        List<Map<String, Object>> found = repo.byId(1L, 100L);
        Assertions.assertEquals(1, found.size());
        Assertions.assertEquals(1L, ((Number) found.get(0).get("ID")).longValue());

        // 字符串字面量内 ':id' 不得被替换成 '?'（否则查不到 name 为 ':id' 的行）
        List<Map<String, Object>> literal = repo.literalPlaceholderName();
        Assertions.assertEquals(1, literal.size());
        Assertions.assertEquals(2L, ((Number) literal.get(0).get("ID")).longValue());

        // 注解声明顺序为 (b, a)，SQL 出现顺序为 :a, :b；必须按 SQL 顺序绑定
        Method orderedMethod = Repo.class.getMethod("ordered", String.class, Long.class);
        BoundSql orderedSql = handler.boundSql(orderedMethod, new Object[]{"alice", 1L});
        Assertions.assertEquals("SELECT id FROM repo_user WHERE id = ? AND name = ?",
                orderedSql.getTransformSql());
        Assertions.assertEquals(new ArrayList<Object>(Arrays.<Object>asList(1L, "alice")),
                new ArrayList<Object>(orderedSql.getIndexValueInsert().values()));
        List<Map<String, Object>> ordered = repo.ordered("alice", 1L);
        Assertions.assertEquals(1, ordered.size());
        Assertions.assertEquals(1L, ((Number) ordered.get(0).get("ID")).longValue());

        // 无参数方法：不应因取 annotations[0][0] 越界/NPE
        List<Map<String, Object>> count = repo.countAll();
        Assertions.assertEquals(1, count.size());
        Assertions.assertEquals(3L, ((Number) count.get(0).values().iterator().next()).longValue());
    }

    @Test
    public void nonSelectMethodsFailExplicitlyInsteadOfNpe() {
        Repo repo = RepositoryProxy.proxy(Repo.class);
        UnsupportedOperationException ex = Assertions.assertThrows(
                UnsupportedOperationException.class, repo::notAnnotated);
        Assertions.assertTrue(ex.getMessage().contains("notAnnotated"));
        Assertions.assertTrue(ex.getMessage().contains("@Select"));

        // Object 基础方法不查库也不 NPE
        Assertions.assertTrue(repo.toString().contains(Repo.class.getName()));
        Assertions.assertEquals(System.identityHashCode(repo), repo.hashCode());
        Assertions.assertTrue(repo.equals(repo));
        Assertions.assertFalse(repo.equals(new Object()));
    }

    @Test
    public void resourcesAreClosedAndTransactionBoundConnectionIsNotClosed() throws Exception {
        Repo repo = RepositoryProxy.proxy(Repo.class);
        int connBefore = tracking.openConnections.get();
        int stmtBefore = tracking.openStatements.get();
        int rsBefore = tracking.openResultSets.get();

        // 普通调用：连接/语句/结果集全部由处理器关闭
        Assertions.assertEquals(1, repo.byId(1L, 100L).size());
        Assertions.assertEquals(connBefore, tracking.openConnections.get(), "连接未关闭");
        Assertions.assertEquals(stmtBefore, tracking.openStatements.get(), "PreparedStatement 未关闭");
        Assertions.assertEquals(rsBefore, tracking.openResultSets.get(), "ResultSet 未关闭");

        // 事务上下文绑定的连接归事务管理器，处理器不得关闭它
        txManager.begin();
        Connection bound = txManager.currentConnection();
        Assertions.assertNotNull(bound);
        Assertions.assertFalse(bound.isClosed());
        Assertions.assertEquals(connBefore + 1, tracking.openConnections.get());
        Assertions.assertEquals(1, repo.byId(1L, 100L).size());
        Assertions.assertFalse(bound.isClosed(), "事务绑定连接不应被处理器关闭");
        Assertions.assertEquals(connBefore + 1, tracking.openConnections.get());
        Assertions.assertEquals(stmtBefore, tracking.openStatements.get());
        Assertions.assertEquals(rsBefore, tracking.openResultSets.get());
        txManager.rollback();
        Assertions.assertTrue(bound.isClosed());
        Assertions.assertEquals(connBefore, tracking.openConnections.get());
    }

    /** 统计连接/语句/结果集开关状态的代理数据源，用于锁住资源关闭行为。 */
    static final class TrackingDataSource implements InvocationHandler {
        final DataSource delegate;
        final AtomicInteger openConnections = new AtomicInteger();
        final AtomicInteger openStatements = new AtomicInteger();
        final AtomicInteger openResultSets = new AtomicInteger();

        TrackingDataSource(DataSource delegate) {
            this.delegate = delegate;
        }

        DataSource proxy() {
            return (DataSource) Proxy.newProxyInstance(DataSource.class.getClassLoader(),
                    new Class<?>[]{DataSource.class}, this);
        }

        @Override
        public Object invoke(Object proxy, Method method, Object[] args) throws Throwable {
            Object result = invokeDelegate(delegate, method, args);
            if ("getConnection".equals(method.getName()) && result instanceof Connection) {
                openConnections.incrementAndGet();
                return wrapConnection((Connection) result);
            }
            return result;
        }

        private Connection wrapConnection(final Connection conn) {
            return (Connection) Proxy.newProxyInstance(Connection.class.getClassLoader(),
                    new Class<?>[]{Connection.class}, new InvocationHandler() {
                        @Override
                        public Object invoke(Object proxy, Method method, Object[] args) throws Throwable {
                            if ("close".equals(method.getName())) {
                                openConnections.decrementAndGet();
                                return invokeDelegate(conn, method, args);
                            }
                            Object result = invokeDelegate(conn, method, args);
                            if ("prepareStatement".equals(method.getName()) && result instanceof PreparedStatement) {
                                openStatements.incrementAndGet();
                                return wrapStatement((PreparedStatement) result);
                            }
                            if ("createStatement".equals(method.getName()) && result instanceof Statement) {
                                openStatements.incrementAndGet();
                                return wrapStatement((Statement) result);
                            }
                            return result;
                        }
                    });
        }

        private Statement wrapStatement(final Statement stmt) {
            Class<?> iface = stmt instanceof PreparedStatement ? PreparedStatement.class : Statement.class;
            return (Statement) Proxy.newProxyInstance(iface.getClassLoader(), new Class<?>[]{iface},
                    new InvocationHandler() {
                        @Override
                        public Object invoke(Object proxy, Method method, Object[] args) throws Throwable {
                            if ("close".equals(method.getName())) {
                                openStatements.decrementAndGet();
                                return invokeDelegate(stmt, method, args);
                            }
                            Object result = invokeDelegate(stmt, method, args);
                            if ("executeQuery".equals(method.getName()) && result instanceof ResultSet) {
                                openResultSets.incrementAndGet();
                                return wrapResultSet((ResultSet) result);
                            }
                            return result;
                        }
                    });
        }

        private ResultSet wrapResultSet(final ResultSet rs) {
            return (ResultSet) Proxy.newProxyInstance(ResultSet.class.getClassLoader(),
                    new Class<?>[]{ResultSet.class}, new InvocationHandler() {
                        @Override
                        public Object invoke(Object proxy, Method method, Object[] args) throws Throwable {
                            if ("close".equals(method.getName())) {
                                openResultSets.decrementAndGet();
                                return invokeDelegate(rs, method, args);
                            }
                            return invokeDelegate(rs, method, args);
                        }
                    });
        }

        private static Object invokeDelegate(Object target, Method method, Object[] args) throws Throwable {
            try {
                return method.invoke(target, args);
            } catch (InvocationTargetException e) {
                throw e.getCause();
            }
        }
    }
}
