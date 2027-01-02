package com.zifang.util.zlang;

import com.zifang.util.dsl.core.ASTNode;
import com.zifang.util.dsl.g4.G4TreeParser;
import com.zifang.util.zlang.bytecode.ZChunk;
import com.zifang.util.zlang.bytecode.ZFunctionProto;
import com.zifang.util.zlang.bytecode.ZInsn;
import com.zifang.util.zlang.bytecode.ZOpcode;
import com.zifang.util.zlang.token.ZToken;
import com.zifang.util.zlang.token.ZTokenType;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;

/**
 * ZScript 编译上下文：G4 语法树 → {@link ZHandler} 枚举分发生成执行码 → {@link ZChunk}。
 * <p>
 * 管线：ZTokenizer（DynamicLexer + ZlangLexer.g4）→ G4TreeParser（ZlangParser.g4）
 * → ZHandler 逐语法节点发射 ZOpcode → ZOptimizer 多趟优化 → ZVm 执行。
 * 函数体（fnExpr/fnDecl/lambda）先编译成独立 ZFunctionProto 再以 MAKE_CLOSURE 引用；
 * 插值字符串的 {expr} 片段递归走同一套 G4 词法/语法/编译管线。
 */
public final class ZCompiler {

    private static final String PARSER_G4 = "ZlangParser.g4";
    private static volatile String cachedParserG4;
    private static final ThreadLocal<G4TreeParser> PARSER = ThreadLocal.withInitial(ZCompiler::newParser);

    private final ZChunk chunk;
    private String sourceName;
    private final List<LoopContext> loops = new ArrayList<>();
    /** break 作用域栈：循环与 switch 共享 break 目标；continue 只认 loops */
    private final Deque<BreakContext> breakScopes = new ArrayDeque<>();
    /** 当前语句所在的 finally 块（栈顶为最内层）：return/break/continue 退出时内联执行 */
    final Deque<ASTNode> pendingFinals = new ArrayDeque<>();
    /** 编译器生成的临时变量序号（switch 判别值 / 异常暂存） */
    private int tempCounter = 0;
    /** 嵌套函数编译深度：0=程序顶层层（intent/caps/export 只能在此声明），函数体为 1 */
    int functionDepth = 0;
    /** 块嵌套深度：导出声明只允许出现在模块顶层（块内/函数内报错） */
    int blockDepth = 0;
    /** 已登记的显式导出名（编译期查重） */
    final java.util.Set<String> exportedNames = new java.util.LinkedHashSet<>();
    /** 当前嵌套的 for-in 循环数：每个循环在 VM 栈上留下一个迭代器，异常处理器截栈时要保住它们 */
    int iterDepth = 0;

    /** 已被提升为函数契约的 require/ensure 节点（函数体遍历时跳过，避免重复求值） */
    private final java.util.Set<ASTNode> hoistedContracts =
            java.util.Collections.newSetFromMap(new java.util.IdentityHashMap<>());

    /** 当前函数收集到的后置契约（顶层为 null：函数外禁止 require/ensure） */
    List<ASTNode> activeEnsures;

    boolean isHoistedContract(ASTNode node) {
        return hoistedContracts.contains(node);
    }

    void hoistContract(ASTNode node) {
        hoistedContracts.add(node);
    }

    /** 循环上下文：continue 跳到 continueTarget；break 目标共享 BreakContext */
    static final class LoopContext {
        int continueTarget = -1;
        final List<Integer> continueJumps = new ArrayList<>();
        final BreakContext breaks;
        final int finalDepth;

        LoopContext(BreakContext breaks, int finalDepth) {
            this.breaks = breaks;
            this.finalDepth = finalDepth;
        }
    }

    /** break 作用域上下文（循环 / switch）：break 跳到 end；finalDepth 记录进入时的 finally 嵌套深度 */
    static final class BreakContext {
        final List<Integer> breakJumps = new ArrayList<>();
        final int finalDepth;

