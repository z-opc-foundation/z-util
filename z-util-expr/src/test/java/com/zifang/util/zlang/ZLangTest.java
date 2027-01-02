package com.zifang.util.zlang;

import org.junit.jupiter.api.Test;

import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * ZScript 端到端：表达式、控制流、函数与闭包、集合、字符串插值、
 * Java 对象互操作、错误语义。
 */
public class ZLangTest {

    // ---------- 表达式 ----------

    @Test
    public void arithmeticAndPrecedence() {
        ZLang lang = ZLang.create();
        assertEquals(7, lang.eval("1 + 2 * 3"));
        assertEquals(9, lang.eval("(1 + 2) * 3"));
        assertEquals(8.5, lang.eval("1 + 2.5 * 3"));
        assertEquals(1, lang.eval("10 % 3"));
        assertEquals(16, lang.eval("2 * 8"));
        assertEquals(-4, lang.eval("-(2 + 2)"));
        assertEquals(2147483648L, lang.eval("2147483647 + 1")); // int 溢出提升 long
    }

    @Test
    public void comparisonAndLogic() {
        ZLang lang = ZLang.create();
        assertEquals(Boolean.TRUE, lang.eval("1 == 1.0"));
        assertEquals(Boolean.TRUE, lang.eval("2 < 3 && 3 <= 3"));
        assertEquals(Boolean.TRUE, lang.eval("!(1 > 2) || false"));
        assertEquals(Boolean.FALSE, lang.eval("null || false"));
        assertEquals(1, lang.eval("true && 1"));
    }

    @Test
    public void ternaryAndRange() {
        ZLang lang = ZLang.create();
        assertEquals("big", lang.eval("10 > 5 ? \"big\" : \"small\""));
        assertEquals(5, lang.eval("(1..5).size"));
        assertEquals(3, lang.eval("len(1..3)"));
    }

    // ---------- 变量与赋值 ----------

    @Test
    public void variableLifecycle() {
        assertEquals(14, ZLang.create().eval("x = 6; x = x + 8; x"));
        ZLangException e = assertThrows(ZLangException.class,
                () -> ZLang.create().eval("y + 1"));
        assertTrue(e.getMessage().contains("未定义变量"));
    }

    // ---------- 控制流 ----------

    @Test
    public void ifElifElse() {
        assertEquals("mid", ZLang.create().eval(
                "score = 75\n"
                + "if score >= 90 { r = \"high\" } elif score >= 60 { r = \"mid\" } else { r = \"low\" }\n"
                + "r"));
    }

    @Test
    public void whileLoop() {
        assertEquals(55, ZLang.create().eval(
                "total = 0; i = 1\n"
                + "while i <= 10 { total = total + i; i = i + 1 }\n"
                + "total"));
    }

    @Test
    public void forInAndBreakContinue() {
        assertEquals(25, ZLang.create().eval(
                "sum = 0\n"
                + "for i in 1..10 {\n"
                + "  if i % 2 == 0 { continue }\n"
                + "  if i > 9 { break }\n"
                + "  sum = sum + i\n"
                + "}\n"
                + "sum"));
    }

    @Test
    public void forOverListMapString() {
        ZLang lang = ZLang.create();
        assertEquals("abc", lang.eval("s = \"\"; for c in [\"a\", \"b\", \"c\"] { s = s + c }; s"));
        assertEquals("kv", lang.eval(
                "m = {k: 1, v: 2}\n"
                + "out = \"\"\n"
                + "for e in m { out = out + e.key }\n"
                + "out"));
    }

    // ---------- 函数 ----------

    @Test
    public void functionsAndRecursion() {
        Object fib = ZLang.create().eval(
                "fn fib(n) {\n"
                + "  if n < 2 { return n }\n"
                + "  return fib(n - 1) + fib(n - 2)\n"
                + "}\n"
                + "fib(10)");
        assertEquals(55, fib);
    }

    @Test
    public void anonymousFnAsValue() {
        assertEquals(9, ZLang.create().eval(
                "square = fn(x) { x * x }\n"
                + "square(3)"));
    }

    @Test
    public void closuresCapture() {
        assertEquals(15, ZLang.create().eval(
                "fn adder(base) {\n"
                + "  return fn(x) { base + x }\n"
                + "}\n"
                + "add10 = adder(10)\n"
                + "add10(5)"));
    }

    @Test
    public void hostSideCallIntoScript() {
        ZLang lang = ZLang.create();
        lang.eval("fn greet(who) { return \"hi {who}\" }");
        assertEquals("hi zifang", lang.call("greet", "zifang"));
    }

    // ---------- 集合 ----------

