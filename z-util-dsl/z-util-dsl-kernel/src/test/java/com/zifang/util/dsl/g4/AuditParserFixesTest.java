package com.zifang.util.dsl.g4;

import com.zifang.util.dsl.core.ASTNode;
import com.zifang.util.dsl.token.Token;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 解析器/词法器审计缺陷回归：分支回溯、起始规则确定性、规则引用展开、零长匹配、重载清理。
 */
public class AuditParserFixesTest {

    @Test
    public void parserBacktracksToNextAlternative() {
        String g4 = "lexer grammar T;\n"
                + "A : 'a' ;\n"
                + "C : 'c' ;\n"
                + "WS : [ \\t\\n]+ -> channel(HIDDEN) ;\n"
                + "parser grammar P;\n"
                + "start : first | second ;\n"
                + "first : A 'b' ;\n"
                + "second : A C ;\n";
        DynamicLexer lexer = new DynamicLexer();
        lexer.loadG4(g4);
        lexer.setInput("a c");
        DynamicParser parser = new DynamicParser();
        parser.loadG4(g4);
        parser.setTokenReader(lexer.getTokenReader());

        ASTNode node = parser.parse();
        assertEquals("start", node.getType());
        assertFalse(node.getChildren().isEmpty(), "失败分支应回滚游标让第二分支匹配");
    }

    @Test
    public void parserDefaultStartRuleIsDeclarationOrder() {
        String g4 = "lexer grammar T;\n"
                + "A : 'a' ;\n"
                + "B : 'b' ;\n"
                + "parser grammar P;\n"
                + "root : branch ;\n"
                + "branch : A ;\n"
                + "other : B ;\n";
        DynamicLexer lexer = new DynamicLexer();
        lexer.loadG4(g4);
        lexer.setInput("a");
        DynamicParser parser = new DynamicParser();
        parser.loadG4(g4);
        parser.setTokenReader(lexer.getTokenReader());

        ASTNode node = parser.parse();
        assertEquals("root", node.getType(), "默认起始规则应为声明顺序第一条而非 HashMap 任意键");
    }

    @Test
    public void lexerExpandsNonFragmentRuleReference() {
        String g4 = "lexer grammar T;\n"
                + "PAIR : ID ':' ID ;\n"
                + "ID : [a-z]+ ;\n"
                + "COLON : ':' ;\n";
        DynamicLexer lexer = new DynamicLexer();
        lexer.loadG4(g4);
        lexer.setInput("ab:cd");
        List<Token> tokens = lexer.tokenize();
        assertEquals(1, tokens.size());
        assertEquals("PAIR", tokens.get(0).getTokenName());
        assertEquals("ab:cd", tokens.get(0).getText());
    }

    @Test
    public void lexerRejectsUnknownReferenceAndZeroLengthMatch() {
        DynamicLexer lexer = new DynamicLexer();
        assertThrows(RuntimeException.class,
                () -> lexer.loadG4("lexer grammar T;\nBAD : MISSING 'x' ;\n"));

        lexer.loadG4("lexer grammar T;\nEMPTY : 'a'* ;\n");
        lexer.setInput("b");
        RuntimeException e = assertThrows(RuntimeException.class, lexer::tokenize);
        assertTrue(e.getMessage().contains("empty"), e.getMessage());
    }

    @Test
    public void lexerReloadClearsOldRules() {
        DynamicLexer lexer = new DynamicLexer();
        lexer.loadG4("lexer grammar T;\nOLD : [a-z]+ ;\n");
        lexer.loadG4("lexer grammar T;\nNUM : [0-9]+ ;\n");
        lexer.setInput("abc");
        assertThrows(RuntimeException.class, lexer::tokenize);

        lexer.setInput("123");
        List<Token> tokens = lexer.tokenize();
        assertEquals(1, tokens.size());
        assertEquals("NUM", tokens.get(0).getTokenName());
    }
}
