package com.zifang.util.zlang;

import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 脚本执行能力：try/catch/finally、throw、switch/case/default、import 模块、资源预算。
 */
public class ZLangScriptExecTest {

    @Test
    public void tryCatchCapturesThrownValue() {
        Object v = ZLang.create().eval(
                "r = \"\"\n"
                        + "try {\n"
                        + "  throw \"boom\"\n"
                        + "} catch (e) {\n"
                        + "  r = e.message\n"
                        + "}\n"
                        + "r");
        assertEquals("boom", v);
    }

    @Test
    public void catchVariableReceivesStructuredErrorMap() {
        Object v = ZLang.create().eval(
                "try {\n"
                        + "  throw {code: \"E_CUSTOM\", message: \"bad input\"}\n"
                        + "} catch (e) {\n"
                        + "  e\n"
                        + "}");
        @SuppressWarnings("unchecked")
        Map<String, Object> err = (Map<String, Object>) v;
        assertEquals("E_CUSTOM", err.get("code"));
        assertEquals("bad input", err.get("message"));
        assertTrue(err.containsKey("line"));
        assertEquals("E_CUSTOM", err.get("code"));
        assertTrue(err.get("hint") != null);
    }

    @Test
    public void runtimeErrorsAreCatchableWithCode() {
        Object v = ZLang.create().eval(
                "out = []\n"
                        + "try {\n"
                        + "  1 / 0\n"
                        + "} catch (e) {\n"
                        + "  out.push(e.code)\n"
                        + "}\n"
                        + "try {\n"
                        + "  undefined_xyz\n"
                        + "} catch (e) {\n"
                        + "  out.push(e.code)\n"
                        + "}\n"
                        + "out");
        List<?> out = (List<?>) v;
        assertEquals("E_DIV_ZERO", out.get(0));
        assertEquals("E_UNDEFINED_VAR", out.get(1));
    }

    @Test
    public void nestedTryRethrowPreservesMessage() {
        Object v = ZLang.create().eval(
                "try {\n"
                        + "  try {\n"
                        + "    throw \"inner\"\n"
                        + "  } catch (e) {\n"
                        + "    throw \"outer: \" + e.message\n"
                        + "  }\n"
                        + "} catch (e2) {\n"
                        + "  e2.message\n"
                        + "}");
        assertEquals("outer: inner", v);
    }

    @Test
    public void catchWithoutVariableDiscardsError() {
        Object v = ZLang.create().eval(
                "r = \"\"\n"
                        + "try {\n"
                        + "  throw \"x\"\n"
                        + "} catch {\n"
                        + "  r = \"caught\"\n"
                        + "}\n"
                        + "r");
        assertEquals("caught", v);
    }

    @Test
    public void finallyRunsOnNormalAndCatchPaths() {
        Object v = ZLang.create().eval(
                "log = []\n"
                        + "try {\n"
                        + "  log.push(\"t1\")\n"
                        + "} catch (e) {\n"
                        + "  log.push(\"c1\")\n"
                        + "} finally {\n"
                        + "  log.push(\"f1\")\n"
                        + "}\n"
                        + "try {\n"
                        + "  throw \"boom\"\n"
                        + "} catch (e) {\n"
                        + "  log.push(\"c2\")\n"
                        + "} finally {\n"
                        + "  log.push(\"f2\")\n"
                        + "}\n"
                        + "log");
        @SuppressWarnings("unchecked")
        List<Object> log = (List<Object>) v;
        assertEquals(List.of("t1", "f1", "c2", "f2"), log);
    }

    @Test
    public void finallyOnlyRunsBeforeExceptionPropagates() {
        List<Object> events = new ArrayList<>();
        Object v = ZLang.create().bind("events", events).eval(
                "out = \"\"\n"
                        + "try {\n"
                        + "  try {\n"
                        + "    throw \"boom\"\n"
                        + "  } finally {\n"
                        + "    events.push(\"finally\")\n"
                        + "  }\n"
                        + "} catch (e) {\n"
                        + "  out = e.message\n"
                        + "}\n"
                        + "out");
        assertEquals("boom", v);
        assertEquals(List.of("finally"), events);
    }

    @Test
    public void finallyOnlyRunsOnNormalPath() {
        List<Object> events = new ArrayList<>();
        ZLang.create().bind("events", events).eval(
                "try {\n"
                        + "  events.push(\"body\")\n"
                        + "} finally {\n"
                        + "  events.push(\"finally\")\n"
                        + "}");
        assertEquals(List.of("body", "finally"), events);
    }

