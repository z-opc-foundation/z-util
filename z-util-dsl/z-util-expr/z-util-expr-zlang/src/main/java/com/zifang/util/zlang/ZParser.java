package com.zifang.util.zlang;

import com.zifang.util.zlang.ast.ZAst;
import com.zifang.util.zlang.ast.ZExpr;
import com.zifang.util.zlang.ast.ZStmt;
import com.zifang.util.zlang.token.ZToken;
import com.zifang.util.zlang.token.ZTokenType;

import java.util.ArrayList;
import java.util.List;

/**
 * ZScript 语法器：递归下降
 * <p>
 * 语句层按关键词分发（if/elif/else、while、for-in、fn、return、break/continue、块），
 * 其余为表达式语句（赋值以「表达式后跟 = 且左侧为合法 LValue」识别）。
 * 表达式优先级自低到高：三目 → || → && → 相等 → 比较 → 区间 → 加减 →
 * 乘除模 → 一元 → 后缀（调用/索引/成员）→ primary。
 * 插值字符串的花括号片段递归走同一套 tokenizer/parser。
 */
public class ZParser {

    private final List<ZToken> tokens;
    private int pos;

    public ZParser(String source) {
        this.tokens = new ZTokenizer(source).tokenize();
    }

    public ZParser(List<ZToken> tokens) {
        this.tokens = tokens;
    }

    public List<ZStmt> parseProgram() {
        List<ZStmt> program = new ArrayList<>();
        while (!peek().is(ZTokenType.EOF)) {
            skipTerminators();
            if (peek().is(ZTokenType.EOF)) {
                break;
            }
            program.add(statement());
        }
        return program;
    }

    // ---------------------------------------------------------------- 语句

    private ZStmt statement() {
        ZToken token = peek();
        switch (token.type) {
            case KW_IF:
                return ifStatement();
            case KW_WHILE:
                return whileStatement();
            case KW_FOR:
                return forStatement();
            case KW_FN:
                // fn name(params) 才是声明；fn(params) 是匿名函数表达式
                if (peek(1).is(ZTokenType.IDENT) && peek(2).is(ZTokenType.LPAREN)) {
                    return fnDecl();
                }
                return exprStatement();
            case KW_RETURN:
                advance();
                if (atTerminator() || peek().is(ZTokenType.EOF)) {
                    return new ZAst.Return(null);
                }
                return new ZAst.Return(expression());
            case KW_BREAK:
            case KW_CONTINUE:
                advance();
                return new ZAst.BreakOrContinue(token.type == ZTokenType.KW_BREAK
                        ? ZAst.LoopSignal.BREAK : ZAst.LoopSignal.CONTINUE);
            case LBRACE:
                // 独立块（块级作用域）
                return new ZAst.Block(block());
            default:
                return exprStatement();
        }
    }

    private boolean atTerminator() {
        return peek().is(ZTokenType.NEWLINE, ZTokenType.SEMICOLON, ZTokenType.EOF)
                || peek().is(ZTokenType.RBRACE);
    }

    private ZStmt exprStatement() {
        ZExpr expr = expression();
        int line = lineOf(expr);
        if (peek().is(ZTokenType.ASSIGN)) {
            advance();
            if (!isLValue(expr)) {
                throw new ZLangException("赋值左侧必须是变量、索引或成员", line);
            }
            ZExpr value = expression();
            return new ZAst.Assign(expr, value, line);
        }
        return new ZAst.ExprStmt(expr);
    }

    private static boolean isLValue(ZExpr expr) {
        return expr instanceof ZAst.Ident || expr instanceof ZAst.Index || expr instanceof ZAst.Member;
    }

    private int lineOf(ZExpr expr) {
        if (expr instanceof ZAst.Ident) {
            return ((ZAst.Ident) expr).line;
        }
        if (expr instanceof ZAst.Binary) {
            return ((ZAst.Binary) expr).line;
        }
        if (expr instanceof ZAst.Call) {
            return ((ZAst.Call) expr).line;
        }
        return -1;
    }

    private List<ZStmt> block() {
        expect(ZTokenType.LBRACE);
        List<ZStmt> statements = new ArrayList<>();
        while (true) {
            skipTerminators();
            if (peek().is(ZTokenType.RBRACE)) {
                break;
            }
            if (peek().is(ZTokenType.EOF)) {
                throw new ZLangException("块未闭合：缺 '}'", peek().line);
            }
            statements.add(statement());
            skipTerminators();
        }
        expect(ZTokenType.RBRACE);
        return statements;
    }

    private void skipTerminators() {
        while (peek().is(ZTokenType.NEWLINE, ZTokenType.SEMICOLON)) {
            advance();
        }
    }

