package com.zifang.util.zlang;

import com.zifang.util.zlang.bytecode.ZChunk;
import com.zifang.util.zlang.vm.ZVm;

import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * ZLang 单表达式：编译缓存 + 表达式求值。
 * <p>
 * 表达式走 ZLang 自身词法/语法/字节码/VM 管线（{@link ZCompiler#compileExpression}），
 * chunk 标记 {@code expressionMode} 启用表达式语义：真除小数、变量缺省为 null、
 * 表达式口径真值与比较、bean 属性/方法访问（受 hostAccess 与反射沙箱约束）。
 * 编译产物不可变可跨线程共享；每次求值创建独立 VM 与作用域，互不串值。
 * 失败不缓存；缓存容量封顶防止长驻进程被海量临时表达式撑爆。
 */
public final class ZExpression {

    /** 求值上下文：变量表 + 可选 root 对象 + 宿主 bean 访问开关。 */
    public static final class Context {
        private final Map<String, Object> vars = new HashMap<>();
        private Object rootObject;
        private boolean hostAccess = true;

        public Context() {
        }

        public Context(Map<String, Object> initial) {
            if (initial != null) {
                vars.putAll(initial);
            }
        }

        public Object get(String name) {
            return vars.get(name);
        }

        public void set(String name, Object value) {
            vars.put(name, value);
        }

        public boolean contains(String name) {
            return vars.containsKey(name);
        }

        public Map<String, Object> asMap() {
            return new HashMap<>(vars);
        }

        public void putAll(Map<String, Object> m) {
            if (m != null) {
                vars.putAll(m);
            }
        }

        public Object getRoot() {
            return rootObject;
        }

        public void setRoot(Object root) {
            this.rootObject = root;
        }

        public void clear() {
            vars.clear();
        }

        public boolean isHostAccess() {
            return hostAccess;
        }

        public void setHostAccess(boolean hostAccess) {
            this.hostAccess = hostAccess;
        }
    }

    private static final int CACHE_LIMIT = 1024;
    private static final ConcurrentHashMap<String, ZExpression> COMPILED = new ConcurrentHashMap<>();

    private final String source;
    private final ZChunk chunk;

    private ZExpression(String source, ZChunk chunk) {
        this.source = source;
        this.chunk = chunk;
    }

    public static ZExpression compile(String expression) {
        if (expression == null) {
            throw new ZLangException("表达式不能为 null");
        }
        ZExpression cached = COMPILED.get(expression);
        if (cached != null) {
            return cached;
        }
        ZChunk chunk = ZCompiler.compileExpression(expression);
        ZExpression compiled = new ZExpression(expression, chunk);
        if (COMPILED.size() < CACHE_LIMIT) {
            COMPILED.putIfAbsent(expression, compiled);
        }
        return compiled;
    }

    public Object evaluate(Context ctx) {
        Context safe = ctx == null ? new Context() : ctx;
        try {
            ZVm vm = new ZVm(safe.asMap());
            vm.setExpressionContext(safe.getRoot(), safe.isHostAccess());
            return vm.run(chunk);
        } catch (ZLangException e) {
            throw e;
        } catch (RuntimeException e) {
            throw new ZLangException("Failed to evaluate expression: " + source, e);
        }
    }

    public String source() {
        return source;
    }
}
