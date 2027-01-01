package com.zifang.util.expression.instruction;

import java.lang.reflect.Method;
import java.math.BigDecimal;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * 指令执行器
 * 负责执行指令列表，实现表达式的求值运算
 *
 * @author zifang
 * @version 1.0
 */
public class InstructionExecutor {

    private final Map<String, Object> variables = new HashMap<>();

    /**
     * 当前线程正在执行的变量快照。每次 execute 都放入独立的 map，
     * 执行结束再合并回实例变量表，避免多线程共用同一个实例 map 造成假隔离。
     */
    private static final ThreadLocal<Map<String, Object>> ACTIVE_VARIABLES = new ThreadLocal<>();

    private static Map<String, Object> activeVariables() {
        Map<String, Object> vars = ACTIVE_VARIABLES.get();
        if (vars == null) {
            vars = new HashMap<>();
            ACTIVE_VARIABLES.set(vars);
        }
        return vars;
    }

    /**
     * 执行指令列表
     *
     * @param stack       操作数栈，用于存储中间计算结果
     * @param commandList 指令列表，包含要执行的指令序列
     * @return 执行结果，通常是表达式的求值结果
     */
    public Object execute(OperatorStack stack, List<Instruction> commandList) {
        if (stack == null || commandList == null) {
            return null;
        }
        if (commandList.isEmpty()) {
            return stack.peek();
        }
        loadInstructionSet();
        Map<String, Object> working;
        synchronized (variables) {
            working = new HashMap<>(variables);
        }
        Map<String, Object> outer = ACTIVE_VARIABLES.get();
        ACTIVE_VARIABLES.set(working);
        try {
            for (Instruction instruction : commandList) {
                if (instruction == null || instruction.getInstructionCode() == null) {
                    throw new IllegalArgumentException("非法指令: " + instruction);
                }
                String code = instruction.getInstructionCode();
                Object handler = InstructionRegister.lookup(code);
                if (handler == null) {
                    throw new IllegalArgumentException("未注册的指令: " + code);
                }
                invokeHandler(handler, code, stack, instruction.getParams());
            }
        } finally {
            synchronized (variables) {
                variables.putAll(working);
            }
            if (outer != null) {
                ACTIVE_VARIABLES.set(outer);
            } else {
                ACTIVE_VARIABLES.remove();
            }
        }
        return stack.peek();
    }

    /**
     * 加载指令集
     * 初始化指令与处理方法的映射关系
     */
    public void loadInstructionSet() {
        InstructionDefine.init();
        ensureBuiltinsRegistered();
    }

    private static synchronized void ensureBuiltinsRegistered() {
        if (InstructionRegister.contains("PUSH")) {
            return;
        }
        InstructionRegister.register("PUSH", (InstructionRegister.InstructionHandler) (stack, p) -> {
            Object v = p != null && p.length > 0 ? p[0] : null;
            stack.push(v);
            return v;
        });
        InstructionRegister.register("LOAD", (InstructionRegister.InstructionHandler) (stack, p) -> {
            String name = param(p, 0);
            Map<String, Object> vars = activeVariables();
            if (!vars.containsKey(name)) {
                throw new IllegalArgumentException("未知变量: " + name);
            }
            Object v = vars.get(name);
            stack.push(v);
            return v;
        });
        InstructionRegister.register("STORE", (InstructionRegister.InstructionHandler) (stack, p) -> {
            String name = param(p, 0);
            Object v = stack.pop();
            activeVariables().put(name, v);
            stack.push(v);
            return v;
        });
        InstructionRegister.register("ADD", binary((l, r) -> add(l, r)));
        InstructionRegister.register("SUB", binary((l, r) -> numeric(l, r, '-')));
        InstructionRegister.register("MUL", binary((l, r) -> numeric(l, r, '*')));
        InstructionRegister.register("DIV", binary((l, r) -> numeric(l, r, '/')));
        InstructionRegister.register("MOD", binary((l, r) -> numeric(l, r, '%')));
        InstructionRegister.register("NEG", (InstructionRegister.InstructionHandler) (stack, p) -> {
            Object v = require(stack.pop(), "NEG");
            Object r;
            if (v instanceof Double || v instanceof Float) {
                r = -((Number) v).doubleValue();
            } else if (v instanceof Long) {
                r = -((Number) v).longValue();
            } else if (v instanceof Number) {
                r = -((Number) v).intValue();
            } else {
                throw new IllegalArgumentException("NEG 需要数字: " + v);
            }
            stack.push(r);
            return r;
        });
        InstructionRegister.register("NOT", (InstructionRegister.InstructionHandler) (stack, p) -> {
            Boolean r = !truthy(stack.pop());
            stack.push(r);
            return r;
        });
        InstructionRegister.register("EQ", binary((l, r) -> compareValues(l, r, "==")));
        InstructionRegister.register("NE", binary((l, r) -> compareValues(l, r, "!=")));
        InstructionRegister.register("LT", binary((l, r) -> compareValues(l, r, "<")));
        InstructionRegister.register("LE", binary((l, r) -> compareValues(l, r, "<=")));
        InstructionRegister.register("GT", binary((l, r) -> compareValues(l, r, ">")));
        InstructionRegister.register("GE", binary((l, r) -> compareValues(l, r, ">=")));
        InstructionRegister.register("AND", binary((l, r) -> truthy(l) && truthy(r)));
        InstructionRegister.register("OR", binary((l, r) -> truthy(l) || truthy(r)));
        InstructionRegister.register("CALL", new CallHandler());
    }