    private ZStmt ifStatement() {
        expect(ZTokenType.KW_IF);
        ZExpr condition = expression();
        List<ZStmt> thenBranch = block();
        List<ZExpr> elifConditions = new ArrayList<>();
        List<List<ZStmt>> elifBranches = new ArrayList<>();
        List<ZStmt> elseBranch = null;
        while (true) {
            skipTerminators();
            if (peek().is(ZTokenType.KW_ELIF)) {
                advance();
                elifConditions.add(expression());
                elifBranches.add(block());
                continue;
            }
            if (peek().is(ZTokenType.KW_ELSE)) {
                advance();
                if (peek().is(ZTokenType.KW_IF)) {
                    // else if 等价 elif
                    advance();
                    elifConditions.add(expression());
                    elifBranches.add(block());
                    continue;
                }
                elseBranch = block();
            }
            break;
        }
        return new ZAst.If(condition, thenBranch, elifConditions, elifBranches, elseBranch);
    }

    private ZStmt whileStatement() {
        expect(ZTokenType.KW_WHILE);
        ZExpr condition = expression();
        return new ZAst.While(condition, block());
    }

    private ZStmt forStatement() {
        expect(ZTokenType.KW_FOR);
        ZToken var = expect(ZTokenType.IDENT);
        expect(ZTokenType.KW_IN);
        ZExpr iterable = expression();
        return new ZAst.ForIn(var.text, iterable, block(), var.line);
    }

    private ZStmt fnDecl() {
        ZToken fn = expect(ZTokenType.KW_FN);
        ZToken name = expect(ZTokenType.IDENT);
        List<String> params = paramList();
        return new ZAst.FnDecl(name.text, params, block(), fn.line);
    }

    private List<String> paramList() {
        expect(ZTokenType.LPAREN);
        List<String> params = new ArrayList<>();
        if (!peek().is(ZTokenType.RPAREN)) {
            do {
                params.add(expect(ZTokenType.IDENT).text);
            } while (match(ZTokenType.COMMA));
        }
        expect(ZTokenType.RPAREN);
        return params;
    }

    // ---------------------------------------------------------------- 表达式

    private ZExpr expression() {
        return ternary();
    }

    private ZExpr ternary() {
        ZExpr condition = or();
        if (match(ZTokenType.ELVIS)) {
            ZExpr elseExpr = ternary();
            return new ZAst.Binary(ZTokenType.ELVIS, condition, elseExpr, peek().line);
        }
        if (match(ZTokenType.QUESTION)) {
            ZExpr thenExpr = expression();
            expect(ZTokenType.COLON);
            ZExpr elseExpr = ternary();
            return new ZAst.Ternary(condition, thenExpr, elseExpr);
        }
        return condition;
    }

    private ZExpr or() {
        ZExpr expr = and();
        while (match(ZTokenType.OR)) {
            expr = new ZAst.Binary(ZTokenType.OR, expr, and(), peek().line);
        }
        return expr;
    }

    private ZExpr and() {
        ZExpr expr = equality();
        while (match(ZTokenType.AND)) {
            expr = new ZAst.Binary(ZTokenType.AND, expr, equality(), peek().line);
        }
        return expr;
    }

    private ZExpr equality() {
        ZExpr expr = comparison();
        while (peek().is(ZTokenType.EQ, ZTokenType.NEQ)) {
            ZToken op = advance();
            expr = new ZAst.Binary(op.type, expr, comparison(), op.line);
        }
        return expr;
    }

    private ZExpr comparison() {
        ZExpr expr = range();
        while (peek().is(ZTokenType.LT, ZTokenType.GT, ZTokenType.LTE, ZTokenType.GTE)) {
            ZToken op = advance();
            expr = new ZAst.Binary(op.type, expr, range(), op.line);
        }
        return expr;
    }

    private ZExpr range() {
        ZExpr expr = additive();
        if (match(ZTokenType.RANGE)) {
            return new ZAst.RangeLit(expr, additive());
        }
        return expr;
    }

    private ZExpr additive() {
        ZExpr expr = multiplicative();
        while (peek().is(ZTokenType.PLUS, ZTokenType.MINUS)) {
            ZToken op = advance();
            expr = new ZAst.Binary(op.type, expr, multiplicative(), op.line);
        }
        return expr;
    }

    private ZExpr multiplicative() {
        ZExpr expr = unary();
        while (peek().is(ZTokenType.STAR, ZTokenType.SLASH, ZTokenType.PERCENT)) {
            ZToken op = advance();
            expr = new ZAst.Binary(op.type, expr, unary(), op.line);
        }
        return expr;
    }

    private ZExpr unary() {
        if (peek().is(ZTokenType.MINUS, ZTokenType.NOT)) {
            ZToken op = advance();
            return new ZAst.Unary(op.type, unary(), op.line);
        }
        return postfix();
    }

