package com.zifang.util.zlang;

import com.zifang.util.dsl.core.ASTNode;
import com.zifang.util.zlang.bytecode.ZChunk;
import com.zifang.util.zlang.bytecode.ZOpcode;
import com.zifang.util.zlang.token.ZToken;
import com.zifang.util.zlang.token.ZTokenType;

import java.util.ArrayList;
import java.util.List;

/**
 * ZScript 语法点处理器枚举：每个 G4 语法规则对应一个枚举常量，
 * 按解析树节点类型分发产出 {@link ZOpcode} 执行码（对应 java 源码→字节码的编译期角色）。
 * <p>
 * 语法层由 ZlangParser.g4 驱动（G4TreeParser），本枚举只负责「语法点 → 执行码」的映射；
 * 新增语法点 = 在 g4 增规则 + 在此增常量，VM 无需改动。
 */
public enum ZHandler {
    // ---------------- 结构与块 ----------------
    PROGRAM {
        @Override
        public void compile(ZCompiler c, ASTNode n) {
            compileChildren(c, n, "content");
        }
    },
    CONTENT {
        @Override
        public void compile(ZCompiler c, ASTNode n) {
            for (ASTNode child : n.getChildren()) {
                if ("statement".equals(child.getType())) {
                    dispatch(c, child);
                }
            }
        }
    },
    STATEMENT {
        @Override
        public void compile(ZCompiler c, ASTNode n) {
            compileSingle(c, n);
        }
    },
    BLOCK {
        @Override
        public void compileBlock(ZCompiler c, ASTNode n) {
            c.blockDepth++;
            try {
                for (ASTNode child : n.getChildren()) {
                    if ("content".equals(child.getType())) {
                        dispatch(c, child);
                    }
                }
            } finally {
                c.blockDepth--;
            }
        }

        @Override
        public void compile(ZCompiler c, ASTNode n) {
            compileBlock(c, n);
        }
    },

    // ---------------- 语句 ----------------
    IF {
        @Override
        public void compile(ZCompiler c, ASTNode n) {
            List<ASTNode> kids = n.getChildren();
            ASTNode condition = exprOf(kids.get(1));
            ASTNode thenBlock = kids.get(2);
            List<Integer> endJumps = new ArrayList<>();
            c.compileExpr(condition);
            int falseJump = c.emitJump(ZOpcode.JUMP_IF_FALSE, n.getLine());
            c.compileExpr(thenBlock);
            endJumps.add(c.emitJump(ZOpcode.JUMP, n.getLine()));
            c.patch(falseJump);
            int i = 3;
            while (i < kids.size() && "elifClause".equals(kids.get(i).getType())) {
                ASTNode elif = kids.get(i++);
                List<ASTNode> ek = elif.getChildren();
                int idx = 0;
                while (idx < ek.size() && isLineTerminator(ek.get(idx))) {
                    idx++;
                }
                // KW_ELIF | KW_ELSE KW_IF
                while (idx < ek.size() && isKeyword(ek.get(idx))) {
                    idx++;
                }
                ASTNode cond = exprOf(ek.get(idx++));
                ASTNode block = ek.get(idx);
                c.compileExpr(cond);
                int nextJump = c.emitJump(ZOpcode.JUMP_IF_FALSE, cond.getLine());
                c.compileExpr(block);
                endJumps.add(c.emitJump(ZOpcode.JUMP, elif.getLine()));
                c.patch(nextJump);
            }
            if (i < kids.size() && "elseClause".equals(kids.get(i).getType())) {
                ASTNode elseNode = kids.get(i);
                ASTNode block = elseNode.getChildren().get(elseNode.getChildren().size() - 1);
                c.compileExpr(block);
            }
            for (int jump : endJumps) {
                c.patch(jump);
            }
        }
    },
    WHILE {
        @Override
        public void compile(ZCompiler c, ASTNode n) {
            List<ASTNode> kids = n.getChildren();
            ASTNode cond = exprOf(kids.get(1));
            ASTNode body = kids.get(2);
            int start = c.here();
            ZCompiler.LoopContext loop = c.pushLoop();
            loop.continueTarget = start;
            c.compileExpr(cond);
            int exitJump = c.emitJump(ZOpcode.JUMP_IF_FALSE, cond.getLine());
            c.compileExpr(body);
            c.emit(ZOpcode.JUMP, start, n.getLine());
            int end = c.here();
            c.patch(exitJump, end);
            patchLoop(c, loop, end);
            c.popLoop();
        }
    },
    FOR {
        @Override
        public void compile(ZCompiler c, ASTNode n) {
            List<ASTNode> kids = n.getChildren();
            String varName = null;
            ASTNode iterable = null;
            ASTNode body = null;
            for (int i = 0; i < kids.size(); i++) {
                ASTNode k = kids.get(i);
                if (isIdent(k.getType())) {
                    varName = identText(k);
                    // KW_IN, expression, [RPAREN], block
                    iterable = kids.get(i + 2);
                    body = kids.get(kids.size() - 1);
                    break;
                }
            }
            c.compileExpr(iterable);
            c.emit(ZOpcode.ITER_NEW, iterable.getLine());
            int loopStart = c.here();
            ZCompiler.LoopContext loop = c.pushLoop();
            loop.continueTarget = loopStart;
            int next = c.emit(ZOpcode.ITER_NEXT, -1, n.getLine());
            c.emit(ZOpcode.DEFINE, c.chunk().addName(varName), n.getLine());
            c.iterDepth++;
            c.compileExpr(body);
            c.iterDepth--;
            c.emit(ZOpcode.JUMP, loopStart, n.getLine());
            int end = c.here();
            c.patch(next, end);
            patchLoop(c, loop, end);
            c.popLoop();
        }
    },
    FN_DECL {
        @Override
        public void compile(ZCompiler c, ASTNode n) {
            compileFunctionDecl(c, n);
        }
    },
    RETURN {
        @Override
        public void compile(ZCompiler c, ASTNode n) {
            List<ASTNode> kids = n.getChildren();
            ASTNode value = null;
            for (int i = 1; i < kids.size(); i++) {
                value = kids.get(i);
            }
            if (value == null) {
                c.emit(ZOpcode.NULL, n.getLine());
            } else {
                c.compileExpr(value);
            }
            // finally 语义：return 退出前按由内向外内联执行所有待执行 finally（返回值留在栈底）
            c.emitPendingFinals(c.pendingFinals.size());
            // 后置契约覆盖所有显式 return 出口：返回值留在栈上，ASSERT 只消耗自身的 cond/msg
            if (c.activeEnsures != null) {
                for (ASTNode ens : c.activeEnsures) {
                    ZCompiler.compileAssertion(c, ens, "ensureStmt", 2);
                }
            }
            c.emit(ZOpcode.RETURN, n.getLine());
        }
    },
    BREAK {
        @Override
        public void compile(ZCompiler c, ASTNode n) {
            ZCompiler.BreakContext ctx = c.currentBreak(n.getLine());
            c.emitPendingFinals(c.pendingFinals.size() - ctx.finalDepth);
            ctx.breakJumps.add(c.emitJump(ZOpcode.JUMP, n.getLine()));
        }
    },
    CONTINUE {
        @Override
        public void compile(ZCompiler c, ASTNode n) {
            ZCompiler.LoopContext loop = c.currentLoop(n.getLine());
            c.emitPendingFinals(c.pendingFinals.size() - loop.finalDepth);
            if (loop.continueTarget >= 0) {
                loop.continueJumps.add(c.emit(ZOpcode.JUMP, loop.continueTarget, n.getLine()));
            } else {
                loop.continueJumps.add(c.emitJump(ZOpcode.JUMP, n.getLine()));
            }
        }
    },

