package com.zifang.util.db.respository;

import com.zifang.util.db.context.DataSourceContext;
import com.zifang.util.db.context.DatasourceContextManager;
import com.zifang.util.db.define.Param;
import com.zifang.util.db.define.Select;
import com.zifang.util.db.sync.SqlExecutor;
import com.zifang.util.db.transaction.TransactionContext;

import javax.sql.DataSource;
import java.lang.annotation.Annotation;
import java.lang.reflect.InvocationHandler;
import java.lang.reflect.Method;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * 仓储调用处理器，负责处理Repository接口方法的调用
 */
public class BaseRepositoryInvocationHandler implements InvocationHandler {

    private final Class<?> targetClass;

    private SqlExecutor sqlExecutor;

    /**
     * 构造调用处理器
     *
     * @param clazz Repository接口类型
     */
    public BaseRepositoryInvocationHandler(Class<?> clazz) {
        this.targetClass = clazz;
        solve(targetClass);
    }

    private void solve(Class<?> clazz) {
        DataSourceContext dataSourceContext = DatasourceContextManager.fetchContext(DatasourceContextManager.DEFAULT);
        sqlExecutor = new SqlExecutor(dataSourceContext.getDatasourceFactory().getDatasource());
    }

    @Override
    /**
     * invoke方法。
     *      * @param proxy Object类型参数
     * @param method Method类型参数
     * @param args Object[]类型参数
     * @return Object类型返回值
     */
    public Object invoke(Object proxy, Method method, Object[] args) throws Throwable {
        String methodName = method.getName();
        Class<?> clazz = method.getDeclaringClass();
        if (clazz == Object.class) {
            // Object 基础方法不访问数据库，避免非 @Select 方法取注解 NPE
            if ("toString".equals(methodName)) {
                return "RepositoryProxy[" + targetClass.getName() + "]";
            }
            if ("hashCode".equals(methodName)) {
                return System.identityHashCode(proxy);
            }
            if ("equals".equals(methodName)) {
                return proxy == (args != null && args.length > 0 ? args[0] : null);
            }
            return null;
        }
        if (clazz == CrudRepository.class) {
            throw new UnsupportedOperationException("CrudRepository 方法 " + methodName
                    + " 暂不支持直接调用，请声明具体 @Select 方法");
        }
        Select select = method.getAnnotation(Select.class);
        if (select == null) {
            throw new UnsupportedOperationException("Repository 方法 " + targetClass.getName() + "."
                    + methodName + " 未声明 @Select 查询注解");
        }

        BoundSql b = boundSql(method, args);

        DataSourceContext dataSourceContext = DatasourceContextManager.fetchContext(DatasourceContextManager.DEFAULT);
        DataSource dataSource = dataSourceContext.getDatasourceFactory().getDatasource();

        // 连接归属：事务上下文绑定的连接由事务管理器关闭，这里只借不关；
        // 自行获取的连接必须随语句/结果集一起 try-with-resources 关闭。
        Connection bound = TransactionContext.acquire(dataSource);
        if (bound != null) {
            return executeQuery(bound, b, method);
        }
        try (Connection connection = dataSource.getConnection()) {
            return executeQuery(connection, b, method);
        }
    }

    private Object executeQuery(Connection connection, BoundSql b, Method method) throws Exception {
        try (PreparedStatement prepareStatement = connection.prepareStatement(b.getTransformSql())) {
            for (Map.Entry<Integer, Object> entry : b.getIndexValueInsert().entrySet()) {
                prepareStatement.setObject(entry.getKey(), entry.getValue());
            }
            try (ResultSet resultSet = prepareStatement.executeQuery()) {
                ResultSetHandler resultSetHandler = new ResultSetHandler();
                resultSetHandler.setTargetType(method.getGenericReturnType());
                resultSetHandler.setResultSet(resultSet);
                return resultSetHandler.solve();
            }
        }
    }

    BoundSql boundSql(Method method, Object[] args) {
        BoundSql boundSql = new BoundSql();
        Select select = method.getAnnotation(Select.class);
        String sql = select == null ? null : select.value();
        String transformSQL = sql == null ? "" : sql;

        Map<Integer, String> indexName = new LinkedHashMap<>();
        Map<Integer, Object> indexValue = new LinkedHashMap<>();

        // 获得注解信息（按参数下标记录 @Param 名称）
        Annotation[][] annotations = method.getParameterAnnotations();
        String[] paramNames = new String[annotations.length];
        for (int i = 0; i < annotations.length; i++) {
            for (int j = 0; j < annotations[i].length; j++) {
                if (annotations[i][j].annotationType() == Param.class) {
                    String name = ((Param) annotations[i][j]).value();
                    indexName.put(i, name);
                    paramNames[i] = name;
                }
            }
        }

        // 获得参数信息
        if (args != null) {
            for (int i = 0; i < args.length; i++) {
                indexValue.put(i, args[i]);
            }
        }

        Map<String, Object> namedValues = new LinkedHashMap<>();
        for (int i = 0; i < paramNames.length; i++) {
            if (paramNames[i] != null) {
                Object value = args != null && i < args.length ? args[i] : null;
                namedValues.put(paramNames[i], value);
            }
        }

        Map<Integer, Object> indexValueInsert = new LinkedHashMap<>();
        StringBuilder rewritten = new StringBuilder(transformSQL.length());
        int n = transformSQL.length();
        int i = 0;
        int bindIndex = 1;
        while (i < n) {
            char c = transformSQL.charAt(i);
            if (c == '\'') {
                // 跳过单引号字符串字面量，不替换其中的 :name
                rewritten.append(c);
                i++;
                while (i < n) {
                    char sc = transformSQL.charAt(i);
                    rewritten.append(sc);
                    if (sc == '\\' && i + 1 < n) {
                        rewritten.append(transformSQL.charAt(i + 1));
                        i += 2;
                        continue;
                    }
                    if (sc == '\'') {
                        if (i + 1 < n && transformSQL.charAt(i + 1) == '\'') {
                            rewritten.append('\'');
                            i += 2;
                            continue;
                        }
                        i++;
                        break;
                    }
                    i++;
                }
                continue;
            }
            if (c == ':') {
                boolean prevIsColon = i > 0 && transformSQL.charAt(i - 1) == ':';
                boolean prevIsIdent = i > 0 && isIdentifierPart(transformSQL.charAt(i - 1));
                if (!prevIsColon && !prevIsIdent && i + 1 < n && isIdentifierStart(transformSQL.charAt(i + 1))) {
                    int j = i + 1;
                    while (j < n && isIdentifierPart(transformSQL.charAt(j))) {
                        j++;
                    }
                    String name = transformSQL.substring(i + 1, j);
                    if (namedValues.containsKey(name)) {
                        rewritten.append('?');
                        indexValueInsert.put(bindIndex++, namedValues.get(name));
                        i = j;
                        continue;
                    }
                }
            }
            rewritten.append(c);
            i++;
        }

        boundSql.setOriginSql(sql);
        boundSql.setTransformSql(rewritten.toString());
        boundSql.setIndexName(indexName);
        boundSql.setIndexValue(indexValue);
        boundSql.setIndexValueInsert(indexValueInsert);

        return boundSql;
    }

    private static boolean isIdentifierStart(char c) {
        return Character.isLetter(c) || c == '_';
    }

    private static boolean isIdentifierPart(char c) {
        return Character.isLetterOrDigit(c) || c == '_' || c == '$';
    }
}