    private ZExpr postfix() {
        ZExpr expr = primary();
        while (true) {
            if (match(ZTokenType.LPAREN)) {
                List<ZExpr> args = new ArrayList<>();
                if (!peek().is(ZTokenType.RPAREN)) {
                    do {
                        args.add(expression());
                    } while (match(ZTokenType.COMMA));
                }
                expect(ZTokenType.RPAREN);
                expr = new ZAst.Call(expr, args, peek().line);
                continue;
            }
            if (match(ZTokenType.LBRACKET)) {
                ZExpr index = expression();
                expect(ZTokenType.RBRACKET);
                expr = new ZAst.Index(expr, index, peek().line);
                continue;
            }
            if (peek().is(ZTokenType.DOT) && peek(1).is(ZTokenType.IDENT)) {
                ZToken dot = advance();
                ZToken name = expect(ZTokenType.IDENT);
                expr = new ZAst.Member(expr, name.text, dot.line);
                continue;
            }
            if (match(ZTokenType.DOTQ)) {
                ZToken name = expect(ZTokenType.IDENT);
                expr = new ZAst.SafeMember(expr, name.text, name.line);
                continue;
            }
            return expr;
        }
    }

    private ZExpr primary() {
        ZToken token = peek();
        switch (token.type) {
            case INT:
                advance();
                String intText = (String) token.value;
                int iv;
                try {
                    iv = Integer.parseInt(intText);
                } catch (NumberFormatException e) {
                    return new ZAst.Literal(Long.parseLong(intText));
                }
                return new ZAst.Literal(iv);
            case DOUBLE:
                advance();
                return new ZAst.Literal(token.value);
            case STRING:
                advance();
                return new ZAst.Literal(token.value);
            case INTERP_STRING:
                advance();
                return interpString(token);
            case KW_TRUE:
                advance();
                return new ZAst.Literal(Boolean.TRUE);
            case KW_FALSE:
                advance();
                return new ZAst.Literal(Boolean.FALSE);
            case KW_NULL:
                advance();
                return new ZAst.Literal(null);
            case IDENT:
                advance();
                return new ZAst.Ident(token.text, token.line);
            case LPAREN: {
                advance();
                ZExpr grouped = expression();
                expect(ZTokenType.RPAREN);
                return grouped;
            }
            case LBRACKET: {
                advance();
                List<ZExpr> items = new ArrayList<>();
                if (!peek().is(ZTokenType.RBRACKET)) {
                    do {
                        skipTerminators();
                        items.add(expression());
                    } while (match(ZTokenType.COMMA));
                }
                expect(ZTokenType.RBRACKET);
                return new ZAst.ListLit(items);
            }
            case LBRACE:
                return mapLiteral();
            case KW_FN: {
                // fn(params) { ... }；具名形式 fn x(params) { ... } 的名字仅文档性
                advance();
                List<String> params;
                if (peek().is(ZTokenType.IDENT) && peek(1).is(ZTokenType.LPAREN)) {
                    advance();
                }
                params = paramList();
                return new ZAst.FnExpr(params, block());
            }
            default:
                throw new ZLangException("无法解析的表达式起点: " + token.text, token.line);
        }
    }

    private ZExpr mapLiteral() {
        ZToken open = expect(ZTokenType.LBRACE);
        List<ZExpr> keys = new ArrayList<>();
        List<ZExpr> values = new ArrayList<>();
        skipTerminators();
        if (!peek().is(ZTokenType.RBRACE)) {
            do {
                skipTerminators();
                ZExpr key;
                if (peek().is(ZTokenType.IDENT) && peek(1).is(ZTokenType.COLON)) {
                    key = new ZAst.Literal(advance().text);
                } else if (peek().is(ZTokenType.STRING, ZTokenType.INT, ZTokenType.DOUBLE)) {
                    key = primary();
                } else {
                    key = expression();
                }
                expect(ZTokenType.COLON);
                values.add(expression());
                keys.add(key);
            } while (match(ZTokenType.COMMA));
            skipTerminators();
        }
        expect(ZTokenType.RBRACE);
        return new ZAst.MapLit(keys, values, open.line);
    }

    /** 把插值字符串片段（String 字面段 / InterpExpr 表达式片段）解析成 InterpString */
    private ZExpr interpString(ZToken token) {
        List<Object> parts = token.parts();
        List<Object> resolved = new ArrayList<>(parts.size());
        for (Object part : parts) {
            if (part instanceof ZToken.InterpExpr) {
                resolved.add(new ZParser(((ZToken.InterpExpr) part).source).expression());
            } else {
                resolved.add(part);
            }
        }
        return new ZAst.InterpString(resolved, token.line);
    }

    private ZToken peek() {
        return tokens.get(Math.min(pos, tokens.size() - 1));
    }

    private ZToken peek(int ahead) {
        return tokens.get(Math.min(pos + ahead, tokens.size() - 1));
    }

    private ZToken advance() {
        ZToken token = peek();
        if (pos < tokens.size() - 1) {
            pos++;
        }
        return token;
    }

    private boolean match(ZTokenType type) {
        if (peek().is(type)) {
            advance();
            return true;
        }
        return false;
    }

    private ZToken expect(ZTokenType type) {
        if (!peek().is(type)) {
            throw new ZLangException("期望 " + type + "，实际 " + peek().type + "（" + peek().text + "）",
                    peek().line);
        }
        return advance();
    }
}
