package com.zifang.util.http.server;

import com.zifang.util.http.base.define.*;
import com.zifang.util.http.base.pojo.HttpRequestDefinition;
import com.zifang.util.json.JsonUtil;

import java.lang.reflect.Array;
import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.lang.reflect.Parameter;
import java.lang.reflect.ParameterizedType;
import java.lang.reflect.Type;
import java.math.BigDecimal;
import java.math.BigInteger;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * HTTP 服务端请求处理器
 * 负责将 HTTP 请求分派到对应的方法
 */
public class HttpServerRequestHandler {

    private final Object target;
    private final Map<String, MethodMapping> methodMappings;
    private final String contextPath;

    /**
     * HttpServerRequestHandler方法。
     * * @param target Object类型参数
     */
    public HttpServerRequestHandler(Object target) {
        this.target = target;
        this.methodMappings = new HashMap<>();
        this.contextPath = extractContextPath();
        scanMethods();
    }

    private String extractContextPath() {
        Class<?> clazz = target.getClass();
        Class<?>[] interfaces = clazz.getInterfaces();
        for (Class<?> iface : interfaces) {
            RestController rc = iface.getAnnotation(RestController.class);
            if (rc != null) {
                String path = rc.value();
                return path.endsWith("/") ? path.substring(0, path.length() - 1) : path;
            }
        }
        RestController rc = clazz.getAnnotation(RestController.class);
        if (rc != null) {
            String path = rc.value();
            return path.endsWith("/") ? path.substring(0, path.length() - 1) : path;
        }
        return "";
    }

    /**
     * 扫描目标类的方法，建立映射
     * 优先扫描接口（因为注解在接口上），若无接口则扫描实现类
     */
    private void scanMethods() {
        Class<?> clazz = target.getClass();

        // 优先从接口上扫描注解（target 是实现类，需要找到对应的接口）
        Class<?>[] interfaces = clazz.getInterfaces();
        Class<?> annotationSource = null;
        for (Class<?> iface : interfaces) {
            if (iface.isAnnotationPresent(RestController.class)) {
                annotationSource = iface;
                break;
            }
        }
        // 如果没找到接口（例如 target 本身是接口），直接扫描 target
        if (annotationSource == null) {
            annotationSource = clazz;
        }

        for (Method method : annotationSource.getDeclaredMethods()) {
            RequestMapping mapping = method.getAnnotation(RequestMapping.class);
            GetMapping getMapping = method.getAnnotation(GetMapping.class);
            PostMapping postMapping = method.getAnnotation(PostMapping.class);
            PutMapping putMapping = method.getAnnotation(PutMapping.class);
            PatchMapping patchMapping = method.getAnnotation(PatchMapping.class);
            DeleteMapping deleteMapping = method.getAnnotation(DeleteMapping.class);

            if (mapping != null || getMapping != null || postMapping != null ||
                    putMapping != null || patchMapping != null || deleteMapping != null) {

                MethodMapping methodMapping = new MethodMapping(method, mapping, getMapping,
                        postMapping, putMapping, patchMapping, deleteMapping);

                String key = generateKey(methodMapping);
                methodMappings.put(key, methodMapping);
            }
        }
    }

    /**
     * 生成方法映射的 key
     */
    private String generateKey(MethodMapping mapping) {
        return mapping.getHttpMethod() + ":" + mapping.getPath();
    }

    /**
     * 处理 HTTP 请求
     *
     * @param requestDefinition HTTP 请求定义
     * @return 处理结果
     */
    public Object handleRequest(HttpRequestDefinition requestDefinition) {
        if (requestDefinition == null || requestDefinition.getHttpRequestLine() == null) {
            throw new IllegalArgumentException("Invalid request definition");
        }

        String httpMethod = requestDefinition.getHttpRequestLine().getRequestMethod().name();
        String url = requestDefinition.getHttpRequestLine().getUrl();

        // 从 URL 中提取路径部分（去除协议+主机+端口、查询参数、context path）
        String path = stripContextPath(extractPathFromUrl(url));

        // 查找匹配的方法
        String key = httpMethod + ":" + path;
        MethodMapping mapping = methodMappings.get(key);
        Map<String, String> pathParams = new HashMap<>();

        if (mapping == null) {
            // 尝试模糊匹配，同时提取路径变量
            java.util.Map.Entry<MethodMapping, Map<String, String>> result = findMatchingMethodWithParams(httpMethod, url);
            if (result != null) {
                mapping = result.getKey();
                pathParams = result.getValue();
            }
        }

        if (mapping == null) {
            throw new RuntimeException("No handler found for " + httpMethod + " " + path);
        }

        // 准备方法参数
        Object[] args = prepareArguments(mapping, requestDefinition, pathParams);

        // 调用方法
        try {
            mapping.getMethod().setAccessible(true);
            return mapping.getMethod().invoke(target, args);
        } catch (Exception e) {
            Throwable cause = e.getCause() != null ? e.getCause() : e;
            throw new RuntimeException("Failed to invoke handler method", cause);
        }
    }