    @FunctionalInterface
    private interface BinaryOp {
        Object apply(Object left, Object right);
    }

    private static InstructionRegister.InstructionHandler binary(BinaryOp op) {
        return (stack, p) -> {
            Object right = require(stack.pop(), "BINARY");
            Object left = require(stack.pop(), "BINARY");
            Object result = op.apply(left, right);
            stack.push(result);
            return result;
        };
    }

    /**
     * 当前执行器变量表，供 ExpressionEngine 设置/读取变量
     */
    public Map<String, Object> getVariables() {
        return variables;
    }

    public void setVariable(String name, Object value) {
        synchronized (variables) {
            variables.put(name, value);
        }
    }

    public Object getVariable(String name) {
        synchronized (variables) {
            return variables.get(name);
        }
    }

    private void invokeHandler(Object handler, String code, OperatorStack stack, Object[] params) {
        if (handler instanceof InstructionRegister.InstructionHandler) {
            ((InstructionRegister.InstructionHandler) handler).execute(stack, params);
            return;
        }
        if (handler instanceof Method) {
            Method method = (Method) handler;
            try {
                method.setAccessible(true);
                method.invoke(null);
            } catch (Exception e) {
                throw new IllegalArgumentException("指令执行失败: " + code, e);
            }
            return;
        }
        throw new IllegalArgumentException("未知处理器类型: " + handler.getClass());
    }

    private static final class CallHandler implements InstructionRegister.InstructionHandler {
        @Override
        public Object execute(OperatorStack stack, Object[] params) {
            String name = param(params, 0);
            if (!(params != null && params.length > 1 && params[1] instanceof Number)) {
                throw new IllegalArgumentException("CALL 缺少参数个数: " + name);
            }
            int argc = ((Number) params[1]).intValue();
            Object[] args = new Object[argc];
            for (int i = argc - 1; i >= 0; i--) {
                args[i] = stack.pop();
            }
            Object result = callBuiltin(name, args);
            stack.push(result);
            return result;
        }

        private Object callBuiltin(String name, Object[] args) {
            switch (name) {
                case "abs":
                    requireArg(name, args, 1);
                    requireNumber(args[0], name);
                    if (args[0] instanceof Double || args[0] instanceof Float) {
                        return Math.abs(((Number) args[0]).doubleValue());
                    }
                    if (args[0] instanceof Long) {
                        return Math.abs((Long) args[0]);
                    }
                    return Math.abs(((Number) args[0]).intValue());
                case "min":
                    requireArg(name, args, 2);
                    requireNumber(args[0], name);
                    requireNumber(args[1], name);
                    return compareNumbers(args[0], args[1]) <= 0 ? args[0] : args[1];
                case "max":
                    requireArg(name, args, 2);
                    requireNumber(args[0], name);
                    requireNumber(args[1], name);
                    return compareNumbers(args[0], args[1]) >= 0 ? args[0] : args[1];
                case "pow":
                    requireArg(name, args, 2);
                    requireNumber(args[0], name);
                    requireNumber(args[1], name);
                    return Math.pow(((Number) args[0]).doubleValue(), ((Number) args[1]).doubleValue());
                case "sqrt":
                    requireArg(name, args, 1);
                    requireNumber(args[0], name);
                    return Math.sqrt(((Number) args[0]).doubleValue());
                case "floor":
                    requireArg(name, args, 1);
                    requireNumber(args[0], name);
                    return Math.floor(((Number) args[0]).doubleValue());
                case "ceil":
                    requireArg(name, args, 1);
                    requireNumber(args[0], name);
                    return Math.ceil(((Number) args[0]).doubleValue());
                case "round":
                    requireArg(name, args, 1);
                    requireNumber(args[0], name);
                    return Math.round(((Number) args[0]).doubleValue());
                case "length":
                    requireArg(name, args, 1);
                    if (args[0] instanceof CharSequence) {
                        return ((CharSequence) args[0]).length();
                    }
                    throw new IllegalArgumentException("length 需要字符串: " + args[0]);
                case "upper":
                    requireArg(name, args, 1);
                    return String.valueOf(args[0]).toUpperCase();
                case "lower":
                    requireArg(name, args, 1);
                    return String.valueOf(args[0]).toLowerCase();
                default:
                    throw new IllegalArgumentException("未知函数: " + name);
            }
        }

