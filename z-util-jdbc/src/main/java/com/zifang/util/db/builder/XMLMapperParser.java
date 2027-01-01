package com.zifang.util.db.builder;

import com.zifang.util.db.mapping.BoundSql;
import com.zifang.util.db.mapping.Configuration;
import com.zifang.util.db.mapping.DynamicSqlSource;
import com.zifang.util.db.mapping.MappedStatement;
import com.zifang.util.db.mapping.RawSqlSource;
import com.zifang.util.db.mapping.ResultMap;
import com.zifang.util.db.mapping.ResultMapping;
import com.zifang.util.db.mapping.SelectKey;
import com.zifang.util.db.mapping.SqlCommandType;
import com.zifang.util.db.mapping.SqlSource;
import com.zifang.util.db.scripting.SqlNode;
import com.zifang.util.db.scripting.SqlNodeSupport;
import com.zifang.util.db.type.TypeHandlerRegistry;
import org.w3c.dom.CharacterData;
import org.w3c.dom.Document;
import org.w3c.dom.Element;
import org.w3c.dom.Node;
import org.w3c.dom.NodeList;
import org.xml.sax.InputSource;

import javax.xml.parsers.DocumentBuilder;
import javax.xml.parsers.DocumentBuilderFactory;
import java.io.InputStream;
import java.io.Reader;
import java.io.StringReader;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * MyBatis 兼容的 Mapper XML 解析器。
 * 支持 select/insert/update/delete、resultMap（含 association/collection）、
 * sql/include、动态标签（if/choose/where/set/trim/foreach/bind）与 selectKey。
 */
public final class XMLMapperParser {

    private final Configuration configuration;
    private final Map<String, Element> fragments = new LinkedHashMap<>();
    private String namespace = "";

    private XMLMapperParser(Configuration configuration) {
        this.configuration = configuration;
    }

    public static void parse(Configuration configuration, InputStream in) {
        try {
            Document doc = parseDocument(in);
            new XMLMapperParser(configuration).parseMapper(doc.getDocumentElement());
        } catch (RuntimeException e) {
            throw e;
        } catch (Exception e) {
            throw new IllegalArgumentException("解析 Mapper XML 失败: " + e.getMessage(), e);
        }
    }

    public static void parse(Configuration configuration, Reader reader) {
        try {
            Document doc = parseReader(reader);
            new XMLMapperParser(configuration).parseMapper(doc.getDocumentElement());
        } catch (RuntimeException e) {
            throw e;
        } catch (Exception e) {
            throw new IllegalArgumentException("解析 Mapper XML 失败: " + e.getMessage(), e);
        }
    }

    public static void parse(Configuration configuration, String xml) {
        parse(configuration, new StringReader(xml));
    }

    /** 解析注解 SQL（支持 &lt;script&gt; 包裹的动态 SQL）。 */
    public static SqlSource parseScriptSql(String sql) {
        if (sql == null) return new RawSqlSource("");
        String trimmed = sql.trim();
        boolean looksDynamic = trimmed.startsWith("<script") || containsDynamicTag(trimmed);
        if (!looksDynamic) return new RawSqlSource(sql);
        String xml = trimmed.startsWith("<script") ? trimmed : "<script>" + sql + "</script>";
        try {
            Document doc = parseReader(new StringReader(xml));
            XMLMapperParser parser = new XMLMapperParser(new Configuration());
            Element root = doc.getDocumentElement();
            Built built = parser.buildChildren(root, new HashMap<>(), null);
            if (!built.dynamic) {
                return new RawSqlSource(joinStatic(built.nodes));
            }
            return new DynamicSqlSource(new SqlNodeSupport.MixedSqlNode(built.nodes));
        } catch (Exception e) {
            // 动态脚本解析失败必须显式报错，不能把原始 XML 标签当作 SQL 发给数据库
            throw new IllegalArgumentException("解析动态 SQL 脚本失败: " + e.getMessage(), e);
        }
    }