        BreakContext(int finalDepth) {
            this.finalDepth = finalDepth;
        }
    }

    ZCompiler() {
        this(new ZChunk());
    }

    ZCompiler(ZChunk chunk) {
        this.chunk = chunk;
    }

    public static ZChunk compile(String source) {
        return compile(source, null);
    }

    /** 编译脚本并附带来源脚本名（工程多脚本场景：函数体 chunk 一并继承来源名） */
    public static ZChunk compile(String source, String sourceName) {
        String src = source == null ? "" : source;
        ASTNode program = parseTree(new ZTokenizer(src).tokenize(), "program", src);
        ZCompiler compiler = new ZCompiler();
        compiler.sourceName = sourceName;
        compiler.chunk.sourceName = sourceName;
        ZHandler.PROGRAM.compile(compiler, program);
        compiler.emitImplicitReturn();
        return compiler.chunk;
    }

    /**
     * 编译单个表达式为表达式模式 chunk（{@link ZExpression} 使用）：
     * 解析 expression 规则后直接 emit RETURN，求值语义走表达式口径。
     */
    public static ZChunk compileExpression(String source) {
        String src = source == null ? "" : source;
        ASTNode expr = parseExpression(src);
        ZCompiler compiler = new ZCompiler();
        compiler.chunk.expressionMode = true;
        compiler.compileExpr(expr);
        compiler.emit(ZOpcode.RETURN, expr.getLine());
        return compiler.chunk;
    }

    /** 解析单个表达式（插值片段/表达式求值），不追加隐式返回 */
    static ASTNode parseExpression(String source) {
        ASTNode node = parseTree(new ZTokenizer(source).tokenize(), "expression", source);
        return node.getChildren().isEmpty() ? node : node.getChildren().get(0);
    }

    private static G4TreeParser newParser() {
        G4TreeParser parser = new G4TreeParser();
        parser.loadG4(getParserG4());
        return parser;
    }

    private static String getParserG4() {
        String g4 = cachedParserG4;
        if (g4 != null) {
            return g4;
        }
        synchronized (ZCompiler.class) {
            g4 = cachedParserG4;
            if (g4 == null) {
                try (java.io.InputStream is = ZCompiler.class.getClassLoader().getResourceAsStream(PARSER_G4)) {
                    if (is == null) {
                        throw new ZLangException("G4 语法定义未找到: " + PARSER_G4);
                    }
                    java.io.ByteArrayOutputStream bos = new java.io.ByteArrayOutputStream();
                    byte[] buf = new byte[4096];
                    int n;
                    while ((n = is.read(buf)) != -1) {
                        bos.write(buf, 0, n);
                    }
                    g4 = bos.toString(java.nio.charset.StandardCharsets.UTF_8);
                } catch (java.io.IOException e) {
                    throw new ZLangException("读取 " + PARSER_G4 + " 失败", e);
                }
                cachedParserG4 = g4;
            }
        }
        return g4;
    }

    private static ASTNode parseTree(List<ZToken> tokens, String startRule, String source) {
        G4TreeParser parser = PARSER.get();
        parser.setTokens(tokens);
        try {
            return parser.parse(startRule);
        } catch (RuntimeException e) {
            throw toSyntaxError(tokens, e);
        }
    }

    /** 解析失败 → ZLangException：优先识别「块未闭合」（缺 '}'）语境，次选 G4 最远失败行 */
    private static ZLangException toSyntaxError(List<ZToken> tokens, RuntimeException cause) {
        Deque<ZToken> openBraces = new ArrayDeque<>();
        for (ZToken token : tokens) {
            if (token.type == ZTokenType.LBRACE) {
                openBraces.push(token);
            } else if (token.type == ZTokenType.RBRACE && !openBraces.isEmpty()) {
                openBraces.pop();
            }
        }
        if (!openBraces.isEmpty()) {
            ZToken open = openBraces.peek();
            return new ZLangException("块未闭合：缺 '}'", open.line, cause);
        }
        int line = tokens.isEmpty() ? 1 : tokens.get(tokens.size() - 1).line;
        String message = cause.getMessage() == null ? "语法错误" : cause.getMessage();
        int marker = message.indexOf("failed to match: ");
        if (marker >= 0) {
            message = message.substring(marker + "failed to match: ".length());
        }
        return new ZLangException("语法错误: " + message, line, cause);
    }

