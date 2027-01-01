package com.zifang.util.http.base.helper;

import com.zifang.util.core.lang.annotations.AnnotationUtil;
import com.zifang.util.json.JsonUtil;
import com.zifang.util.http.base.define.*;
import com.zifang.util.http.base.pojo.HttpRequestBody;
import com.zifang.util.http.base.pojo.HttpRequestDefinition;
import com.zifang.util.http.base.pojo.HttpRequestHeader;
import com.zifang.util.http.base.pojo.HttpRequestLine;

import java.lang.reflect.Method;
import java.lang.reflect.Parameter;
import java.net.URI;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 方法解析出http的请求
 */
public class HttpDefinitionSolver implements IDefinitionSolver {

    private static final Pattern PLACEHOLDER_PATTERN = Pattern.compile("\\$\\{([^}]+)}");

    private Object proxy;

    private Method method;

    private Object[] args;

    private Class<?> target;

    private Map<String, Object> contextParams;

    private List<ParameterValuePair> parameterValuePairList = new ArrayList<>();

    // 标准定义实例
    private HttpRequestDefinition httpRequestDefinition = new HttpRequestDefinition();

    /**
     * getHttpRequestDefinition方法。
     *
     * @return HttpRequestDefinition类型返回值
     */
    public HttpRequestDefinition getHttpRequestDefinition() {
        return httpRequestDefinition;
    }

    /**
     * set方法。
     * * @param target Class?类型参数
     *
     * @param proxy         Object类型参数
     * @param method        Method类型参数
     * @param args          Object[]类型参数
     * @param contextParams MapString,Object类型参数
     */
    public void set(Class<?> target, Object proxy, Method method, Object[] args, Map<String, Object> contextParams) {
        this.target = target;
        this.proxy = proxy;
        this.method = method;
        this.args = args;
        this.contextParams = contextParams;
        this.parameterValuePairList.clear();
        this.httpRequestDefinition = new HttpRequestDefinition();
    }

    /**
     * solve方法。
     */
    public void solve() {

        // 前处理
        pre();

        // 处理请求行
        handleHttpRequestLine();

        // 处理请求头
        handleHttpRequestHeader();

        // 处理请求体
        handleHttpRequestBody();
    }

    private void handleHttpRequestBody() {
        HttpRequestBody httpRequestBody = new HttpRequestBody();
        for (ParameterValuePair parameterValuePair : parameterValuePairList) {
            if (parameterValuePair.getParameter().isAnnotationPresent(RequestBody.class)) {
                Object obj = parameterValuePair.getObj();
                if (obj != null) {
                    // 注解代理发出的 JSON 请求体统一使用 UTF-8，避免平台默认字符集差异
                    byte[] bytes = JsonUtil.toJson(obj).getBytes(StandardCharsets.UTF_8);
                    httpRequestBody.setBody(bytes);
                }
            }
        }
        httpRequestDefinition.setHttpRequestBody(httpRequestBody);
    }

    private void pre() {
        // 生成 parameter -> 值的对象列表
        parameterValuePairList.clear();
        Parameter[] parameters = method.getParameters();
        Object[] actualArgs = args == null ? new Object[0] : args;
        for (int i = 0; i < parameters.length; i++) {
            Object value = i < actualArgs.length ? actualArgs[i] : null;
            parameterValuePairList.add(new ParameterValuePair(parameters[i], value));
        }
    }

