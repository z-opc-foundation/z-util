package com.zifang.util.zlang;

import com.zifang.util.zlang.vm.ZDebugSession;
import com.zifang.util.zlang.vm.ZSession;
import com.zifang.util.zlang.vm.ZSessionLog;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 普通执行也是会话：vm 实例、日志（print/trace/错误/宿主）、状态/结果/耗时/导出，
 * 以及调试会话继承同一会话抽象。
 */
public class ZLangSessionTest {

    @Test
    public void runSessionCapturesVmLogsResultAndExport() {
        ZLang lang = ZLang.create().bind("name", "zifang");
        ZSession session = lang.session("print(\"hi {name}\")\nx = 1 + 2\nprint(x)\nx");
        assertSame(lang.vm(), session.vm());
        assertSame(session, lang.lastSession());
        assertEquals("run", session.mode());
        assertTrue(session.sessionId().startsWith("zs-"));

        Object value = session.run();
        assertEquals(3, value);
        assertEquals(3, session.result());
        assertEquals(ZSession.Status.FINISHED, session.status());
        assertEquals(ZSession.StopReason.FINISHED, session.stopReason());
        assertTrue(session.durationMillis() >= 0);
        assertEquals(session.vm().steps(), session.export().get("steps"));

        List<String> messages = session.logMessages();
        assertTrue(messages.contains("hi zifang"), messages.toString());
        assertTrue(messages.contains("3"), messages.toString());
        List<ZSessionLog> logs = session.logs();
        assertTrue(logs.stream().anyMatch(l -> "output".equals(l.level()) && "hi zifang".equals(l.message())));
        assertTrue(session.logText().contains("[output]"), session.logText());
        assertNotNull(session.snapshot());
        assertEquals(ZSession.Status.FINISHED, session.snapshot().status());

        String exported = session.exportJson();
        assertTrue(exported.contains("\"mode\":\"run\""), exported);
        assertTrue(exported.contains("\"status\":\"FINISHED\""), exported);
        assertTrue(exported.contains("\"logs\":["), exported);
        assertTrue(exported.contains("\"result\":3"), exported);
    }

    @Test
    public void asyncSessionAndHostLoggingWork() {
        ZSession session = ZLang.create().session("x = 2\nx * 3");
        session.log("host-start");
        session.start().awaitTerminated();
        assertEquals(ZSession.Status.FINISHED, session.status());
        assertEquals(6, session.result());
        assertTrue(session.logMessages().contains("host-start"));
        assertTrue(session.logText().contains("[info] host-start"));
        assertEquals(1, session.history().size());
    }

    @Test
    public void traceAndFailureAreCapturedInSessionLogs() {
        ZSession trace = ZLang.create().session("x = 1\nx");
        trace.vm().setTrace(true);
        trace.run();
        assertTrue(trace.logs().stream().anyMatch(l -> "trace".equals(l.level()) && l.line() == 1),
                trace.logText());

        ZSession failed = ZLang.create().session("x = missing + 1\nx");
        assertThrows(ZLangException.class, failed::run);
        assertEquals(ZSession.Status.FAILED, failed.status());
        assertNotNull(failed.error());
        assertTrue(failed.logs().stream().anyMatch(l -> "error".equals(l.level())),
                failed.logText());
        assertTrue(failed.exportJson().contains("\"status\":\"FAILED\""));
    }

    @Test
    public void debugSessionSharesSessionInfoAndLogs() {
        ZDebugSession debug = ZLang.create().debugSession("x = 1\nx = x + 1\nx").breakpoint(2);
        assertTrue(debug.isDebug());
        assertEquals("debug", debug.mode());
        assertSame(debug.lang().vm(), debug.vm());
        assertTrue(debug.sessionId().startsWith("zs-"));

        debug.start().awaitPaused();
        assertNotNull(debug.snapshot());
        assertEquals(2, debug.snapshot().line());
        assertTrue(debug.logs().stream().anyMatch(l -> "debug".equals(l.level()) && l.message().contains("暂停")),
                debug.logText());
        debug.resume().awaitTerminated();
        assertEquals(ZSession.Status.FINISHED, debug.status());
        assertTrue(debug.exportJson().contains("\"mode\":\"debug\""));
    }
}