    // ---------------- AI-friendly 契约 / 能力 / 意图 ----------------
    CHECK {
        @Override
        public void compile(ZCompiler c, ASTNode n) {
            ZCompiler.compileAssertion(c, n, "checkStmt", 0);
        }
    },
    REQUIRE {
        @Override
        public void compile(ZCompiler c, ASTNode n) {
            if (c.isHoistedContract(n)) {
                return;
            }
            if (c.functionDepth == 0) {
                throw ZLangException.of("E_CONTRACT", "require 只能在函数内使用", n.getLine());
            }
            throw ZLangException.of("E_CONTRACT", "require 只能放在函数体顶层语句中", n.getLine());
        }
    },
    ENSURE {
        @Override
        public void compile(ZCompiler c, ASTNode n) {
            if (c.isHoistedContract(n)) {
                return;
            }
            if (c.functionDepth == 0) {
                throw ZLangException.of("E_CONTRACT", "ensure 只能在函数内使用", n.getLine());
            }
            throw ZLangException.of("E_CONTRACT", "ensure 只能放在函数体顶层语句中", n.getLine());
        }
    },
    CAPS {
        @Override
        public void compile(ZCompiler c, ASTNode n) {
            if (c.functionDepth > 0) {
                throw ZLangException.of("E_CAPS", "caps 只能在程序顶层声明", n.getLine());
            }
            if (c.chunk().capabilities != null) {
                throw ZLangException.of("E_CAPS", "caps 只能声明一次", n.getLine());
            }
            java.util.Set<String> declared = new java.util.LinkedHashSet<>();
            for (ASTNode child : n.getChildren()) {
                if (!isIdent(child.getType())) {
                    continue;
                }
                String cap = identText(child);
                if (!ZCapabilities.KNOWN.contains(cap)) {
                    throw ZLangException.of("E_CAPS",
                            "未知能力: " + cap + "（支持 " + String.join(" / ", ZCapabilities.KNOWN) + "）",
                            child.getLine());
                }
                if (!declared.add(cap)) {
                    throw ZLangException.of("E_CAPS", "能力重复声明: " + cap, child.getLine());
                }
            }
            c.chunk().capabilities = declared;
            c.chunk().capabilitiesLine = n.getLine();
        }
    },
    INTENT {
        @Override
        public void compile(ZCompiler c, ASTNode n) {
            if (c.functionDepth > 0) {
                throw ZLangException.of("E_INTENT", "intent 只能在程序顶层声明", n.getLine());
            }
            if (c.chunk().intent != null) {
                throw ZLangException.of("E_INTENT", "intent 只能声明一次", n.getLine());
            }
            List<ASTNode> kids = n.getChildren();
            ASTNode stringNode = kids.size() > 1 ? kids.get(1) : null;
            ZToken token = stringNode == null ? null : c.tokenOf(stringNode);
            if (token != null && token.type == ZTokenType.INTERP_STRING) {
                throw ZLangException.of("E_INTENT", "intent 不支持插值字符串，请用静态文案", n.getLine());
            }
            String text = token != null && token.value != null ? String.valueOf(token.value)
                    : stringNode == null ? "" : stringNode.getText();
            c.chunk().intent = text;
        }
    },
    // ---------------- 脚本执行：异常 / 多分支 / 模块 ----------------
    TRY {
        @Override
        public void compile(ZCompiler c, ASTNode n) {
            int line = n.getLine();
            ASTNode tryBlock = null;
            ASTNode catchClause = null;
            ASTNode finallyClause = null;
            for (ASTNode k : n.getChildren()) {
                switch (k.getType()) {
                    case "block":
                        if (tryBlock == null) {
                            tryBlock = k;
                        }
                        break;
                    case "catchClause":
                        catchClause = k;
                        break;
                    case "finallyClause":
                        finallyClause = k;
                        break;
                    default:
                        break;
                }
            }
            ASTNode catchBlock = null;
            String catchVar = null;
            if (catchClause != null) {
                for (ASTNode k : catchClause.getChildren()) {
                    if (isIdent(k.getType())) {
                        catchVar = identText(k);
                    } else if ("block".equals(k.getType())) {
                        catchBlock = k;
                    }
                }
            }
            ASTNode finallyBlock = null;
            if (finallyClause != null) {
                for (ASTNode k : finallyClause.getChildren()) {
                    if ("block".equals(k.getType())) {
                        finallyBlock = k;
                    }
                }
            }
            if (catchBlock == null && finallyBlock == null) {
                throw ZLangException.of("E_SYNTAX", "try 至少需要 catch 或 finally 子句", line);
            }
            int tryStart = c.here();
            if (finallyBlock != null) {
                c.pushFinally(finallyBlock);
            }
            c.compileExpr(tryBlock);
            int tryEnd = c.here();
            if (catchBlock != null) {
                int jumpOverCatch = c.emitJump(ZOpcode.JUMP, line);
                int catchTarget = c.here();
                c.addHandler(tryStart, tryEnd, catchTarget);
                if (catchVar != null) {
                    c.emit(ZOpcode.DEFINE, c.chunk().addName(catchVar), line);
                } else {
                    c.emit(ZOpcode.POP, line);
                }
                c.compileExpr(catchBlock);
                int catchEnd = c.here();
                if (finallyBlock != null) {
                    c.popFinally();
                    // try 正常结束与 catch 正常结束都落到 finally 正常段
                    c.patch(jumpOverCatch);
                    c.compileExpr(finallyBlock);
                    int jumpAfterFinally = c.emitJump(ZOpcode.JUMP, line);
                    // try 或 catch 内再抛异常：先跑 finally 再把原异常重新抛出
                    int finallyOnException = c.here();
                    c.addHandler(tryStart, catchEnd, finallyOnException);
                    String exName = c.tempName("ex");
                    int exIdx = c.chunk().addName(exName);
                    c.emit(ZOpcode.DEFINE, exIdx, line);
                    c.compileExpr(finallyBlock);
                    c.emit(ZOpcode.LOAD, exIdx, line);
                    c.emit(ZOpcode.THROW, line);
                    c.patch(jumpAfterFinally);
                } else {
                    c.patch(jumpOverCatch);
                }
            } else {
                // try/finally：无 catch
                c.popFinally();
                int jumpOverHandler = c.emitJump(ZOpcode.JUMP, line);
                int handlerTarget = c.here();
                c.addHandler(tryStart, tryEnd, handlerTarget);
                String exName = c.tempName("ex");
                int exIdx = c.chunk().addName(exName);
                c.emit(ZOpcode.DEFINE, exIdx, line);
                c.compileExpr(finallyBlock);
                c.emit(ZOpcode.LOAD, exIdx, line);
                c.emit(ZOpcode.THROW, line);
                c.patch(jumpOverHandler);
                c.compileExpr(finallyBlock);
            }
        }
    },
    THROW {
        @Override
        public void compile(ZCompiler c, ASTNode n) {
            List<ASTNode> kids = n.getChildren();
            ASTNode value = kids.size() > 1 ? kids.get(1) : null;
            if (value == null) {
                c.emit(ZOpcode.NULL, n.getLine());
            } else {
                c.compileExpr(value);
            }
            c.emit(ZOpcode.THROW, n.getLine());
        }
    },
    SWITCH {
        @Override
        public void compile(ZCompiler c, ASTNode n) {
            List<ASTNode> kids = n.getChildren();
            ASTNode discriminant = null;
            ASTNode content = null;
            for (ASTNode k : kids) {
                if ("switchContent".equals(k.getType())) {
                    content = k;
                } else if (discriminant == null && !isLineTerminator(k) && !"LBRACE".equals(k.getType())
                        && !"RBRACE".equals(k.getType()) && !isKeyword(k)) {
                    discriminant = k;
                }
            }
            // 拆成 case 子句：switchLabel 开新子句，后续 statement 归入当前子句
            List<ASTNode> caseLabels = new ArrayList<>();
            List<List<ASTNode>> caseBodies = new ArrayList<>();
            ASTNode defaultLabel = null;
            int defaultIndex = -1;
            if (content != null) {
                for (ASTNode child : content.getChildren()) {
                    String type = child.getType();
                    if (isLineTerminator(child)) {
                        continue;
                    }
                    if ("switchLabel".equals(type)) {
                        List<ASTNode> lk = child.getChildren();
                        boolean isDefault = lk.size() > 0 && "KW_DEFAULT".equals(lk.get(0).getType());
                        ASTNode expr = null;
                        for (int i = 1; i < lk.size(); i++) {
                            if (!"COLON".equals(lk.get(i).getType()) && !isLineTerminator(lk.get(i))) {
                                expr = lk.get(i);
                                break;
                            }
                        }
                        if (isDefault) {
                            defaultLabel = child;
                            defaultIndex = caseLabels.size();
                            caseLabels.add(null);
                            caseBodies.add(new ArrayList<>());
                        } else {
                            caseLabels.add(expr);
                            caseBodies.add(new ArrayList<>());
                        }
                        continue;
                    }
                    if ("statement".equals(type)) {
                        if (caseBodies.isEmpty()) {
                            throw ZLangException.of("E_SYNTAX", "switch 内语句必须位于 case/default 之后", child.getLine());
                        }
                        caseBodies.get(caseBodies.size() - 1).add(child);
                    }
                }
            }
            String tempName = c.tempName("switch");
            int tempIdx = c.chunk().addName(tempName);
            if (discriminant == null) {
                c.emit(ZOpcode.NULL, n.getLine());
            } else {
                c.compileExpr(discriminant);
            }
            c.emit(ZOpcode.STORE, tempIdx, n.getLine());
            List<Integer> caseJumps = new ArrayList<>();
            for (ASTNode label : caseLabels) {
                if (label == null) {
                    caseJumps.add(-1);
                    continue;
                }
                c.emit(ZOpcode.LOAD, tempIdx, label.getLine());
                c.compileExpr(label);
                c.emit(ZOpcode.EQ, label.getLine());
                caseJumps.add(c.emitJump(ZOpcode.JUMP_IF_TRUE, label.getLine()));
            }
            int defaultOrEndJump = c.emitJump(ZOpcode.JUMP, n.getLine());
            ZCompiler.BreakContext breaks = c.pushBreakScope();
            int defaultBodyPc = -1;
            for (int i = 0; i < caseBodies.size(); i++) {
                int bodyStart = c.here();
                if (i == defaultIndex) {
                    defaultBodyPc = bodyStart;
                } else {
                    c.patch(caseJumps.get(i), bodyStart);
                }
                c.blockDepth++;
                try {
                    for (ASTNode stmt : caseBodies.get(i)) {
                        ZHandler.dispatch(c, stmt);
                    }
                } finally {
                    c.blockDepth--;
                }
            }
            int end = c.here();
            c.patch(defaultOrEndJump, defaultBodyPc >= 0 ? defaultBodyPc : end);
            for (int jump : breaks.breakJumps) {
                c.patch(jump, end);
            }
            c.popBreakScope();
        }
    },
    IMPORT {
        @Override
        public void compile(ZCompiler c, ASTNode n) {
            List<ASTNode> kids = n.getChildren();
            boolean named = false;
            for (ASTNode k : kids) {
                String t = k.getType();
                if ("LBRACE".equals(t) || "importSpec".equals(t) || "KW_FROM".equals(t)) {
                    named = true;
                    break;
                }
            }
            if (named) {
                String moduleName = null;
                boolean seenFrom = false;
                List<List<String>> specs = new ArrayList<>();
                java.util.Set<String> locals = new java.util.LinkedHashSet<>();
                for (ASTNode k : kids) {
                    String t = k.getType();
                    if ("KW_FROM".equals(t)) {
                        seenFrom = true;
                    } else if (seenFrom && isIdent(t)) {
                        moduleName = identText(k);
                    } else if ("importSpec".equals(t)) {
                        String[] pair = parseNameSpec(k);
                        if (!locals.add(pair[1])) {
                            throw ZLangException.of("E_SYNTAX", "导入绑定名重复: " + pair[1], k.getLine());
                        }
                        specs.add(List.of(pair[0], pair[1]));
                    }
                }
                if (moduleName == null) {
                    throw ZLangException.of("E_SYNTAX", "import { ... } from 缺少模块名", n.getLine());
                }
                int modConst = c.chunk().addConst(moduleName);
                int specConst = c.chunk().addConst(specs);
                c.emit(ZOpcode.IMPORT_NAMED, modConst, specConst, n.getLine());
                return;
            }
            String moduleName = null;
            String alias = null;
            boolean seenAs = false;
            for (ASTNode k : kids) {
                if ("KW_AS".equals(k.getType())) {
                    seenAs = true;
                } else if (isIdent(k.getType())) {
                    if (moduleName == null) {
                        moduleName = identText(k);
                        alias = moduleName;
                    } else if (seenAs) {
                        alias = identText(k);
                    }
                }
            }
            if (moduleName == null) {
                throw ZLangException.of("E_SYNTAX", "import 缺少模块名", n.getLine());
            }
            int modConst = c.chunk().addConst(moduleName);
            int aliasIdx = c.chunk().addName(alias);
            c.emit(ZOpcode.IMPORT, modConst, aliasIdx, n.getLine());
        }
    },
    EXPORT {
        @Override
        public void compile(ZCompiler c, ASTNode n) {
            if (c.functionDepth > 0 || c.blockDepth > 0) {
                throw ZLangException.of("E_SYNTAX", "export 只能出现在模块顶层", n.getLine());
            }
            List<ASTNode> kids = n.getChildren();
            boolean hasFn = false;
            boolean hasLbrace = false;
            boolean hasStar = false;
            String fromModule = null;
            boolean seenFrom = false;
            for (ASTNode k : kids) {
                String t = k.getType();
                if ("KW_FN".equals(t)) {
                    hasFn = true;
                } else if ("LBRACE".equals(t)) {
                    hasLbrace = true;
                } else if ("STAR".equals(t)) {
                    hasStar = true;
                } else if ("KW_FROM".equals(t)) {
                    seenFrom = true;
                } else if (seenFrom && isIdent(t)) {
                    fromModule = identText(k);
                }
            }
            int line = n.getLine();
            c.chunk().explicitExports = true;
            if (hasFn) {
                String name = compileFunctionDecl(c, n);
                registerExport(c, ZChunk.ZExport.local(name, line), line);
                return;
            }
            if (hasStar) {
                if (fromModule == null) {
                    throw ZLangException.of("E_SYNTAX", "export * from 缺少模块名", line);
                }
                String namespace = null;
                boolean seenAs = false;
                for (ASTNode k : kids) {
                    String t = k.getType();
                    if ("KW_AS".equals(t)) {
                        seenAs = true;
                    } else if (seenAs && isIdent(t)) {
                        namespace = identText(k);
                        break;
                    }
                }
                if (namespace != null) {
                    registerExport(c, ZChunk.ZExport.namespace(namespace, fromModule, line), line);
                } else {
                    registerExport(c, ZChunk.ZExport.star(fromModule, line), line);
                }
                return;
            }
            if (hasLbrace) {
                List<ASTNode> specs = new ArrayList<>();
                for (ASTNode k : kids) {
                    if ("exportSpec".equals(k.getType())) {
                        specs.add(k);
                    }
                }
                for (ASTNode specNode : specs) {
                    String[] pair = parseNameSpec(specNode);
                    int specLine = specNode.getLine();
                    ZChunk.ZExport spec = fromModule != null
                            ? ZChunk.ZExport.reexport(fromModule, pair[0], pair[1], specLine)
                            : ZChunk.ZExport.localAs(pair[0], pair[1], specLine);
                    registerExport(c, spec, specLine);
                }
                return;
            }
            String varName = null;
            ASTNode value = null;
            boolean seenAssign = false;
            for (ASTNode k : kids) {
                String t = k.getType();
                if ("KW_EXPORT".equals(t)) {
                    continue;
                }
                if (isIdent(t) && !seenAssign && varName == null) {
                    varName = identText(k);
                } else if ("ASSIGN".equals(t)) {
                    seenAssign = true;
                } else if (seenAssign && value == null) {
                    value = k;
                }
            }
            if (varName == null || value == null) {
                throw ZLangException.of("E_SYNTAX", "export 声明语法不正确", line);
            }
            c.compileExpr(value);
            c.emit(ZOpcode.DEFINE, c.chunk().addName(varName), line);
            registerExport(c, ZChunk.ZExport.local(varName, line), line);
        }
    },
    ASSIGNMENT {
        @Override
        public void compile(ZCompiler c, ASTNode n) {
            List<ASTNode> kids = n.getChildren();
            ASTNode target = kids.get(0);
            ASTNode opNode = kids.get(1);
            ASTNode value = exprOf(kids.get(2));
            ZOpcode arith = compoundOpcode(opNode);
            compileAssign(c, target, value, arith, n.getLine());
        }
    },
    EXPR_STMT {
        @Override
        public void compile(ZCompiler c, ASTNode n) {
            c.compileExpr(exprOf(n.getChildren().get(0)));
            c.emit(ZOpcode.SET_LAST, n.getLine());
        }
    },