    /**
     * 查找匹配的方法并同时提取路径变量
     */
    private java.util.Map.Entry<MethodMapping, Map<String, String>> findMatchingMethodWithParams(String httpMethod, String url) {
        // 从 URL 中提取路径部分（去除 host:port、查询参数、context path）
        String path = stripContextPath(extractPathFromUrl(url));

        for (MethodMapping mapping : methodMappings.values()) {
            if (!mapping.getHttpMethod().equals(httpMethod)) {
                continue;
            }

            Map<String, String> params = matchPathWithParams(mapping.getPath(), path);
            if (params != null) {
                return new java.util.AbstractMap.SimpleEntry<>(mapping, params);
            }
        }
        return null;
    }

    /**
     * 从完整 URL 中提取路径部分
     */
    private String extractPathFromUrl(String url) {
        // 去除协议和 host:port，得到路径部分
        // 例如: http://localhost:8080/api/users/123 -> /api/users/123
        String path = url;
        int pathStart = url.indexOf("//");
        if (pathStart >= 0) {
            int hostEnd = url.indexOf("/", pathStart + 2);
            path = hostEnd >= 0 ? url.substring(hostEnd) : "/";
        }
        int queryStart = path.indexOf('?');
        return queryStart >= 0 ? path.substring(0, queryStart) : path;
    }

    private String stripContextPath(String path) {
        if (contextPath != null && !contextPath.isEmpty()
                && (path.equals(contextPath) || path.startsWith(contextPath + "/"))) {
            String stripped = path.substring(contextPath.length());
            if (!stripped.startsWith("/")) {
                stripped = "/" + stripped;
            }
            return stripped;
        }
        return path;
    }

    /**
     * 匹配路径（支持路径变量如 /users/{id}），同时提取变量值
     *
     * @return 路径变量名->值的 Map，若不匹配则返回 null
     */
    private Map<String, String> matchPathWithParams(String pattern, String path) {
        if (pattern.equals(path)) {
            return new HashMap<>();
        }

        // 支持路径变量 {var}；字面量部分逐段 quote，避免 . + ( ) ? 等正则元字符误匹配
        java.util.regex.Pattern namePattern = java.util.regex.Pattern.compile("\\{([^/]+)}");
        java.util.regex.Matcher nameMatcher = namePattern.matcher(pattern);
        StringBuilder regex = new StringBuilder("^");
        java.util.List<String> varNames = new ArrayList<>();
        int last = 0;
        while (nameMatcher.find()) {
            regex.append(java.util.regex.Pattern.quote(pattern.substring(last, nameMatcher.start())));
            regex.append("([^/]+)");
            varNames.add(nameMatcher.group(1));
            last = nameMatcher.end();
        }
        regex.append(java.util.regex.Pattern.quote(pattern.substring(last))).append('$');

        java.util.regex.Pattern p = java.util.regex.Pattern.compile(regex.toString());
        java.util.regex.Matcher m = p.matcher(path);
        if (!m.matches()) {
            return null;
        }

        // 提取路径变量名和对应的值（路径变量做 URL 解码）
        Map<String, String> params = new HashMap<>();
        for (int i = 0; i < varNames.size(); i++) {
            params.put(varNames.get(i), decodePathSegment(m.group(i + 1)));
        }
        return params;
    }

    /** 路径段解码：%XX 按 UTF-8 还原，保留字面量 '+'（不按表单规则转空格）。 */
    private String decodePathSegment(String s) {
        if (s == null || s.indexOf('%') < 0) {
            return s;
        }
        try {
            return URLDecoder.decode(s.replace("+", "%2B"), StandardCharsets.UTF_8.name());
        } catch (Exception e) {
            return s;
        }
    }

