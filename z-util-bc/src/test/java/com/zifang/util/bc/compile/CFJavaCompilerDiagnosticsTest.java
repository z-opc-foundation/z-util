package com.zifang.util.bc.compile;

import org.junit.jupiter.api.Test;

import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class CFJavaCompilerDiagnosticsTest {

    @Test
    void compileDetailedReturnsClassesOnSuccess() {
        String src = "public class McOk {\n    public int twice(int x) { return x * 2; }\n}\n";
        CFJavaCompiler.CompileResult r =
                CFJavaCompiler.compileDetailed("McOk", src, System.getProperty("java.class.path"));
        assertTrue(r.success(), r.diagnostics());
        Map<String, BytesJavaFileObject> classes = r.classes();
        assertTrue(classes.containsKey("McOk"), classes.keySet().toString());
        for (BytesJavaFileObject f : classes.values()) {
            assertTrue(f.getBytes().length > 0);
        }
    }

    @Test
    void compileDetailedReturnsLineNumberedDiagnosticsOnFailure() {
        String src = "public class McBad {\n    public int oops() { return noSuchVar; }\n}\n";
        CFJavaCompiler.CompileResult r =
                CFJavaCompiler.compileDetailed("McBad", src, System.getProperty("java.class.path"));
        assertFalse(r.success());
        assertTrue(r.classes().isEmpty());
        assertTrue(r.diagnostics().contains("行 2"), r.diagnostics());
        assertTrue(r.diagnostics().contains("noSuchVar"), r.diagnostics());
    }

    @Test
    void compileStillWorksForLegacyCallers() throws Exception {
        String src = "public class McLegacy {\n    public String hi() { return \"hi\"; }\n}\n";
        assertEquals(1, CFJavaCompiler.compile("McLegacy", src).size());
    }
}