    @Test
    public void finallyRunsOnReturnInTryAndCatch() {
        List<Object> events = new ArrayList<>();
        Object v = ZLang.create().bind("events", events).eval(
                "fn f(mode) {\n"
                        + "  try {\n"
                        + "    if mode == \"try\" { return 1 }\n"
                        + "    throw mode\n"
                        + "  } catch (e) {\n"
                        + "    return 2\n"
                        + "  } finally {\n"
                        + "    events.push(\"f-\" + mode)\n"
                        + "  }\n"
                        + "}\n"
                        + "[f(\"try\"), f(\"catch\")]");
        assertEquals(List.of("f-try", "f-catch"), events);
        assertEquals(List.of(1, 2), v);
    }

    @Test
    public void finallyRunsOnBreakAndContinue() {
        Object v = ZLang.create().eval(
                "log = []\n"
                        + "for i in [0, 1, 2] {\n"
                        + "  try {\n"
                        + "    if i == 1 { continue }\n"
                        + "    log.push(\"i\" + i)\n"
                        + "  } finally {\n"
                        + "    log.push(\"f\" + i)\n"
                        + "  }\n"
                        + "}\n"
                        + "for j in [0, 1, 2] {\n"
                        + "  try {\n"
                        + "    log.push(\"j\" + j)\n"
                        + "    break\n"
                        + "  } finally {\n"
                        + "    log.push(\"g\" + j)\n"
                        + "  }\n"
                        + "}\n"
                        + "log");
        @SuppressWarnings("unchecked")
        List<Object> log = (List<Object>) v;
        assertEquals(List.of("i0", "f0", "f1", "i2", "f2", "j0", "g0"), log);
    }

    @Test
    public void tryInsideForLoopPreservesIterator() {
        Object v = ZLang.create().eval(
                "out = []\n"
                        + "for x in [1, 2, 3] {\n"
                        + "  try {\n"
                        + "    if x == 2 { throw \"two\" }\n"
                        + "    out.push(x)\n"
                        + "  } catch (e) {\n"
                        + "    out.push(\"caught:\" + e.message)\n"
                        + "  }\n"
                        + "}\n"
                        + "out");
        assertEquals(List.of(1, "caught:two", 3), v);
    }

    @Test
    public void switchMatchesFallthroughDefaultAndBreak() {
        Object v = ZLang.create().eval(
                "fn label(n) {\n"
                        + "  out = \"\"\n"
                        + "  switch n {\n"
                        + "    case 1:\n"
                        + "      out = \"one\"\n"
                        + "      break\n"
                        + "    case 2:\n"
                        + "    case 3:\n"
                        + "      out = \"two-or-three\"\n"
                        + "      break\n"
                        + "    default:\n"
                        + "      out = \"other\"\n"
                        + "  }\n"
                        + "  return out\n"
                        + "}\n"
                        + "[label(1), label(2), label(3), label(9)]");
        assertEquals(List.of("one", "two-or-three", "two-or-three", "other"), v);
    }

    @Test
    public void switchFallthroughWithoutBreakAndStringCases() {
        Object v = ZLang.create().eval(
                "out = \"\"\n"
                        + "switch \"b\" {\n"
                        + "  case \"a\":\n"
                        + "    out = out + \"A\"\n"
                        + "  case \"b\":\n"
                        + "    out = out + \"B\"\n"
                        + "  case \"c\":\n"
                        + "    out = out + \"C\"\n"
                        + "    break\n"
                        + "  default:\n"
                        + "    out = out + \"D\"\n"
                        + "}\n"
                        + "out");
        assertEquals("BC", v);
    }

    @Test
    public void switchDefaultFirstAndNoMatchWithoutDefault() {
        Object v = ZLang.create().eval(
                "fn pick(n) {\n"
                        + "  out = \"none\"\n"
                        + "  switch n {\n"
                        + "    default:\n"
                        + "      out = \"default\"\n"
                        + "      break\n"
                        + "    case 1:\n"
                        + "      out = \"one\"\n"
                        + "      break\n"
                        + "  }\n"
                        + "  return out\n"
                        + "}\n"
                        + "a = pick(1)\n"
                        + "b = pick(2)\n"
                        + "out2 = \"keep\"\n"
                        + "switch 9 {\n"
                        + "  case 1:\n"
                        + "    out2 = \"hit\"\n"
                        + "}\n"
                        + "[a, b, out2]");
        assertEquals(List.of("one", "default", "keep"), v);
    }

