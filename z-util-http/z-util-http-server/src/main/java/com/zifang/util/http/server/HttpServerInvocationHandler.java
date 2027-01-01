package com.zifang.util.http.server;

import com.zifang.util.http.base.define.RestController;
import com.zifang.util.http.base.helper.HttpDefinitionSolver;
import com.zifang.util.http.base.pojo.HttpRequestDefinition;
import com.zifang.util.http.client.HttpExecutionResult;
import com.zifang.util.http.client.HttpExecutor;
import com.zifang.util.json.JsonUtil;

import java.lang.reflect.InvocationHandler;
import java.lang.reflect.Method;
import java.lang.reflect.Type;
import java.util.Map;

/**
 * HTTP服务端调用处理器
 * <p>
 * 该处理器实现了 {@link InvocationHandler} 接口，用于动态代理服务端接口。
 * 当代理对象的方法被调用时，会自动将方法调用转换为HTTP请求定义。
 * </p>
 *
 * @author zifang
 * @see InvocationHandler
 */
public class HttpServerInvocationHandler implements InvocationHandler {

    // 代理的接口类
    private final Class<?> target;

    // 调用过程中需要的上下文参数
    private Map<String, Object> contextParams;

    /**
     * HttpServerInvocationHandler方法。
     * * @param requestInterface Class?类型参数
     */
    public HttpServerInvocationHandler(Class<?> requestInterface) {
        this.target = requestInterface;
    }

    /**
     * HttpServerInvocationHandler方法。
     * * @param requestInterface Class?类型参数
     *
     * @param contextParams MapString,Object类型参数
     */
    public HttpServerInvocationHandler(Class<?> requestInterface, Map<String, Object> contextParams) {
        this.target = requestInterface;
        this.contextParams = contextParams;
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

        // 0 拦截 Object 方法，避免 toString/hashCode/equals 触发 HTTP 调用
        if (method.getDeclaringClass() == Object.class) {
            switch (method.getName()) {
                case "toString":
                    return "HttpServerProxy(" + target.getName() + ")@"
                            + Integer.toHexString(System.identityHashCode(proxy));
                case "hashCode":
                    return System.identityHashCode(proxy);
                case "equals":
                    return args != null && args.length == 1 && proxy == args[0];
                default:
                    return null;
            }
        }

        // 1 检查相关
        check(proxy, method, args);

        // 2 解释器
        HttpDefinitionSolver httpDefinitionSolver = new HttpDefinitionSolver();
        httpDefinitionSolver.set(target, proxy, method, args, contextParams); // 设入参数
        httpDefinitionSolver.solve();

        // 3 获得标准请求定义
        HttpRequestDefinition httpRequestDefinition = httpDefinitionSolver.getHttpRequestDefinition();

        // 4 产生请求（统一走 HttpExecutor，JDK HttpClient 实现）
        HttpExecutionResult result = HttpExecutor.getDefault().execute(httpRequestDefinition);
        if (!result.isSuccess()) {
            throw new RuntimeException("HTTP request failed: "
                    + (result.getError() != null ? result.getError() : "unknown error"), result.getException());
        }
        if (!result.isHttpStatusOk()) {
            throw new RuntimeException("HTTP request failed: status=" + result.getStatus()
                    + (result.getBody() == null || result.getBody().isEmpty()
                    ? "" : ", body=" + result.getBody()));
        }

        String body = result.getBody() == null ? "" : result.getBody();
        Type returnType = method.getGenericReturnType();
        if (returnType == String.class) {
            if (body.startsWith("\"") && body.endsWith("\"") && body.length() >= 2) {
                return JsonUtil.fromJson(body, String.class);
            }
            return body;
        }
        if (method.getReturnType() == Void.TYPE) {
            return null;
        }
        return toReturnValue(body, returnType);
    }

    private Object toReturnValue(String body, Type returnType) {
        if (!(returnType instanceof Class)) {
            // 泛型（如 Map<String,Object>/List<T>）返回 plain 容器，避免调用方强转 JsonObject/JsonArray 失败
            return JsonUtil.toPlainValue(JsonUtil.parse(body));
        }
        Class<?> clazz = (Class<?>) returnType;
        if (clazz == String.class) {
            return body;
        }
        if (clazz == Object.class) {
            return JsonUtil.toPlainValue(JsonUtil.parse(body));
        }
        if (Map.class.isAssignableFrom(clazz)) {
            return JsonUtil.toPlainValue(JsonUtil.parseObject(body));
        }
        if (java.util.Collection.class.isAssignableFrom(clazz)) {
            return JsonUtil.toPlainValue(JsonUtil.parseArray(body));
        }
        return JsonUtil.fromJson(body, clazz);
    }

    private void check(Object proxy, Method method, Object[] args) {
        // 1. class 必须继承为 RestController
        if (!target.isAnnotationPresent(RestController.class)) {
            throw new RuntimeException(target.getName() + "类没有RestController注解");
        }
    }
}
