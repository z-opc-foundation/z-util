package com.zifang.util.zlang;

import com.zifang.util.zlang.vm.ZBreakpoint;
import com.zifang.util.zlang.vm.ZDebugSession;
import com.zifang.util.zlang.vm.ZDebugSnapshot;
import com.zifang.util.zlang.vm.ZSession;
import com.zifang.util.zlang.vm.ZSessionLog;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 多脚本工程：脚本集合注册、入口、跨文件 import、依赖图/拓扑顺序、脚本归属日志与错误、
 * 按脚本断点、目录加载、清单与导出。
 */
public class ZLangProjectTest {

    private static ZProject sampleProject() {
        return ZProject.create()
                .script("lib/math.zs",
                        "fn add(a, b) {\n  return a + b\n}\nBASE = 10\n")
                .script("lib/format.zs",
                        "import math\nfn label(x) {\n  return \"v=\" + x + \" base=\" + math.BASE\n}\n")
                .script("app/main.zs",
                        "import math\nimport format as fmt\nr = fmt.label(math.add(2, 3))\nr\n")
                .entry("app/main.zs");
    }

    @Test
    public void multiScriptProjectRunsEntryWithTransitiveImportsAndManifest() {
        ZProject project = sampleProject();
        assertEquals(Arrays.asList("lib/math.zs", "lib/format.zs", "app/main.zs"), project.scripts());
        assertEquals("app/main.zs", project.entryPath());
        assertEquals("app/main.zs", project.script("./app/main.zs").path());
        assertEquals("math", project.script("lib/math.zs").moduleName());
        assertTrue(project.hasScript("lib/format.zs"));

        assertEquals("v=5 base=10", project.run());
        assertSame(project.lang(), project.lang());

        assertEquals(List.of("lib/math.zs"), project.dependencies().get("lib/format.zs"));
        assertEquals(List.of("lib/math.zs", "lib/format.zs"), project.dependencies().get("app/main.zs"));
        assertEquals(List.of("math"), project.imports().get("lib/format.zs"));
        assertEquals(Arrays.asList("math", "format"), project.imports().get("app/main.zs"));
        assertEquals(Arrays.asList("lib/math.zs", "lib/format.zs", "app/main.zs"), project.executionOrder());
        assertEquals(3, project.chunks().size());
        assertNotNull(project.chunk("lib/math.zs"));

        String manifest = project.manifest();
        assertTrue(manifest.contains("\"language\":\"zscript-project\""), manifest);
        assertTrue(manifest.contains("\"entry\":\"app/main.zs\""), manifest);
        assertTrue(manifest.contains("\"path\":\"lib/math.zs\""), manifest);
        assertTrue(manifest.contains("\"module\":\"format\""), manifest);
        assertTrue(manifest.contains("\"imports\":[\"math\",\"format\"]"), manifest);
        assertTrue(manifest.contains("\"dependencies\":[\"lib/math.zs\",\"lib/format.zs\"]"), manifest);
        assertTrue(project.export().containsKey("scripts"));
        assertFalse(project.export().containsKey("session"));
    }

    @Test
    public void bindingsAndBudgetsApplyToProjectExecution() {
        ZProject project = ZProject.create()
                .script("main.zs", "import helper\nhelper.scale(3)")
                .script("helper.zs", "fn scale(x) {\n  return x * factor\n}\n")
                .bind("factor", 7);
        assertEquals(21, project.run());

        ZProject limited = ZProject.create()
                .script("main.zs", "fn loop(n) {\n  return loop(n + 1)\n}\nloop(0)")
                .maxDepth(8);
        ZLangException ex = assertThrows(ZLangException.class, limited::run);
        assertEquals("E_LIMIT", ex.code());
        assertEquals("main.zs", ex.script());
    }

