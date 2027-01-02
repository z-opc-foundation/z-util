package com.zifang.util.zlang;

import com.zifang.util.zlang.vm.ZBreakpoint;
import com.zifang.util.zlang.vm.ZDebugSession;
import com.zifang.util.zlang.vm.ZSession;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 工程入口函数与加载器一键运行：多 main 选择入口（path#function）、入口参数、
 * 编译期入口函数校验、会话/调试入口归属、简单缺省 API（runSource / static run / memory.run）
 * 以及本地与内存加载器等价性。
 */
public class ZLangEntryLoaderTest {

    private static void write(Path path, String content) throws IOException {
        Files.createDirectories(path.getParent());
        Files.writeString(path, content, StandardCharsets.UTF_8);
    }

    @Test
    public void simpleDefaultsRunSourcesAndProjectsWithoutConfiguration(@TempDir Path dir) throws IOException {
        assertEquals(3, ZLang.runSource("1 + 2"));
        assertEquals("ok", ZProjectLoader.runSource("\"ok\""));

        assertEquals(3, ZProjectLoader.memory().file("a.zs", "1 + 2\n").run());
        assertEquals(7, ZProjectLoader.memory()
                .file("main.zs", "fn main() {\n  return 7\n}\n")
                .entry("main.zs", "main")
                .run());

        write(dir.resolve("main.zs"), "fn main() {\n  return 42\n}\nmain()\n");
        assertEquals(42, ZProjectLoader.run(dir));
        assertEquals(42, ZProjectLoader.of(dir).run());

        write(dir.resolve("cli.zs"), "fn main() {\n  return 42\n}\n'top'\n");
        assertEquals(42, ZProjectLoader.run(dir, "cli.zs#main"));
        assertEquals(42, ZProjectLoader.of(dir).entry("cli.zs#main").run());
        assertEquals(42, ZProjectLoader.of(dir).entry("cli.zs", "main").run());
        assertEquals("top", ZProjectLoader.run(dir, "cli.zs"));
    }

    @Test
    public void projectSelectsEntryFunctionAmongMultipleMains(@TempDir Path dir) throws IOException {
        write(dir.resolve("app/cli.zs"), """
                import shared
                fn main() {
                  return "cli"
                }
                fn help() {
                  return "usage"
                }
                "cli-top"
                """);
        write(dir.resolve("app/service.zs"), """
                fn main() {
                  return "service"
                }
                """);
        write(dir.resolve("lib/shared.zs"), """
                export fn tag(n) {
                  return "n=" + n
                }
                """);
        write(dir.resolve("main.zs"), "fn main() {\n  return 'default-main'\n}\n'top-level'\n");

        ZProject cli = ZProjectLoader.of(dir).entry("app/cli.zs#main").load();
        assertEquals("app/cli.zs", cli.entryPath());
        assertEquals("main", cli.entryFunction());
        assertEquals("app/cli.zs#main", cli.entrySpec());
        assertEquals("cli", cli.run());
        assertTrue(cli.manifest().contains("\"entryFunction\":\"main\""), cli.manifest());
        assertTrue(cli.manifest().contains("\"entry\":\"app/cli.zs\""), cli.manifest());
        assertEquals("cli", cli.session().run());

        ZProject service = ZProjectLoader.of(dir).entry("app/service.zs", "main").load();
        assertEquals("service", service.run());
        assertEquals("usage", ZProjectLoader.of(dir).entry("app/cli.zs", "help").load().run());

        ZProject plainMain = ZProjectLoader.of(dir).load();
        assertNull(plainMain.entryFunction());
        assertEquals("top-level", plainMain.run());
        assertEquals("default-main", ZProjectLoader.of(dir).entry("main.zs#main").load().run());

        ZProject missingFn = ZProjectLoader.of(dir).entry("app/cli.zs#nope").load();
        ZLangException missing = assertThrows(ZLangException.class, missingFn::compile);
        assertEquals("E_PROJECT", missing.code());
        assertEquals("app/cli.zs", missing.script());
        assertTrue(missing.rawMessage().contains("入口函数未找到"), missing.rawMessage());

        ZProject noEntryArgs = ZProjectLoader.of(dir).entry("main.zs").load();
        ZLangException argsError = assertThrows(ZLangException.class, () -> noEntryArgs.run("x"));
        assertEquals("E_PROJECT", argsError.code());
        assertTrue(argsError.rawMessage().contains("未指定入口函数"), argsError.rawMessage());

        assertThrows(IllegalArgumentException.class, () -> ZProjectLoader.memory().entry("main.zs#bad name"));
        assertThrows(IllegalArgumentException.class, () -> ZProjectLoader.memory().entry("main.zs#a#b"));
        assertThrows(IllegalArgumentException.class, () -> ZProjectLoader.memory().entry("main.zs#"));
        assertThrows(IllegalArgumentException.class, () -> ZProjectLoader.memory().entry(""));
    }

