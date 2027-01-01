package com.zifang.util.flow.engine.runtime;
import com.zifang.util.zlang.ZEvaluator;
import com.zifang.util.zlang.ZLangException;
import java.util.Map;

/**
 * 网关条件评估器。
 * <p>
 * 实现：基于 z-util-expr-zlang 的 ZLang 表达式引擎（表达式模式，无 Spring SpEL 依赖）。
 * <p>
 * 支持的语法：
 * <ul>
 *   <li>比较运算符: ==, !=, &lt;, &gt;, &lt;=, &gt;=</li>
 *   <li>逻辑运算符: &amp;&amp;, ||, !</li>
 *   <li>字符串匹配: 'text', "text"</li>
 *   <li>括号分组: (expr)</li>
 *   <li>方法调用: object.method()</li>
 *   <li>属性访问: user.name / user['name']</li>
 *   <li>三目运算符: condition ? trueVal : falseVal</li>
 * </ul>
 * <p>
 * 输入格式: ${expression}，例如:
 * <ul>
 *   <li>${level >= 1}</li>
 *   <li>${amount > 1000 && amount <= 5000}</li>
 *   <li>${status == 'approved'}</li>
 *   <li>${!isDisabled}</li>
 *   <li>${email.contains('@')}</li>
 * </ul>
 *
 * <p>实现策略：
 * <ol>
 *   <li>把 ${...} 包装去掉</li>
 *   <li>交给 ZLang 表达式引擎（{@link ZEvaluator}）评估，返回布尔结果</li>
 * </ol>
 */
public class GatewayEvaluator {

    /**
     * Evaluate a gateway condition expression against variables.
     *
     * @param expression the expression to evaluate (e.g., "${approved == true}" or "${amount > 1000 && amount <= 5000}")
     * @param variables  the runtime variables available in the expression context
     * @return true if the condition is satisfied, false otherwise
     * @throws IllegalArgumentException if the expression format is invalid
     */
    public boolean evaluate(String expression, Map<String, Object> variables) {
        if (expression == null || expression.trim().isEmpty()) {
            return true;
        }

        String innerExpression = stripBraces(expression.trim());

        ZEvaluator evaluator = new ZEvaluator();
        try {
            Object result = evaluator.eval(innerExpression, variables);
            return toBoolean(result);
        } catch (ZLangException e) {
            throw new IllegalArgumentException("Failed to evaluate expression: " + expression, e);
        }
    }

    /**
     * 去除 ${...} 包装。
     */
    private String stripBraces(String expression) {
        if (expression.startsWith("${") && expression.endsWith("}")) {
            return expression.substring(2, expression.length() - 1).trim();
        }
        return expression;
    }

    private boolean toBoolean(Object result) {
        if (result instanceof Boolean) return (Boolean) result;
        if (result == null) return false;
        if (result instanceof Number) return ((Number) result).doubleValue() != 0.0;
        if (result instanceof String) return !((String) result).isEmpty();
        return Boolean.parseBoolean(result.toString());
    }
}
