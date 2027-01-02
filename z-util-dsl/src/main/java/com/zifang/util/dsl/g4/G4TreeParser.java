package com.zifang.util.dsl.g4;

import com.zifang.util.dsl.ast.SimpleASTNode;
import com.zifang.util.dsl.core.ASTNode;
import com.zifang.util.dsl.core.Parser;
import com.zifang.util.dsl.core.TokenReader;
import com.zifang.util.dsl.g4.model.G4Rule;
import com.zifang.util.dsl.token.Token;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * 保结构、可回溯的 G4 语法树解析器。
 * <p>
 * 与 {@link DynamicParser} 的扁平 AST 不同：本类按 parser 规则名生成嵌套节点，
 * 保留规则调用层级，分支失败可完整回溯 token 位置，支持分组、可选、闭包与正闭包后缀。
 * 语法树节点类型即规则名，终结符节点类型即 token 名；字面量匹配节点类型为 {@code terminal}。
 */
public class G4TreeParser implements Parser {

    private List<Token> tokens;
    private int pos;
    private Map<String, G4Rule> parserRules = new HashMap<>();
    private Map<String, Alt> compiledRules = new HashMap<>();
    private String lastFailure;
    private int lastFailureLine = -1;
    private int lastFailurePos = -1;

    public void loadG4(String g4Content) {
        parserRules.clear();
        compiledRules.clear();
        for (G4Rule rule : G4FileParser.extractRules(g4Content)) {
            if (rule.getType() == G4Rule.RuleType.PARSER) {
                parserRules.put(rule.getName(), rule);
            }
        }
        for (G4Rule rule : parserRules.values()) {
            GrammarCursor cursor = new GrammarCursor(rule.getBody());
            Alt alt = cursor.parseAlt();
            cursor.skipWs();
            if (!cursor.atEnd()) {
                throw new IllegalArgumentException("G4 规则解析残留: " + rule.getName() + " -> " + rule.getBody());
            }
            compiledRules.put(rule.getName(), alt);
        }
    }

    public void loadG4File(String filePath) {
        try {
            loadG4(new String(java.nio.file.Files.readAllBytes(java.nio.file.Paths.get(filePath)),
                    java.nio.charset.StandardCharsets.UTF_8));
        } catch (Exception e) {
            throw new RuntimeException("Failed to load G4 file: " + filePath, e);
        }
    }

    @Override
    public void setTokenReader(TokenReader tokenReader) {
        List<Token> drained = new ArrayList<>();
        while (tokenReader.hasNext()) {
            Token token = tokenReader.read();
            if (token != null) {
                drained.add(token);
            }
        }
        this.tokens = drained;
        this.pos = 0;
    }

    public void setTokens(List<? extends Token> tokens) {
        this.tokens = tokens == null ? new ArrayList<>() : new ArrayList<>(tokens);
        this.pos = 0;
    }

    @Override
    public ASTNode parse() {
        if (parserRules.isEmpty()) {
            throw new RuntimeException("No parser rules loaded");
        }
        String startRule = parserRules.keySet().iterator().next();
        return parse(startRule);
    }

    @Override
    public ASTNode parse(String startRule) {
        if (!compiledRules.containsKey(startRule)) {
            throw new RuntimeException("Unknown rule: " + startRule);
        }
        lastFailure = null;
        lastFailureLine = -1;
        lastFailurePos = -1;
        ParseTree result = matchRule(startRule);
        if (result == null) {
            throw new RuntimeException("Rule '" + startRule + "' failed to match: " + lastFailure);
        }
        if (pos < tokens.size()) {
            Token token = tokens.get(pos);
            throw new RuntimeException("Rule '" + startRule + "' 未消费完输入, 停在 "
                    + token.getTokenName() + " '" + token.getText() + "' 第 " + token.getLine() + " 行");
        }
        return result.node;
    }

    /** 最近一次 parse 失败时记录的最远失败位置（供编译层报语法错误定位） */
    public int failureLine() {
        return lastFailureLine;
    }

    public String failureMessage() {
        return lastFailure;
    }

    private void recordFailure(String message, int line) {
        if (pos >= lastFailurePos) {
            lastFailurePos = pos;
            lastFailureLine = line;
            lastFailure = message;
        }
    }

    // ---------------------------------------------------------------- 匹配引擎

    private ParseTree matchRule(String ruleName) {
        int start = pos;
        Alt alt = compiledRules.get(ruleName);
        List<SimpleASTNode> children = matchAlt(alt);
        if (children == null) {
            pos = start;
            return null;
        }
        Token startToken = start < tokens.size() ? tokens.get(start) : (tokens.isEmpty() ? null : tokens.get(tokens.size() - 1));
        SimpleASTNode node = new SimpleASTNode();
        node.setType(ruleName);
        node.setLine(startToken == null ? 1 : startToken.getLine());
        node.setColumn(startToken == null ? 1 : startToken.getColumn());
        for (SimpleASTNode child : children) {
            node.addChild(child);
        }
        return new ParseTree(node);
    }