    @Test
    public void entryFunctionReceivesRunArguments() throws IOException {
        ZProject project = ZProjectLoader.memory()
                .file("app/main.zs", """
                        fn main(env, count) {
                          return env + ":" + count
                        }
                        fn other() {
                          return "other"
                        }
                        """)
                .entry("app/main.zs#main")
                .load();
        assertEquals("prod:3", project.run("prod", 3));
        assertEquals("dev:0", project.run("dev", 0));
    }

    @Test
    public void entryFunctionKeepsScriptAttributionInSessionsAndDebug() {
        ZMemoryProjectLoader loader = ZProjectLoader.memory()
                .file("lib/math.zs", "export fn add(a, b) {\n  return a + b\n}\n")
                .file("app/cli.zs", """
                        import { add } from math
                        print("top")
                        fn main() {
                          print("in-main")
                          return add(2, 3)
                        }
                        """)
                .entry("app/cli.zs#main");

        ZProject sessionProject = loader.load();
        ZSession session = sessionProject.session();
        assertEquals(5, session.run());
        assertEquals("app/cli.zs", session.logs().get(0).script());
        assertTrue(session.logs().stream().anyMatch(l -> "in-main".equals(l.message())
                && "app/cli.zs".equals(l.script()) && l.line() == 4), session.logText());

        ZProject debugProject = loader.load();
        ZDebugSession debug = debugProject.debugSession()
                .addBreakpoint(ZBreakpoint.builder()
                        .id("entry-bp").script("app/cli.zs").function("main").line(4).build());
        debug.start().awaitPaused();
        assertEquals("app/cli.zs", debug.snapshot().script());
        assertEquals("main", debug.snapshot().function());
        assertEquals(4, debug.snapshot().line());
        debug.resume().awaitTerminated();
        assertEquals(5, debug.result());
    }

    @Test
    public void localAndMemoryLoadersMatchWithEntryFunction(@TempDir Path dir) throws IOException {
        String cli = "import { add, BASE } from math\nfn main() {\n  print(\"go\")\n  return add(BASE, 2)\n}\n";
        String math = "export fn add(a, b) {\n  return a + b\n}\nexport BASE = 10\n";
        write(dir.resolve("app/cli.zs"), cli);
        write(dir.resolve("lib/math.zs"), math);

        ZProject local = ZProjectLoader.local(dir).entry("app/cli.zs", "main").load();
        ZProject memory = ZProjectLoader.memory()
                .file("app/cli.zs", cli)
                .file("lib/math.zs", math)
                .entry("app/cli.zs", "main")
                .load();

        assertEquals(local.entryPath(), memory.entryPath());
        assertEquals(local.entryFunction(), memory.entryFunction());
        assertEquals(local.entrySpec(), memory.entrySpec());
        assertEquals(local.dependencies(), memory.dependencies());
        assertEquals(local.executionOrder(), memory.executionOrder());
        assertEquals(local.manifest(), memory.manifest());
        Object localResult = local.run();
        Object memoryResult = memory.run();
        assertEquals(12, localResult);
        assertEquals(localResult, memoryResult);
    }
}
