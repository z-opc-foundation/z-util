package com.zifang.util.zlang;

import com.zifang.util.zlang.vm.ZDebugSession;
import com.zifang.util.zlang.vm.ZDebugSnapshot;
import org.junit.jupiter.api.Test;

import java.util.Arrays;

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
        assertEquals(Arrays.asList("*:1"), session.breakpoints());

        session.breakpoint(3);
        assertEquals(Arrays.asList("*:1", "*:3"), session.breakpoints());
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
}