    @Test
    public void switchBreakDoesNotBreakEnclosingLoop() {
        Object v = ZLang.create().eval(
                "out = []\n"
                        + "for i in [1, 2, 3] {\n"
                        + "  switch i {\n"
                        + "    case 2:\n"
                        + "      out.push(\"skip\")\n"
                        + "      break\n"
                        + "    default:\n"
                        + "      out.push(\"keep\" + i)\n"
                        + "  }\n"
                        + "  out.push(\"after\" + i)\n"
                        + "}\n"
                        + "out");
        assertEquals(List.of("keep1", "after1", "skip", "after2", "keep3", "after3"), v);
    }

    @Test
    public void importModuleExposesTopLevelBindingsAndAlias() {
        Object v = ZLang.create()
                .module("mathx", "fn add(a, b) {\n  return a + b\n}\nPI = 3\n")
                .eval("import mathx\n"
                        + "import mathx as m\n"
                        + "[mathx.add(2, 3), m.PI, m.add(1, 1)]");
        assertEquals(List.of(5, 3, 2), v);
    }

    @Test
    public void importedModuleSeesHostBindings() {
        Object v = ZLang.create()
                .bind("base", 10)
                .module("calc", "fn f(x) {\n  return x + base\n}\n")
                .eval("import calc\ncalc.f(5)");
        assertEquals(15, v);
    }

    @Test
    public void importUnknownModuleReportsEImport() {
        ZLangException ex = assertThrows(ZLangException.class,
                () -> ZLang.create().eval("import nope"));
        assertEquals("E_IMPORT", ex.code());
        assertTrue(ex.rawMessage().contains("未知模块"), ex.rawMessage());
    }

    @Test
    public void cyclicImportIsRejected() {
        ZLangException ex = assertThrows(ZLangException.class, () -> ZLang.create()
                .module("a", "import b\nA = 1\n")
                .module("b", "import a\nB = 1\n")
                .eval("import a"));
        assertEquals("E_IMPORT", ex.code());
        assertTrue(ex.rawMessage().contains("循环导入模块"), ex.rawMessage());
    }

    @Test
    public void importedModuleIsCachedPerVm() {
        List<Object> events = new ArrayList<>();
        ZLang.create()
                .bind("events", events)
                .module("m", "events.push(\"loaded\")\nX = 1\n")
                .eval("import m\nimport m\nm.X");
        assertEquals(1, events.size());
    }

    @Test
    public void maxStepsAbortsInfiniteLoopAndCannotBeCaught() {
        ZLangException ex = assertThrows(ZLangException.class, () -> ZLang.create()
                .maxSteps(500)
                .eval("try {\n  while true {\n  }\n} catch (e) {\n  \"caught\"\n}"));
        assertEquals("E_LIMIT", ex.code());
        assertTrue(ex.rawMessage().contains("执行步数超限"), ex.rawMessage());
    }

    @Test
    public void maxDepthAbortsInfiniteRecursion() {
        ZLangException ex = assertThrows(ZLangException.class, () -> ZLang.create()
                .maxDepth(16)
                .eval("fn f(n) {\n  return f(n + 1)\n}\nf(0)"));
        assertEquals("E_LIMIT", ex.code());
        assertTrue(ex.rawMessage().contains("调用深度超限"), ex.rawMessage());
    }

    @Test
    public void timeoutAbortsLongRunningLoop() {
        ZLangException ex = assertThrows(ZLangException.class, () -> ZLang.create()
                .timeoutMillis(60)
                .eval("while true {\n}"));
        assertEquals("E_LIMIT", ex.code());
        assertTrue(ex.rawMessage().contains("执行超时"), ex.rawMessage());
    }

    @Test
    public void budgetDoesNotAffectNormalScript() {
        Object v = ZLang.create()
                .maxSteps(100000)
                .maxDepth(64)
                .timeoutMillis(5000)
                .eval("fn fact(n) {\n  if n <= 1 { return 1 }\n  return n * fact(n - 1)\n}\nfact(6)");
        assertEquals(720, v);
    }

    @Test
    public void catchVariableUnusedAndExecutionContinuesAfterTry() {
        Object v = ZLang.create().eval(
                "x = 1\n"
                        + "try {\n"
                        + "  x = 2\n"
                        + "} catch (e) {\n"
                        + "  x = 3\n"
                        + "}\n"
                        + "x");
        assertEquals(2, v);
        assertNull(ZLang.create().eval("try {\n} catch (e) {\n}\nnull"));
    }
}