    // ---------------------------------------------------------------- 编译辅助

    ZChunk chunk() {
        return chunk;
    }

    int emit(ZOpcode op, int a, int b, int line) {
        return chunk.emit(op, a, b, line);
    }

    int emit(ZOpcode op, int a, int line) {
        return chunk.emit(op, a, 0, line);
    }

    int emit(ZOpcode op, int line) {
        return chunk.emit(op, 0, 0, line);
    }

    int emitConst(Object value, int line) {
        if (value == null) {
            return emit(ZOpcode.NULL, line);
        }
        if (Boolean.TRUE.equals(value)) {
            return emit(ZOpcode.TRUE, line);
        }
        if (Boolean.FALSE.equals(value)) {
            return emit(ZOpcode.FALSE, line);
        }
        return emit(ZOpcode.CONST, chunk.addConst(value), 0, line);
    }

    int emitJump(ZOpcode op, int line) {
        return emit(op, -1, 0, line);
    }

    int here() {
        return chunk.pc();
    }

    void patch(int jumpPc) {
        patch(jumpPc, chunk.pc());
    }

    void patch(int jumpPc, int target) {
        ZInsn insn = chunk.code.get(jumpPc);
        chunk.code.set(jumpPc, insn.withTarget(target));
    }

    LoopContext pushLoop() {
        BreakContext breaks = new BreakContext(pendingFinals.size());
        breakScopes.push(breaks);
        LoopContext ctx = new LoopContext(breaks, pendingFinals.size());
        loops.add(ctx);
        return ctx;
    }

    void popLoop() {
        loops.remove(loops.size() - 1);
        breakScopes.pop();
    }

    LoopContext currentLoop(int line) {
        if (loops.isEmpty()) {
            throw new ZLangException("continue 只能在循环内使用", line);
        }
        return loops.get(loops.size() - 1);
    }

    BreakContext pushBreakScope() {
        BreakContext ctx = new BreakContext(pendingFinals.size());
        breakScopes.push(ctx);
        return ctx;
    }

    void popBreakScope() {
        breakScopes.pop();
    }

    BreakContext currentBreak(int line) {
        if (breakScopes.isEmpty()) {
            throw new ZLangException("break 只能在循环或 switch 内使用", line);
        }
        return breakScopes.peek();
    }

    void pushFinally(ASTNode finallyBlock) {
        pendingFinals.push(finallyBlock);
    }

    void popFinally() {
        pendingFinals.pop();
    }

    /** 内联编译当前待执行的 finally 块（由内向外）；编译期间清空栈避免 return-in-finally 递归 */
    void emitPendingFinals(int count) {
        if (count <= 0 || pendingFinals.isEmpty()) {
            return;
        }
        List<ASTNode> toRun = new ArrayList<>();
        int n = 0;
        for (ASTNode f : pendingFinals) {
            if (n++ >= count) {
                break;
            }
            toRun.add(f);
        }
        Deque<ASTNode> saved = new ArrayDeque<>(pendingFinals);
        pendingFinals.clear();
        try {
            for (ASTNode block : toRun) {
                ZHandler.BLOCK.compileBlock(this, block);
            }
        } finally {
            pendingFinals.clear();
            pendingFinals.addAll(saved);
        }
    }

    void addHandler(int start, int end, int target) {
        chunk.handlers.add(new ZChunk.TryHandler(start, end, target, iterDepth));
    }

