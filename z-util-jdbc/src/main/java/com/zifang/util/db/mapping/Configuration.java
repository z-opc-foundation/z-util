package com.zifang.util.db.mapping;

import com.zifang.util.db.builder.MapperAnnotationParser;
import com.zifang.util.db.builder.XMLMapperParser;
import com.zifang.util.db.plugin.Interceptor;
import com.zifang.util.db.plugin.Plugin;
import com.zifang.util.db.session.ConnectionAccessor;
import com.zifang.util.db.session.DefaultStatementHandler;
import com.zifang.util.db.session.Executor;
import com.zifang.util.db.session.SimpleExecutor;
import com.zifang.util.db.session.StatementHandler;
import com.zifang.util.db.type.TypeHandlerRegistry;

import javax.sql.DataSource;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/**
 * 框架配置与注册中心：语句、结果映射、类型处理器、拦截器、Mapper 接口。
 * 对标 MyBatis Configuration。
 */
public class Configuration {

    private DataSource dataSource;
    private final Map<String, MappedStatement> mappedStatements = new ConcurrentHashMap<>();
    private final Map<String, ResultMap> resultMaps = new ConcurrentHashMap<>();
    private final Set<Class<?>> mapperInterfaces = new LinkedHashSet<>();
    private final List<Interceptor> interceptors = new ArrayList<>();
    private final TypeHandlerRegistry typeHandlerRegistry = new TypeHandlerRegistry();
    private boolean mapUnderscoreToCamelCase = true;
    private boolean callSettersOnNulls = false;

    public DataSource getDataSource() { return dataSource; }
    public void setDataSource(DataSource dataSource) { this.dataSource = dataSource; }

    public TypeHandlerRegistry getTypeHandlerRegistry() { return typeHandlerRegistry; }

    public boolean isMapUnderscoreToCamelCase() { return mapUnderscoreToCamelCase; }
    public void setMapUnderscoreToCamelCase(boolean mapUnderscoreToCamelCase) { this.mapUnderscoreToCamelCase = mapUnderscoreToCamelCase; }

    public boolean isCallSettersOnNulls() { return callSettersOnNulls; }
    public void setCallSettersOnNulls(boolean callSettersOnNulls) { this.callSettersOnNulls = callSettersOnNulls; }

    public void addInterceptor(Interceptor interceptor) {
        if (interceptor != null) interceptors.add(interceptor);
    }

    public List<Interceptor> getInterceptors() {
        return Collections.unmodifiableList(interceptors);
    }

    public void addMappedStatement(MappedStatement ms) {
        if (ms == null || ms.getId() == null) throw new IllegalArgumentException("MappedStatement 缺少 id");
        if (mappedStatements.containsKey(ms.getId())) {
            throw new IllegalArgumentException("重复的 MappedStatement id: " + ms.getId());
        }
        mappedStatements.put(ms.getId(), ms);
    }

    public void replaceMappedStatement(MappedStatement ms) {
        mappedStatements.put(ms.getId(), ms);
    }

    public MappedStatement getMappedStatement(String id) {
        MappedStatement ms = mappedStatements.get(id);
        if (ms == null) throw new IllegalArgumentException("未找到 MappedStatement: " + id);
        return ms;
    }

    public boolean hasStatement(String id) {
        return mappedStatements.containsKey(id);
    }

    public Collection<MappedStatement> getMappedStatements() {
        return Collections.unmodifiableCollection(mappedStatements.values());
    }

    public void addResultMap(ResultMap resultMap) {
        if (resultMap == null || resultMap.getId() == null) throw new IllegalArgumentException("ResultMap 缺少 id");
        resultMaps.put(resultMap.getId(), resultMap);
    }

    public ResultMap getResultMap(String id) {
        return resultMaps.get(id);
    }

    public Collection<ResultMap> getResultMaps() {
        return Collections.unmodifiableCollection(resultMaps.values());
    }

    /** 注册 Mapper 接口：解析注解语句并登记接口。 */
    public void addMapper(Class<?> mapperInterface) {
        if (mapperInterface == null || !mapperInterface.isInterface()) {
            throw new IllegalArgumentException("Mapper 必须是接口: " + mapperInterface);
        }
        if (!mapperInterfaces.add(mapperInterface)) return;
        new MapperAnnotationParser(this, mapperInterface).parse();
    }

    public void addMappers(String... basePackages) {
        for (String pkg : basePackages) addMappers(pkg);
    }

    public void addMappers(String basePackage) {
        ClassScanner.scan(basePackage, type -> {
            if (type.isInterface() && !type.getName().startsWith("java.")) {
                addMapper(type);
            }
        });
    }

    public Set<Class<?>> getMapperInterfaces() {
        return Collections.unmodifiableSet(mapperInterfaces);
    }

    public boolean isMapperRegistered(Class<?> type) {
        return mapperInterfaces.contains(type);
    }