    private void handleHttpRequestHeader() {

        HttpRequestHeader headers = new HttpRequestHeader();

        // 类型与方法上的静态请求头：@RequestHeader 与 @RequestHeaders
        applyRequestHeaderAnnotations(target, headers);
        applyRequestHeaderAnnotations(method, headers);
        RequestHeaders typeHeaders = AnnotationUtil.getAnnotation(target, RequestHeaders.class);
        if (typeHeaders != null) {
            for (RequestHeader h : typeHeaders.value()) {
                putStaticHeader(headers, h);
            }
        }
        RequestHeaders methodHeaders = AnnotationUtil.getAnnotation(method, RequestHeaders.class);
        if (methodHeaders != null) {
            for (RequestHeader h : methodHeaders.value()) {
                putStaticHeader(headers, h);
            }
        }

        // 方法参数上的 @RequestHeader / @CookieValue 绑定
        StringBuilder cookieValues = new StringBuilder();
        for (ParameterValuePair pvp : parameterValuePairList) {
            Parameter parameter = pvp.getParameter();
            RequestHeader headerAnn = parameter.getAnnotation(RequestHeader.class);
            if (headerAnn != null) {
                String name = !headerAnn.value().isEmpty() ? headerAnn.value()
                        : (!headerAnn.key().isEmpty() ? headerAnn.key() : parameter.getName());
                Object arg = pvp.getObj();
                String value = arg != null ? String.valueOf(arg)
                        : (!headerAnn.defaultValue().isEmpty() ? headerAnn.defaultValue() : null);
                if (value != null) {
                    headers.put(name, value);
                }
                continue;
            }
            CookieValue cookieAnn = parameter.getAnnotation(CookieValue.class);
            if (cookieAnn != null) {
                String name = !cookieAnn.value().isEmpty() ? cookieAnn.value() : parameter.getName();
                Object arg = pvp.getObj();
                String value = arg != null ? String.valueOf(arg)
                        : (!cookieAnn.defaultValue().isEmpty() ? cookieAnn.defaultValue() : null);
                if (value != null) {
                    if (cookieValues.length() > 0) {
                        cookieValues.append("; ");
                    }
                    cookieValues.append(name).append('=').append(value);
                }
            }
        }
        if (cookieValues.length() > 0) {
            String existing = null;
            for (Map.Entry<String, String> e : headers.entrySet()) {
                if (e.getKey() != null && e.getKey().equalsIgnoreCase("Cookie")) {
                    existing = e.getValue();
                    break;
                }
            }
            headers.put("Cookie", existing == null || existing.isEmpty()
                    ? cookieValues.toString() : existing + "; " + cookieValues);
        }

        httpRequestDefinition.setHttpRequestHeader(headers);
    }

    /** 单个 @RequestHeader 静态声明（类型/方法上）：key+value 直接成头；仅在 value 中形如 "Name: Value" 时解析。 */
    private void applyRequestHeaderAnnotations(java.lang.reflect.AnnotatedElement element, HttpRequestHeader headers) {
        RequestHeader header = AnnotationUtil.getAnnotation(element, RequestHeader.class);
        if (header != null) {
            putStaticHeader(headers, header);
        }
    }

    private void putStaticHeader(HttpRequestHeader headers, RequestHeader header) {
        if (header == null) {
            return;
        }
        String key = header.key() == null ? "" : header.key().trim();
        String value = header.value() == null ? "" : header.value();
        if (!key.isEmpty()) {
            headers.put(key, value);
            return;
        }
        // 兼容 @RequestHeader("Name: Value") 的整行写法
        int colon = value.indexOf(':');
        if (colon > 0) {
            headers.put(value.substring(0, colon).trim(), value.substring(colon + 1).trim());
        }
    }

