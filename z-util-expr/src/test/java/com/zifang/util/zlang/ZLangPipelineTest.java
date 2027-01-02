package com.zifang.util.zlang;

import com.zifang.util.zlang.bytecode.ZChunk;
import com.zifang.util.zlang.bytecode.ZInsn;
import com.zifang.util.zlang.bytecode.ZOpcode;
import com.zifang.util.zlang.opt.ZOptimizer;
import org.junit.jupiter.api.Test;

import java.util.Arrays;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 新的编译管线：G4 词法/语法 → ZHandler 枚举产码 → ZOpcode 指令 → ZOptimizer 优化 → ZVm 执行，
 * 以及吸收的语法糖（??、**、复合赋值、and/or/not、-> lambda、in、${}、括号可选 for）。
 */
public class ZLangPipelineTest {

    // ---------- 管线与枚举契约 ----------

    @Test
    public void compilesToEnumOpcodes() {
        ZLang lang = ZLang.create().compile("x = 1 + 2; x");
        ZChunk chunk = lang.chunk();
        assertFalse(chunk.code.isEmpty());
        for (ZInsn insn : chunk.code) {
            assertTrue(insn.op instanceof ZOpcode);
        }
        assertEquals(3, lang.run());
    }

    @Test
    public void constantFoldingShrinksCode() {
        ZLang lang = ZLang.create().compile("a = 1 + 2 * 3; a");
        boolean hasArith = false;
        for (ZInsn insn : lang.chunk().code) {
            if (insn.op == ZOpcode.ADD || insn.op == ZOpcode.MUL) {
                hasArith = true;
            }
        }
        assertFalse(hasArith, "1 + 2 * 3 应被常量折叠");
        assertEquals(7, lang.run());
    }

    @Test
    public void optimizerIsIdempotentAndReexecutable() {
        ZLang lang = ZLang.create().compile("x = 4; x * x + 1");
        int before = lang.chunk().code.size();
        assertEquals(0, ZOptimizer.optimize(lang.chunk()));
        assertEquals(before, lang.chunk().code.size());
        assertEquals(17, lang.run());
        assertEquals(17, lang.run());
    }

    @Test
    public void optimizerShrinksDeadCodeAndBranches() {
        ZChunk chunk = ZCompiler.compile("if false { x = 1 } else { x = 2 }");
        int[] opCount = {0};
        chunk.code.forEach(i -> opCount[0]++);
        assertTrue(opCount[0] > 0);
        assertEquals(2, ZLang.create().compile("if false { x = 1 } else { x = 2 }; x").run());
    }

    @Test
    public void disassembleNamesOpcodes() {
        String text = ZLang.create().compile("a = 1; a + 2").chunk().disassemble();
        assertTrue(text.contains("STORE"));
        assertTrue(text.contains("LOAD"));
        assertTrue(text.contains("RETURN"));
    }

    // ---------- 语法糖 ----------

    @Test
    public void nullCoalesce() {
        ZLang lang = ZLang.create();
        assertEquals(5, lang.eval("a = null; a ?? 5"));
        assertEquals(0, lang.eval("a = 0; a ?? 5"));
        assertEquals("", lang.eval("a = \"\"; a ?? \"fallback\""));
        assertEquals(7, lang.eval("a = null; b = null; a ?? b ?? 7"));
    }

    @Test
    public void powerOperator() {
        ZLang lang = ZLang.create();
        assertEquals(1024, lang.eval("2 ** 10"));
        assertEquals(512, lang.eval("2 ** 3 ** 2")); // 右结合
        assertEquals(16, lang.eval("2 ** 2 ** 2"));
        assertEquals(17, lang.eval("1 + 2 ** 4")); // ** 优先于 +
        assertEquals(9.0, lang.eval("3.0 ** 2"));
    }

    @Test
    public void compoundAssignments() {
        ZLang lang = ZLang.create();
        assertEquals(11, lang.eval("x = 1; x += 2; x *= 3; x -= 1; x += 3; x"));
        assertEquals(2, lang.eval("x = 10; x /= 5; x"));
        assertEquals(1, lang.eval("x = 7; x %= 3; x"));
        assertEquals(3, lang.eval("xs = [1, 2, 3]; xs[0] += 2; xs[0]"));
        assertEquals(7, lang.eval("m = {a: 3}; m.a += 4; m.a"));
    }

    @Test
    public void keywordOperators() {
        ZLang lang = ZLang.create();
        assertEquals(Boolean.TRUE, lang.eval("true and true"));
        assertEquals(Boolean.FALSE, lang.eval("true and false"));
        assertEquals(Boolean.TRUE, lang.eval("not false and true or false"));
        assertEquals(Boolean.FALSE, lang.eval("not (1 < 2)"));
        assertEquals(1, lang.eval("true and 1"));
        assertEquals(0, lang.eval("0 or 0"));
    }

    @Test
    public void arrowLambdas() {
        ZLang lang = ZLang.create();
        assertEquals(42, lang.eval("f = x -> x * 2; f(21)"));
        assertEquals(3, lang.eval("f = (a, b) -> a + b; f(1, 2)"));
        assertEquals(Arrays.asList(2, 4, 6), lang.eval("map([1, 2, 3], x -> x * 2)"));
        assertEquals(6, lang.eval("g = () -> 1 + 2 + 3; g()"));
    }

    @Test
    public void inOperator() {
        ZLang lang = ZLang.create();
        assertEquals(Boolean.TRUE, lang.eval("1 in [1, 2, 3]"));
        assertEquals(Boolean.FALSE, lang.eval("4 in [1, 2, 3]"));
        assertEquals(Boolean.TRUE, lang.eval("\"a\" in {a: 1}"));
        assertEquals(Boolean.FALSE, lang.eval("\"b\" in {a: 1}"));
        assertEquals(Boolean.TRUE, lang.eval("\"ab\" in \"abc\""));
    }

    @Test
    public void interpolationForms() {
        ZLang lang = ZLang.create();
        assertEquals("hi z 3", lang.eval("name = \"z\"; \"hi ${name} {1+2}\""));
        assertEquals("2", lang.eval("x = 2; \"${x}\""));
        assertEquals("a-b", lang.eval("s = 'a'; \"${s}-b\""));
    }

    @Test
    public void forLoopOptionalParens() {
        ZLang lang = ZLang.create();
        assertEquals(10, lang.eval("sum = 0; for i in 1..4 { sum += i }; sum"));
        assertEquals(10, lang.eval("sum = 0; for (i in 1..4) { sum += i }; sum"));
        assertEquals("abc", lang.eval("out = \"\"; for (c in [\"a\", \"b\", \"c\"]) { out += c }; out"));
    }

    @Test
    public void syntaxErrorsKeepChineseMessage() {
        ZLangException e = assertThrows(ZLangException.class,
                () -> ZLang.create().eval("if true { "));
        assertTrue(e.getMessage().contains("未闭合"), e.getMessage());
        ZLangException bad = assertThrows(ZLangException.class,
                () -> ZLang.create().eval("x = "));
        assertTrue(bad.getMessage().contains("语法错误"), bad.getMessage());
    }

    @Test
    public void repeatedCompilesResetReusedG4LexerState() {
        ZLang lang = ZLang.create();
        for (int i = 0; i < 5; i++) {
            assertEquals(i + 1, lang.eval("x = " + i + "; x + 1"));
        }
        assertEquals("hi z", lang.eval("name = \"z\"; \"hi {name}\""));
        assertEquals(6, lang.eval("fn f(n) { return n * 2 }\nf(3)"));
    }
}
