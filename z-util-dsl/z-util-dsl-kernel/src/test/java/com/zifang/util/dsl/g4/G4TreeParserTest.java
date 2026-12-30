package com.zifang.util.dsl.g4;

import com.zifang.util.dsl.core.ASTNode;
import com.zifang.util.dsl.token.Token;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/**
 * G4TreeParser：保结构嵌套节点、回溯、量词与分组。
 */
class G4TreeParserTest {

    private static G4TreeParser parse(String lexerG4, String parserG4, String input, String startRule) {
        DynamicLexer lexer = new DynamicLexer();
        lexer.loadG4(lexerG4);
        lexer.setInput(input);
        List<Token> tokens = lexer.tokenize();

        G4TreeParser parser = new G4TreeParser();
        parser.loadG4(parserG4);
        parser.setTokens(tokens);
        return parser;
    }

    @Test
    void nestedRuleNodesPreserveStructure() {
        String lexer = "lexer grammar L;\n"
                + "ID: [a-z]+;\n"
                + "NUM: [0-9]+;\n"
                + "PLUS: '+';\n"
                + "STAR: '*';\n";
        String parser = "parser grammar P;\n"
                + "file: expr EOF;\n"
                + "expr: term (PLUS term)*;\n"
                + "term: ID | NUM;\n";
        G4TreeParser p = parse(lexer, parser, "a+1+2", "file");
        ASTNode file = p.parse("file");
        assertEquals("file", file.getType());
        assertEquals(2, file.getChildren().size());
        ASTNode expr = file.getChildren().get(0);
        assertEquals("expr", expr.getType());
        // expr 下直接是 term 节点与 PLUS 终结符，不出现 alt/star 包装
        assertEquals(5, expr.getChildren().size());
        assertEquals("term", expr.getChildren().get(0).getType());
        assertEquals("a", expr.getChildren().get(0).getChildren().get(0).getText());
        assertEquals("PLUS", expr.getChildren().get(1).getType());
        assertEquals("term", expr.getChildren().get(2).getType());
        assertEquals("NUM", expr.getChildren().get(4).getChildren().get(0).getType());
    }

    @Test
    void alternativesBacktrackWithoutConsumingInput() {
        String lexer = "lexer grammar L;\n"
                + "KW: 'let';\n"
                + "ID: [a-z]+;\n"
                + "EQ: '=';\n"
                + "NUM: [0-9]+;\n";
        String parser = "parser grammar P;\n"
                + "stmt: letDecl | assign;\n"
                + "letDecl: KW ID EQ NUM;\n"
                + "assign: ID EQ NUM;\n";
        G4TreeParser p = parse(lexer, parser, "x=1", "stmt");
        ASTNode stmt = p.parse("stmt");
        assertEquals("assign", stmt.getChildren().get(0).getType());
        assertEquals("x", stmt.getChildren().get(0).getChildren().get(0).getText());
    }

    @Test
    void optionalAndPlusQuantifiers() {
        String lexer = "lexer grammar L;\n"
                + "ID: [a-z]+;\n"
                + "COMMA: ',';\n";
        String parser = "parser grammar P;\n"
                + "list: ID (COMMA ID)+ ;\n"
                + "maybe: ID COMMA? ;\n";
        G4TreeParser p = parse(lexer, parser, "a,b,c", "list");
        ASTNode list = p.parse("list");
        assertEquals(5, list.getChildren().size());

        G4TreeParser p2 = parse(lexer, parser, "a", "maybe");
        ASTNode maybe = p2.parse("maybe");
        assertEquals(1, maybe.getChildren().size());
    }

    @Test
    void groupingWithAlternativesInside() {
        String lexer = "lexer grammar L;\n"
                + "ID: [a-z]+;\n"
                + "PLUS: '+';\n"
                + "MINUS: '-';\n";
        String parser = "parser grammar P;\n"
                + "prog: ID ((PLUS | MINUS) ID)* ;\n";
        G4TreeParser p = parse(lexer, parser, "a-b+c", "prog");
        ASTNode prog = p.parse("prog");
        assertEquals(5, prog.getChildren().size());
        assertEquals("MINUS", prog.getChildren().get(1).getType());
        assertEquals("PLUS", prog.getChildren().get(3).getType());
    }

    @Test
    void literalTerminalAndEof() {
        String lexer = "lexer grammar L;\n"
                + "ID: [a-z]+;\n"
                + "LP: '(';\n"
                + "RP: ')';\n";
        String parser = "parser grammar P;\n"
                + "call: ID '(' ')'; \n";
        G4TreeParser p = parse(lexer, parser, "foo()", "call");
        ASTNode call = p.parse("call");
        assertEquals(3, call.getChildren().size());
        assertEquals("terminal", call.getChildren().get(1).getType());
        assertEquals("(", call.getChildren().get(1).getText());
    }

    @Test
    void trailingInputIsRejected() {
        String lexer = "lexer grammar L;\n"
                + "ID: [a-z]+;\n";
        String parser = "parser grammar P;\n"
                + "prog: ID ID;\n";
        G4TreeParser p = parse(lexer, parser, "a", "prog");
        RuntimeException e = assertThrows(RuntimeException.class, () -> p.parse("prog"));
        assertTrue(e.getMessage().contains("failed to match"), e.getMessage());
    }
}