    @Test
    public void listOperations() {
        ZLang lang = ZLang.create();
        assertEquals(3, lang.eval("xs = [1, 2, 3]; len(xs)"));
        assertEquals(4, lang.eval("xs = [1, 2, 3]; push(xs, 4); len(xs)"));
        assertEquals(1, lang.eval("xs = [1, 2, 3]; xs[0]"));
        assertEquals(3, lang.eval("xs = [1, 2, 3]; xs[-1]"));
        assertEquals(2, lang.eval("xs = [1, 2, 3]; xs[0] = 2; xs[0]"));
        assertEquals("[1, 2, 3]", ZLang.create().eval("str([1, 2, 3])"));
    }

    @Test
    public void mapOperations() {
        ZLang lang = ZLang.create();
        assertEquals("db", lang.eval("cfg = {host: \"db\", port: 5432}; cfg.host"));
        assertEquals(5432, lang.eval("cfg = {host: \"db\", port: 5432}; cfg[\"port\"]"));
        assertEquals(2, lang.eval("cfg = {a: 1}; cfg[\"b\"] = 2; len(cfg)"));
        assertEquals(2, lang.eval("cfg = {a: 1, b: 2}; len(keys(cfg))"));
    }

    @Test
    public void higherOrderBuiltins() {
        ZLang lang = ZLang.create();
        assertEquals("[2, 4, 6]", lang.eval("str(map([1, 2, 3], fn(x) { x * 2 }))"));
        assertEquals("[2]", lang.eval("str(filter([1, 2, 3], fn(x) { x % 2 == 0 }))"));
        assertEquals(6, lang.eval("reduce([1, 2, 3], fn(acc, x) { acc + x }, 0)"));
        assertEquals("[1, 2, 3]", lang.eval("str(sort([3, 1, 2]))"));
    }

    // ---------- 字符串 ----------

    @Test
    public void stringInterpolation() {
        ZLang lang = ZLang.create().bind("name", "zifang");
        assertEquals("hello zifang, 2+3=5", lang.eval("\"hello {name}, 2+3={2 + 3}\""));
        assertEquals("escaped {notexpr}", lang.eval("\"escaped {{notexpr}}\""));
    }

    @Test
    public void stringBuiltins() {
        ZLang lang = ZLang.create();
        assertEquals("ABC", lang.eval("upper(\"abc\")"));
        assertEquals(3, lang.eval("len(\"abc\")"));
        assertEquals(3, lang.eval("len(split(\"a,b,c\", \",\"))"));
        assertEquals("a-b", lang.eval("join([\"a\", \"b\"], \"-\")"));
        assertEquals(Boolean.TRUE, lang.eval("starts_with(\"zlang\", \"z\")"));
    }

    // ---------- Java 互操作 ----------

    public static class Point {
        public int x;
        public int y;

        public Point(int x, int y) {
            this.x = x;
            this.y = y;
        }

        public int getX() { return x; }
        public int getY() { return y; }
        public int sum() { return x + y; }
    }

    @Test
    public void javaObjectInterop() {
        ZLang lang = ZLang.create().bind("p", new Point(3, 4));
        assertEquals(3, lang.eval("p.x"));
        assertEquals(4, lang.eval("p.getY()"));
        assertEquals(7, lang.eval("p.sum()"));
    }

    @Test
    public void hostCollectionsPassThrough() {
        ZLang lang = ZLang.of(new LinkedHashMap<>(Map.of(
                "items", Arrays.asList("a", "b"),
                "meta", Map.of("count", 2))));
        assertEquals(2, lang.eval("len(items)"));
        assertEquals("b", lang.eval("items[1]"));
        assertEquals(2, lang.eval("meta.count"));
    }

    // ---------- 语义边界 ----------

    @Test
    public void nullSemantics() {
        ZLang lang = ZLang.create();
        assertNull(lang.eval("null"));
        assertTrue((Boolean) lang.eval("null == null"));
        assertFalse((Boolean) lang.eval("null == 0"));
        assertNull(lang.eval("m = {k: null}; m.missing"));
    }

    @Test
    public void errorsCarryLineInfo() {
        ZLangException e = assertThrows(ZLangException.class,
                () -> ZLang.create().eval("a = 1\nb = a / 0"));
        assertTrue(e.getMessage().contains("除零"));
        ZLangException syntax = assertThrows(ZLangException.class,
                () -> ZLang.create().eval("if true { "));
        assertTrue(syntax.getMessage().contains("未闭合"));
    }

    @Test
    public void shortCircuitDoesNotEvaluate() {
        // && 右侧未求值：未定义变量不报错
        assertEquals(Boolean.FALSE, ZLang.create().eval("false && undefinedVar"));
        assertEquals(Boolean.TRUE, ZLang.create().eval("true || undefinedVar"));
    }
}
