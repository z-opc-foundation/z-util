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
    private final List<LoopContext> loops = new ArrayList<>();

    /** 循环上下文：break 跳到 end；continue 跳到 continueTarget */
    static final class LoopContext {
        int continueTarget = -1;
        final List<Integer> breakJumps = new ArrayList<>();
        final List<Integer> continueJumps = new ArrayList<>();
    }

    ZCompiler() {
        this(new ZChunk());
    }

    ZCompiler(ZChunk chunk) {
        this.chunk = chunk;
    }

    public static ZChunk compile(String source) {
        String src = source == null ? "" : source;
        ASTNode program = parseTree(new ZTokenizer(src).tokenize(), "program", src);
        ZCompiler compiler = new ZCompiler();
        ZHandler.PROGRAM.compile(compiler, program);
        compiler.emitImplicitReturn();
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
        LoopContext ctx = new LoopContext();
        loops.add(ctx);
        return ctx;
    }

    void popLoop() {
        loops.remove(loops.size() - 1);
    }

    LoopContext currentLoop(int line) {
        if (loops.isEmpty()) {
            throw new ZLangException("break/continue 只能在循环内使用", line);
        }
        return loops.get(loops.size() - 1);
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
        ZChunk body = new ZChunk();
        ZCompiler fnCompiler = new ZCompiler(body);
        ZHandler.of(blockNode.getType()).compileBlock(fnCompiler, blockNode);
        fnCompiler.emitImplicitReturn();
        return new ZFunctionProto(name, params, body);
    }

    /** lambda 体为单个表达式：编译后直接 RETURN */
    ZFunctionProto compileLambda(List<String> params, ASTNode bodyExpr) {
        ZChunk body = new ZChunk();
        ZCompiler fnCompiler = new ZCompiler(body);
        fnCompiler.compileExpr(bodyExpr);
        body.emit(ZOpcode.RETURN, -1);
        return new ZFunctionProto("anonymous", params, body);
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