    // ---------------- 表达式：lambda / 三目 / 逻辑 ----------------
    LAMBDA {
        @Override
        public void compile(ZCompiler c, ASTNode n) {
            List<ASTNode> kids = n.getChildren();
            List<String> params;
            ASTNode bodyExpr;
            if (isIdent(kids.get(0).getType())) {
                params = List.of(identText(kids.get(0)));
                bodyExpr = kids.get(2);
            } else {
                params = parseParams(kids.get(0));
                bodyExpr = kids.get(2);
            }
            var proto = c.compileLambda(params, bodyExpr, n.getLine());
            c.emit(ZOpcode.MAKE_CLOSURE, c.chunk().addConst(proto), n.getLine());
        }
    },
    TERNARY {
        @Override
        public void compile(ZCompiler c, ASTNode n) {
            List<ASTNode> kids = n.getChildren();
            ASTNode first = kids.get(0);
            if (kids.size() == 1) {
                c.compileExpr(first);
                return;
            }
            c.compileExpr(first);
            String marker = kids.get(1).getType();
            if ("ELVIS".equals(marker)) {
                ASTNode elseExpr = kids.get(2);
                c.emit(ZOpcode.DUP, n.getLine());
                int jump = c.emitJump(ZOpcode.JUMP_IF_TRUE, n.getLine());
                c.emit(ZOpcode.POP, n.getLine());
                c.compileExpr(elseExpr);
                c.patch(jump);
                return;
            }
            // QUESTION expression COLON ternary
            ASTNode thenExpr = kids.get(2);
            ASTNode elseExpr = kids.get(4);
            int falseJump = c.emitJump(ZOpcode.JUMP_IF_FALSE, n.getLine());
            c.compileExpr(thenExpr);
            int endJump = c.emitJump(ZOpcode.JUMP, n.getLine());
            c.patch(falseJump);
            c.compileExpr(elseExpr);
            c.patch(endJump);
        }
    },
    COALESCE {
        @Override
        public void compile(ZCompiler c, ASTNode n) {
            List<ASTNode> kids = n.getChildren();
            c.compileExpr(kids.get(0));
            for (int i = 1; i + 1 < kids.size(); i += 2) {
                ASTNode right = kids.get(i + 1);
                c.emit(ZOpcode.DUP, n.getLine());
                int jump = c.emitJump(ZOpcode.JUMP_IF_NOT_NULL, n.getLine());
                c.emit(ZOpcode.POP, n.getLine());
                c.compileExpr(right);
                c.patch(jump);
            }
        }
    },
    LOGICAL_OR {
        @Override
        public void compile(ZCompiler c, ASTNode n) {
            List<ASTNode> kids = n.getChildren();
            c.compileExpr(kids.get(0));
            for (int i = 1; i + 1 < kids.size(); i += 2) {
                c.emit(ZOpcode.DUP, n.getLine());
                int jump = c.emitJump(ZOpcode.JUMP_IF_TRUE, n.getLine());
                c.emit(ZOpcode.POP, n.getLine());
                c.compileExpr(kids.get(i + 1));
                c.patch(jump);
            }
        }
    },
    LOGICAL_AND {
        @Override
        public void compile(ZCompiler c, ASTNode n) {
            List<ASTNode> kids = n.getChildren();
            c.compileExpr(kids.get(0));
            for (int i = 1; i + 1 < kids.size(); i += 2) {
                c.emit(ZOpcode.DUP, n.getLine());
                int jump = c.emitJump(ZOpcode.JUMP_IF_FALSE, n.getLine());
                c.emit(ZOpcode.POP, n.getLine());
                c.compileExpr(kids.get(i + 1));
                c.patch(jump);
            }
        }
    },
    EQUALITY {
        @Override
        public void compile(ZCompiler c, ASTNode n) {
            compileBinaryChain(c, n, "EQ", "NEQ");
        }
    },
    COMPARISON {
        @Override
        public void compile(ZCompiler c, ASTNode n) {
            compileBinaryChain(c, n, "LT", "GT", "LTE", "GTE", "KW_IN");
        }
    },
    RANGE {
        @Override
        public void compile(ZCompiler c, ASTNode n) {
            List<ASTNode> kids = n.getChildren();
            if (kids.size() == 1) {
                c.compileExpr(kids.get(0));
                return;
            }
            c.compileExpr(kids.get(0));
            c.compileExpr(kids.get(2));
            c.emit(ZOpcode.MAKE_RANGE, n.getLine());
        }
    },
    ADDITIVE {
        @Override
        public void compile(ZCompiler c, ASTNode n) {
            compileBinaryChain(c, n, "PLUS", "MINUS");
        }
    },
    MULTIPLICATIVE {
        @Override
        public void compile(ZCompiler c, ASTNode n) {
            compileBinaryChain(c, n, "STAR", "SLASH", "PERCENT");
        }
    },
    UNARY {
        @Override
        public void compile(ZCompiler c, ASTNode n) {
            List<ASTNode> kids = n.getChildren();
            if (kids.size() == 1) {
                c.compileExpr(kids.get(0));
                return;
            }
            String op = kids.get(0).getType();
            c.compileExpr(kids.get(1));
            if ("MINUS".equals(op)) {
                c.emit(ZOpcode.NEG, n.getLine());
            } else {
                c.emit(ZOpcode.NOT, n.getLine());
            }
        }
    },
    POWER {
        @Override
        public void compile(ZCompiler c, ASTNode n) {
            List<ASTNode> kids = n.getChildren();
            if (kids.size() == 3) {
                c.compileExpr(kids.get(0));
                c.compileExpr(kids.get(2));
                c.emit(ZOpcode.POW, n.getLine());
            } else {
                c.compileExpr(kids.get(0));
            }
        }
    },