    String tempName(String hint) {
        return "__z_" + hint + "_" + (++tempCounter);
    }

    void emitImplicitReturn() {
        if (chunk.code.isEmpty() || chunk.code.get(chunk.code.size() - 1).op != ZOpcode.RETURN_LAST) {
            emit(ZOpcode.RETURN_LAST, -1);
        }
    }

    /** 编译子表达式：单子节点沿规则链下钻，落到 ZHandler 分发 */
    void compileExpr(ASTNode node) {
        if (node == null) {
            return;
        }
        ZHandler.of(node.getType()).compile(this, node);
    }

    /** 编译同块内的函数体：新 ZCompiler 共享 proto 常量池无关，生成独立 chunk */
    ZFunctionProto compileFunction(String name, List<String> params, ASTNode blockNode, int line) {
        List<ASTNode> requires = new ArrayList<>();
        List<ASTNode> ensures = new ArrayList<>();
        collectContracts(blockNode, requires, ensures);
        ZFunctionProto proto = compileFunctionBody(name, params, blockNode, requires, ensures, line);
        return proto;
    }

    /** 契约提升：顶层 require 汇入入口、ensure 汇入所有出口；嵌套函数体由各自 compileFunction 处理 */
    private void collectContracts(ASTNode blockNode, List<ASTNode> requires, List<ASTNode> ensures) {
        if (blockNode == null) {
            return;
        }
        for (ASTNode child : blockNode.getChildren()) {
            if (!"content".equals(child.getType())) {
                continue;
            }
            for (ASTNode stmt : child.getChildren()) {
                if (!"statement".equals(stmt.getType())) {
                    continue;
                }
                ASTNode st = unwrapStatement(stmt);
                String type = st.getType();
                if ("requireStmt".equals(type)) {
                    requires.add(st);
                } else if ("ensureStmt".equals(type)) {
                    ensures.add(st);
                }
            }
        }
    }

    /** 沿 statement 单子节点链下钻到实际语句节点 */
    static ASTNode unwrapStatement(ASTNode stmt) {
        ASTNode cur = stmt;
        while (cur != null && "statement".equals(cur.getType()) && cur.getChildren().size() == 1) {
            cur = cur.getChildren().get(0);
        }
        return cur == null ? stmt : cur;
    }

    private ZFunctionProto compileFunctionBody(String name, List<String> params, ASTNode blockNode,
                                               List<ASTNode> requires, List<ASTNode> ensures, int line) {
        ZChunk body = new ZChunk();
        body.sourceName = sourceName;
        ZCompiler fnCompiler = new ZCompiler(body);
        fnCompiler.sourceName = sourceName;
        fnCompiler.functionDepth = 1;
        fnCompiler.activeEnsures = ensures;
        for (ASTNode req : requires) {
            fnCompiler.hoistContract(req);
        }
        for (ASTNode ens : ensures) {
            fnCompiler.hoistContract(ens);
        }
        // 入口前置契约：先于函数体首条语句求值
        for (ASTNode req : requires) {
            compileAssertion(fnCompiler, req, "requireStmt", 1);
        }
        ZHandler.of(blockNode.getType()).compileBlock(fnCompiler, blockNode);
        // 出口后置契约：所有显式 return 已在 RETURN handler 中注入，此处覆盖隐式返回出口
        for (ASTNode ens : ensures) {
            compileAssertion(fnCompiler, ens, "ensureStmt", 2);
        }
        fnCompiler.emitImplicitReturn();
        List<String> reqTexts = new ArrayList<>();
        for (ASTNode req : requires) {
            reqTexts.add(describeCondition(req));
        }
        List<String> ensTexts = new ArrayList<>();
        for (ASTNode ens : ensures) {
            ensTexts.add(describeCondition(ens));
        }
        return new ZFunctionProto(name, params, body, reqTexts, ensTexts, line);
    }