    /**
     * 准备方法参数
     */
    private Object[] prepareArguments(MethodMapping mapping, HttpRequestDefinition request, Map<String, String> pathParams) {
        Method method = mapping.getMethod();
        Parameter[] parameters = method.getParameters();
        Object[] args = new Object[parameters.length];

        Map<String, String> queryParams = parseQueryParams(request);
        Map<String, String> formParams = parseFormParams(request);
        Map<String, String> bindParams = new LinkedHashMap<>(queryParams);
        bindParams.putAll(formParams);
        Map<String, Part> parts = null;

        for (int i = 0; i < parameters.length; i++) {
            Parameter param = parameters[i];

            // @PathVariable
            PathVariable pathVar = param.getAnnotation(PathVariable.class);
            if (pathVar != null) {
                String name = pathVar.value().isEmpty() ? param.getName() : pathVar.value();
                args[i] = convertValue(pathParams.get(name), param.getParameterizedType());
                continue;
            }

            // @RequestHeader（参数绑定）
            RequestHeader requestHeader = param.getAnnotation(RequestHeader.class);
            if (requestHeader != null) {
                String name = requestHeader.value().isEmpty()
                        ? (requestHeader.key().isEmpty() ? param.getName() : requestHeader.key())
                        : requestHeader.value();
                String value = getHeader(request, name);
                if (value == null && !requestHeader.defaultValue().isEmpty()) {
                    value = requestHeader.defaultValue();
                }
                args[i] = convertValue(value, param.getParameterizedType());
                continue;
            }

            // @CookieValue
            CookieValue cookieValue = param.getAnnotation(CookieValue.class);
            if (cookieValue != null) {
                String name = cookieValue.value().isEmpty() ? param.getName() : cookieValue.value();
                String value = parseCookies(request).get(name);
                if (value == null && !cookieValue.defaultValue().isEmpty()) {
                    value = cookieValue.defaultValue();
                }
                args[i] = convertValue(value, param.getParameterizedType());
                continue;
            }

            // @RequestParam
            RequestParam requestParam = param.getAnnotation(RequestParam.class);
            if (requestParam != null) {
                String name = requestParam.value().isEmpty() ? param.getName() : requestParam.value();
                String value = bindParams.get(name);
                if (value == null && !requestParam.defaultValue().isEmpty()) {
                    value = requestParam.defaultValue();
                }
                args[i] = convertValue(value, param.getParameterizedType());
                continue;
            }

            // @RequestPart
            RequestPart requestPart = param.getAnnotation(RequestPart.class);
            if (requestPart != null) {
                if (parts == null) {
                    parts = parseMultipart(request);
                }
                String name = requestPart.value().isEmpty() ? param.getName() : requestPart.value();
                args[i] = extractPart(request, parts, name, param.getParameterizedType());
                continue;
            }

            // @ModelAttribute
            ModelAttribute modelAttribute = param.getAnnotation(ModelAttribute.class);
            if (modelAttribute != null) {
                args[i] = bindModelAttribute(param.getType(), bindParams);
                continue;
            }

            // @RequestBody
            RequestBody requestBody = param.getAnnotation(RequestBody.class);
            if (requestBody != null) {
                args[i] = extractRequestBody(request, param.getParameterizedType());
                continue;
            }

            // 默认：简单类型优先 query/form，否则按请求体绑定
            Class<?> rawType = rawClass(param.getParameterizedType());
            if (isSimpleType(rawType)) {
                String value = bindParams.get(param.getName());
                if (value != null) {
                    args[i] = convertValue(value, param.getParameterizedType());
                } else if (rawType == String.class) {
                    args[i] = bodyString(request);
                } else {
                    String body = bodyString(request);
                    args[i] = body == null ? null : convertValue(body, param.getParameterizedType());
                }
            } else if (rawType == Map.class || rawType == List.class || rawType == Collection.class) {
                args[i] = extractRequestBody(request, param.getParameterizedType());
            } else {
                args[i] = extractRequestBody(request, param.getParameterizedType());
            }
        }

        return args;
    }

    // ==================== 请求解析 ====================

