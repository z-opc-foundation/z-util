package com.zifang.util.zlang;

import com.zifang.util.zlang.opt.ZOptimizer;
import com.zifang.util.zlang.vm.ZDebugFrame;
import com.zifang.util.zlang.vm.ZVm;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * ZLang 断点调试面：行断点、函数断点、循环重复命中、变量/调用栈读取、单步回调、
 * hook 中止执行，以及断点在优化器常量折叠/死代码消除后仍绑定源码行。
 */
public class ZLangDebugTest {

    @Test
    public void lineBreakpointHitsOncePerLineEntry() {
        ZLang lang = ZLang.create();
        List<String> hits = new ArrayList<>();
        lang.breakpoint(2).onBreak(f -> {
            hits.add(f.function() + ":" + f.line() + " a=" + f.get("a"));
            return true;
        });
        Object result = lang.eval("a = 1\nb = a + 2\nc = b * 2\nc");
        assertEquals(Arrays.asList("<main>:2 a=1"), hits);
        assertEquals(6, result);
    }

    @Test
    public void breakpointInFunctionReportsVariablesAndStack() {
        ZLang lang = ZLang.create();
        List<ZDebugFrame> frames = new ArrayList<>();
        lang.breakpoint("add", 2).onBreak(f -> {
            frames.add(f);
            return true;
        });
        Object result = lang.eval("fn add(x) {\n  y = x + 1\n  return y\n}\nadd(5)");
        assertEquals(6, result);
        assertEquals(1, frames.size());
        ZDebugFrame f = frames.get(0);
        assertEquals("add", f.function());
        assertEquals(2, f.line());
        assertEquals(5, f.get("x"));
        assertEquals(2, f.depth());
        assertFalse(f.has("y"), "断点停在行首指令前，本行赋值尚未执行");
        assertTrue(f.variables().containsKey("x"));
        assertTrue(f.stackTrace().startsWith("<main>"));
        assertTrue(f.stackTrace().contains("add:2"));
        assertNotNull(f.vm());
    }

    @Test
    public void loopBreakpointHitsEveryIteration() {
        ZLang lang = ZLang.create();
        List<Object> seen = new ArrayList<>();
        lang.breakpoint(2).onBreak(f -> {
            seen.add(f.has("i") ? f.get("i") : null);
            return true;
        });
        Object result = lang.eval("s = 0\nfor i in 1..3 { s += i }\ns");
        assertEquals(6, result);
        assertEquals(4, seen.size(), "1 次进入循环 + 3 轮迭代（末轮后回边再命中一次）");
    }

    @Test
    public void functionBreakpointWithWildcard() {
        ZLang lang = ZLang.create();
        AtomicInteger count = new AtomicInteger();
        lang.breakpoint(2).onBreak(f -> {
            count.incrementAndGet();
            return true;
        });
        lang.eval("fn f() {\n  return 1\n}\nf()\nf()");
        assertEquals(2, count.get(), "通配行断点应在每次 f() 调用的第 2 行命中");
    }

    @Test
    public void stepHookSeesEachInstruction() {
        ZLang lang = ZLang.create();
        List<Integer> lines = new ArrayList<>();
        lang.onStep(f -> lines.add(f.line()));
        lang.eval("x = 1\ny = 2");
        assertFalse(lines.isEmpty());
        assertTrue(lines.contains(1));
        assertTrue(lines.contains(2));
    }

    @Test
    public void hookReturningFalseAbortsExecution() {
        ZLang lang = ZLang.create();
        lang.breakpoint(1).onBreak(f -> false);
        ZLangException e = assertThrows(ZLangException.class, () -> lang.eval("x = 1"));
        assertTrue(e.getMessage().contains("中止"), e.getMessage());
    }

    @Test
    public void breakpointsSurviveCompile() {
        ZLang lang = ZLang.create();
        List<String> hits = new ArrayList<>();
        lang.breakpoint(2).onBreak(f -> {
            hits.add("hit " + f.line());
            return true;
        });
        lang.compile("a = 1\nb = 2");
        lang.run();
        assertEquals(Arrays.asList("hit 2"), hits);
    }

    @Test
    public void breakpointBindsSourceLineAfterOptimization() {
        ZLang lang = ZLang.create();
        List<Object> lines = new ArrayList<>();
        lang.breakpoint(1).onBreak(f -> {
            lines.add(f.line());
            return true;
        });
        // 1 + 2 会被常量折叠成单条 CONST，断点仍须落在第 1 行
        Object result = lang.eval("x = 1 + 2\nx");
        assertEquals(3, result);
        assertEquals(Arrays.asList(1), lines);
    }

    @Test
    public void lastBreakFrameAndClearBreakpoints() {
        ZLang lang = ZLang.create();
        lang.breakpoint(1);
        lang.eval("x = 1");
        assertNotNull(lang.lastBreakFrame());
        assertEquals(1, lang.lastBreakFrame().line());
        ZDebugFrame first = lang.lastBreakFrame();
        lang.clearBreakpoints();
        lang.eval("x = 2");
        assertEquals(first, lang.lastBreakFrame(), "清断点后不应再命中新行");
        assertEquals(0, ZOptimizer.optimize(lang.chunk()));
    }
}