    private void handleHttpRequestLine() {

        // 得到根路径（可能是相对路径 /api，也可能是完整 URL https://host/api）
        String basicPath = AnnotationUtil.getAnnotationValue(target, RestController.class);
        if (basicPath == null || basicPath.trim().equals("null")) {
            basicPath = "";
        }
        basicPath = basicPath.trim();

        // 解析 HTTP 方法和路径，支持 @GetMapping/@PostMapping/@PutMapping/@PatchMapping/@DeleteMapping/@RequestMapping/@RequestLine
        RequestMethod requestMethod = null;
        String requestPath = null;

        GetMapping getMapping = method.getAnnotation(GetMapping.class);
        PostMapping postMapping = method.getAnnotation(PostMapping.class);
        PutMapping putMapping = method.getAnnotation(PutMapping.class);
        PatchMapping patchMapping = method.getAnnotation(PatchMapping.class);
        DeleteMapping deleteMapping = method.getAnnotation(DeleteMapping.class);
        RequestMapping requestMapping = method.getAnnotation(RequestMapping.class);

        if (getMapping != null) {
            requestMethod = RequestMethod.GET;
            requestPath = getMapping.value();
        } else if (postMapping != null) {
            requestMethod = RequestMethod.POST;
            requestPath = postMapping.value().isEmpty() && postMapping.values().length > 0
                    ? postMapping.values()[0] : postMapping.value();
        } else if (putMapping != null) {
            requestMethod = RequestMethod.PUT;
            requestPath = putMapping.value();
        } else if (patchMapping != null) {
            requestMethod = RequestMethod.PATCH;
            requestPath = patchMapping.value();
        } else if (deleteMapping != null) {
            requestMethod = RequestMethod.DELETE;
            requestPath = deleteMapping.value();
        } else if (requestMapping != null) {
            requestMethod = requestMapping.method();
            requestPath = requestMapping.value();
        }

        if (requestPath == null && requestMethod == null) {
            RequestLine requestLineAnn = method.getAnnotation(RequestLine.class);
            if (requestLineAnn == null) {
                requestLineAnn = target.getAnnotation(RequestLine.class);
            }
            if (requestLineAnn != null) {
                requestMethod = requestLineAnn.requestMethod();
                requestPath = requestLineAnn.url();
            }
        }
        if (requestPath == null) {
            requestPath = "";
        }
        if (requestMethod == null) {
            requestMethod = RequestMethod.GET;
        }

        // 检验@RequestParam
        List<String> requestParams = new ArrayList<>();
        for (ParameterValuePair parameterValuePair : parameterValuePairList) {
            Parameter parameter = parameterValuePair.getParameter();
            RequestParam requestParam = parameter.getAnnotation(RequestParam.class);
            if (requestParam == null) {
                continue;
            }
            String key = requestParam.value().isEmpty() ? parameter.getName() : requestParam.value();
            Object arg = parameterValuePair.getObj();
            String value = arg != null ? String.valueOf(arg)
                    : (!requestParam.defaultValue().isEmpty() ? requestParam.defaultValue() : "");
            try {
                String encodedKey = URLEncoder.encode(key, StandardCharsets.UTF_8.name());
                String encodedValue = URLEncoder.encode(value, StandardCharsets.UTF_8.name());
                requestParams.add(String.format("%s=%s", encodedKey, encodedValue));
            } catch (Exception e) {
                // fallback: 不编码
                requestParams.add(String.format("%s=%s", key, value));
            }
        }

        // 提取路径变量，替换 requestPath 中的 {var} 占位符（值做 URL 编码）
        String processedPath = requestPath;
        if (processedPath.contains("{")) {
            Map<String, Object> pathVarMap = new LinkedHashMap<>();
            for (ParameterValuePair pvp : parameterValuePairList) {
                PathVariable pv = pvp.getParameter().getAnnotation(PathVariable.class);
                if (pv != null) {
                    String varName = pv.value().isEmpty() ? pvp.getParameter().getName() : pv.value();
                    pathVarMap.put(varName, pvp.getObj());
                }
            }
            for (Map.Entry<String, Object> entry : pathVarMap.entrySet()) {
                processedPath = processedPath.replace("{" + entry.getKey() + "}",
                        encodePathVariable(entry.getValue()));
            }
        }

        // 组装 URL：绝对 URL 的根路径不能被 baseUrl 直接前缀拼接（否则出现 https://testhttps://prod/x）
        String baseUrl = null;
        if (contextParams != null && contextParams.containsKey("baseUrl") && contextParams.get("baseUrl") != null) {
            baseUrl = String.valueOf(contextParams.get("baseUrl")).trim();
            if (baseUrl.isEmpty()) {
                baseUrl = null;
            }
        }
        String url;
        if (isAbsoluteUrl(basicPath)) {
            String fullRelative = joinPath(annotationPath(basicPath), processedPath);
            if (baseUrl != null) {
                // baseUrl 用于环境切换：替换协议+主机（保留注解中的根路径与请求路径）
                url = joinAbsolute(stripTrailingSlash(baseUrl), fullRelative);
            } else {
                url = joinPath(basicPath, processedPath);
            }
        } else {
            String fullRelative = joinPath(basicPath, processedPath);
            url = baseUrl != null ? joinAbsolute(stripTrailingSlash(baseUrl), fullRelative) : fullRelative;
        }
        if (!requestParams.isEmpty()) {
            url = url + (url.contains("?") ? "&" : "?") + String.join("&", requestParams);
        }

        // 存储值
        HttpRequestLine httpRequestLine = new HttpRequestLine(); // 请求行的实例
        httpRequestLine.setUrl(url);
        httpRequestLine.setRequestMethod(requestMethod);
        // 设入值
        httpRequestDefinition.setHttpRequestLine(httpRequestLine);
    }