    private String bodyString(HttpRequestDefinition request) {
        if (request.getHttpRequestBody() == null || request.getHttpRequestBody().getBody() == null) {
            return null;
        }
        return new String(request.getHttpRequestBody().getBody(), StandardCharsets.UTF_8);
    }

    private String getHeader(HttpRequestDefinition request, String name) {
        if (request.getHttpRequestHeader() == null || name == null) {
            return null;
        }
        for (Map.Entry<String, String> e : request.getHttpRequestHeader().entrySet()) {
            if (name.equalsIgnoreCase(e.getKey())) {
                return e.getValue();
            }
        }
        return null;
    }

    private Map<String, String> parseQueryParams(HttpRequestDefinition request) {
        String url = request.getHttpRequestLine().getUrl();
        int queryStart = url.indexOf('?');
        if (queryStart < 0) {
            return Collections.emptyMap();
        }
        return parseUrlEncoded(url.substring(queryStart + 1));
    }

    private Map<String, String> parseFormParams(HttpRequestDefinition request) {
        String contentType = getHeader(request, "Content-Type");
        if (contentType == null || !contentType.toLowerCase().contains("application/x-www-form-urlencoded")) {
            return Collections.emptyMap();
        }
        String body = bodyString(request);
        if (body == null || body.isEmpty()) {
            return Collections.emptyMap();
        }
        return parseUrlEncoded(body);
    }

    private Map<String, String> parseUrlEncoded(String text) {
        Map<String, String> params = new LinkedHashMap<>();
        if (text == null || text.isEmpty()) {
            return params;
        }
        for (String pair : text.split("&")) {
            if (pair.isEmpty()) {
                continue;
            }
            int eq = pair.indexOf('=');
            String key = eq >= 0 ? pair.substring(0, eq) : pair;
            String value = eq >= 0 ? pair.substring(eq + 1) : "";
            // 重复 query 参数不覆盖：按出现顺序逗号拼接（List/数组绑定随后按逗号拆分）
            params.merge(urlDecode(key), urlDecode(value), (a, b) -> a + "," + b);
        }
        return params;
    }

    private String urlDecode(String s) {
        try {
            return URLDecoder.decode(s, StandardCharsets.UTF_8.name());
        } catch (Exception e) {
            return s;
        }
    }

    private Map<String, String> parseCookies(HttpRequestDefinition request) {
        String cookieHeader = getHeader(request, "Cookie");
        if (cookieHeader == null || cookieHeader.isEmpty()) {
            return Collections.emptyMap();
        }
        Map<String, String> cookies = new LinkedHashMap<>();
        for (String item : cookieHeader.split(";")) {
            String trimmed = item.trim();
            if (trimmed.isEmpty()) {
                continue;
            }
            int eq = trimmed.indexOf('=');
            if (eq > 0) {
                cookies.put(trimmed.substring(0, eq).trim(), trimmed.substring(eq + 1).trim());
            }
        }
        return cookies;
    }