    /** lambda 体为单个表达式：编译后直接 RETURN */
    ZFunctionProto compileLambda(List<String> params, ASTNode bodyExpr, int line) {
        ZChunk body = new ZChunk();
        body.sourceName = sourceName;
        ZCompiler fnCompiler = new ZCompiler(body);
        fnCompiler.sourceName = sourceName;
        fnCompiler.functionDepth = 1;
        fnCompiler.compileExpr(bodyExpr);
        body.emit(ZOpcode.RETURN, bodyExpr.getLine());
        return new ZFunctionProto("anonymous", params, body,
                null, null, line);
    }

    /**
     * 编译一条契约断言（require/ensure）：条件表达式 → 消息（缺省用默认文案）→ ASSERT 指令。
     * require=1、ensure=2；check 语句由 ZHandler.CHECK 直接编译（kind=0）。
     */
    static void compileAssertion(ZCompiler c, ASTNode assertNode, String nodeType, int kind) {
        List<ASTNode> kids = assertNode.getChildren();
        ASTNode cond = kids.get(1);
        int colon = -1;
        for (int i = 2; i < kids.size(); i++) {
            if ("COLON".equals(kids.get(i).getType())) {
                colon = i;
                break;
            }
        }
        ASTNode msgExpr = colon >= 0 && colon + 1 < kids.size() ? kids.get(colon + 1) : null;
        c.compileExpr(cond);
        if (msgExpr == null) {
            c.emit(ZOpcode.NULL, assertNode.getLine());
        } else {
            c.compileExpr(msgExpr);
        }
        c.emit(ZOpcode.ASSERT, kind, 0, assertNode.getLine());
    }

    /** 契约条件表达式源码文本（写入函数原型元数据 / manifest，供 Agent 回读） */
    static String describeCondition(ASTNode assertNode) {
        List<ASTNode> kids = assertNode.getChildren();
        return kids.size() > 1 ? renderExpr(kids.get(1)) : "";
    }

    /** 轻量 AST 表达式渲染：还原可读源码形态（词元间自动补空格，括号/索引/成员紧贴） */
    static String renderExpr(ASTNode node) {
        if (node == null) {
            return "";
        }
        List<String> tokens = new ArrayList<>();
        collectRenderTokens(node, tokens);
        if (tokens.isEmpty()) {
            return "";
        }
        StringBuilder sb = new StringBuilder(tokens.get(0));
        for (int i = 1; i < tokens.size(); i++) {
            String prev = tokens.get(i - 1);
            String cur = tokens.get(i);
            if (!noSpaceBetween(prev, cur)) {
                sb.append(' ');
            }
            sb.append(cur);
        }
        return sb.toString();
    }

    private static void collectRenderTokens(ASTNode node, List<String> out) {
        if (node == null) {
            return;
        }
        List<ASTNode> kids = node.getChildren();
        if (kids.isEmpty()) {
            String type = node.getType();
            String text = node.getText();
            if (text == null) {
                return;
            }
            if ("DqString".equals(type)) {
                out.add("\"" + text + "\"");
            } else if ("SqString".equals(type)) {
                out.add("'" + text + "'");
            } else {
                out.add(text);
            }
            return;
        }
        for (ASTNode k : kids) {
            collectRenderTokens(k, out);
        }
    }

    private static boolean noSpaceBetween(String prev, String cur) {
        if (")".equals(cur) || "]".equals(cur) || ",".equals(cur) || ".".equals(cur)) {
            return true;
        }
        if ("(".equals(prev) || "[".equals(prev) || ".".equals(prev)) {
            return true;
        }
        return "(".equals(cur) || "[".equals(cur);
    }

    /** 编译表达式片段（插值 {expr}）到当前 chunk */
    void compileInlineExpression(String source) {
        ASTNode expr = parseExpression(source);
        compileExpr(expr);
    }

    ZToken tokenOf(ASTNode node) {
        Object token = node.getToken();
        return token instanceof ZToken ? (ZToken) token : null;
    }
}