    private List<SimpleASTNode> matchAlt(Alt alt) {
        for (Seq seq : alt.sequences) {
            int start = pos;
            List<SimpleASTNode> out = new ArrayList<>();
            if (matchSeq(seq, out)) {
                return out;
            }
            pos = start;
        }
        return null;
    }

    private boolean matchSeq(Seq seq, List<SimpleASTNode> out) {
        int start = pos;
        for (Elem elem : seq.elems) {
            List<SimpleASTNode> matched = matchElem(elem);
            if (matched == null) {
                pos = start;
                return false;
            }
            out.addAll(matched);
        }
        return true;
    }

    private List<SimpleASTNode> matchElem(Elem elem) {
        switch (elem.quantifier) {
            case ONE: {
                List<SimpleASTNode> single = matchAtom(elem.atom);
                return single;
            }
            case OPT: {
                int start = pos;
                List<SimpleASTNode> single = matchAtom(elem.atom);
                if (single == null) {
                    pos = start;
                    return new ArrayList<>();
                }
                return single;
            }
            case STAR:
            case PLUS: {
                List<SimpleASTNode> out = new ArrayList<>();
                int count = 0;
                while (true) {
                    int before = pos;
                    List<SimpleASTNode> single = matchAtom(elem.atom);
                    if (single == null) {
                        pos = before;
                        break;
                    }
                    if (pos == before) {
                        // 零进展防死循环
                        break;
                    }
                    out.addAll(single);
                    count++;
                }
                if (elem.quantifier == Quantifier.PLUS && count == 0) {
                    return null;
                }
                return out;
            }
            default:
                throw new IllegalStateException("未知量词: " + elem.quantifier);
        }
    }

    private List<SimpleASTNode> matchAtom(Atom atom) {
        if (atom instanceof GroupAtom) {
            return matchAlt(((GroupAtom) atom).alt);
        }
        if (atom instanceof LiteralAtom) {
            return matchLiteral(((LiteralAtom) atom).text);
        }
        RefAtom ref = (RefAtom) atom;
        if (ref.terminal) {
            return matchTerminal(ref.name);
        }
        return matchNonTerminal(ref.name);
    }

    private List<SimpleASTNode> matchNonTerminal(String ruleName) {
        int start = pos;
        Alt alt = compiledRules.get(ruleName);
        if (alt == null) {
            recordFailure("未知规则 " + ruleName + " @" + pos, -1);
            return null;
        }
        ParseTree tree = matchRule(ruleName);
        if (tree == null) {
            pos = start;
            return null;
        }
        List<SimpleASTNode> out = new ArrayList<>(1);
        out.add((SimpleASTNode) tree.node);
        return out;
    }

    private List<SimpleASTNode> matchLiteral(String literal) {
        if (pos >= tokens.size()) {
            recordFailure("期望 '" + literal + "', 实际输入结束", -1);
            return null;
        }
        Token token = tokens.get(pos);
        if (!literal.equals(token.getText())) {
            recordFailure("期望 '" + literal + "', 实际 " + token.getTokenName() + " '" + token.getText() + "'",
                    token.getLine());
            return null;
        }
        pos++;
        SimpleASTNode node = new SimpleASTNode("terminal", token.getText(), token.getLine(), token.getColumn());
        node.setToken(token);
        List<SimpleASTNode> out = new ArrayList<>(1);
        out.add(node);
        return out;
    }

    private List<SimpleASTNode> matchTerminal(String tokenName) {
        if (pos >= tokens.size()) {
            if ("EOF".equals(tokenName)) {
                SimpleASTNode eof = new SimpleASTNode("EOF", "", tokens.isEmpty() ? 1 : tokens.get(tokens.size() - 1).getLine(), 1);
                List<SimpleASTNode> out = new ArrayList<>(1);
                out.add(eof);
                return out;
            }
            recordFailure("期望 " + tokenName + ", 实际输入结束", -1);
            return null;
        }
        Token token = tokens.get(pos);
        boolean ok;
        if ("EOF".equals(tokenName)) {
            ok = "EOF".equals(token.getTokenName());
        } else {
            ok = tokenName.equals(token.getTokenName());
        }
        if (!ok) {
            recordFailure("期望 " + tokenName + ", 实际 " + token.getTokenName() + " '" + token.getText() + "'",
                    token.getLine());
            return null;
        }
        pos++;
        SimpleASTNode node = new SimpleASTNode(tokenName, token.getText(), token.getLine(), token.getColumn());
        node.setToken(token);
        List<SimpleASTNode> out = new ArrayList<>(1);
        out.add(node);
        return out;
    }

    // ---------------------------------------------------------------- G4 EBNF 模型

    private enum Quantifier {ONE, OPT, STAR, PLUS}

    private enum AtomType {REF, LITERAL, GROUP}

    private static final class ParseTree {
        final ASTNode node;