    /**
     * 解析 multipart/form-data（最小实现：文本字段 + 文件字节）。
     */
    private Map<String, Part> parseMultipart(HttpRequestDefinition request) {
        String contentType = getHeader(request, "Content-Type");
        if (contentType == null || !contentType.toLowerCase().contains("multipart/form-data")) {
            return Collections.emptyMap();
        }
        byte[] body = request.getHttpRequestBody() == null ? null : request.getHttpRequestBody().getBody();
        if (body == null || body.length == 0) {
            return Collections.emptyMap();
        }
        String boundary = extractBoundary(contentType);
        if (boundary == null || boundary.isEmpty()) {
            return Collections.emptyMap();
        }
        // ISO-8859-1 与字节一一对应，便于按字节精确切分后再用 UTF-8 解码文本 part
        String raw = new String(body, StandardCharsets.ISO_8859_1);
        String delimiter = "--" + boundary;
        Map<String, Part> parts = new LinkedHashMap<>();
        int pos = raw.indexOf(delimiter);
        while (pos >= 0) {
            int start = pos + delimiter.length();
            if (raw.startsWith("--", start)) {
                break;
            }
            if (raw.startsWith("\r\n", start)) {
                start += 2;
            } else if (raw.startsWith("\n", start)) {
                start += 1;
            }
            int next = raw.indexOf(delimiter, start);
            if (next < 0) {
                break;
            }
            String part = raw.substring(start, next);
            if (part.endsWith("\r\n")) {
                part = part.substring(0, part.length() - 2);
            } else if (part.endsWith("\n")) {
                part = part.substring(0, part.length() - 1);
            }
            int headerEnd = part.indexOf("\r\n\r\n");
            int sepLen = 4;
            if (headerEnd < 0) {
                headerEnd = part.indexOf("\n\n");
                sepLen = 2;
            }
            if (headerEnd >= 0) {
                String headers = part.substring(0, headerEnd);
                String content = part.substring(headerEnd + sepLen);
                String name = null;
                String filename = null;
                String partContentType = null;
                for (String line : headers.split("\\r?\\n")) {
                    int colon = line.indexOf(':');
                    if (colon <= 0) {
                        continue;
                    }
                    String hName = line.substring(0, colon).trim();
                    String hValue = line.substring(colon + 1).trim();
                    if (hName.equalsIgnoreCase("Content-Disposition")) {
                        name = extractDispositionParam(hValue, "name");
                        filename = extractDispositionParam(hValue, "filename");
                    } else if (hName.equalsIgnoreCase("Content-Type")) {
                        partContentType = hValue;
                    }
                }
                if (name != null) {
                    parts.put(name, new Part(name, filename, partContentType,
                            content.getBytes(StandardCharsets.ISO_8859_1)));
                }
            }
            pos = next;
        }
        return parts;
    }

    private String extractBoundary(String contentType) {
        String lower = contentType.toLowerCase();
        int idx = lower.indexOf("boundary=");
        if (idx < 0) {
            return null;
        }
        String rest = contentType.substring(idx + "boundary=".length()).trim();
        if (rest.startsWith("\"")) {
            int end = rest.indexOf('"', 1);
            return end > 1 ? rest.substring(1, end) : rest.substring(1);
        }
        int semi = rest.indexOf(';');
        return (semi >= 0 ? rest.substring(0, semi) : rest).trim();
    }

    private String extractDispositionParam(String disposition, String key) {
        String lower = disposition.toLowerCase();
        int idx = -1;
        int from = 0;
        while (true) {
            int found = lower.indexOf(key + "=", from);
            if (found < 0) {
                break;
            }
            boolean boundaryBefore = found == 0 || !Character.isLetterOrDigit(lower.charAt(found - 1));
            if (boundaryBefore) {
                idx = found;
                break;
            }
            from = found + 1;
        }
        if (idx < 0) {
            return null;
        }
        String rest = disposition.substring(idx + key.length() + 1).trim();
        if (rest.startsWith("\"")) {
            int end = rest.indexOf('"', 1);
            return end > 1 ? rest.substring(1, end) : rest.substring(1);
        }
        int semi = rest.indexOf(';');
        return (semi >= 0 ? rest.substring(0, semi) : rest).trim();
    }

    private Object extractPart(HttpRequestDefinition request, Map<String, Part> parts, String name, Type type) {
        Class<?> rawType = rawClass(type);
        Part part = parts.get(name);
        if (part == null) {
            // 非 multipart 时退化：尝试把 JSON 请求体按 key 取值，或整体作为文本 part
            String body = bodyString(request);
            if (body == null) {
                return null;
            }
            if (rawType == String.class) {
                return body;
            }
            if (rawType == byte[].class) {
                return partBytes(request);
            }
            return convertJsonOrScalar(body, type);
        }
        if (rawType == byte[].class) {
            return part.bytes;
        }
        String text = new String(part.bytes, StandardCharsets.UTF_8);
        if (rawType == String.class) {
            return text;
        }
        return convertJsonOrScalar(text, type);
    }

    private byte[] partBytes(HttpRequestDefinition request) {
        return request.getHttpRequestBody() == null ? null : request.getHttpRequestBody().getBody();
    }

    private Object convertJsonOrScalar(String text, Type type) {
        Class<?> rawType = rawClass(type);
        if (isSimpleType(rawType)) {
            return convertValue(text, type);
        }
        if (rawType == Map.class || rawType == List.class
                || rawType == Collection.class || rawType == ArrayList.class) {
            return parsePlainJson(text, rawType);
        }
        try {
            return JsonUtil.fromJson(text, rawType);
        } catch (RuntimeException e) {
            return convertValue(text, type);
        }
    }

