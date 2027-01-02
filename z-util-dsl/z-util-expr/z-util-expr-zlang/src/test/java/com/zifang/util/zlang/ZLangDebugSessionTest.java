package com.zifang.util.zlang;

import com.zifang.util.zlang.vm.ZBreakpoint;
import com.zifang.util.zlang.vm.ZDebugSession;
import com.zifang.util.zlang.vm.ZDebugSnapshot;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 交互式调试会话：断点暂停/恢复、Step Over/Into/Out、暂停期间动态断点、中止、导出与历史轨迹。
 */
public class ZLangDebugSessionTest {

    @Test
    public void breakpointPausesAndResumesToCompletion() {
        ZLang lang = ZLang.create();
        ZDebugSession session = lang.debugSession(
                "a = 1\nb = a + 2\nc = b * 2\nc").breakpoint(2);

        session.start().awaitPaused();
        assertEquals(ZDebugSession.Status.PAUSED, session.status());
        ZDebugSnapshot paused = session.snapshot();
        assertNotNull(paused);
        assertEquals(ZDebugSession.StopReason.BREAKPOINT, paused.stopReason());
        assertEquals("<main>", paused.function());
        assertEquals(2, paused.line());
        assertEquals(1, paused.variables().get("a"));
        assertFalse(paused.variables().containsKey("b"));
        assertNotNull(lang.lastBreakFrame());
        assertEquals(2, lang.lastBreakFrame().line());
        assertTrue(session.exportJson().contains("\"status\":\"PAUSED\""));

        session.resume().awaitTerminated();
        assertEquals(ZDebugSession.Status.FINISHED, session.status());
        assertEquals(6, session.result());
        assertNull(session.error());
        assertEquals(Arrays.asList(paused.sequence(), paused.sequence() + 1), 
                Arrays.asList(session.history().get(0).sequence(), session.history().get(1).sequence()));
        String exported = session.exportJson();
        assertTrue(exported.contains("\"status\":\"FINISHED\""), exported);
        assertTrue(exported.contains("\"result\":6"), exported);
        assertTrue(exported.contains("\"history\":["), exported);
    }

    @Test
    public void stepOverSkipsCalleeAndStepsToNextLine() {
        ZLang lang = ZLang.create();
        ZDebugSession session = lang.debugSession(
                "fn add(x) {\n  y = x + 1\n  return y\n}\na = 1\nb = add(a)\nc = b * 2\nc")
                .breakpoint(6);

        session.start().awaitPaused();
        assertEquals(6, session.snapshot().line());
        assertEquals(1, session.snapshot().depth());

        session.stepOver().awaitPaused();
        assertEquals(ZDebugSession.Status.PAUSED, session.status());
        assertEquals(ZDebugSession.StopReason.STEP, session.stopReason());
        assertEquals(1, session.snapshot().depth(), "stepOver 应跳过 add 调用并在主程序下一行暂停");
        assertEquals(7, session.snapshot().line());
        assertEquals(2, session.snapshot().variables().get("b"));

        session.resume().awaitTerminated();
        assertEquals(4, session.result());
    }

    @Test
    public void stepIntoEntersCalleeAndStepOutReturnsToCaller() {
        ZLang lang = ZLang.create();
        ZDebugSession session = lang.debugSession(
                "fn add(x) {\n  y = x + 1\n  return y\n}\na = 1\nb = add(a)\nc = b * 2\nc")
                .breakpoint(6);

        session.start().awaitPaused();
        assertEquals(6, session.snapshot().line());

        session.stepInto().awaitPaused();
        assertEquals(ZDebugSession.StopReason.STEP, session.stopReason());
        assertEquals("add", session.snapshot().function());
        assertEquals(2, session.snapshot().line());
        assertEquals(2, session.snapshot().depth());

        session.stepOut().awaitPaused();
        assertEquals(ZDebugSession.StopReason.STEP, session.stopReason());
        assertEquals("<main>", session.snapshot().function());
        assertEquals(7, session.snapshot().line());
        assertEquals(1, session.snapshot().depth());

        session.resume().awaitTerminated();
        assertEquals(4, session.result());
    }

