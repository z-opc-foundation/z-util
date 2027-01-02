package com.zifang.util.zlang;

import org.junit.jupiter.api.Test;
import org.luaj.vm2.Globals;
import org.luaj.vm2.LuaValue;
import org.luaj.vm2.lib.jse.JsePlatform;

import groovy.lang.Binding;
import groovy.lang.GroovyShell;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * 跨引擎对拍（2026-12-29）：同一批脚本场景分别用 ZScript / Groovy / Lua 三家执行，
 * 归一化后断言结果一致。groovy/luaj 仅为 test 域参考依赖，运行时零依赖。
 * <p>
 * Lua 侧约定：数字一律 double（归一化抹平）、脚本以 {@code return} 收尾、
 * 无插值/range/负索引语法（场景按 lua 能力等价改写）；Java 互操作场景仅
 * zlang/groovy 参与。末尾若干场景为 ZScript 独享舒适语法（Elvis/安全导航/
 * 内置类型方法式调用），吸收自 groovy，lua 无对应语法只跑 zlang。
 */
public class CrossEngineParityTest {

    /** 一个对拍场景：expected 为归一化字符串；lua/groovy 为 null 表示该引擎不参与；luaExpected 覆盖 lua 侧不同形态的结果 */
    private record Case(String name, String expected, String zs, String groovy, String lua,
                        String luaExpected, Map<String, Object> bindings) {
        Case(String name, String expected, String zs, String groovy, String lua) {
            this(name, expected, zs, groovy, lua, null, Map.of());
        }

        Case(String name, String expected, String zs, String groovy, String lua, Map<String, Object> bindings) {
            this(name, expected, zs, groovy, lua, null, bindings);
        }

        Case(String name, String expected, String zs, String groovy, String lua, String luaExpected) {
            this(name, expected, zs, groovy, lua, luaExpected, Map.of());
        }
    }

    private static final List<Case> CASES = buildCases();

