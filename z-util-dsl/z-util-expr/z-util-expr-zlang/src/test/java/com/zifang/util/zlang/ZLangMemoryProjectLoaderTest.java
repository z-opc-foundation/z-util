package com.zifang.util.zlang;

import com.zifang.util.zlang.vm.ZSession;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 内存式工程加载器：虚拟脚本树、更新/移除/清空后重载、与本地加载器共用的过滤与校验口径、
 * 以及本地与内存两种加载方式的工程等价性。
 */
public class ZLangMemoryProjectLoaderTest {

    private static void write(Path path, String content) throws IOException {
        Files.createDirectories(path.getParent());
        Files.writeString(path, content, StandardCharsets.UTF_8);
    }

    @Test
    public void memoryLoaderBuildsProjectWithTreeAndScriptAttribution() throws IOException {
        ZProject project = ZProjectLoader.memory()
                .file("app/main.zs", "import math\nimport format as fmt\nfmt.label(math.add(2, 3))\n")
                .file("lib/math.zs", "fn add(a, b) {\n  print(\"adding \" + a)\n  return a + b\n}\nBASE = 10\n")
                .file("lib/format.zs", "import math\nfn label(x) {\n  return \"v=\" + x + \" base=\" + math.BASE\n}\n")
                .file("docs/readme.md", "ignored")
                .entry("app/main.zs")
                .load();

        assertEquals(Arrays.asList("app/main.zs", "lib/format.zs", "lib/math.zs"), project.scripts());
        assertEquals("app/main.zs", project.entryPath());
        assertEquals(List.of("lib/math.zs", "lib/format.zs"), project.dependencies().get("app/main.zs"));

        ZProjectFolder root = project.tree();
        assertTrue(root.isRoot());
        assertEquals(3, root.scriptCount());
        assertEquals(List.of("app", "lib"), root.folders().stream().map(ZProjectFolder::name).toList());
        assertNotNull(root.folder("lib"));
        assertEquals("lib/math.zs", root.findScript("lib/math.zs").path());
        assertNull(root.folder("docs"));

        ZProject runnable = ZProjectLoader.memory()
                .file("app/main.zs", "import math\nimport format as fmt\nfmt.label(math.add(2, 3))\n")
                .file("lib/math.zs", "fn add(a, b) {\n  print(\"adding \" + a)\n  return a + b\n}\nBASE = 10\n")
                .file("lib/format.zs", "import math\nfn label(x) {\n  return \"v=\" + x + \" base=\" + math.BASE\n}\n")
                .entry("app/main.zs")
                .load();
        ZSession session = runnable.session();
        assertEquals("v=5 base=10", session.run());
        assertTrue(session.logs().stream().anyMatch(l -> "adding 2".equals(l.message())
                && "lib/math.zs".equals(l.script()) && l.line() == 2), session.logText());
    }

    @Test
    public void memoryLoaderSupportsUpdateRemoveClearAndReload() throws IOException {
        ZMemoryProjectLoader loader = ZProjectLoader.memory().file("main.zs", "1 + 1\n");
        assertEquals(List.of("main.zs"), loader.paths());
        assertEquals("1 + 1\n", loader.source("./main.zs"));

        ZProject first = loader.load();
        assertEquals(2, first.run());

        loader.file("main.zs", "1 + 2\n");
        ZProject second = loader.load();
        assertEquals(3, second.run());
        assertEquals(2, first.run());

        loader.remove("main.zs");
        assertTrue(loader.paths().isEmpty());
        ZProject emptyProject = loader.load();
        assertTrue(emptyProject.scripts().isEmpty());
        ZLangException empty = assertThrows(ZLangException.class, emptyProject::compile);
        assertEquals("E_PROJECT", empty.code());

        Map<String, String> sources = new LinkedHashMap<>();
        sources.put("a.zs", "10\n");
        sources.put("b.zs", "20\n");
        loader.files(sources).entry("b.zs");
        assertEquals(List.of("a.zs", "b.zs"), loader.paths());
        assertEquals(20, loader.load().run());

        ZMemoryProjectLoader clearedLoader = ZProjectLoader.memory().file("x.zs", "1\n").clear();
        assertTrue(clearedLoader.paths().isEmpty());
        ZProject clearedProject = clearedLoader.load();
        assertTrue(clearedProject.scripts().isEmpty());
        ZLangException cleared = assertThrows(ZLangException.class, clearedProject::compile);
        assertEquals("E_PROJECT", cleared.code());
        assertThrows(IllegalArgumentException.class, () -> loader.file("x.zs", null));
    }