    @Test
    public void breakpointsCanBeChangedWhilePaused() {
        ZLang lang = ZLang.create();
        ZDebugSession session = lang.debugSession("a = 1\nb = 2\nc = 3\nc").breakpoint(1);

        session.start().awaitPaused();
        assertEquals(1, session.snapshot().line());
        assertEquals(Arrays.asList("*:1"), session.breakpointLabels());

        session.breakpoint(3);
        assertEquals(Arrays.asList("*:1", "*:3"), session.breakpointLabels());
        session.resume().awaitPaused();
        assertEquals(3, session.snapshot().line());

        session.clearBreakpoints().resume().awaitTerminated();
        assertEquals(ZDebugSession.Status.FINISHED, session.status());
        assertEquals(3, session.result());
    }

    @Test
    public void abortFromPausedMarksSessionAborted() {
        ZLang lang = ZLang.create();
        ZDebugSession session = lang.debugSession("a = 1\nb = 2\nb").breakpoint(1);

        session.start().awaitPaused();
        session.abort();
        session.awaitTerminated();
        assertEquals(ZDebugSession.Status.ABORTED, session.status());
        assertEquals(ZDebugSession.StopReason.ABORTED, session.stopReason());
        assertNull(session.result());
        assertNotNull(session.error());
        assertTrue(session.error().getMessage().contains("中止"), session.error().getMessage());
        assertTrue(session.exportJson().contains("\"status\":\"ABORTED\""));
    }

    @Test
    public void scriptErrorEndsSessionAsFailed() {
        ZLang lang = ZLang.create();
        ZDebugSession session = lang.debugSession("x = missing + 1\nx");

        session.start().awaitTerminated();
        assertEquals(ZDebugSession.Status.FAILED, session.status());
        assertEquals(ZDebugSession.StopReason.FAILED, session.stopReason());
        assertNotNull(session.error());
        assertTrue(session.exportJson().contains("\"status\":\"FAILED\""));
    }

    @Test
    public void controlRequiresPausedStateAndSessionCanOnlyStartOnce() {
        ZLang lang = ZLang.create();
        ZDebugSession session = lang.debugSession("x = 1\nx").breakpoint(1);

        assertThrows(IllegalStateException.class, session::resume);
        assertThrows(IllegalStateException.class, session::awaitTerminated);

        session.start().awaitPaused();
        assertThrows(IllegalStateException.class, session::start);

        session.resume().awaitTerminated();
        assertThrows(IllegalStateException.class, session::stepOver);
    }

    @Test
    public void snapshotJsonExportsNestedVariablesAndStack() {
        ZLang lang = ZLang.create();
        ZDebugSession session = lang.debugSession(
                "fn f(m) {\n  return m[\"k\"]\n}\nobj = {k: 3, s: \"hi\"}\nf(obj)")
                .breakpoint("f", 2);

        session.start().awaitPaused();
        assertEquals("f", session.snapshot().function());
        assertEquals(2, session.snapshot().line());
        assertEquals(2, session.snapshot().depth());
        String json = session.snapshot().toJson();
        assertTrue(json.contains("\"status\":\"PAUSED\""), json);
        assertTrue(json.contains("\"k\":3"), json);
        assertTrue(json.contains("\"s\":\"hi\""), json);
        assertTrue(json.contains("f:2"), json);
        session.resume().awaitTerminated();
        assertEquals(3, session.result());
    }