    private static boolean containsDynamicTag(String sql) {
        String[] tags = {"<if ", "<if>", "<foreach ", "<where", "<set", "<trim ", "<choose", "<when ", "<otherwise"};
        for (String t : tags) {
            if (sql.contains(t)) return true;
        }
        return false;
    }

    private static Document parseDocument(InputStream in) throws Exception {
        DocumentBuilder builder = newSecureBuilder();
        return builder.parse(new InputSource(in));
    }

    private static Document parseReader(Reader reader) throws Exception {
        DocumentBuilder builder = newSecureBuilder();
        return builder.parse(new InputSource(reader));
    }

    private static DocumentBuilder newSecureBuilder() throws Exception {
        DocumentBuilderFactory factory = DocumentBuilderFactory.newInstance();
        factory.setNamespaceAware(false);
        factory.setValidating(false);
        factory.setFeature(javax.xml.XMLConstants.FEATURE_SECURE_PROCESSING, true);
        trySetFeature(factory, "http://xml.org/sax/features/external-general-entities", false);
        trySetFeature(factory, "http://xml.org/sax/features/external-parameter-entities", false);
        trySetFeature(factory, "http://apache.org/xml/features/nonvalidating/load-external-dtd", false);
        trySetFeature(factory, "http://apache.org/xml/features/disallow-doctype-decl", false);
        DocumentBuilder builder = factory.newDocumentBuilder();
        // 屏蔽外部 DTD 访问（MyBatis mapper 常见 DOCTYPE）
        builder.setEntityResolver((publicId, systemId) -> new InputSource(new StringReader("")));
        return builder;
    }

    private static void trySetFeature(DocumentBuilderFactory factory, String feature, boolean value) {
        try {
            factory.setFeature(feature, value);
        } catch (Exception ignored) {
            // 解析器不支持该特性则忽略
        }
    }

    // ------------------------------------------------------------------ mapper root

    private void parseMapper(Element root) {
        if (root == null) return;
        namespace = attr(root, "namespace");
        if (namespace == null) namespace = "";
        // 第一遍收集 <sql> 片段（允许 include 引用后定义的片段）
        NodeList children = root.getChildNodes();
        for (int i = 0; i < children.getLength(); i++) {
            Node n = children.item(i);
            if (n instanceof Element && "sql".equals(n.getNodeName())) {
                Element el = (Element) n;
                String id = attr(el, "id");
                if (id != null) {
                    fragments.put(qualify(id), el);
                }
            }
        }
        // 第二遍解析 resultMap 与语句（先 resultMap 便于语句引用）
        for (int i = 0; i < children.getLength(); i++) {
            Node n = children.item(i);
            if (!(n instanceof Element)) continue;
            Element el = (Element) n;
            String tag = el.getNodeName();
            switch (tag) {
                case "resultMap":
                    parseResultMap(el);
                    break;
                default:
                    break;
            }
        }
        for (int i = 0; i < children.getLength(); i++) {
            Node n = children.item(i);
            if (!(n instanceof Element)) continue;
            Element el = (Element) n;
            String tag = el.getNodeName();
            switch (tag) {
                case "select":
                    parseStatement(el, SqlCommandType.SELECT);
                    break;
                case "insert":
                    parseStatement(el, SqlCommandType.INSERT);
                    break;
                case "update":
                    parseStatement(el, SqlCommandType.UPDATE);
                    break;
                case "delete":
                    parseStatement(el, SqlCommandType.DELETE);
                    break;
                default:
                    break;
            }
        }
        bindNamespaceInterface();
    }

    private void bindNamespaceInterface() {
        if (namespace == null || namespace.isEmpty()) return;
        try {
            Class<?> type = Class.forName(namespace, false, Thread.currentThread().getContextClassLoader());
            if (type.isInterface() && !configuration.isMapperRegistered(type)) {
                // 只登记接口；XML 已解析的语句由 addMapper 的注解解析器跳过
                configuration.addMapper(type);
            }
        } catch (ClassNotFoundException | LinkageError e) {
            // XML-only mapper（无对应接口）允许；其余注册异常向上抛出
        }
    }