    /**
     * 解析为通用 Map/List：JsonUtil.parse 产出 JsonObject/JsonArray，toPlainValue 摊平为
     * LinkedHashMap/ArrayList，校验顶层结构后返回。
     */
    private Object parsePlainJson(String text, Class<?> rawType) {
        Object plain = JsonUtil.toPlainValue(JsonUtil.parse(text));
        if (rawType == Map.class) {
            if (!(plain instanceof Map)) {
                throw new IllegalArgumentException("JSON 不是对象，无法绑定到 Map");
            }
            return plain;
        }
        if (!(plain instanceof List)) {
            throw new IllegalArgumentException("JSON 不是数组，无法绑定到 " + rawType.getSimpleName());
        }
        return plain;
    }

    /**
     * 提取请求体并绑定到目标类型（String 原样；简单类型按文本转换；其余走 JSON）。
     */
    private Object extractRequestBody(HttpRequestDefinition request, Type type) {
        String bodyStr = bodyString(request);
        if (bodyStr == null) {
            return null;
        }
        Class<?> rawType = rawClass(type);
        if (rawType == String.class) {
            return bodyStr;
        }
        if (isSimpleType(rawType)) {
            return convertValue(bodyStr, type);
        }
        if (rawType.isArray() && rawType.getComponentType() == byte.class) {
            return request.getHttpRequestBody().getBody();
        }
        try {
            if (rawType == Map.class || rawType == List.class
                    || rawType == Collection.class || rawType == ArrayList.class) {
                return parsePlainJson(bodyStr, rawType);
            }
            return JsonUtil.fromJson(bodyStr, rawType);
        } catch (RuntimeException e) {
            throw new IllegalArgumentException("请求体无法绑定到 " + rawType.getName() + ": " + e.getMessage(), e);
        }
    }

    /**
     * 绑定 @ModelAttribute：把 query/form 参数写入模型对象的构造器/setter/字段。
     */
    private Object bindModelAttribute(Class<?> type, Map<String, String> params) {
        if (Map.class.isAssignableFrom(type)) {
            return new LinkedHashMap<>(params);
        }
        try {
            Constructor<?> noArg = null;
            for (Constructor<?> c : type.getDeclaredConstructors()) {
                if (c.getParameterCount() == 0) {
                    noArg = c;
                    break;
                }
            }
            if (noArg != null) {
                noArg.setAccessible(true);
                Object instance = noArg.newInstance();
                populateBean(instance, type, params);
                return instance;
            }

            Constructor<?> chosen = chooseConstructor(type, params);
            if (chosen == null) {
                throw new IllegalArgumentException("无法实例化模型 " + type.getName()
                        + "：缺少无参构造器且找不到参数匹配的构造器");
            }
            Parameter[] ctorParams = chosen.getParameters();
            Object[] ctorArgs = new Object[ctorParams.length];
            for (int i = 0; i < ctorParams.length; i++) {
                String raw = params.get(ctorParams[i].getName());
                ctorArgs[i] = convertValue(raw, ctorParams[i].getParameterizedType());
            }
            chosen.setAccessible(true);
            Object instance = chosen.newInstance(ctorArgs);
            populateBean(instance, type, params);
            return instance;
        } catch (IllegalArgumentException e) {
            throw e;
        } catch (ReflectiveOperationException e) {
            throw new RuntimeException("模型绑定失败: " + type.getName(), e);
        }
    }

    private Constructor<?> chooseConstructor(Class<?> type, Map<String, String> params) {
        Constructor<?> best = null;
        int bestScore = -1;
        for (Constructor<?> c : type.getDeclaredConstructors()) {
            if (c.getParameterCount() == 0) {
                continue;
            }
            int matched = 0;
            for (Parameter p : c.getParameters()) {
                if (params.containsKey(p.getName())) {
                    matched++;
                }
            }
            if (matched == c.getParameterCount() && matched > bestScore) {
                best = c;
                bestScore = matched;
            }
        }
        if (best != null) {
            return best;
        }
        // 参数名不可用时（未编译 -parameters）：按字段声明顺序回退匹配
        List<Field> fields = collectFields(type);
        for (Constructor<?> c : type.getDeclaredConstructors()) {
            if (c.getParameterCount() == fields.size() && c.getParameterCount() > 0) {
                return c;
            }
        }
        return null;
    }