    @Test
    public void compileValidatesUnknownAndCyclicImportsWithScriptAndLine() {
        ZProject unknown = ZProject.create()
                .script("main.zs", "import helper\nhelper.x\n")
                .script("lib/other.zs", "x = 1\n");
        ZLangException unknownEx = assertThrows(ZLangException.class, unknown::compile);
        assertEquals("E_IMPORT", unknownEx.code());
        assertTrue(unknownEx.rawMessage().contains("未知模块: helper"), unknownEx.rawMessage());
        assertTrue(unknownEx.getMessage().contains("main.zs"), unknownEx.getMessage());
        assertEquals(1, unknownEx.line());

        ZProject cyclic = ZProject.create()
                .script("a.zs", "import b\nA = 1\n")
                .script("b.zs", "import a\nB = 1\n")
                .entry("a.zs");
        ZLangException cyclicEx = assertThrows(ZLangException.class, cyclic::compile);
        assertEquals("E_IMPORT", cyclicEx.code());
        assertTrue(cyclicEx.rawMessage().contains("循环导入模块"), cyclicEx.rawMessage());
        assertTrue(cyclicEx.rawMessage().contains("b.zs -> a.zs -> b.zs"), cyclicEx.rawMessage());

        ZProject selfImport = ZProject.create()
                .script("solo.zs", "import solo\nsolo.x\n");
        ZLangException selfEx = assertThrows(ZLangException.class, selfImport::run);
        assertEquals("E_IMPORT", selfEx.code());
        assertTrue(selfEx.rawMessage().contains("循环导入模块: solo.zs -> solo.zs"), selfEx.rawMessage());
    }

    @Test
    public void projectStructureErrorsAreReportedAsEProject() {
        assertEquals("E_PROJECT", assertThrows(ZLangException.class,
                () -> ZProject.create().compile()).code());

        ZLangException missingEntry = assertThrows(ZLangException.class,
                () -> ZProject.create()
                        .script("a.zs", "1")
                        .script("b.zs", "2")
                        .compile());
        assertEquals("E_PROJECT", missingEntry.code());
        assertTrue(missingEntry.rawMessage().contains("未指定入口脚本"), missingEntry.rawMessage());

        ZLangException unregistered = assertThrows(ZLangException.class,
                () -> ZProject.create().script("a.zs", "1").entry("nope.zs").compile());
        assertEquals("E_PROJECT", unregistered.code());
        assertTrue(unregistered.rawMessage().contains("入口脚本未注册: nope.zs"), unregistered.rawMessage());
    }

    @Test
    public void scriptRegistrationRulesAndExplicitModuleNames() {
        assertThrows(IllegalArgumentException.class, () -> ZProject.create()
                .script("a.zs", "1")
                .script("a.zs", "2"));
        IllegalArgumentException duplicate = assertThrows(IllegalArgumentException.class,
                () -> ZProject.create()
                        .script("a/util.zs", "1")
                        .script("b/util.zs", "2"));
        assertTrue(duplicate.getMessage().contains("脚本导入名重复: util"), duplicate.getMessage());

        ZProject resolved = ZProject.create()
                .script("a/util.zs", "util_a", "fn one() {\n  return 1\n}\n")
                .script("b/util.zs", "util_b", "fn two() {\n  return 2\n}\n")
                .script("main.zs", "import util_a\nimport util_b\nutil_a.one() + util_b.two()");
        assertEquals(3, resolved.run());

        assertThrows(IllegalArgumentException.class, () -> ZProject.normalizePath("../evil.zs"));
        assertThrows(IllegalArgumentException.class, () -> ZProject.normalizePath("/abs.zs"));
        assertEquals("a/b/c.zs", ZProject.normalizePath("./a//b/./c.zs"));
    }

    @Test
    public void singleScriptAndMainDefaultsResolveEntry() {
        assertEquals(3, ZProject.create().script("solo.zs", "1 + 2").run());
        assertEquals(5, ZProject.create()
                .script("main.zs", "import util\nutil.x + 2")
                .script("util.zs", "x = 3")
                .run());
    }

    @Test
    public void compileSyntaxErrorCarriesScriptNameAndCompileCanBeRepeated() {
        ZProject project = ZProject.create()
                .script("lib/broken.zs", "fn f() {\n  return (\n}\n")
                .script("main.zs", "import broken\n1")
                .entry("main.zs");
        ZLangException ex = assertThrows(ZLangException.class, project::compile);
        assertEquals("E_SYNTAX", ex.code());
        assertEquals("lib/broken.zs", ex.script());

        ZProject editable = sampleProject();
        assertEquals("v=5 base=10", editable.compile().run());
        assertEquals("v=5 base=10", editable.compile().run());
        ZProject updated = ZProject.create()
                .script("lib/math.zs", "fn add(a, b) {\n  return a + b\n}\nBASE = 100\n")
                .script("app/main.zs", "import math\nmath.add(2, 3) + math.BASE\n")
                .entry("app/main.zs");
        assertEquals(105, updated.run());
    }