    // ------------------------------------------------------------------ resultMap

    private void parseResultMap(Element el) {
        String id = attr(el, "id");
        Class<?> type = resolveType(attr(el, "type"), true);
        ResultMap resultMap = new ResultMap(qualify(id), type);
        String autoMapping = attr(el, "autoMapping");
        if (autoMapping != null) resultMap.setAutoMapping(Boolean.parseBoolean(autoMapping));
        parseResultMapChildren(el, resultMap);
        configuration.addResultMap(resultMap);
    }

    private void parseResultMapChildren(Element container, ResultMap resultMap) {
        NodeList children = container.getChildNodes();
        for (int i = 0; i < children.getLength(); i++) {
            Node n = children.item(i);
            if (!(n instanceof Element)) continue;
            Element el = (Element) n;
            String tag = el.getNodeName();
            if ("id".equals(tag) || "result".equals(tag)) {
                resultMap.addMapping(parseSimpleResultMapping(el, "id".equals(tag)));
            } else if ("association".equals(tag)) {
                parseNestedMapping(el, resultMap, false);
            } else if ("collection".equals(tag)) {
                parseNestedMapping(el, resultMap, true);
            }
        }
    }

    private ResultMapping parseSimpleResultMapping(Element el, boolean isId) {
        ResultMapping m = new ResultMapping();
        m.setProperty(attr(el, "property"));
        m.setColumn(attr(el, "column"));
        m.setId(isId);
        String javaType = attr(el, "javaType");
        if (javaType != null) m.setJavaType(resolveType(javaType, false));
        String typeHandler = attr(el, "typeHandler");
        if (typeHandler != null) {
            try {
                Class<?> c = Class.forName(typeHandler);
                m.setTypeHandler((com.zifang.util.db.type.TypeHandler<?>) c.getDeclaredConstructor().newInstance());
            } catch (Exception ignored) {
                // 忽略非法 typeHandler
            }
        }
        return m;
    }

    private void parseNestedMapping(Element el, ResultMap owner, boolean collection) {
        ResultMapping m = new ResultMapping();
        String property = attr(el, "property");
        m.setProperty(property);
        m.setColumn(attr(el, "column"));
        m.setMany(collection);
        String select = attr(el, "select");
        if (select != null) m.setNestedSelect(select);
        String javaType = attr(el, "javaType");
        String ofType = attr(el, "ofType");
        if (collection) {
            if (ofType != null) m.setJavaType(resolveType(ofType, false));
            else if (javaType != null) m.setJavaType(resolveType(javaType, false));
        } else if (javaType != null) {
            m.setJavaType(resolveType(javaType, false));
        }
        String nestedMapRef = attr(el, "resultMap");
        if (nestedMapRef != null) {
            m.setNestedResultMap(qualifyIfLocal(nestedMapRef));
        } else if (select == null && hasResultChildren(el)) {
            // 内联嵌套映射：生成匿名 ResultMap
            Class<?> targetType = collection
                    ? (ofType != null ? resolveType(ofType, false) : (javaType != null ? resolveType(javaType, false) : Map.class))
                    : (javaType != null ? resolveType(javaType, false) : Map.class);
            ResultMap nested = new ResultMap(owner.getId() + "_" + property, targetType);
            parseResultMapChildren(el, nested);
            configuration.addResultMap(nested);
            m.setNestedResultMap(nested.getId());
        }
        owner.addMapping(m);
    }

    private static boolean hasResultChildren(Element el) {
        NodeList children = el.getChildNodes();
        for (int i = 0; i < children.getLength(); i++) {
            if (children.item(i) instanceof Element) return true;
        }
        return false;
    }

    // ------------------------------------------------------------------ statements

