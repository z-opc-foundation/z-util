package com.zifang.util.expression.source.lexer;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

/**
 * SimpleLexer 真实词法分析测试（替换原先只做 mock 空断言的 LexerTest）。
 */
class SimpleLexerTest {

    private static List<Token> tokens(String code) {
        SimpleTokenReader reader = new SimpleLexer().tokenize(code);
        List<Token> out = new ArrayList<>();
        Token t;
        while ((t = reader.read()) != null) {
            out.add(t);
        }
        return out;
    }

    private static String dump(String code) {
        StringBuilder sb = new StringBuilder();
        for (Token t : tokens(code)) {
            sb.append(t.getType()).append(':').append(t.getText()).append(';');
        }
        return sb.toString();
    }

    @Test
    @DisplayName("int 声明语句分词")
    void tokenizesIntDeclaration() {
        assertEquals("Int:int;Identifier:age;Assignment:=;IntLiteral:45;SemiColon:;;", dump("int age = 45;"));
    }

    @Test
    @DisplayName(">= 复合运算符识别为 GE，> 识别为 GT")
    void tokenizesComparisonOperators() {
        assertEquals("Identifier:age;GE:>=;IntLiteral:45;SemiColon:;;", dump("age >= 45;"));
        assertEquals("Identifier:age;GT:>;IntLiteral:45;SemiColon:;;", dump("age > 45;"));
    }

    @Test
    @DisplayName("inta 仍是标识符，不会被误判成关键字 Int")
    void intaRemainsIdentifier() {
        assertEquals("Identifier:inta;Identifier:age;Assignment:=;IntLiteral:45;SemiColon:;;",
                dump("inta age = 45;"));
    }

    @Test
    @DisplayName("空输入返回空 token 流，peek 为 null")
    void emptyInputYieldsNoTokens() {
        SimpleTokenReader reader = new SimpleLexer().tokenize("");
        assertNull(reader.peek());
        assertNull(reader.read());
        assertEquals(0, reader.getPosition());
    }
}