    @Test
    public void sessionLogsAndErrorsCarryScriptAttributionAndExport() {
        ZProject project = ZProject.create()
                .script("lib/greet.zs", "fn hello(name) {\n  print(\"hi \" + name)\n  return \"ok\"\n}\n")
                .script("app/main.zs", "import greet\nprint(\"start\")\nr = greet.hello(\"z\")\nprint(\"end\")\nr\n")
                .entry("app/main.zs");
        ZSession session = project.session();
        assertSame(session, project.lastSession());
        assertEquals("ok", session.run());
        assertEquals(ZSession.Status.FINISHED, session.status());

        List<ZSessionLog> logs = session.logs();
        assertTrue(logs.stream().anyMatch(l -> "output".equals(l.level())
                && "start".equals(l.message()) && "app/main.zs".equals(l.script()) && l.line() == 2), session.logText());
        assertTrue(logs.stream().anyMatch(l -> "output".equals(l.level())
                && "hi z".equals(l.message()) && "lib/greet.zs".equals(l.script()) && l.line() == 2), session.logText());
        assertTrue(logs.stream().anyMatch(l -> "output".equals(l.level())
                && "end".equals(l.message()) && "app/main.zs".equals(l.script())), session.logText());
        assertTrue(session.logText().contains("@app/main.zs:2"), session.logText());
        assertTrue(session.exportJson().contains("\"script\":\"lib/greet.zs\""), session.exportJson());
        assertTrue(project.exportJson().contains("\"session\":{"), project.exportJson());

        ZProject traceProject = ZProject.create()
                .script("lib/greet.zs", "fn hello(name) {\n  print(\"hi \" + name)\n  return \"ok\"\n}\n")
                .script("app/main.zs", "import greet\ngreet.hello(\"z\")\n")
                .entry("app/main.zs");
        ZSession traceSession = traceProject.session();
        traceSession.vm().setTrace(true);
        traceSession.run();
        assertTrue(traceSession.logs().stream().anyMatch(l -> "trace".equals(l.level())
                && "lib/greet.zs".equals(l.script())), traceSession.logText());
        assertTrue(traceSession.logs().stream().anyMatch(l -> "trace".equals(l.level())
                && "app/main.zs".equals(l.script())), traceSession.logText());

        ZProject failing = ZProject.create()
                .script("lib/bad.zs", "fn boom() {\n  return missing + 1\n}\n")
                .script("app/main.zs", "import bad\nprint(\"before\")\nbad.boom()\n")
                .entry("app/main.zs");
        ZSession failed = failing.session();
        ZLangException ex = assertThrows(ZLangException.class, failed::run);
        assertEquals("lib/bad.zs", ex.script());
        assertEquals(2, ex.line());
        assertEquals("boom", ex.function());
        assertNotNull(ex.stack());
        assertTrue(ex.stack().contains("lib/bad.zs:boom:2"), ex.stack());
        assertTrue(ex.stack().contains("app/main.zs:<main>:3"), ex.stack());
        assertEquals("lib/bad.zs", ex.toDiagnostic().get("script"));
        assertEquals(ZSession.Status.FAILED, failed.status());
        assertTrue(failed.logs().stream().anyMatch(l -> "error".equals(l.level())
                && "lib/bad.zs".equals(l.script()) && l.line() == 2), failed.logText());
        assertTrue(failed.logs().stream().anyMatch(l -> "output".equals(l.level())
                && "before".equals(l.message()) && "app/main.zs".equals(l.script())), failed.logText());
    }