    // ---------------- 后缀链 / 主表达式 ----------------
    EXPRESSION {
        @Override
        public void compile(ZCompiler c, ASTNode n) {
            compileSingle(c, n);
        }
    },
    POSTFIX {
        @Override
        public void compile(ZCompiler c, ASTNode n) {
            List<ASTNode> kids = n.getChildren();
            ASTNode primaryNode = kids.get(0);
            int suffixCount = kids.size() - 1;
            if (suffixCount == 0) {
                c.compileExpr(primaryNode);
                return;
            }
            // 具名调用 f(args)：首个后缀为调用且 primary 是裸标识符 → CALL_NAMED（变量优先、内置兜底），
            // 后面还有后缀（如 shape(...)[0].v）时继续正常串链
            ASTNode firstSuffix = kids.get(1);
            String bareName = bareIdent(primaryNode);
            if (bareName != null && isCallSuffix(firstSuffix)) {
                List<ASTNode> args = argNodes(firstSuffix);
                for (ASTNode arg : args) {
                    c.compileExpr(arg);
                }
                c.emit(ZOpcode.CALL_NAMED, c.chunk().addName(bareName), args.size(), firstSuffix.getLine());
                for (int i = 2; i <= suffixCount; i++) {
                    compileSuffix(c, kids.get(i));
                }
                return;
            }
            c.compileExpr(primaryNode);
            for (int i = 1; i <= suffixCount; i++) {
                compileSuffix(c, kids.get(i));
            }
        }
    },
    POSTFIX_SUFFIX {
        @Override
        public void compile(ZCompiler c, ASTNode n) {
            compileSuffix(c, n);
        }
    },
    PRIMARY {
        @Override
        public void compile(ZCompiler c, ASTNode n) {
            List<ASTNode> kids = n.getChildren();
            ASTNode first = kids.get(0);
            String type = first.getType();
            ZToken token = c.tokenOf(first);
            switch (type) {
                case "INT": {
                    String text = token != null && token.value instanceof String ? (String) token.value : first.getText();
                    Object value;
                    try {
                        value = Integer.parseInt(text);
                    } catch (NumberFormatException e) {
                        try {
                            value = Long.parseLong(text);
                        } catch (NumberFormatException ex) {
                            throw ZLangException.of("E_SYNTAX", "整数字面量超出范围: " + text, first.getLine());
                        }
                    }
                    c.emitConst(value, first.getLine());
                    return;
                }
                case "DOUBLE":
                    c.emitConst(token != null ? token.value : Double.valueOf(first.getText()), first.getLine());
                    return;
                case "DqString":
                case "SqString":
                    if (token != null && token.type == ZTokenType.INTERP_STRING) {
                        compileInterp(c, token, first.getLine());
                    } else {
                        c.emitConst(token != null ? token.value : first.getText(), first.getLine());
                    }
                    return;
                case "KW_TRUE":
                    c.emit(ZOpcode.TRUE, first.getLine());
                    return;
                case "KW_FALSE":
                    c.emit(ZOpcode.FALSE, first.getLine());
                    return;
                case "KW_NULL":
                    c.emit(ZOpcode.NULL, first.getLine());
                    return;
                case "IDENT":
                    c.emit(ZOpcode.LOAD, c.chunk().addName(first.getText()), first.getLine());
                    return;
                case "ident":
                    c.emit(ZOpcode.LOAD, c.chunk().addName(identText(first)), first.getLine());
                    return;
                case "sqlStmt":
                    compileSql(c, first);
                    return;
                case "LPAREN":
                    c.compileExpr(kids.get(1));
                    return;
                default:
                    c.compileExpr(first);
            }
        }
    },
    LIST {
        @Override
        public void compile(ZCompiler c, ASTNode n) {
            int count = 0;
            for (ASTNode child : n.getChildren()) {
                String type = child.getType();
                if (isDelimiter(child)) {
                    continue;
                }
                c.compileExpr(child);
                count++;
            }
            c.emit(ZOpcode.MAKE_LIST, count, n.getLine());
        }
    },
    MAP {
        @Override
        public void compile(ZCompiler c, ASTNode n) {
            int entries = 0;
            for (ASTNode child : n.getChildren()) {
                if ("mapEntry".equals(child.getType())) {
                    c.compileExpr(child);
                    entries++;
                }
            }
            c.emit(ZOpcode.MAKE_MAP, entries, n.getLine());
        }
    },
    MAP_ENTRY {
        @Override
        public void compile(ZCompiler c, ASTNode n) {
            List<ASTNode> kids = n.getChildren();
            int colon = -1;
            for (int i = 0; i < kids.size(); i++) {
                if ("COLON".equals(kids.get(i).getType())) {
                    colon = i;
                    break;
                }
            }
            ASTNode key = kids.get(0);
            // 裸标识符键 host: ... 等价字符串键 "host"；引号字符串键直接按字符串字面量产出
            if (colon == 1 && isIdent(key.getType())) {
                c.emitConst(identText(key), key.getLine());
            } else if (colon == 1 && ("DqString".equals(key.getType()) || "SqString".equals(key.getType()))) {
                ZToken token = c.tokenOf(key);
                if (token != null && token.type == ZTokenType.INTERP_STRING) {
                    compileInterp(c, token, key.getLine());
                } else {
                    c.emitConst(token != null ? token.value : key.getText(), key.getLine());
                }
            } else {
                c.compileExpr(key);
            }
            for (int i = colon + 1; i < kids.size(); i++) {
                c.compileExpr(kids.get(i));
            }
        }
    },
    FN_EXPR {
        @Override
        public void compile(ZCompiler c, ASTNode n) {
            List<ASTNode> kids = n.getChildren();
            ASTNode paramList = null;
            ASTNode block = null;
            for (ASTNode k : kids) {
                if ("paramList".equals(k.getType())) {
                    paramList = k;
                } else if ("block".equals(k.getType())) {
                    block = k;
                }
            }
            var proto = c.compileFunction("anonymous", parseParams(paramList), block, n.getLine());
            c.emit(ZOpcode.MAKE_CLOSURE, c.chunk().addConst(proto), n.getLine());
        }
    },
    ARG_LIST {
        @Override
        public void compile(ZCompiler c, ASTNode n) {
            for (ASTNode arg : argNodes(n)) {
                c.compileExpr(arg);
            }
        }
    };