    private void parseStatement(Element el, SqlCommandType commandType) {
        String id = attr(el, "id");
        if (id == null) return;
        MappedStatement ms = new MappedStatement();
        ms.setId(qualify(id));
        ms.setCommandType(commandType);
        String parameterType = attr(el, "parameterType");
        if (parameterType != null) ms.setParameterType(resolveType(parameterType, false));
        String resultType = attr(el, "resultType");
        if (resultType != null) ms.setResultType(resolveType(resultType, false));
        String resultMap = attr(el, "resultMap");
        if (resultMap != null) ms.setResultMapId(qualifyIfLocal(resultMap));
        String useGeneratedKeys = attr(el, "useGeneratedKeys");
        if (useGeneratedKeys != null) ms.setUseGeneratedKeys(Boolean.parseBoolean(useGeneratedKeys));
        String keyProperty = attr(el, "keyProperty");
        if (keyProperty != null) ms.setKeyProperty(keyProperty);
        String keyColumn = attr(el, "keyColumn");
        if (keyColumn != null) ms.setKeyColumn(keyColumn);
        String timeout = attr(el, "timeout");
        if (timeout != null) {
            try {
                ms.setTimeout(Integer.parseInt(timeout.trim()));
            } catch (NumberFormatException ignored) {
                // ignore
            }
        }
        Element selectKeyEl = findSelectKey(el);
        if (selectKeyEl != null) {
            ms.setSelectKey(parseSelectKey(selectKeyEl));
        }
        ms.setSqlSource(buildStatementSqlSource(el, selectKeyEl));
        if (configuration.hasStatement(ms.getId())) {
            configuration.replaceMappedStatement(ms);
        } else {
            configuration.addMappedStatement(ms);
        }
    }

    private Element findSelectKey(Element statementEl) {
        NodeList children = statementEl.getChildNodes();
        for (int i = 0; i < children.getLength(); i++) {
            Node n = children.item(i);
            if (n instanceof Element && "selectKey".equals(n.getNodeName())) return (Element) n;
        }
        return null;
    }

    private SelectKey parseSelectKey(Element el) {
        Built built = buildChildren(el, new HashMap<>(), null);
        SqlSource sqlSource = built.dynamic
                ? new DynamicSqlSource(new SqlNodeSupport.MixedSqlNode(built.nodes))
                : new RawSqlSource(joinStatic(built.nodes));
        Class<?> resultType = resolveType(attr(el, "resultType"), false);
        String beforeAttr = attr(el, "before");
        String orderAttr = attr(el, "order");
        boolean before = "true".equalsIgnoreCase(beforeAttr)
                || (orderAttr != null && "BEFORE".equalsIgnoreCase(orderAttr.trim()));
        return new SelectKey(sqlSource, attr(el, "keyProperty"), attr(el, "keyColumn"),
                before, resultType);
    }

    private SqlSource buildStatementSqlSource(Element statementEl, Element skipSelectKey) {
        List<Node> nodes = new ArrayList<>();
        NodeList children = statementEl.getChildNodes();
        for (int i = 0; i < children.getLength(); i++) {
            Node n = children.item(i);
            if (n == skipSelectKey) continue;
            nodes.add(n);
        }
        Built built = buildNodeList(nodes, new HashMap<>(), null);
        if (!built.dynamic) {
            return new RawSqlSource(joinStatic(built.nodes));
        }
        return new DynamicSqlSource(new SqlNodeSupport.MixedSqlNode(built.nodes));
    }

    // ------------------------------------------------------------------ node tree

    private static final class Built {
        final List<SqlNode> nodes;
        final boolean dynamic;

        Built(List<SqlNode> nodes, boolean dynamic) {
            this.nodes = nodes;
            this.dynamic = dynamic;
        }
    }

    private Built buildChildren(Element parent, Map<String, String> props, String propScope) {
        List<Node> childNodes = new ArrayList<>();
        NodeList children = parent.getChildNodes();
        for (int i = 0; i < children.getLength(); i++) childNodes.add(children.item(i));
        return buildNodeList(childNodes, props, propScope);
    }