    private void populateBean(Object instance, Class<?> type, Map<String, String> params) throws ReflectiveOperationException {
        for (Field field : collectFields(type)) {
            int mod = field.getModifiers();
            if (Modifier.isStatic(mod) || Modifier.isFinal(mod) || field.isSynthetic()) {
                continue;
            }
            String raw = params.get(field.getName());
            if (raw == null) {
                continue;
            }
            Object value = convertValue(raw, field.getGenericType());
            Method setter = findSetter(type, field.getName(), field.getType());
            if (setter != null) {
                setter.setAccessible(true);
                setter.invoke(instance, value);
            } else {
                field.setAccessible(true);
                field.set(instance, value);
            }
        }
    }

    private List<Field> collectFields(Class<?> type) {
        List<Field> fields = new ArrayList<>();
        Class<?> current = type;
        while (current != null && current != Object.class) {
            for (Field f : current.getDeclaredFields()) {
                fields.add(f);
            }
            current = current.getSuperclass();
        }
        return fields;
    }

    private Method findSetter(Class<?> type, String fieldName, Class<?> fieldType) {
        String setterName = "set" + Character.toUpperCase(fieldName.charAt(0)) + fieldName.substring(1);
        for (Method m : type.getMethods()) {
            if (m.getName().equals(setterName) && m.getParameterCount() == 1
                    && (m.getParameterTypes()[0].equals(fieldType)
                    || boxed(m.getParameterTypes()[0]).isAssignableFrom(boxed(fieldType)))) {
                return m;
            }
        }
        return null;
    }

    // ==================== 类型转换 ====================

    private Class<?> rawClass(Type type) {
        if (type instanceof ParameterizedType) {
            Type raw = ((ParameterizedType) type).getRawType();
            return raw instanceof Class ? (Class<?>) raw : Object.class;
        }
        return type instanceof Class ? (Class<?>) type : Object.class;
    }

    private boolean isSimpleType(Class<?> type) {
        return type.isPrimitive()
                || type == String.class
                || type == Character.class
                || type == Boolean.class
                || type == Byte.class
                || type == Short.class
                || type == Integer.class
                || type == Long.class
                || type == Float.class
                || type == Double.class
                || type == BigDecimal.class
                || type == BigInteger.class
                || type.isEnum();
    }

    private Class<?> boxed(Class<?> type) {
        if (!type.isPrimitive()) {
            return type;
        }
        if (type == int.class) return Integer.class;
        if (type == long.class) return Long.class;
        if (type == double.class) return Double.class;
        if (type == float.class) return Float.class;
        if (type == boolean.class) return Boolean.class;
        if (type == short.class) return Short.class;
        if (type == byte.class) return Byte.class;
        if (type == char.class) return Character.class;
        return type;
    }