    // ---------------------------------------------------------------- 分发与辅助

    public void compile(ZCompiler c, ASTNode n) {
        throw new UnsupportedOperationException(name());
    }

    /** 块节点编译（函数体/分支体通用）：默认与表达式编译一致，BLOCK 重写为逐语句 */
    public void compileBlock(ZCompiler c, ASTNode n) {
        compile(c, n);
    }

    public static ZHandler of(String nodeType) {
        switch (nodeType) {
            case "program":
                return PROGRAM;
            case "content":
                return CONTENT;
            case "statement":
                return STATEMENT;
            case "block":
                return BLOCK;
            case "ifStmt":
                return IF;
            case "whileStmt":
                return WHILE;
            case "forStmt":
                return FOR;
            case "fnDecl":
                return FN_DECL;
            case "returnStmt":
                return RETURN;
            case "breakStmt":
                return BREAK;
            case "continueStmt":
                return CONTINUE;
            case "checkStmt":
                return CHECK;
            case "requireStmt":
                return REQUIRE;
            case "ensureStmt":
                return ENSURE;
            case "capsStmt":
                return CAPS;
            case "intentStmt":
                return INTENT;
            case "tryStmt":
                return TRY;
            case "throwStmt":
                return THROW;
            case "switchStmt":
                return SWITCH;
            case "importStmt":
                return IMPORT;
            case "exportStmt":
                return EXPORT;
            case "assignment":
                return ASSIGNMENT;
            case "exprStmt":
                return EXPR_STMT;
            case "expression":
                return EXPRESSION;
            case "lambdaExpr":
                return LAMBDA;
            case "ternary":
                return TERNARY;
            case "coalesce":
                return COALESCE;
            case "logicalOr":
                return LOGICAL_OR;
            case "logicalAnd":
                return LOGICAL_AND;
            case "equality":
                return EQUALITY;
            case "comparison":
                return COMPARISON;
            case "rangeExpr":
                return RANGE;
            case "additive":
                return ADDITIVE;
            case "multiplicative":
                return MULTIPLICATIVE;
            case "unary":
                return UNARY;
            case "power":
                return POWER;
            case "postfix":
                return POSTFIX;
            case "postfixSuffix":
                return POSTFIX_SUFFIX;
            case "primary":
                return PRIMARY;
            case "listLiteral":
                return LIST;
            case "mapLiteral":
                return MAP;
            case "mapEntry":
                return MAP_ENTRY;
            case "fnExpr":
                return FN_EXPR;
            case "argList":
                return ARG_LIST;
            default:
                throw ZLangException.of("E_SYNTAX", "ZHandler 未注册的语法节点: " + nodeType, -1);
        }
    }