    @Test
    public void memoryLoaderSharesFiltersValidationBindingsAndBudgets() throws IOException {
        ZMemoryProjectLoader base = ZProjectLoader.memory()
                .file("root.zs", "1\n")
                .file("extra.zlang", "2\n")
                .file("sub/child.zs", "3\n")
                .file(".hidden/secret.zs", "4\n")
                .file(".dot.zs", "5\n");

        assertEquals(Arrays.asList("extra.zlang", "root.zs", "sub/child.zs"), base.load().scripts());
        assertEquals(List.of("root.zs"),
                ZProjectLoader.memory().files(Map.of(
                        "root.zs", "1\n", "extra.zlang", "2\n", "sub/child.zs", "3\n"))
                        .extensions("zs").recursive(false).load().scripts());
        assertEquals(Arrays.asList(".dot.zs", ".hidden/secret.zs", "extra.zlang", "root.zs", "sub/child.zs"),
                base.includeHidden(true).load().scripts());

        ZMemoryProjectLoader duplicated = ZProjectLoader.memory()
                .file("root.zs", "1\n")
                .file("sub/root.zs", "2\n");
        ZLangException duplicate = assertThrows(ZLangException.class, duplicated::load);
        assertEquals("E_PROJECT", duplicate.code());
        assertTrue(duplicate.rawMessage().contains("脚本导入名重复: root"), duplicate.rawMessage());

        ZMemoryProjectLoader withEntry = ZProjectLoader.memory()
                .file("app/main.zs", "import helper\nhelper.mul(3)\n")
                .file("lib/helper.zs", "fn mul(x) {\n  return x * factor\n}\n")
                .entry("./app/main.zs")
                .bind("factor", 4);
        assertEquals(12, withEntry.load().run());
        ZLangException missingEntry = assertThrows(ZLangException.class,
                () -> withEntry.entry("missing.zs").load());
        assertEquals("E_PROJECT", missingEntry.code());
        assertTrue(missingEntry.rawMessage().contains("入口脚本未找到"), missingEntry.rawMessage());

        ZProject limited = ZProjectLoader.memory()
                .file("main.zs", "fn loop(n) {\n  return loop(n + 1)\n}\nloop(0)\n")
                .maxDepth(8)
                .load();
        ZLangException limitEx = assertThrows(ZLangException.class, limited::run);
        assertEquals("E_LIMIT", limitEx.code());
        assertEquals("main.zs", limitEx.script());
        assertEquals(8, limited.lang().vm().maxDepth());
    }

    @Test
    public void localAndMemoryLoadersYieldEquivalentProject(@TempDir Path dir) throws IOException {
        String main = "import math\nimport format as fmt\nfmt.label(math.add(2, 3))\n";
        String math = "fn add(a, b) {\n  return a + b + factor\n}\nBASE = 10\n";
        String format = "import math\nfn label(x) {\n  return \"v=\" + x + \" base=\" + math.BASE\n}\n";
        write(dir.resolve("app/main.zs"), main);
        write(dir.resolve("lib/math.zs"), math);
        write(dir.resolve("lib/format.zs"), format);
        write(dir.resolve("docs/readme.md"), "ignored");

        ZLocalProjectLoader localLoader = ZProjectLoader.local(dir);
        assertTrue(ZProjectLoader.of(dir) instanceof ZLocalProjectLoader);
        ZProject local = localLoader.entry("app/main.zs").bind("factor", 1).load();

        ZMemoryProjectLoader memoryLoader = ZProjectLoader.memory();
        assertTrue(memoryLoader instanceof ZProjectLoader);
        ZProject memory = memoryLoader
                .file("app/main.zs", main)
                .file("lib/math.zs", math)
                .file("lib/format.zs", format)
                .file("docs/readme.md", "ignored")
                .entry("app/main.zs")
                .bind("factor", 1)
                .load();

        assertEquals(local.scripts(), memory.scripts());
        assertEquals(local.entryPath(), memory.entryPath());
        assertEquals(local.dependencies(), memory.dependencies());
        assertEquals(local.executionOrder(), memory.executionOrder());
        assertEquals(local.tree().toMap(), memory.tree().toMap());
        assertEquals(local.manifest(), memory.manifest());
        assertEquals("v=6 base=10", local.run());
        assertEquals(local.run(), memory.run());
    }
}