        private static void requireArg(String name, Object[] args, int n) {
            if (args.length != n) {
                throw new IllegalArgumentException(name + " 需要 " + n + " 个参数，实际 " + args.length);
            }
        }

        private static void requireNumber(Object v, String name) {
            if (!(v instanceof Number)) {
                throw new IllegalArgumentException(name + " 需要数字参数: " + v);
            }
        }
    }

    private static String param(Object[] p, int i) {
        if (p == null || i >= p.length || p[i] == null) {
            throw new IllegalArgumentException("指令缺少参数");
        }
        return String.valueOf(p[i]);
    }

    private static Object require(Object v, String op) {
        if (v == null) {
            throw new IllegalArgumentException(op + " 缺少操作数");
        }
        return v;
    }

    private static Object add(Object left, Object right) {
        if (left instanceof CharSequence || right instanceof CharSequence) {
            return String.valueOf(left) + String.valueOf(right);
        }
        return numeric(left, right, '+');
    }

    private static Object compareValues(Object left, Object right, String op) {
        if ("==".equals(op) || "!=".equals(op)) {
            boolean eq;
            if (left instanceof Number && right instanceof Number) {
                eq = compareNumbers(left, right) == 0;
            } else {
                eq = java.util.Objects.equals(left, right)
                        || (left != null && right != null && String.valueOf(left).equals(String.valueOf(right)));
            }
            return "==".equals(op) ? eq : !eq;
        }
        int cmp;
        if (left instanceof Number && right instanceof Number) {
            cmp = compareNumbers(left, right);
        } else {
            cmp = String.valueOf(left).compareTo(String.valueOf(right));
        }
        switch (op) {
            case "<": return cmp < 0;
            case "<=": return cmp <= 0;
            case ">": return cmp > 0;
            default: return cmp >= 0;
        }
    }

    private static int compareNumbers(Object a, Object b) {
        if (a instanceof Double || a instanceof Float || b instanceof Double || b instanceof Float) {
            return Double.compare(((Number) a).doubleValue(), ((Number) b).doubleValue());
        }
        if (a instanceof BigDecimal || b instanceof BigDecimal) {
            return new BigDecimal(String.valueOf(a)).compareTo(new BigDecimal(String.valueOf(b)));
        }
        if (a instanceof Long || b instanceof Long) {
            return Long.compare(((Number) a).longValue(), ((Number) b).longValue());
        }
        return Integer.compare(((Number) a).intValue(), ((Number) b).intValue());
    }

    private static Object numeric(Object left, Object right, char op) {
        if (!(left instanceof Number) || !(right instanceof Number)) {
            if (op == '+' && (left instanceof CharSequence || right instanceof CharSequence)) {
                return String.valueOf(left) + String.valueOf(right);
            }
            throw new IllegalArgumentException("需要数字: " + left + ", " + right);
        }
        boolean floating = left instanceof Double || left instanceof Float || right instanceof Double
                || right instanceof Float || left instanceof BigDecimal || right instanceof BigDecimal;
        if (floating) {
            double l = ((Number) left).doubleValue();
            double r = ((Number) right).doubleValue();
            switch (op) {
                case '+': return l + r;
                case '-': return l - r;
                case '*': return l * r;
                case '/':
                    if (r == 0.0) throw new ArithmeticException("除零");
                    return l / r;
                case '%':
                    if (r == 0.0) throw new ArithmeticException("除零");
                    return l % r;
                default: throw new IllegalArgumentException("未知运算");
            }
        }
        boolean useLong = left instanceof Long || right instanceof Long;
        long l = ((Number) left).longValue();
        long r = ((Number) right).longValue();
        long result;
        switch (op) {
            case '+': result = l + r; break;
            case '-': result = l - r; break;
            case '*': result = l * r; break;
            case '/':
                if (r == 0) throw new ArithmeticException("除零");
                result = l / r;
                break;
            case '%':
                if (r == 0) throw new ArithmeticException("除零");
                result = l % r;
                break;
            default: throw new IllegalArgumentException("未知运算");
        }
        if (useLong || result > Integer.MAX_VALUE || result < Integer.MIN_VALUE) {
            return result;
        }
        return (int) result;
    }

    private static boolean truthy(Object v) {
        if (v == null) return false;
        if (v instanceof Boolean) return (Boolean) v;
        if (v instanceof Number) return ((Number) v).doubleValue() != 0;
        if (v instanceof CharSequence) return ((CharSequence) v).length() > 0;
        return true;
    }
}