    private static List<Case> buildCases() {
        List<Case> cases = new ArrayList<>();

        // ---------- 算术与类型 ----------
        cases.add(new Case("arithmeticPrecedence", "13",
                "2 + 3 * 4 - 1",
                "2 + 3 * 4 - 1",
                "return 2 + 3 * 4 - 1"));
        cases.add(new Case("intOverflowPromotes", "2147483648",
                "2147483647 + 1",
                "2147483647L + 1", // groovy Integer 运算不自动升宽，用 long 表达同一意图
                "return 2147483647 + 1"));
        cases.add(new Case("floatArithmetic", "3.75",
                "1.5 + 2.25",
                "1.5 + 2.25",
                "return 1.5 + 2.25"));
        cases.add(new Case("stringConcat", "ab",
                "\"a\" + \"b\"",
                "\"a\" + \"b\"",
                "return \"a\" .. \"b\""));
        cases.add(new Case("multiStatement", "42",
                "x = 6; y = 7; x * y",
                "x = 6; y = 7; x * y",
                "x = 6\ny = 7\nreturn x * y"));
        cases.add(new Case("modulo", "1",
                "10 % 3",
                "10 % 3",
                "return 10 % 3"));
        cases.add(new Case("unaryMinus", "-4",
                "-(2 + 2)",
                "-(2 + 2)",
                "return -(2 + 2)"));

        // ---------- 比较与逻辑（lua 的 and/or 同样返回操作数） ----------
        cases.add(new Case("comparisons", "true",
                "2 < 3 && 3 <= 3",
                "2 < 3 && 3 <= 3",
                "return 2 < 3 and 3 <= 3"));
        cases.add(new Case("logicReturnsOperand", "1",
                "true && 1",
                "true ? 1 : false", // groovy && 严格返回 Boolean，lua/zlang 的 and/&& 返回操作数
                "return true and 1"));
        cases.add(new Case("ternary", "big",
                "10 > 5 ? \"big\" : \"small\"",
                "10 > 5 ? \"big\" : \"small\"",
                "return 10 > 5 and \"big\" or \"small\""));

        // ---------- 控制流 ----------
        cases.add(new Case("ifElifElse", "mid",
                "score = 75\n"
                + "if score >= 90 { r = \"high\" } elif score >= 60 { r = \"mid\" } else { r = \"low\" }\n"
                + "r",
                "def score = 75\n"
                + "def r\n"
                + "if (score >= 90) { r = \"high\" } else if (score >= 60) { r = \"mid\" } else { r = \"low\" }\n"
                + "r",
                "score = 75\n"
                + "if score >= 90 then r = \"high\"\n"
                + "elseif score >= 60 then r = \"mid\"\n"
                + "else r = \"low\" end\n"
                + "return r"));
        cases.add(new Case("whileSum", "55",
                "total = 0; i = 1\n"
                + "while i <= 10 { total = total + i; i = i + 1 }\n"
                + "total",
                "def total = 0; def i = 1\n"
                + "while (i <= 10) { total += i; i += 1 }\n"
                + "total",
                "total = 0\ni = 1\n"
                + "while i <= 10 do total = total + i; i = i + 1 end\n"
                + "return total"));
        cases.add(new Case("forInRangeBreakContinue", "25",
                "sum = 0\n"
                + "for i in 1..10 {\n"
                + "  if i % 2 == 0 { continue }\n"
                + "  if i > 9 { break }\n"
                + "  sum = sum + i\n"
                + "}\n"
                + "sum",
                "def sum = 0\n"
                + "for (i in 1..10) {\n"
                + "  if (i % 2 == 0) continue\n"
                + "  if (i > 9) break\n"
                + "  sum += i\n"
                + "}\n"
                + "sum",
                "sum = 0\n"
                + "for i = 1, 10 do\n"
                + "  if i % 2 == 0 then goto continue end\n"
                + "  if i > 9 then break end\n"
                + "  sum = sum + i\n"
                + "  ::continue::\n"
                + "end\n"
                + "return sum"));
        cases.add(new Case("forOverList", "abc",
                "s = \"\"; for c in [\"a\", \"b\", \"c\"] { s = s + c }; s",
                "def s = \"\"\n"
                + "for (c in [\"a\", \"b\", \"c\"]) { s += c }\n"
                + "s",
                "s = \"\"\n"
                + "for _, c in ipairs({\"a\", \"b\", \"c\"}) do s = s .. c end\n"
                + "return s"));
        cases.add(new Case("forOverMapKeys", "kv",
                "m = {k: 1, v: 2}\n"
                + "out = \"\"\n"
                + "for e in m { out = out + e.key }\n"
                + "out",
                "def m = [k: 1, v: 2]\n"
                + "def out = \"\"\n"
                + "for (e in m.keySet()) { out += e }\n"
                + "out",
                "t = {k = 1, v = 2}\n"
                + "acc = {}\n"
                + "for e in pairs(t) do acc[#acc + 1] = e end\n"
                + "table.sort(acc)\n"
                + "return table.concat(acc)"));

        // ---------- 函数 ----------
        cases.add(new Case("recursionFib", "55",
                "fn fib(n) {\n"
                + "  if n < 2 { return n }\n"
                + "  return fib(n - 1) + fib(n - 2)\n"
                + "}\n"
                + "fib(10)",
                "def fib(n) {\n"
                + "  if (n < 2) return n\n"
                + "  return fib(n - 1) + fib(n - 2)\n"
                + "}\n"
                + "fib(10)",
                "function fib(n)\n"
                + "  if n < 2 then return n end\n"
                + "  return fib(n - 1) + fib(n - 2)\n"
                + "end\n"
                + "return fib(10)"));
        cases.add(new Case("anonymousFn", "9",
                "square = fn(x) { x * x }\n"
                + "square(3)",
                "def square = { x -> x * x }\n"
                + "square(3)",
                "square = function(x) return x * x end\n"
                + "return square(3)"));
        cases.add(new Case("closureCapture", "15",
                "fn adder(base) {\n"
                + "  return fn(x) { base + x }\n"
                + "}\n"
                + "add10 = adder(10)\n"
                + "add10(5)",
                "def adder = { base -> { x -> base + x } }\n"
                + "def add10 = adder(10)\n"
                + "add10(5)",
                "function adder(base)\n"
                + "  return function(x) return base + x end\n"
                + "end\n"
                + "add10 = adder(10)\n"
                + "return add10(5)"));

        // ---------- 集合 ----------
        cases.add(new Case("listIndexAndNegative", "3",
                "xs = [1, 2, 3]\n"
                + "xs[-1]",
                "def xs = [1, 2, 3]\n"
                + "xs[-1]",
                null)); // lua 的 t[-1] 是 nil（非末元素语义），不参与
        cases.add(new Case("mapAccessAndAssign", "2",
                "cfg = {a: 1}; cfg[\"b\"] = 2; len(cfg)",
                "def cfg = [a: 1]\n"
                + "cfg.b = 2\n"
                + "cfg.size()",
                "cfg = {a = 1}\n"
                + "cfg.b = 2\n"
                + "local n = 0\n"
                + "for _ in pairs(cfg) do n = n + 1 end\n"
                + "return n"));
        cases.add(new Case("rangeSize", "5",
                "(1..5).size",
                "(1..5).size()",
                "n = 0\n"
                + "for i = 1, 5 do n = n + 1 end\n"
                + "return n"));
        cases.add(new Case("highOrderMap", "[2, 4, 6]",
                "str(map([1, 2, 3], fn(x) { x * 2 }))",
                "[1, 2, 3].collect { it * 2 }.toString()",
                "t = {1, 2, 3}\n"
                + "acc = {}\n"
                + "for i, v in ipairs(t) do acc[i] = v * 2 end\n"
                + "return table.concat(acc, \",\")",
                "2,4,6"));
        cases.add(new Case("highOrderFilter", "2",
                "xs = filter([1, 2, 3], fn(x) { x % 2 == 0 })\n"
                + "xs[0]",
                "[1, 2, 3].findAll { it % 2 == 0 }[0]",
                "t = {1, 2, 3}\n"
                + "for i, v in ipairs(t) do if v % 2 == 0 then return v end end\n"
                + "return nil"));
        cases.add(new Case("reduceSum", "6",
                "reduce([1, 2, 3], fn(acc, x) { acc + x }, 0)",
                "[1, 2, 3].inject(0) { acc, x -> acc + x }",
                "t = {1, 2, 3}\n"
                + "acc = 0\n"
                + "for _, v in ipairs(t) do acc = acc + v end\n"
                + "return acc"));
        cases.add(new Case("sortAndJoin", "1,2,3",
                "join(sort([3, 1, 2]), \",\")",
                "[3, 1, 2].sort().join(\",\")",
                "t = {3, 1, 2}\n"
                + "table.sort(t)\n"
                + "return table.concat(t, \",\")"));

        // ---------- 字符串 ----------
        cases.add(new Case("upperAndLen", "ABC:3",
                "upper(\"abc\") + \":\" + len(\"abc\")",
                "\"abc\".toUpperCase() + \":\" + \"abc\".length()",
                "return string.upper(\"abc\") .. \":\" .. #\"abc\""));
        cases.add(new Case("splitAndJoin", "a-b-c",
                "join(split(\"a,b,c\", \",\"), \"-\")",
                "\"a,b,c\".split(\",\").join(\"-\")",
                "return (\"a,b,c\"):gsub(\",\", \"-\")"));
        cases.add(new Case("startsWith", "true",
                "starts_with(\"zlang\", \"z\")",
                "\"zlang\".startsWith(\"z\")",
                "local s = \"zlang\"\n"
                + "return s:sub(1, 1) == \"z\""));
        cases.add(new Case("interpolation", "hello zifang, 2+3=5",
                "\"hello {name}, 2+3={2 + 3}\"",
                "\"hello ${name}, 2+3=${2 + 3}\"",
                "return \"hello \" .. name .. \", 2+3=\" .. tostring(2 + 3)",
                Map.of("name", "zifang")));
        cases.add(new Case("interpolationEscape", "escaped {notexpr}",
                "\"escaped {{notexpr}}\"",
                "'escaped {notexpr}'",
                "return \"escaped {notexpr}\""));

        // ---------- 绑定变量 ----------
        cases.add(new Case("boundVariable", "zifang",
                "name",
                "name",
                "return name",
                Map.of("name", "zifang")));

        // ---------- Java 互操作（lua 的 POJO 互操作与语义差异过大，不参与） ----------
        cases.add(new Case("javaInteropFieldAndMethod", "7",
                "p.x + p.getY()",
                "p.x + p.getY()",
                null,
                Map.of("p", new Point(3, 4))));

        // ---------- ZScript 独享舒适语法（吸收自 groovy；lua 无对应语法） ----------
        cases.add(new Case("elvisDefault", "30",
                "cfg = {host: \"db\"}\n"
                + "cfg.timeout ?: 30",
                "def cfg = [host: \"db\"]\n"
                + "cfg.timeout ?: 30",
                null));
        cases.add(new Case("elvisShortCircuit", "5",
                "n = 5\n"
                + "n ?: 99",
                "def n = 5\n"
                + "n ?: 99",
                null));
        cases.add(new Case("safeNavigation", "null",
                "user = {name: \"zifang\"}\n"
                + "str(user?.address?.city)",
                "def user = [name: \"zifang\"]\n"
                + "user?.address?.city",
                null));
        cases.add(new Case("methodStyleBuiltin", "a-b-c",
                "\"a,b,c\".split(\",\").join(\"-\")",
                "\"a,b,c\".split(\",\").join(\"-\")",
                null));
        cases.add(new Case("methodStyleChain", "1-2-3",
                "[3, 1, 2].sort().join(\"-\")",
                "[3, 1, 2].sort().join(\"-\")",
                null));
        cases.add(new Case("methodStyleString", "true",
                "\"zlang\".starts_with(\"z\")",
                "\"zlang\".startsWith(\"z\")",
                null));
        cases.add(new Case("methodStyleMapKeys", "kv",
                "m = {k: 1, v: 2}\n"
                + "m.keys().join(\"\")",
                "def m = [k: 1, v: 2]\n"
                + "m.keySet().join(\"\")",
                null));

        return cases;
    }