    public static void dispatch(ZCompiler c, ASTNode n) {
        of(n.getType()).compile(c, n);
    }

    static String compileFunctionDecl(ZCompiler c, ASTNode n) {
        List<ASTNode> kids = n.getChildren();
        String name = null;
        ASTNode paramList = null;
        ASTNode block = null;
        for (ASTNode k : kids) {
            if (isIdent(k.getType())) {
                name = identText(k);
            } else if ("paramList".equals(k.getType())) {
                paramList = k;
            } else if ("block".equals(k.getType())) {
                block = k;
            }
        }
        List<String> params = parseParams(paramList);
        var proto = c.compileFunction(name, params, block, n.getLine());
        int idx = c.chunk().addConst(proto);
        c.emit(ZOpcode.MAKE_CLOSURE, idx, n.getLine());
        c.emit(ZOpcode.DEFINE, c.chunk().addName(name), n.getLine());
        return name;
    }

    static void registerExport(ZCompiler c, ZChunk.ZExport spec, int line) {
        if (spec.kind != ZChunk.ZExport.Kind.STAR) {
            if (!c.exportedNames.add(spec.exportName)) {
                throw ZLangException.of("E_SYNTAX", "重复导出名: " + spec.exportName, line);
            }
        }
        c.chunk().exports.add(spec);
    }

    static String[] parseNameSpec(ASTNode spec) {
        String first = null;
        String alias = null;
        boolean seenAs = false;
        for (ASTNode k : spec.getChildren()) {
            if ("KW_AS".equals(k.getType())) {
                seenAs = true;
            } else if (isIdent(k.getType())) {
                if (first == null) {
                    first = identText(k);
                } else if (seenAs) {
                    alias = identText(k);
                }
            }
        }
        if (first == null) {
            throw ZLangException.of("E_SYNTAX", "导入/导出声明缺少名称", spec.getLine());
        }
        return new String[]{first, alias == null ? first : alias};
    }

    static ASTNode exprOf(ASTNode n) {
        return n;
    }

    static void compileSingle(ZCompiler c, ASTNode n) {
        for (ASTNode child : n.getChildren()) {
            if (!isDelimiter(child) && !"EOF".equals(child.getType())) {
                c.compileExpr(child);
                return;
            }
        }
    }

    static void compileChildren(ZCompiler c, ASTNode n, String type) {
        for (ASTNode child : n.getChildren()) {
            if (type.equals(child.getType())) {
                dispatch(c, child);
            }
        }
    }

    static boolean isDelimiter(ASTNode node) {
        String t = node.getType();
        return "NEWLINE".equals(t) || "SEMICOLON".equals(t) || "COMMA".equals(t)
                || "LBRACKET".equals(t) || "RBRACKET".equals(t)
                || "LBRACE".equals(t) || "RBRACE".equals(t);
    }