    private Built buildNodeList(List<Node> nodes, Map<String, String> props, String propScope) {
        List<SqlNode> result = new ArrayList<>();
        boolean dynamic = false;
        for (Node n : nodes) {
            if (n.getNodeType() == Node.TEXT_NODE || n.getNodeType() == Node.CDATA_SECTION_NODE) {
                String text = n.getNodeType() == Node.CDATA_SECTION_NODE
                        ? ((CharacterData) n).getData() : n.getTextContent();
                if (text == null) continue;
                if (props != null && !props.isEmpty()) text = substituteProps(text, props, propScope);
                if (text.contains("${")) {
                    result.add(new SqlNodeSupport.TextSqlNode(text));
                    dynamic = true;
                } else {
                    result.add(new SqlNodeSupport.StaticTextSqlNode(text));
                }
                continue;
            }
            if (n.getNodeType() != Node.ELEMENT_NODE) continue;
            Element el = (Element) n;
            String tag = el.getNodeName();
            switch (tag) {
                case "if": {
                    SqlNode inner = wrap(buildChildren(el, props, propScope));
                    result.add(new SqlNodeSupport.IfSqlNode(attr(el, "test"), inner));
                    dynamic = true;
                    break;
                }
                case "choose": {
                    List<SqlNodeSupport.WhenSqlNode> whens = new ArrayList<>();
                    SqlNode otherwise = null;
                    NodeList ch = el.getChildNodes();
                    for (int i = 0; i < ch.getLength(); i++) {
                        Node c = ch.item(i);
                        if (!(c instanceof Element)) continue;
                        Element ce = (Element) c;
                        if ("when".equals(ce.getNodeName())) {
                            SqlNode inner = wrap(buildChildren(ce, props, propScope));
                            whens.add(new SqlNodeSupport.WhenSqlNode(attr(ce, "test"), inner));
                        } else if ("otherwise".equals(ce.getNodeName())) {
                            otherwise = wrap(buildChildren(ce, props, propScope));
                        }
                    }
                    result.add(new SqlNodeSupport.ChooseSqlNode(whens, otherwise));
                    dynamic = true;
                    break;
                }
                case "where": {
                    result.add(new SqlNodeSupport.WhereSqlNode(wrap(buildChildren(el, props, propScope))));
                    dynamic = true;
                    break;
                }
                case "set": {
                    result.add(new SqlNodeSupport.SetSqlNode(wrap(buildChildren(el, props, propScope))));
                    dynamic = true;
                    break;
                }
                case "trim": {
                    result.add(new SqlNodeSupport.TrimSqlNode(wrap(buildChildren(el, props, propScope)),
                            attr(el, "prefix"), attr(el, "suffix"),
                            attr(el, "prefixOverrides"), attr(el, "suffixOverrides")));
                    dynamic = true;
                    break;
                }
                case "foreach": {
                    SqlNode inner = wrap(buildChildren(el, props, propScope));
                    result.add(new SqlNodeSupport.ForeachSqlNode(attr(el, "collection"), attr(el, "item"),
                            attr(el, "index"), attr(el, "open"), attr(el, "close"), attr(el, "separator"), inner));
                    dynamic = true;
                    break;
                }
                case "bind": {
                    result.add(new SqlNodeSupport.VarDeclSqlNode(attr(el, "name"), attr(el, "value")));
                    dynamic = true;
                    break;
                }
                case "include": {
                    String refid = attr(el, "refid");
                    Element fragment = fragments.get(qualifyIfLocal(refid));
                    if (fragment == null) fragment = fragments.get(refid);
                    if (fragment != null) {
                        Map<String, String> merged = new HashMap<>();
                        if (props != null) merged.putAll(props);
                        NodeList pn = el.getChildNodes();
                        for (int i = 0; i < pn.getLength(); i++) {
                            Node c = pn.item(i);
                            if (c instanceof Element && "property".equals(((Element) c).getNodeName())) {
                                Element pe = (Element) c;
                                String name = attr(pe, "name");
                                String value = attr(pe, "value");
                                if (name != null) merged.put(name, value == null ? "" : value);
                            }
                        }
                        Built fragBuilt = buildChildren(fragment, merged, null);
                        result.addAll(fragBuilt.nodes);
                        if (fragBuilt.dynamic) dynamic = true;
                    }
                    break;
                }
                case "selectKey":
                case "sql":
                    break;
                default: {
                    // script 等容器标签：透明展开
                    Built inner = buildChildren(el, props, propScope);
                    result.addAll(inner.nodes);
                    if (inner.dynamic) dynamic = true;
                    break;
                }
            }
        }
        return new Built(result, dynamic);
    }