    // ---------------------------------------------------------------- 引擎执行

    @Test
    public void zlangEngine() {
        for (Case c : CASES) {
            ZLang lang = ZLang.create();
            c.bindings().forEach(lang::bind);
            assertEquals(c.expected(), normalize(lang.eval(c.zs())), "[zlang] " + c.name());
        }
    }

    @Test
    public void groovyEngine() {
        for (Case c : CASES) {
            if (c.groovy() == null) continue;
            Binding binding = new Binding();
            c.bindings().forEach(binding::setProperty);
            GroovyShell shell = new GroovyShell(binding);
            assertEquals(c.expected(), normalize(shell.evaluate(c.groovy())), "[groovy] " + c.name());
        }
    }

    @Test
    public void luaEngine() {
        for (Case c : CASES) {
            if (c.lua() == null) continue;
            Globals globals = JsePlatform.standardGlobals();
            c.bindings().forEach((k, v) -> {
                if (v instanceof Number n) globals.set(k, LuaValue.valueOf(n.doubleValue()));
                else if (v instanceof String s) globals.set(k, LuaValue.valueOf(s));
                else if (v instanceof Boolean b) globals.set(k, LuaValue.valueOf(b));
                else globals.set(k, LuaValue.valueOf(String.valueOf(v)));
            });
            LuaValue chunk = globals.load(c.lua());
            LuaValue result = chunk.call();
            String expected = c.luaExpected() != null ? c.luaExpected() : c.expected();
            assertEquals(expected, normalizeLua(result), "[lua] " + c.name());
        }
    }

    // ---------------------------------------------------------------- 归一化

    /** 三家数值域不同（Integer/long/double/BigInteger），整数值统一为无小数点字符串 */
    private static String normalize(Object v) {
        if (v == null) return "null";
        if (v instanceof Boolean b) return String.valueOf(b);
        if (v instanceof Number n) {
            double d = n.doubleValue();
            if (d == Math.rint(d) && !Double.isInfinite(d)) return String.valueOf((long) d);
            return String.valueOf(d);
        }
        return String.valueOf(v);
    }

    private static String normalizeLua(LuaValue v) {
        if (v.isnil()) return "null";
        if (v.isboolean()) return String.valueOf(v.toboolean());
        if (v.isnumber()) return normalize(v.todouble());
        if (v.istable()) {
            StringBuilder sb = new StringBuilder();
            for (int i = 1; i <= v.length(); i++) {
                if (i > 1) sb.append(", ");
                sb.append(normalizeLua(v.get(i)));
            }
            return sb.toString();
        }
        return v.tojstring();
    }

    /** 对拍用 POJO */
    public static class Point {
        public int x;
        private final int y;

        public Point(int x, int y) {
            this.x = x;
            this.y = y;
        }

        public int getY() { return y; }
    }
}