        ParseTree(ASTNode node) {
            this.node = node;
        }
    }

    private static final class Alt {
        final List<Seq> sequences;

        Alt(List<Seq> sequences) {
            this.sequences = sequences;
        }
    }

    private static final class Seq {
        final List<Elem> elems;

        Seq(List<Elem> elems) {
            this.elems = elems;
        }
    }

    private static final class Elem {
        final Atom atom;
        final Quantifier quantifier;

        Elem(Atom atom, Quantifier quantifier) {
            this.atom = atom;
            this.quantifier = quantifier;
        }
    }

    private abstract static class Atom {
    }

    private static final class RefAtom extends Atom {
        final String name;
        final boolean terminal;

        RefAtom(String name, boolean terminal) {
            this.name = name;
            this.terminal = terminal;
        }
    }

    private static final class LiteralAtom extends Atom {
        final String text;

        LiteralAtom(String text) {
            this.text = text;
        }
    }

    private static final class GroupAtom extends Atom {
        final Alt alt;

        GroupAtom(Alt alt) {
            this.alt = alt;
        }
    }

    /** G4 规则体 EBNF 递归下降解析器 */
    private static final class GrammarCursor {
        private final String s;
        private int i;

        GrammarCursor(String s) {
            this.s = s == null ? "" : s;
        }

        boolean atEnd() {
            skipWs();
            return i >= s.length();
        }

        void skipWs() {
            while (i < s.length() && Character.isWhitespace(s.charAt(i))) {
                i++;
            }
        }

        Alt parseAlt() {
            List<Seq> seqs = new ArrayList<>();
            seqs.add(parseSeq());
            skipWs();
            while (i < s.length() && s.charAt(i) == '|') {
                i++;
                seqs.add(parseSeq());
                skipWs();
            }
            return new Alt(seqs);
        }

        Seq parseSeq() {
            List<Elem> elems = new ArrayList<>();
            while (true) {
                skipWs();
                if (i >= s.length() || s.charAt(i) == '|' || s.charAt(i) == ')') {
                    break;
                }
                elems.add(parseElem());
            }
            return new Seq(elems);
        }

        Elem parseElem() {
            skipWs();
            Atom atom = parseAtom();
            skipWs();
            Quantifier q = Quantifier.ONE;
            if (i < s.length()) {
                char c = s.charAt(i);
                if (c == '?') {
                    q = Quantifier.OPT;
                    i++;
                } else if (c == '*') {
                    q = Quantifier.STAR;
                    i++;
                } else if (c == '+') {
                    q = Quantifier.PLUS;
                    i++;
                }
            }
            return new Elem(atom, q);
        }

        Atom parseAtom() {
            skipWs();
            if (i >= s.length()) {
                throw new IllegalArgumentException("G4 规则体意外结束: " + s);
            }
            char c = s.charAt(i);
            if (c == '(') {
                i++;
                Alt inner = parseAlt();
                skipWs();
                if (i >= s.length() || s.charAt(i) != ')') {
                    throw new IllegalArgumentException("G4 规则体缺少 ')': " + s);
                }
                i++;
                return new GroupAtom(inner);
            }
            if (c == '\'' || c == '"') {
                return new LiteralAtom(readQuoted(c));
            }
            if (Character.isLetter(c) || c == '_') {
                int start = i;
                while (i < s.length() && (Character.isLetterOrDigit(s.charAt(i)) || s.charAt(i) == '_')) {
                    i++;
                }
                String name = s.substring(start, i);
                boolean terminal = Character.isUpperCase(name.charAt(0)) || "EOF".equals(name);
                return new RefAtom(name, terminal);
            }
            throw new IllegalArgumentException("G4 规则体无法解析字符 '" + c + "' @" + i + " in " + s);
        }

        String readQuoted(char quote) {
            i++;
            StringBuilder sb = new StringBuilder();
            while (i < s.length() && s.charAt(i) != quote) {
                char c = s.charAt(i++);
                if (c == '\\' && i < s.length()) {
                    char n = s.charAt(i++);
                    switch (n) {
                        case 'n':
                            sb.append('\n');
                            break;
                        case 'r':
                            sb.append('\r');
                            break;
                        case 't':
                            sb.append('\t');
                            break;
                        case '\\':
                            sb.append('\\');
                            break;
                        case '\'':
                            sb.append('\'');
                            break;
                        case '"':
                            sb.append('"');
                            break;
                        case 'u':
                            if (i + 4 <= s.length()) {
                                sb.append((char) Integer.parseInt(s.substring(i, i + 4), 16));
                                i += 4;
                            } else {
                                sb.append('u');
                            }
                            break;
                        default:
                            sb.append(n);
                            break;
                    }
                } else {
                    sb.append(c);
                }
            }
            if (i >= s.length()) {
                throw new IllegalArgumentException("G4 规则体字符串未闭合: " + s);
            }
            i++;
            return sb.toString();
        }
    }
}
