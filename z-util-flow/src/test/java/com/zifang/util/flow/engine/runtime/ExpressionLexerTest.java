package com.zifang.util.flow.engine.runtime;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

public class ExpressionLexerTest {

    @Test
    public void prefixesPlainVariablesAndSkipsKeywords() {
        assertEquals("#amount > 1000 && #approved == true",
                ExpressionLexer.prefixVariables("amount > 1000 && approved == true"));
        assertEquals("#name == null", ExpressionLexer.prefixVariables("name == null"));
    }

    @Test
    public void keepsStringLiteralsAndEscapesUntouched() {
        assertEquals("#status == 'active && user'",
                ExpressionLexer.prefixVariables("status == 'active && user'"));
        assertEquals("#note == \"a \\\" #quoted \\\" b\"",
                ExpressionLexer.prefixVariables("note == \"a \\\" #quoted \\\" b\""));
    }

    @Test
    public void handlesPropertyAccessAndAlreadyPrefixedVariables() {
        assertEquals("#user.name == #user['name']",
                ExpressionLexer.prefixVariables("user.name == user['name']"));
        assertEquals("#a == #b", ExpressionLexer.prefixVariables("#a == #b"));
    }

    @Test
    public void treatsIdentifierBeforeParenthesisAsMethodCall() {
        assertEquals("#email.contains('@')",
                ExpressionLexer.prefixVariables("email.contains('@')"));
    }

    @Test
    public void handlesIdentifiersAfterOperatorsAndPunctuation() {
        assertEquals("!(#amount < 1000) || #vip",
                ExpressionLexer.prefixVariables("!(amount < 1000) || vip"));
        assertEquals("#a+#b", ExpressionLexer.prefixVariables("a+b"));
    }
}