    static boolean isLineTerminator(ASTNode node) {
        String t = node.getType();
        return "NEWLINE".equals(t) || "SEMICOLON".equals(t);
    }

    static boolean isKeyword(ASTNode node) {
        String t = node.getType();
        return t.startsWith("KW_");
    }

    static List<String> parseParams(ASTNode paramList) {
        List<String> params = new ArrayList<>();
        if (paramList == null) {
            return params;
        }
        for (ASTNode child : paramList.getChildren()) {
            if (isIdent(child.getType())) {
                params.add(identText(child));
            }
        }
        return params;
    }

    static List<ASTNode> argNodes(ASTNode suffixOrArgList) {
        List<ASTNode> args = new ArrayList<>();
        for (ASTNode child : suffixOrArgList.getChildren()) {
            String type = child.getType();
            if ("argList".equals(type)) {
                args.addAll(argNodes(child));
            } else if (!isDelimiter(child) && !"LPAREN".equals(type) && !"RPAREN".equals(type)) {
                args.add(child);
            }
        }
        return args;
    }

    static boolean isCallSuffix(ASTNode suffix) {
        List<ASTNode> kids = suffix.getChildren();
        return !kids.isEmpty() && "LPAREN".equals(kids.get(0).getType());
    }

    static boolean isIdent(String type) {
        return "IDENT".equals(type) || "ident".equals(type);
    }

    static String identText(ASTNode node) {
        if ("ident".equals(node.getType()) && !node.getChildren().isEmpty()) {
            return node.getChildren().get(0).getText();
        }
        return node.getText();
    }

    static void compileSql(ZCompiler c, ASTNode sqlStmt) {
        StringBuilder sb = new StringBuilder();
        java.util.LinkedHashSet<String> tables = new java.util.LinkedHashSet<>();
        collectSql(sqlStmt, sb, tables);
        int line = sqlStmt.getLine();
        c.emitConst(sb.toString().trim(), line);
        c.emitConst(new ArrayList<>(tables), line);
        c.emit(ZOpcode.CALL_NAMED, c.chunk().addName("__zlang_sql__"), 2, line);
    }

    /**
     * 按源顺序收集 SQL 语法树叶子 token 重建规范 SQL 文本：
     * 关键字统一大写（旧版 SQL 词法器仅识别大小写两种拼写）、跳过换行、
     * 单引号串补回引号；同时收集 sqlTableName 节点作为脚本表变量名。
     */
    static void collectSql(ASTNode node, StringBuilder sb, java.util.LinkedHashSet<String> tables) {
        if ("sqlTableName".equals(node.getType())) {
            for (ASTNode child : node.getChildren()) {
                if (child.getToken() != null) {
                    tables.add(child.getText());
                    break;
                }
            }
        }
        if (node.getToken() != null) {
            String type = node.getType();
            if ("NEWLINE".equals(type) || "EOF".equals(type)) {
                return;
            }
            String text;
            if ("SqString".equals(type)) {
                text = "'" + escapeSqlString(node.getText()) + "'";
            } else if ("EQ".equals(type) || "ASSIGN".equals(type)) {
                // 旧版 SQLLexer 的 EQ 规则 '=' | '==' 存在交替分支匹配差异，统一归一为 '='
                text = "=";
            } else if ("NEQ".equals(type) || "NEQ2".equals(type)) {
                text = "<>";
            } else if (type.startsWith("SQL_")) {
                text = type.substring(4);
            } else if (type.startsWith("KW_")) {
                text = type.substring(3);
            } else {
                text = node.getText();
            }
            if (text == null || text.isEmpty()) {
                return;
            }
            if (sb.length() > 0) {
                sb.append(' ');
            }
            sb.append(text);
            return;
        }
        for (ASTNode child : node.getChildren()) {
            collectSql(child, sb, tables);
        }
    }

    static String escapeSqlString(String s) {
        if (s == null) {
            return "";
        }
        return s.replace("\\", "\\\\").replace("'", "\\'");
    }

    /** 裸标识符名：primary(IDENT) 或单子节点透明链包着的 IDENT */
    static String bareIdent(ASTNode node) {
        ASTNode cur = node;
        while (cur != null) {
            String type = cur.getType();
            if (isIdent(type)) {
                return identText(cur);
            }
            if ("primary".equals(type) && cur.getChildren().size() == 1) {
                cur = cur.getChildren().get(0);
                continue;
            }
            List<ASTNode> kids = cur.getChildren();
            if (kids.size() == 1) {
                cur = kids.get(0);
                continue;
            }
            return null;
        }
        return null;
    }

    /** 展开单子节点的透明表达式链，落到实际运算节点 */
    static ASTNode unwrap(ASTNode node) {
        ASTNode cur = node;
        while (cur != null) {
            String t = cur.getType();
            if (("expression".equals(t) || "ternary".equals(t) || "coalesce".equals(t)
                    || "logicalOr".equals(t) || "logicalAnd".equals(t) || "equality".equals(t)
                    || "comparison".equals(t) || "rangeExpr".equals(t) || "additive".equals(t)
                    || "multiplicative".equals(t) || "unary".equals(t) || "power".equals(t))
                    && cur.getChildren().size() == 1) {
                cur = cur.getChildren().get(0);
                continue;
            }
            return cur;
        }
        return null;
    }

    static void compileBinaryChain(ZCompiler c, ASTNode n, String... opNames) {
        List<ASTNode> kids = n.getChildren();
        c.compileExpr(kids.get(0));
        for (int i = 1; i + 1 < kids.size(); i += 2) {
            String opName = kids.get(i).getType();
            c.compileExpr(kids.get(i + 1));
            c.emit(binaryOpcode(opName), kids.get(i).getLine());
        }
    }

    static ZOpcode binaryOpcode(String opName) {
        switch (opName) {
            case "PLUS":
                return ZOpcode.ADD;
            case "MINUS":
                return ZOpcode.SUB;
            case "STAR":
                return ZOpcode.MUL;
            case "SLASH":
                return ZOpcode.DIV;
            case "PERCENT":
                return ZOpcode.MOD;
            case "EQ":
                return ZOpcode.EQ;
            case "NEQ":
            case "NEQ2":
                return ZOpcode.NEQ;
            case "LT":
                return ZOpcode.LT;
            case "GT":
                return ZOpcode.GT;
            case "LTE":
                return ZOpcode.LE;
            case "GTE":
                return ZOpcode.GE;
            case "KW_IN":
                return ZOpcode.IN;
            default:
                throw ZLangException.of("E_SYNTAX", "未知二元运算符: " + opName, -1);
        }
    }

    static ZOpcode compoundOpcode(ASTNode assignOp) {
        String op = assignOp.getChildren().isEmpty() ? "ASSIGN" : assignOp.getChildren().get(0).getType();
        switch (op) {
            case "ASSIGN":
                return null;
            case "PLUS_ASSIGN":
                return ZOpcode.ADD;
            case "MINUS_ASSIGN":
                return ZOpcode.SUB;
            case "STAR_ASSIGN":
                return ZOpcode.MUL;
            case "SLASH_ASSIGN":
                return ZOpcode.DIV;
            case "PERCENT_ASSIGN":
                return ZOpcode.MOD;
            default:
                throw ZLangException.of("E_SYNTAX", "未知赋值运算符: " + op, -1);
        }
    }