    private static SqlNode wrap(Built built) {
        if (built.nodes.size() == 1 && !built.dynamic) return built.nodes.get(0);
        return new SqlNodeSupport.MixedSqlNode(built.nodes);
    }

    private static String joinStatic(List<SqlNode> nodes) {
        if (nodes.isEmpty()) return "";
        if (nodes.size() == 1) {
            SqlNode n = nodes.get(0);
            if (n instanceof SqlNodeSupport.TextSqlNode) {
                return evalStaticText(n);
            }
        }
        // 若包含动态节点则退回拼接文本（仅在 dynamic=false 时调用）
        StringBuilder sb = new StringBuilder();
        for (SqlNode n : nodes) {
            sb.append(evalStaticText(n));
        }
        return sb.toString();
    }

    private static String evalStaticText(SqlNode node) {
        // StaticTextSqlNode 无 getter，通过一次空上下文 apply 取回文本
        com.zifang.util.db.scripting.DynamicContext ctx =
                new com.zifang.util.db.scripting.DynamicContext(null);
        node.apply(ctx);
        return ctx.getSql();
    }

    private static String substituteProps(String text, Map<String, String> props, String scope) {
        String out = text;
        for (Map.Entry<String, String> e : props.entrySet()) {
            out = out.replace("${" + e.getKey() + "}", e.getValue() == null ? "" : e.getValue());
        }
        return out;
    }

    // ------------------------------------------------------------------ helpers

    private String qualify(String id) {
        if (id == null) return null;
        if (namespace == null || namespace.isEmpty()) return id;
        if (id.startsWith(namespace + ".")) return id;
        return namespace + "." + id;
    }

    private String qualifyIfLocal(String ref) {
        if (ref == null) return null;
        if (ref.contains(".")) return ref;
        return qualify(ref);
    }

    private static String attr(Element el, String name) {
        if (el == null || !el.hasAttribute(name)) return null;
        return el.getAttribute(name);
    }

    static Class<?> resolveType(String name, boolean required) {
        if (name == null || name.trim().isEmpty()) {
            if (required) throw new IllegalArgumentException("缺少类型属性");
            return null;
        }
        String n = name.trim();
        switch (n.toLowerCase()) {
            case "string": return String.class;
            case "int":
            case "integer": return Integer.class;
            case "long": return Long.class;
            case "short": return Short.class;
            case "byte": return Byte.class;
            case "double": return Double.class;
            case "float": return Float.class;
            case "boolean": return Boolean.class;
            case "bigdecimal": return java.math.BigDecimal.class;
            case "biginteger": return java.math.BigInteger.class;
            case "map":
            case "hashmap": return Map.class;
            case "list": return List.class;
            case "object": return Object.class;
            case "date": return java.util.Date.class;
            default:
                break;
        }
        try {
            return Class.forName(n, false, Thread.currentThread().getContextClassLoader());
        } catch (ClassNotFoundException e) {
            try {
                return Class.forName(n);
            } catch (ClassNotFoundException ex) {
                throw new IllegalArgumentException("无法解析类型: " + name, ex);
            }
        }
    }
}