    private static boolean isAbsoluteUrl(String s) {
        if (s == null) {
            return false;
        }
        String lower = s.toLowerCase();
        return lower.startsWith("http://") || lower.startsWith("https://");
    }

    /** 取绝对 URL 的 path(+query) 部分，用于配合 baseUrl 替换协议+主机。 */
    private static String annotationPath(String absoluteUrl) {
        try {
            URI uri = URI.create(absoluteUrl);
            String path = uri.getRawPath();
            if (path == null || path.isEmpty()) {
                return "";
            }
            if (uri.getRawQuery() != null) {
                return path + "?" + uri.getRawQuery();
            }
            return path;
        } catch (Exception e) {
            int schemeEnd = absoluteUrl.indexOf("://");
            int pathStart = schemeEnd >= 0 ? absoluteUrl.indexOf('/', schemeEnd + 3) : -1;
            return pathStart >= 0 ? absoluteUrl.substring(pathStart) : "";
        }
    }

    private static String stripTrailingSlash(String s) {
        if (s == null) {
            return "";
        }
        String r = s.trim();
        while (r.endsWith("/") && r.length() > 1 && !r.endsWith("://")) {
            r = r.substring(0, r.length() - 1);
        }
        return r;
    }

    private static String joinPath(String base, String path) {
        String b = base == null ? "" : base.trim();
        String p = path == null ? "" : path.trim();
        if (b.isEmpty()) {
            return p.isEmpty() || p.startsWith("/") ? p : "/" + p;
        }
        if (p.isEmpty()) {
            return b;
        }
        boolean bSlash = b.endsWith("/");
        boolean pSlash = p.startsWith("/");
        if (bSlash && pSlash) {
            return b + p.substring(1);
        }
        if (!bSlash && !pSlash) {
            return b + "/" + p;
        }
        return b + p;
    }

    private static String joinAbsolute(String origin, String relative) {
        if (relative == null || relative.isEmpty()) {
            return origin;
        }
        if (origin.endsWith("/") && relative.startsWith("/")) {
            return origin + relative.substring(1);
        }
        if (!origin.endsWith("/") && !relative.startsWith("/")) {
            return origin + "/" + relative;
        }
        return origin + relative;
    }

    private static String encodePathVariable(Object value) {
        if (value == null) {
            return "";
        }
        try {
            return URLEncoder.encode(String.valueOf(value), StandardCharsets.UTF_8.name()).replace("+", "%20");
        } catch (Exception e) {
            return String.valueOf(value);
        }
    }

    private String solveReplaceHolder(String originalText, Map<String, Object> contextParams) {
        Matcher matcher = PLACEHOLDER_PATTERN.matcher(originalText);
        StringBuffer result = new StringBuffer();

        while (matcher.find()) {
            // 获取占位符名称（如 ${aaa} → "aaa"）
            String placeholderName = matcher.group(1);
            // 从 Map 中获取替换值，无对应值则保留原占位符
            String replacement = contextParams.getOrDefault(placeholderName, matcher.group(0)).toString();
            // 替换并追加到结果
            matcher.appendReplacement(result, replacement);
        }
        matcher.appendTail(result);
        return result.toString();
    }
}