    @Test
    public void debugSessionSupportsPerScriptBreakpointsAndSnapshots() {
        ZProject project = ZProject.create()
                .script("lib/math.zs",
                        "fn add(a, b) {\n  total = a + b\n  return total\n}\n")
                .script("app/main.zs",
                        "import math\nx = math.add(1, 2)\ny = math.add(3, 4)\nx + y\n")
                .entry("app/main.zs");

        ZBreakpoint inLib = ZBreakpoint.builder()
                .id("lib-total")
                .script("lib/math.zs")
                .function("add")
                .line(2)
                .build();
        assertEquals("lib/math.zs:add:2", inLib.label());
        assertEquals("lib/math.zs", inLib.toMap().get("script"));
        assertEquals("local.zs:*:7", ZBreakpoint.forScript("local.zs", 7).label());
        assertEquals("lib/math.zs", inLib.withFunction("other").script());

        ZDebugSession session = project.debugSession()
                .addBreakpoint(inLib)
                .addBreakpoint(ZBreakpoint.builder()
                        .id("wrong-script")
                        .script("app/main.zs")
                        .function("add")
                        .line(2)
                        .build());
        assertTrue(session.isDebug());
        assertSame(project.lastSession(), session);

        session.start().awaitPaused();
        assertEquals(ZDebugSession.Status.PAUSED, session.status());
        ZDebugSnapshot paused = session.snapshot();
        assertEquals("lib/math.zs", paused.script());
        assertEquals("add", paused.function());
        assertEquals(2, paused.line());
        assertEquals(1, paused.variables().get("a"));
        assertEquals(2, paused.variables().get("b"));
        assertTrue(paused.stackTrace().contains("lib/math.zs:add:2"), paused.stackTrace());
        assertTrue(paused.stackTrace().contains("app/main.zs:<main>:"), paused.stackTrace());
        assertEquals(1, paused.triggered().size());
        assertEquals("lib-total", paused.triggered().get(0).id());
        assertEquals("lib/math.zs", paused.triggered().get(0).script());
        assertTrue(paused.toJson().contains("\"script\":\"lib/math.zs\""), paused.toJson());
        assertEquals(0, session.hits("wrong-script"));
        assertTrue(session.logs().stream().anyMatch(l -> "debug".equals(l.level())
                && "lib/math.zs".equals(l.script()) && l.message().contains("lib/math.zs:add:2")),
                session.logText());

        session.resume().awaitPaused();
        assertEquals(2, session.hits("lib-total"));
        assertEquals(3, session.snapshot().variables().get("a"));
        session.removeBreakpoint("lib-total").resume().awaitTerminated();
        assertEquals(ZDebugSession.Status.FINISHED, session.status());
        assertEquals(10, session.result());
        String exported = session.exportJson();
        assertTrue(exported.contains("\"script\":\"lib/math.zs\""), exported);
    }

    @Test
    public void loadDirectoryLoadsScriptsRecursivelyWithMainEntry(@TempDir Path dir) throws IOException {
        Files.createDirectories(dir.resolve("lib"));
        Files.writeString(dir.resolve("main.zs"), "import util\nutil.triple(4)", StandardCharsets.UTF_8);
        Files.writeString(dir.resolve("lib/util.zs"),
                "fn triple(x) {\n  return x * 3\n}\n", StandardCharsets.UTF_8);
        Files.writeString(dir.resolve("README.md"), "ignored", StandardCharsets.UTF_8);

        ZProject project = ZProject.load(dir);
        assertEquals(Arrays.asList("lib/util.zs", "main.zs"), project.scripts());
        assertEquals("main.zs", project.entryPath());
        assertEquals(12, project.run());
        assertEquals(List.of("lib/util.zs"), project.dependencies().get("main.zs"));

        ZProject explicit = ZProject.load(dir, "lib/util.zs");
        assertEquals("lib/util.zs", explicit.entryPath());

        Path duplicateDir = dir.resolve("dup");
        Files.createDirectories(duplicateDir.resolve("a"));
        Files.createDirectories(duplicateDir.resolve("b"));
        Files.writeString(duplicateDir.resolve("a/util.zs"), "x = 1", StandardCharsets.UTF_8);
        Files.writeString(duplicateDir.resolve("b/util.zs"), "x = 2", StandardCharsets.UTF_8);
        ZLangException duplicate = assertThrows(ZLangException.class, () -> ZProject.load(duplicateDir));
        assertEquals("E_PROJECT", duplicate.code());
        assertTrue(duplicate.rawMessage().contains("脚本导入名重复"), duplicate.rawMessage());

        Path empty = dir.resolve("empty");
        Files.createDirectories(empty);
        ZProject emptyProject = ZProject.load(empty);
        assertTrue(emptyProject.scripts().isEmpty());
        assertNull(emptyProject.script("main.zs"));
        assertEquals("E_PROJECT", assertThrows(ZLangException.class, emptyProject::compile).code());
    }
}
