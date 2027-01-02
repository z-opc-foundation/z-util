package com.zifang.util.zlang;

import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * ZScript 的 AI-friendly 语法特性（面向 Agent 的契约/能力/意图 + 结构化诊断 + 机器可读清单）：
 * <ul>
 *   <li>{@code require expr: msg} / {@code ensure expr: msg} 函数前后置契约（提升到入口/所有出口）</li>
 *   <li>{@code check expr: msg} 运行期断言</li>
 *   <li>{@code caps [io, clock, host]} 显式能力声明（最小权限，未声明=不受限）</li>
 *   <li>{@code intent "..."} 程序意图元信息</li>
 *   <li>{@link ZLangException#toDiagnostic()} 结构化机器可读诊断（code/line/function/stack/hint）</li>
 *   <li>{@link ZLang#manifest()} 机器可读程序清单（intent/caps/函数契约/规模）</li>
 * </ul>
 */
public class ZLangAiFriendlyTest {

    // ---------- 契约：require / ensure ----------

    @Test
    public void requireHoistedToFunctionEntry() {
        // require 写在 return 之后仍须在入口生效
        Object r = ZLang.create().eval(
                "fn half(n) {\n  return n / 2\n  require n >= 0: \"n must be non-negative\"\n}\nhalf(8)");
        assertEquals(4, r);
        ZLangException e = assertThrows(ZLangException.class, () -> ZLang.create().eval(
                "fn half(n) {\n  return n / 2\n  require n >= 0: \"n 必须非负\"\n}\nhalf(-3)"));
        assertTrue(e.getMessage().contains("前置条件不满足: n 必须非负"), e.getMessage());
        assertEquals("E_CONTRACT", e.code());
        assertEquals(3, e.line());
        assertEquals("half", e.function());
        assertTrue(e.stack().startsWith("<main>"), e.stack());
        assertTrue(e.stack().contains("half:3"), e.stack());
    }

    @Test
    public void requireWithoutMessageUsesDefault() {
        ZLangException e = assertThrows(ZLangException.class,
                () -> ZLang.create().eval("fn f(x) {\n  require x > 0\n}\nf(0)"));
        assertTrue(e.getMessage().contains("前置条件不满足"), e.getMessage());
        assertEquals("E_CONTRACT", e.code());
    }

    @Test
    public void ensureHoistedToAllExits() {
        Object r = ZLang.create().eval(
                "fn f(x) {\n  if x > 0 {\n    return x\n  }\n  return 0\n  ensure x >= 0: \"x 必须非负\"\n}\nf(5)");
        assertEquals(5, r);
        // 负值走 else 分支的 return 出口也须过 ensure
        ZLangException e = assertThrows(ZLangException.class, () -> ZLang.create().eval(
                "fn f(x) {\n  if x > 0 {\n    return x\n  }\n  return 0\n  ensure x >= 0: \"x 必须非负\"\n}\nf(-1)"));
        assertTrue(e.getMessage().contains("后置条件不满足: x 必须非负"), e.getMessage());
        assertEquals("E_CONTRACT", e.code());
        assertEquals("f", e.function());
    }

    @Test
    public void ensureChecksImplicitReturnExitToo() {
        ZLangException e = assertThrows(ZLangException.class,
                () -> ZLang.create().eval("fn f(x) {\n  y = x - 10\n  ensure y > 0: \"y 必须大于 0\"\n  y\n}\nf(3)"));
        assertTrue(e.getMessage().contains("后置条件不满足: y 必须大于 0"), e.getMessage());
        assertEquals("E_CONTRACT", e.code());
        assertEquals("f", e.function());
    }

    @Test
    public void contractsOnlyAllowedInsideFunctions() {
        ZLangException req = assertThrows(ZLangException.class,
                () -> ZLang.create().eval("require 1 == 1"));
        assertEquals("E_CONTRACT", req.code());
        assertTrue(req.getMessage().contains("require 只能在函数内使用"), req.getMessage());
        ZLangException ens = assertThrows(ZLangException.class,
                () -> ZLang.create().eval("ensure 1 == 1"));
        assertEquals("E_CONTRACT", ens.code());
        assertTrue(ens.getMessage().contains("ensure 只能在函数内使用"), ens.getMessage());
        // 嵌套在 if 块内（非函数体顶层）同样拒绝
        ZLangException nested = assertThrows(ZLangException.class,
                () -> ZLang.create().eval("fn f(x) {\n  if x > 0 {\n    require x < 10\n  }\n}\nf(1)"));
        assertEquals("E_CONTRACT", nested.code());
        assertTrue(nested.getMessage().contains("函数体顶层"), nested.getMessage());
    }

    @Test
    public void contractsApplyToNestedFnIndependently() {
        ZLang lang = ZLang.create();
        Object r = lang.eval(
                "fn outer(n) {\n"
                + "  require n > 0\n"
                + "  fn inner(m) {\n"
                + "    require m < n: \"m 必须小于 n\"\n"
                + "    return m\n"
                + "  }\n"
                + "  return inner(n - 1)\n"
                + "}\n"
                + "outer(3)");
        assertEquals(2, r);
        ZLangException e = assertThrows(ZLangException.class, () -> ZLang.create().eval(
                "fn outer(n) {\n"
                + "  require n > 0\n"
                + "  fn inner(m) {\n"
                + "    require m < n: \"m 必须小于 n\"\n"
                + "    return m\n"
                + "  }\n"
                + "  return inner(n + 1)\n"
                + "}\n"
                + "outer(3)"));
        assertEquals("E_CONTRACT", e.code());
        assertEquals("inner", e.function());
        assertTrue(e.getMessage().contains("m 必须小于 n"), e.getMessage());
    }

    @Test
    public void contractMessageCanBeDynamicExpression() {
        ZLangException e = assertThrows(ZLangException.class,
                () -> ZLang.create().eval("fn f(x) {\n  require x > 0: \"bad value: {x}\"\n}\nf(-2)"));
        assertTrue(e.getMessage().contains("前置条件不满足: bad value: -2"), e.getMessage());
        assertEquals("E_CONTRACT", e.code());
    }

    // ---------- 断言：check ----------

    @Test
    public void checkPassesAndFailsWithStructuredDiagnostic() {
        assertEquals(5, ZLang.create().eval("x = 5\ncheck x > 0: \"x 必须为正\"\nx"));
        ZLangException e = assertThrows(ZLangException.class,
                () -> ZLang.create().eval("x = -1\ncheck x > 0: \"x 必须为正\"\nx"));
        assertTrue(e.getMessage().contains("断言失败: x 必须为正"), e.getMessage());
        assertEquals("E_ASSERT", e.code());
        assertEquals(2, e.line());
        assertEquals("<main>", e.function());
        assertNotNull(e.hint());
    }

    @Test
    public void checkWithoutMessageUsesDefault() {
        ZLangException e = assertThrows(ZLangException.class,
                () -> ZLang.create().eval("check 1 > 2"));
        assertTrue(e.getMessage().contains("断言失败"), e.getMessage());
        assertEquals("E_ASSERT", e.code());
    }

    @Test
    public void checkInsideLoopAndFunction() {
        ZLangException e = assertThrows(ZLangException.class, () -> ZLang.create().eval(
                "fn sum_to(n) {\n"
                + "  total = 0\n"
                + "  for i in 1..n {\n"
                + "    check i != 3: \"i 不能为 3\"\n"
                + "    total += i\n"
                + "  }\n"
                + "  return total\n"
                + "}\n"
                + "sum_to(5)"));
        assertTrue(e.getMessage().contains("断言失败: i 不能为 3"), e.getMessage());
        assertEquals("E_ASSERT", e.code());
        assertEquals("sum_to", e.function());
        assertEquals(4, e.line());
        assertTrue(e.stack().contains("sum_to:4"), e.stack());
    }

    // ---------- 能力声明：caps ----------

    @Test
    public void capsDeclarationGatesEffects() {
        // 声明 caps [clock]：允许 now()，禁止 print()（io 未声明）
        assertEquals(Boolean.TRUE, ZLang.create().eval("caps [clock]\nnow() > 0"));
        ZLangException e = assertThrows(ZLangException.class,
                () -> ZLang.create().eval("caps [clock]\nprint(\"hi\")"));
        assertEquals("E_CAP", e.code());
        assertTrue(e.getMessage().contains("能力未声明"), e.getMessage());
        assertTrue(e.getMessage().contains("io"), e.getMessage());
        assertTrue(e.getMessage().contains("print"), e.getMessage());
    }

    @Test
    public void capsEmptyBlocksAllEffects() {
        ZLangException e = assertThrows(ZLangException.class,
                () -> ZLang.create().eval("caps []\nnow()"));
        assertEquals("E_CAP", e.code());
        assertTrue(e.getMessage().contains("clock"), e.getMessage());
        // 纯计算不受影响
        assertEquals(3, ZLang.create().eval("caps []\nx = 1 + 2\nx"));
    }

    @Test
    public void capsHostGatesJavaInterop() {
        ZLangTest.Point p = new ZLangTest.Point(3, 4);
        ZLangException member = assertThrows(ZLangException.class,
                () -> ZLang.create().bind("p", p).eval("caps []\np.x"));
        assertEquals("E_CAP", member.code());
        assertTrue(member.getMessage().contains("host"), member.getMessage());
        assertTrue(member.getMessage().contains(".x"), member.getMessage());
        ZLangException call = assertThrows(ZLangException.class,
                () -> ZLang.create().bind("p", p).eval("caps []\np.sum()"));
        assertEquals("E_CAP", call.code());
        assertTrue(call.getMessage().contains("host"), call.getMessage());
        assertTrue(call.getMessage().contains(".sum()"), call.getMessage());
        // 显式声明 host 后放行
        assertEquals(3, ZLang.create().bind("p", p).eval("caps [host]\np.x"));
        assertEquals(7, ZLang.create().bind("p", p).eval("caps [host]\np.sum()"));
    }

    @Test
    public void capsGateAppliesInsideClosuresAndBuiltins() {
        // 高阶函数回调里的 print 同样受 caps 约束
        ZLangException blocked = assertThrows(ZLangException.class,
                () -> ZLang.create().eval("caps []\nmap([1], x -> print(x))"));
        assertEquals("E_CAP", blocked.code());
        assertTrue(blocked.getMessage().contains("io"), blocked.getMessage());
        // split 属纯内置函数，无需声明能力
        assertEquals("[a, b]", ZLang.create().eval("caps []\nstr(\"a,b\".split(\",\"))"));
    }

    @Test
    public void capsValidationErrors() {
        ZLangException unknown = assertThrows(ZLangException.class,
                () -> ZLang.create().eval("caps [network]"));
        assertEquals("E_CAPS", unknown.code());
        assertTrue(unknown.getMessage().contains("未知能力"), unknown.getMessage());
        assertTrue(unknown.getMessage().contains("io"), unknown.getMessage());
        ZLangException dup = assertThrows(ZLangException.class,
                () -> ZLang.create().eval("caps [io, io]"));
        assertEquals("E_CAPS", dup.code());
        assertTrue(dup.getMessage().contains("重复"), dup.getMessage());
        ZLangException twice = assertThrows(ZLangException.class,
                () -> ZLang.create().eval("caps [io]\ncaps [clock]"));
        assertEquals("E_CAPS", twice.code());
        assertTrue(twice.getMessage().contains("只能声明一次"), twice.getMessage());
        ZLangException inFn = assertThrows(ZLangException.class,
                () -> ZLang.create().eval("fn f() {\n  caps [io]\n}\nf()"));
        assertEquals("E_CAPS", inFn.code());
        assertTrue(inFn.getMessage().contains("顶层"), inFn.getMessage());
    }

    @Test
    public void capsApplyOnHostCallIntoScriptFunction() {
        ZLang lang = ZLang.create();
        lang.eval("caps [clock]\nfn tick() {\n  return now() > 0\n}");
        assertEquals(Boolean.TRUE, lang.call("tick"));
        ZLang lang2 = ZLang.create();
        lang2.eval("caps []\nfn boom() {\n  return print(\"x\")\n}");
        ZLangException e = assertThrows(ZLangException.class, () -> lang2.call("boom"));
        assertEquals("E_CAP", e.code());
        assertEquals("boom", e.function());
    }

    // ---------- 意图声明：intent ----------

    @Test
    public void intentIsRecordedAndExposedInManifest() {
        ZLang lang = ZLang.create().compile("intent \"统计订单金额\"\nx = 1 + 2\nx");
        assertEquals(3, lang.run());
        assertEquals("统计订单金额", lang.chunk().intent);
        String manifest = lang.manifest();
        assertTrue(manifest.contains("\"intent\":\"统计订单金额\""), manifest);
        assertTrue(manifest.contains("\"unrestricted\":true"), manifest);
    }

    @Test
    public void intentValidationErrors() {
        ZLangException dup = assertThrows(ZLangException.class,
                () -> ZLang.create().eval("intent \"a\"\nintent \"b\""));
        assertEquals("E_INTENT", dup.code());
        assertTrue(dup.getMessage().contains("只能声明一次"), dup.getMessage());
        ZLangException interp = assertThrows(ZLangException.class,
                () -> ZLang.create().eval("x = 1\nintent \"a {x}\""));
        assertEquals("E_INTENT", interp.code());
        assertTrue(interp.getMessage().contains("插值"), interp.getMessage());
        ZLangException inFn = assertThrows(ZLangException.class,
                () -> ZLang.create().eval("fn f() {\n  intent \"x\"\n}\nf()"));
        assertEquals("E_INTENT", inFn.code());
        assertTrue(inFn.getMessage().contains("顶层"), inFn.getMessage());
    }

    // ---------- 结构化诊断 ----------

    @Test
    public void diagnosticMapIsMachineReadable() {
        ZLangException e = assertThrows(ZLangException.class,
                () -> ZLang.create().eval("fn f() {\n  return missing_var\n}\nf()"));
        Map<String, Object> diag = e.toDiagnostic();
        assertEquals("E_UNDEFINED_VAR", diag.get("code"));
        assertEquals("未定义变量: missing_var", diag.get("message"));
        assertEquals(2, diag.get("line"));
        assertEquals("f", diag.get("function"));
        assertTrue(String.valueOf(diag.get("stack")).contains("f:2"));
        assertNotNull(diag.get("hint"));
        // 人类可读消息保持不变
        assertTrue(e.getMessage().startsWith("第 2 行: 未定义变量: missing_var"), e.getMessage());
    }

    @Test
    public void diagnosticCodesCoverCommonErrors() {
        assertEquals("E_SYNTAX", assertThrows(ZLangException.class,
                () -> ZLang.create().eval("if true { ")).code());
        assertEquals("E_UNDEFINED_FN", assertThrows(ZLangException.class,
                () -> ZLang.create().eval("nope(1)")).code());
        assertEquals("E_ARG_COUNT", assertThrows(ZLangException.class,
                () -> ZLang.create().eval("fn f(a) { a }\nf(1, 2)")).code());
        assertEquals("E_NOT_CALLABLE", assertThrows(ZLangException.class,
                () -> ZLang.create().eval("f = 1\nf()")).code());
        assertEquals("E_DIV_ZERO", assertThrows(ZLangException.class,
                () -> ZLang.create().eval("x = 1 / 0")).code());
        assertEquals("E_INDEX", assertThrows(ZLangException.class,
                () -> ZLang.create().eval("[1, 2][5]")).code());
        assertEquals("E_TYPE", assertThrows(ZLangException.class,
                () -> ZLang.create().eval("len(1)")).code());
        assertEquals("E_TYPE", assertThrows(ZLangException.class,
                () -> ZLang.create().eval("1 + [2]")).code());
        assertEquals("E_DEBUG_ABORT", assertThrows(ZLangException.class, () ->
                ZLang.create().breakpoint(1).onBreak(f -> false).eval("x = 1")).code());
    }

    @Test
    public void syntaxErrorLineIsPrecise() {
        ZLangException e = assertThrows(ZLangException.class,
                () -> ZLang.create().eval("a = 1\nb = 2\nx = "));
        assertEquals("E_SYNTAX", e.code());
        assertEquals(3, e.line());
        assertTrue(e.getMessage().contains("语法错误"), e.getMessage());
    }

    // ---------- 机器可读清单 manifest ----------

    @Test
    public void manifestListsCapsContractsAndFunctions() {
        ZLang lang = ZLang.create().compile(
                "intent \"整除校验\"\n"
                + "caps [clock]\n"
                + "fn divide(a, b) {\n"
                + "  require b != 0: \"b 不能为 0\"\n"
                + "  q = a / b\n"
                + "  ensure q * b <= a: \"商上界\"\n"
                + "  return q\n"
                + "}\n"
                + "divide(10, 2)");
        String m = lang.manifest();
        assertNotNull(m);
        assertTrue(m.startsWith("{\"language\":\"zscript\",\"version\":1"), m);
        assertTrue(m.contains("\"intent\":\"整除校验\""), m);
        assertTrue(m.contains("\"caps\":[\"clock\"]"), m);
        assertTrue(m.contains("\"unrestricted\":false"), m);
        assertTrue(m.contains("\"name\":\"divide\""), m);
        assertTrue(m.contains("\"params\":[\"a\",\"b\"]"), m);
        assertTrue(m.contains("\"arity\":2"), m);
        assertTrue(m.contains("\"requires\":[\"b != 0\"]"), m);
        assertTrue(m.contains("\"ensures\":[\"q * b <= a\"]"), m);
        assertTrue(m.contains("\"line\":3"), m);
        assertEquals(5, lang.run());
        assertNull(ZLang.create().manifest());
    }

    @Test
    public void manifestIsDeterministicAndEscapes() {
        String src = "intent \"he said \\\"hi\\\"\"\nx = 1";
        String m1 = ZLang.create().compile(src).manifest();
        String m2 = ZLang.create().compile(src).manifest();
        assertEquals(m1, m2);
        assertTrue(m1.contains("\\\"hi\\\""), m1);
        String plain = ZLang.create().compile("x = 1").manifest();
        assertTrue(plain.contains("\"intent\":null"), plain);
        assertTrue(plain.contains("\"caps\":null"), plain);
        assertTrue(plain.contains("\"functions\":[]"), plain);
    }

    @Test
    public void manifestReflectsNestedFunctions() {
        String m = ZLang.create().compile(
                "fn outer(n) {\n"
                + "  require n > 0\n"
                + "  fn inner(m) {\n"
                + "    return m + 1\n"
                + "  }\n"
                + "  return inner(n)\n"
                + "}\n"
                + "outer(1)").manifest();
        assertTrue(m.contains("\"name\":\"outer\""), m);
        assertTrue(m.contains("\"name\":\"inner\""), m);
        assertTrue(m.contains("\"requires\":[\"n > 0\"]"), m);
        assertTrue(m.contains("\"requires\":[]"), m);
    }

    // ---------- 与调试/优化共存 ----------

    @Test
    public void breakpointsStillHitInsideContractedFunctions() {
        ZLang lang = ZLang.create();
        List<String> hits = new ArrayList<>();
        lang.breakpoint("f", 3).onBreak(f -> {
            hits.add(f.function() + ":" + f.line() + " x=" + (f.has("x") ? f.get("x") : "?"));
            return true;
        });
        Object r = lang.eval(
                "fn f(x) {\n"
                + "  require x > 0\n"
                + "  y = x + 1\n"
                + "  return y\n"
                + "  ensure y > 0\n"
                + "}\n"
                + "f(2)");
        assertEquals(3, r);
        assertEquals(Arrays.asList("f:3 x=2"), hits);
    }

    @Test
    public void optimizedBytecodeStillEnforcesContracts() {
        ZLang lang = ZLang.create().compile(
                "fn f(x) {\n"
                + "  require x > 0: \"x 正\"\n"
                + "  return 1 + 2\n"
                + "}\n"
                + "f(1)");
        assertEquals(3, lang.run());
        ZLangException e = assertThrows(ZLangException.class, () -> ZLang.create().compile(
                "fn f(x) {\n  require x > 0: \"x 正\"\n  return 1 + 2\n}\nf(0)").run());
        assertEquals("E_CONTRACT", e.code());
        assertTrue(e.getMessage().contains("x 正"), e.getMessage());
    }
}