    static void patchLoop(ZCompiler c, ZCompiler.LoopContext loop, int end) {
        for (int jump : loop.breaks.breakJumps) {
            c.patch(jump, end);
        }
        for (int jump : loop.continueJumps) {
            c.patch(jump, loop.continueTarget >= 0 ? loop.continueTarget : end);
        }
    }

    /** 赋值：IDENT（STORE）/ INDEX（INDEX_SET）/ MEMBER（MEMBER_SET）；arith 非空为复合赋值 */
    static void compileAssign(ZCompiler c, ASTNode rawTarget, ASTNode value, ZOpcode arith, int line) {
        ASTNode target = unwrapTarget(rawTarget);
        String type = target.getType();
        if (isIdent(type)) {
            String name = identText(target);
            int nameIdx = c.chunk().addName(name);
            if (arith == null) {
                c.compileExpr(value);
                c.emit(ZOpcode.STORE, nameIdx, line);
            } else {
                c.emit(ZOpcode.LOAD, nameIdx, line);
                c.compileExpr(value);
                c.emit(arith, line);
                c.emit(ZOpcode.STORE, nameIdx, line);
            }
            return;
        }
        if ("postfix".equals(type)) {
            List<ASTNode> kids = target.getChildren();
            ASTNode base = kids.get(0);
            int suffixCount = kids.size() - 1;
            if (suffixCount < 1) {
                throw new ZLangException("赋值左侧必须是变量、索引或成员", line);
            }
            ASTNode last = kids.get(suffixCount);
            List<ASTNode> lk = last.getChildren();
            String suffixType = lk.get(0).getType();
            if ("LBRACKET".equals(suffixType)) {
                // 索引赋值：先算容器与键，再按需取值/运算，最后 INDEX_SET [target,key,value]
                c.compileExpr(base);
                for (int i = 1; i < suffixCount; i++) {
                    compileSuffix(c, kids.get(i));
                }
                c.compileExpr(lk.get(1));
                if (arith == null) {
                    c.compileExpr(value);
                } else {
                    c.emit(ZOpcode.DUP2, line);
                    c.emit(ZOpcode.INDEX_GET, line);
                    c.compileExpr(value);
                    c.emit(arith, line);
                }
                c.emit(ZOpcode.INDEX_SET, line);
                return;
            }
            if ("DOT".equals(suffixType) && lk.size() == 2) {
                // Map 成员赋值：x.prop = v
                c.compileExpr(base);
                for (int i = 1; i < suffixCount; i++) {
                    compileSuffix(c, kids.get(i));
                }
                String name = identText(lk.get(1));
                int nameIdx = c.chunk().addName(name);
                if (arith == null) {
                    c.compileExpr(value);
                } else {
                    c.emit(ZOpcode.DUP, line);
                    c.emit(ZOpcode.MEMBER_GET, nameIdx, line);
                    c.compileExpr(value);
                    c.emit(arith, line);
                }
                c.emit(ZOpcode.MEMBER_SET, nameIdx, line);
                return;
            }
        }
        throw new ZLangException("赋值左侧必须是变量、索引或成员", line);
    }

    /** 沿单子节点透明链下钻到 postfix（有后缀）/ primary（括号、字面量）/ IDENT */
    static ASTNode unwrapTarget(ASTNode node) {
        ASTNode cur = node;
        while (cur != null) {
            String t = cur.getType();
            List<ASTNode> kids = cur.getChildren();
            if (isIdent(t)) {
                return cur;
            }
            if ("postfix".equals(t) && kids.size() > 1) {
                return cur;
            }
            if ("primary".equals(t) && kids.size() > 1) {
                return cur;
            }
            if (kids.size() == 1) {
                cur = kids.get(0);
                continue;
            }
            return cur;
        }
        return node;
    }

    /** 后缀链单步：调用 / 索引 / 成员 / 安全成员（含 ?.m(args) 的 null 短路） */
    static void compileSuffix(ZCompiler c, ASTNode suffix) {
        List<ASTNode> sk = suffix.getChildren();
        String type = sk.get(0).getType();
        int line = suffix.getLine();
        if ("LPAREN".equals(type)) {
            List<ASTNode> args = argNodes(suffix);
            for (ASTNode arg : args) {
                c.compileExpr(arg);
            }
            c.emit(ZOpcode.CALL, 0, args.size(), line);
            return;
        }
        if ("LBRACKET".equals(type)) {
            c.compileExpr(sk.get(1));
            c.emit(ZOpcode.INDEX_GET, line);
            return;
        }
        if ("DOT".equals(type) || "DOTQ".equals(type)) {
            boolean safe = "DOTQ".equals(type);
            String member = identText(sk.get(1));
            boolean hasCall = sk.size() > 3 && "LPAREN".equals(sk.get(2).getType());
            if (!hasCall) {
                c.emit(safe ? ZOpcode.MEMBER_GET_SAFE : ZOpcode.MEMBER_GET,
                        c.chunk().addName(member), line);
                return;
            }
            List<ASTNode> args = new ArrayList<>();
            for (int i = 3; i < sk.size(); i++) {
                String argType = sk.get(i).getType();
                if ("argList".equals(argType)) {
                    args.addAll(argNodes(sk.get(i)));
                } else if (!isDelimiter(sk.get(i)) && !"LPAREN".equals(argType) && !"RPAREN".equals(argType)) {
                    args.add(sk.get(i));
                }
            }
            int nameIdx = c.chunk().addName(member);
            if (!safe) {
                for (ASTNode arg : args) {
                    c.compileExpr(arg);
                }
                c.emit(ZOpcode.CALL_MEMBER, nameIdx, args.size(), line);
                return;
            }
            // a?.m(args)：receiver 为 null 时不求值参数，结果直接 null
            c.emit(ZOpcode.DUP, line);
            int nullJump = c.emitJump(ZOpcode.JUMP_IF_NULL, line);
            for (ASTNode arg : args) {
                c.compileExpr(arg);
            }
            c.emit(ZOpcode.CALL_MEMBER, nameIdx, args.size(), line);
            int endJump = c.emitJump(ZOpcode.JUMP, line);
            c.patch(nullJump);
            c.emit(ZOpcode.POP, line);
            c.emit(ZOpcode.NULL, line);
            c.patch(endJump);
            return;
        }
        throw ZLangException.of("E_SYNTAX", "未知后缀: " + type, -1);
    }

    static void compileInterp(ZCompiler c, ZToken token, int line) {
        c.emitConst("", line);
        for (Object part : token.parts()) {
            if (part instanceof String) {
                c.emitConst(part, line);
                c.emit(ZOpcode.ADD, line);
            } else if (part instanceof ZToken.InterpExpr) {
                c.compileInlineExpression(((ZToken.InterpExpr) part).source);
                c.emit(ZOpcode.ADD, line);
            }
        }
    }
}