    @Test
    public void breakpointObjectsCarryPropertiesAndSupportMultipleAndUpdate() {
        ZDebugSession session = ZLang.create().debugSession("a = 1\nb = 2\nc = 3\nc");
        ZBreakpoint cond = ZBreakpoint.builder()
                .id("on-a").line(2).condition("a == 1").build();
        ZBreakpoint disabled = ZBreakpoint.builder()
                .id("off").line(3).enabled(false).build();
        ZBreakpoint wrongFn = ZBreakpoint.builder()
                .id("never").function("noFn").line(4).build();
        session.addBreakpoint(cond).addBreakpoint(disabled).addBreakpoint(wrongFn);
        assertEquals(3, session.breakpoints().size());
        assertEquals("on-a", session.breakpointById("on-a").id());
        assertEquals("*:2", cond.label());
        assertEquals("noFn:4", wrongFn.label());

        session.start().awaitPaused();
        assertEquals(2, session.snapshot().line());
        assertEquals(Arrays.asList("on-a"), ids(session.snapshot().triggered()));
        assertEquals(1, session.hits("on-a"));

        session.updateBreakpoint(cond.withEnabled(false));
        session.updateBreakpoint(disabled.withEnabled(true));
        assertEquals(Arrays.asList("*:2", "*:3", "noFn:4"), session.breakpointLabels());
        session.resume().awaitPaused();
        assertEquals(3, session.snapshot().line());
        assertEquals(Arrays.asList("off"), ids(session.snapshot().triggered()));
        assertEquals(1, session.hits("off"));

        session.removeBreakpoint("off");
        assertEquals(2, session.breakpoints().size());
        session.resume().awaitTerminated();
        assertEquals(ZDebugSession.Status.FINISHED, session.status());
        assertEquals(3, session.result());
        String exported = session.exportJson();
        assertTrue(exported.contains("\"id\":\"on-a\""), exported);
        assertTrue(exported.contains("\"condition\":\"a == 1\""), exported);
        assertTrue(exported.contains("\"hits\":1"), exported);
    }

    @Test
    public void conditionFiltersHitsAndHitCountTriggersOnce() {
        ZDebugSession condSession = ZLang.create().debugSession(
                "s = 0\nfor i in 1..3 {\n  s += i\n}\ns")
                .addBreakpoint(ZBreakpoint.builder()
                        .id("only-i2").line(3).condition("i == 2").build());
        condSession.start().awaitPaused();
        assertEquals(3, condSession.snapshot().line());
        assertEquals(2, condSession.snapshot().variables().get("i"));
        assertEquals(1, condSession.snapshot().variables().get("s"));
        condSession.resume().awaitTerminated();
        assertEquals(6, condSession.result());
        assertEquals(1, condSession.hits("only-i2"), "条件为假的命中不计入有效命中");

        ZDebugSession hitSession = ZLang.create().debugSession(
                "s = 0\nfor i in 1..3 {\n  s += i\n}\ns")
                .addBreakpoint(ZBreakpoint.builder()
                        .id("second-hit").line(3).hitCount(2).build());
        hitSession.start().awaitPaused();
        assertEquals(2, hitSession.hits("second-hit"));
        assertEquals(2, hitSession.snapshot().variables().get("i"));
        hitSession.resume().awaitTerminated();
        assertEquals(6, hitSession.result());
        assertEquals(3, hitSession.hits("second-hit"), "第三次命中超过 hitCount=2 后不再暂停");
    }

    @Test
    public void legacyLangBreakpointsAreImportedIntoSession() {
        ZLang lang = ZLang.create().breakpoint(2);
        ZDebugSession session = lang.debugSession("a = 1\nb = 2\nb");
        assertEquals(Arrays.asList("*:2"), session.breakpointLabels());
        session.start().awaitPaused();
        assertEquals(2, session.snapshot().line());
        session.resume().awaitTerminated();
        assertEquals(2, session.result());
    }

    private static List<String> ids(List<ZBreakpoint> breakpoints) {
        List<String> out = new ArrayList<>();
        for (ZBreakpoint breakpoint : breakpoints) {
            out.add(breakpoint.id());
        }
        return out;
    }
}