    /**
     * 类型转换：基础类型/包装类型/枚举/BigDecimal/BigInteger/数组/List。
     */
    @SuppressWarnings({"unchecked", "rawtypes"})
    private Object convertValue(String value, Type targetType) {
        Class<?> rawType = rawClass(targetType);
        if (value == null) {
            if (rawType.isPrimitive()) {
                return defaultValue(rawType);
            }
            return null;
        }
        String v = value;
        if (rawType == String.class || rawType == CharSequence.class) {
            return v;
        }
        if (rawType == Integer.class || rawType == int.class) {
            return Integer.valueOf(v.trim());
        }
        if (rawType == Long.class || rawType == long.class) {
            return Long.valueOf(v.trim());
        }
        if (rawType == Double.class || rawType == double.class) {
            return Double.valueOf(v.trim());
        }
        if (rawType == Float.class || rawType == float.class) {
            return Float.valueOf(v.trim());
        }
        if (rawType == Short.class || rawType == short.class) {
            return Short.valueOf(v.trim());
        }
        if (rawType == Byte.class || rawType == byte.class) {
            return Byte.valueOf(v.trim());
        }
        if (rawType == Boolean.class || rawType == boolean.class) {
            return Boolean.valueOf(v.trim());
        }
        if (rawType == Character.class || rawType == char.class) {
            return v.isEmpty() ? '\0' : v.charAt(0);
        }
        if (rawType == BigDecimal.class) {
            return new BigDecimal(v.trim());
        }
        if (rawType == BigInteger.class) {
            return new BigInteger(v.trim());
        }
        if (rawType.isEnum()) {
            return Enum.valueOf((Class<? extends Enum>) rawType, v.trim());
        }
        if (rawType.isArray()) {
            Class<?> component = rawType.getComponentType();
            if (component == byte.class) {
                return v.getBytes(StandardCharsets.UTF_8);
            }
            String[] pieces = v.isEmpty() ? new String[0] : v.split(",", -1);
            Object array = Array.newInstance(component, pieces.length);
            for (int i = 0; i < pieces.length; i++) {
                Array.set(array, i, convertValue(pieces[i].trim(), component));
            }
            return array;
        }
        if (List.class.isAssignableFrom(rawType) || Collection.class.isAssignableFrom(rawType)) {
            Type elementType = String.class;
            if (targetType instanceof ParameterizedType) {
                Type[] args = ((ParameterizedType) targetType).getActualTypeArguments();
                if (args.length > 0) {
                    elementType = args[0];
                }
            }
            List<Object> list = new ArrayList<>();
            if (!v.isEmpty()) {
                for (String piece : v.split(",", -1)) {
                    list.add(convertValue(piece.trim(), elementType));
                }
            }
            return list;
        }
        return v;
    }

    private Object defaultValue(Class<?> type) {
        if (type == boolean.class) return false;
        if (type == char.class) return '\0';
        if (type == byte.class) return (byte) 0;
        if (type == short.class) return (short) 0;
        if (type == int.class) return 0;
        if (type == long.class) return 0L;
        if (type == float.class) return 0F;
        if (type == double.class) return 0D;
        return null;
    }

    /**
     * 单个 multipart part 的解析结果。
     */
    private static final class Part {
        final String name;
        final String filename;
        final String contentType;
        final byte[] bytes;

        Part(String name, String filename, String contentType, byte[] bytes) {
            this.name = name;
            this.filename = filename;
            this.contentType = contentType;
            this.bytes = bytes;
        }
    }

    /**
     * 方法映射信息
     */
    private static class MethodMapping {
        private final Method method;
        private final RequestMapping mapping;
        private final GetMapping getMapping;
        private final PostMapping postMapping;
        private final PutMapping putMapping;
        private final PatchMapping patchMapping;
        private final DeleteMapping deleteMapping;

        /**
         * MethodMapping方法。
         * * @param method Method类型参数
         *
         * @param mapping       RequestMapping类型参数
         * @param getMapping    GetMapping类型参数
         * @param postMapping   PostMapping类型参数
         * @param putMapping    PutMapping类型参数
         * @param patchMapping  PatchMapping类型参数
         * @param deleteMapping DeleteMapping类型参数
         */
        public MethodMapping(Method method, RequestMapping mapping, GetMapping getMapping,
                             PostMapping postMapping, PutMapping putMapping,
                             PatchMapping patchMapping, DeleteMapping deleteMapping) {
            this.method = method;
            this.mapping = mapping;
            this.getMapping = getMapping;
            this.postMapping = postMapping;
            this.putMapping = putMapping;
            this.patchMapping = patchMapping;
            this.deleteMapping = deleteMapping;
        }

        /**
         * getMethod方法。
         *
         * @return Method类型返回值
         */
        public Method getMethod() {
            return method;
        }

        /**
         * getHttpMethod方法。
         *
         * @return String类型返回值
         */
        public String getHttpMethod() {
            if (getMapping != null) return "GET";
            if (postMapping != null) return "POST";
            if (putMapping != null) return "PUT";
            if (patchMapping != null) return "PATCH";
            if (deleteMapping != null) return "DELETE";
            if (mapping != null) return mapping.method().name();
            return "GET";
        }

        /**
         * getPath方法。
         *
         * @return String类型返回值
         */
        public String getPath() {
            if (getMapping != null) return getMapping.value();
            if (postMapping != null) return postMapping.value();
            if (putMapping != null) return putMapping.value();
            if (patchMapping != null) return patchMapping.value();
            if (deleteMapping != null) return deleteMapping.value();
            if (mapping != null) return mapping.value();
            return "/";
        }
    }

}
