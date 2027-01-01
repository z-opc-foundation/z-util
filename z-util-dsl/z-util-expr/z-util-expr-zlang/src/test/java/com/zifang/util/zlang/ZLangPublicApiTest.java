package com.zifang.util.zlang;

import org.junit.jupiter.api.Test;

import java.util.HashMap;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

/**
 * 公共库层级的沙箱 / 能力 / 诊断 / manifest 能力测试（供 z-script 等消费方统一接入）。
 */
class ZLangPublicApiTest {

    @Test
    void expressionSandboxAllowsPureDataAndBlocksHostEscape() {
        ZLangSandbox sandbox = new ZLangSandbox();
        Map<String, Object> params = new HashMap<>();
        params.put("name", "world");
        assertEquals("hello WORLD", sandbox.eval("'hello ' + #name.toUpperCase()", params));

        ZLangSecurityException blocked = assertThrows(ZLangSecurityException.class,
                () -> sandbox.eval("#x.getClass().forName('java.lang.Runtime')",
                        java.util.Collections.singletonMap("x", "abc")));
        assertEquals("E_SANDBOX", blocked.code());
        assertTrue(blocked.getMessage().contains("沙箱"), blocked.getMessage());

        ZLangSecurityException hostBlocked = assertThrows(ZLangSecurityException.class,
                () -> sandbox.eval("#x.name", java.util.Collections.singletonMap("x", new Pojo())));
        assertNotNull(hostBlocked.getMessage());
    }

    @Test
    void scriptSandboxEnforcesCapsAndReportsSecurityException() {
        ZLangSandbox sandbox = new ZLangSandbox();
        assertEquals(3, sandbox.runScript("caps []\nx = 1 + 2\nx", new HashMap<>()));

        ZLangSecurityException blocked = assertThrows(ZLangSecurityException.class,
                () -> sandbox.runScript("caps [clock]\nprint(\"hi\")", new HashMap<>()));
        assertEquals("E_SANDBOX", blocked.code());
        assertTrue(blocked.getMessage().contains("io"), blocked.getMessage());
    }

    @Test
    void timeoutsAreEnforcedAndReported() {
        ZLangSandbox sandbox = new ZLangSandbox();
        ZLangTimeoutException timeout = assertThrows(ZLangTimeoutException.class,
                () -> sandbox.runScript("while true {\n}", new HashMap<>(), 60));
        assertTrue(timeout.getMessage().contains("超时"), timeout.getMessage());

        // 非超时预算（如递归深度）仍按 ZLangException 暴露
        assertThrows(RuntimeException.class,
                () -> sandbox.runScript("fn f(n) { return f(n + 1) }\nf(0)", new HashMap<>(), 2000));
    }

    @Test
    void manifestExposesProgramAndEngineCapabilities() {
        String manifest = ZLangManifest.of(
                "intent \"sum\"\ncaps [clock]\nfn add(a, b) {\n  require a > 0: \"a\"\n  return a + b\n}\nadd(1, 2)");
        assertTrue(manifest.contains("\"language\":\"zscript\""), manifest);
        assertTrue(manifest.contains("\"intent\":\"sum\""), manifest);
        assertTrue(manifest.contains("\"caps\":[\"clock\"]"), manifest);
        assertTrue(manifest.contains("\"name\":\"add\""), manifest);
        assertTrue(manifest.contains("\"requires\":[\"a > 0\"]"), manifest);

        Map<String, Object> engine = ZLangManifest.engine();
        assertEquals("zlang", engine.get("language"));
        assertEquals("z-util-expr-zlang", engine.get("engine"));
        assertEquals(1, engine.get("manifestVersion"));
        @SuppressWarnings("unchecked")
        Map<String, Object> sandbox = (Map<String, Object>) engine.get("sandbox");
        assertEquals(Boolean.FALSE, sandbox.get("expressionHostAccess"));
        String json = ZLangManifest.engineJson();
        assertTrue(json.contains("\"capabilities\":[\"io\",\"clock\",\"host\"]"), json);
        assertTrue(json.contains("E_SANDBOX"), json);
        assertThrows(ZLangException.class, () -> ZLangManifest.of("fn broken("));
    }

    @Test
    void diagnosticsNormalizeZlangSecurityTimeoutAndGenericErrors() {
        Map<String, Object> syntax = ZLangDiagnostics.of(assertThrows(ZLangException.class,
                () -> ZLang.create().eval("x =")));
        assertEquals("E_SYNTAX", syntax.get("code"));
        assertEquals("error", syntax.get("severity"));
        assertNotNull(syntax.get("hint"));

        Map<String, Object> security = ZLangDiagnostics.of(new ZLangSecurityException("denied"));
        assertEquals("E_SANDBOX", security.get("code"));
        assertTrue(((String) security.get("hint")).contains("caps"));

        Map<String, Object> timeout = ZLangDiagnostics.of(new ZLangTimeoutException("slow"));
        assertEquals("E_TIMEOUT", timeout.get("code"));

        Map<String, Object> generic = ZLangDiagnostics.of(new IllegalStateException("boom"));
        assertEquals("E_RUNTIME", generic.get("code"));
        assertEquals("boom", generic.get("message"));
        assertEquals(-1, generic.get("line"));
        assertNull(generic.get("stack"));
    }

    static class Pojo {
        public String name = "x";
    }
}