    /** 解析 Mapper XML 输入流；namespace 作为语句 id 前缀。 */
    public void parseMapperXml(InputStream inputStream) {
        XMLMapperParser.parse(this, inputStream);
    }

    public void parseMapperXml(java.io.Reader reader) {
        XMLMapperParser.parse(this, reader);
    }

    public void parseMapperXml(String xml) {
        XMLMapperParser.parse(this, xml);
    }

    // ------------------------------------------------------------------ runtime objects

    public Executor newExecutor(ConnectionAccessor connectionAccessor) {
        SimpleExecutor executor = new SimpleExecutor(this, connectionAccessor);
        Object target = executor;
        for (Interceptor interceptor : interceptors) {
            target = Plugin.wrap(target, interceptor);
        }
        return target instanceof Executor ? (Executor) target : executor;
    }

    public StatementHandler newStatementHandler(MappedStatement ms, BoundSql boundSql) {
        DefaultStatementHandler handler = new DefaultStatementHandler(ms, boundSql, this);
        Object target = handler;
        for (Interceptor interceptor : interceptors) {
            target = Plugin.wrap(target, interceptor);
        }
        return (StatementHandler) target;
    }

    public StatementHandler newStatementHandler(MappedStatement ms, BoundSql boundSql, java.sql.Connection connection) {
        DefaultStatementHandler handler = new DefaultStatementHandler(ms, boundSql, this, connection);
        Object target = handler;
        for (Interceptor interceptor : interceptors) {
            target = Plugin.wrap(target, interceptor);
        }
        return (StatementHandler) target;
    }

    /** 结果列名 → 属性名：mapUnderscoreToCamelCase 开启时去掉下划线转小驼峰。 */
    public String columnToProperty(String column) {
        if (!mapUnderscoreToCamelCase || column == null) return column;
        if (!column.contains("_")) return column;
        StringBuilder sb = new StringBuilder(column.length());
        boolean upper = false;
        for (int i = 0; i < column.length(); i++) {
            char c = column.charAt(i);
            if (c == '_') {
                upper = true;
                continue;
            }
            sb.append(upper ? Character.toUpperCase(c) : Character.toLowerCase(c));
            upper = false;
        }
        return sb.toString();
    }

    /** 轻量类扫描：按包名递归加载类，Spring-free。 */
    public static final class ClassScanner {
        public interface Filter {
            void accept(Class<?> type);
        }

        private ClassScanner() {
        }

        public static void scan(String basePackage, Filter filter) {
            String path = basePackage.replace('.', '/');
            ClassLoader cl = Thread.currentThread().getContextClassLoader();
            if (cl == null) cl = Configuration.class.getClassLoader();
            try {
                java.util.Enumeration<java.net.URL> resources = cl.getResources(path);
                Set<String> seen = new LinkedHashSet<>();
                while (resources.hasMoreElements()) {
                    java.net.URL url = resources.nextElement();
                    if ("file".equals(url.getProtocol())) {
                        java.io.File dir = new java.io.File(url.toURI());
                        scanDir(dir, basePackage, seen, filter, cl);
                    } else if ("jar".equals(url.getProtocol())) {
                        String spec = url.getPath();
                        int bang = spec.indexOf('!');
                        String jarPath = spec.substring(0, bang);
                        String prefix = spec.substring(bang + 2);
                        try (java.util.jar.JarFile jar = new java.util.jar.JarFile(new java.io.File(java.net.URI.create(jarPath)))) {
                            java.util.Enumeration<java.util.jar.JarEntry> entries = jar.entries();
                            while (entries.hasMoreElements()) {
                                String name = entries.nextElement().getName();
                                if (name.startsWith(prefix) && name.endsWith(".class") && !name.contains("$")) {
                                    String cn = name.substring(0, name.length() - 6).replace('/', '.');
                                    if (seen.add(cn)) loadAndAccept(cn, cl, filter);
                                }
                            }
                        }
                    }
                }
            } catch (Exception e) {
                throw new IllegalStateException("扫描 Mapper 包失败: " + basePackage, e);
            }
        }

        private static void scanDir(java.io.File dir, String pkg, Set<String> seen, Filter filter, ClassLoader cl) {
            java.io.File[] files = dir.listFiles();
            if (files == null) return;
            for (java.io.File f : files) {
                if (f.isDirectory()) {
                    scanDir(f, pkg + "." + f.getName(), seen, filter, cl);
                } else if (f.getName().endsWith(".class") && !f.getName().contains("$")) {
                    String cn = pkg + "." + f.getName().substring(0, f.getName().length() - 6);
                    if (seen.add(cn)) loadAndAccept(cn, cl, filter);
                }
            }
        }

        private static void loadAndAccept(String cn, ClassLoader cl, Filter filter) {
            try {
                filter.accept(Class.forName(cn, false, cl));
            } catch (Throwable ignored) {
                // 忽略无法加载的类（缺依赖等）
            }
        }
    }
}
