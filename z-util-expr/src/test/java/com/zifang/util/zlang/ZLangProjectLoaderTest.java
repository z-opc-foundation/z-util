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
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 工程加载器：目录树扫描（类 IDEA 工程视图）、文件夹树模型、入口/绑定/预算、重新加载、
 * 扩展名与隐藏路径选项、重复导入名与单文件模式。
 */
public class ZLangProjectLoaderTest {

    private static void write(Path path, String content) throws IOException {
        Files.createDirectories(path.getParent());
        Files.writeString(path, content, StandardCharsets.UTF_8);
    }

    private static Path sampleTree(Path dir) throws IOException {
        write(dir.resolve("app/main.zs"),
                "import math\nimport format as fmt\nfmt.label(math.add(2, 3))\n");
        write(dir.resolve("lib/math.zs"),
                "fn add(a, b) {\n  return a + b\n}\nBASE = 10\n");
        write(dir.resolve("lib/format.zs"),
                "import math\nfn label(x) {\n  return \"v=\" + x + \" base=\" + math.BASE\n}\n");
        write(dir.resolve("lib/nested/deep.zs"), "VALUE = 42\n");
        write(dir.resolve("docs/readme.md"), "ignored");
        write(dir.resolve(".idea/workspace.zs"), "SECRET = 1\n");
        return dir;
    }

    @Test
    public void loaderScansTreeAndBuildsIdeaLikeFolderTree(@TempDir Path dir) throws IOException {
        ZProject project = ZProjectLoader.of(sampleTree(dir)).entry("app/main.zs").load();

        assertEquals(Arrays.asList("app/main.zs", "lib/format.zs", "lib/math.zs", "lib/nested/deep.zs"),
                project.scripts());
        assertEquals("app/main.zs", project.entryPath());
        assertEquals("v=5 base=10", project.run());
        assertEquals(List.of("lib/math.zs", "lib/format.zs"), project.dependencies().get("app/main.zs"));

        ZProjectFolder root = project.tree();
        assertTrue(root.isRoot());
        assertEquals("", root.path());
        assertEquals(0, root.scripts().size());
        assertEquals(4, root.scriptCount());
        assertEquals(List.of("app", "lib"), folderNames(root.folders()));

        ZProjectFolder app = root.folder("app");
        assertNotNull(app);
        assertEquals(1, app.scripts().size());
        assertEquals("app/main.zs", app.scripts().get(0).path());

        ZProjectFolder lib = root.folder("lib");
        assertNotNull(lib);
        assertEquals(2, lib.scripts().size());
        assertEquals("lib/format.zs", lib.scripts().get(0).path());
        assertEquals("lib/math.zs", lib.scripts().get(1).path());
        assertEquals(List.of("nested"), folderNames(lib.folders()));

        ZProjectFolder nested = root.folder("lib/nested");
        assertNotNull(nested);
        assertEquals(1, nested.scripts().size());
        assertEquals("VALUE = 42\n", nested.findScript("lib/nested/deep.zs").source());
        assertNull(root.folder("docs"));
        assertNull(root.findScript("lib/missing.zs"));
        assertEquals("lib/math.zs", root.findScript("./lib/math.zs").path());
        assertTrue(root.toMap().toString().contains("lib/nested"));

        List<String> allPaths = new java.util.ArrayList<>();
        for (ZScriptFile file : root.allScripts()) {
            allPaths.add(file.path());
        }
        assertEquals(new HashSet<>(project.scripts()), new HashSet<>(allPaths));
        assertEquals(4, allPaths.size());

        String manifest = project.manifest();
        assertTrue(manifest.contains("\"tree\":{"), manifest);
        assertTrue(manifest.contains("\"folders\":["), manifest);
        assertTrue(manifest.contains("\"name\":\"nested\""), manifest);
        assertTrue(project.export().containsKey("tree"));
    }

    private static List<String> folderNames(List<ZProjectFolder> folders) {
        List<String> names = new java.util.ArrayList<>();
        for (ZProjectFolder folder : folders) {
            names.add(folder.name());
        }
        return names;
    }

    @Test
    public void loaderAppliesEntryBindingsBudgetsAndSingleFileMode(@TempDir Path dir) throws IOException {
        write(dir.resolve("app/main.zs"), "import helper\nhelper.mul(3)\n");
        write(dir.resolve("lib/helper.zs"), "fn mul(x) {\n  return x * factor\n}\n");

        ZProject project = ZProjectLoader.of(dir).entry("app/main.zs").bind("factor", 4).load();
        assertEquals("app/main.zs", project.entryPath());
        assertEquals(12, project.run());

        ZLangException badEntry = assertThrows(ZLangException.class,
                () -> ZProjectLoader.of(dir).entry("missing.zs").load());
        assertEquals("E_PROJECT", badEntry.code());
        assertTrue(badEntry.rawMessage().contains("入口脚本未找到"), badEntry.rawMessage());

        Path solo = dir.resolve("solo.zs");
        write(solo, "x = 10\nx + 5\n");
        ZProject single = ZProjectLoader.of(solo).load();
        assertEquals(List.of("solo.zs"), single.scripts());
        assertEquals("solo.zs", single.entryPath());
        assertEquals(15, single.run());
        ZLangException singleEntry = assertThrows(ZLangException.class,
                () -> ZProjectLoader.of(solo).entry("other.zs").load());
        assertEquals("E_PROJECT", singleEntry.code());

        assertThrows(IOException.class, () -> ZProjectLoader.of(dir.resolve("nope")).load());

        Path limitedDir = dir.resolve("limited");
        write(limitedDir.resolve("main.zs"), "fn loop(n) {\n  return loop(n + 1)\n}\nloop(0)\n");
        ZProject limited = ZProjectLoader.of(limitedDir).maxDepth(8).load();
        ZLangException limitEx = assertThrows(ZLangException.class, limited::run);
        assertEquals("E_LIMIT", limitEx.code());
        assertEquals("main.zs", limitEx.script());
        assertEquals(8, limited.lang().vm().maxDepth());
    }

    @Test
    public void loaderReloadsChangedFilesOnDemand(@TempDir Path dir) throws IOException {
        Path main = dir.resolve("main.zs");
        write(main, "1 + 1\n");
        ZLocalProjectLoader loader = ZProjectLoader.of(dir);

        ZProject first = loader.load();
        assertEquals(2, first.run());

        write(main, "1 + 2\n");
        ZProject second = loader.load();
        assertEquals(3, second.run());
        assertEquals(2, first.run());
    }

    @Test
    public void loaderSupportsExtensionsRecursionHiddenOptionsAndDuplicateGuard(@TempDir Path dir) throws IOException {
        write(dir.resolve("root.zs"), "1\n");
        write(dir.resolve("extra.zlang"), "2\n");
        write(dir.resolve("sub/child.zs"), "3\n");
        write(dir.resolve(".hidden/secret.zs"), "4\n");
        write(dir.resolve(".dot.zs"), "5\n");

        ZProject defaults = ZProjectLoader.of(dir).load();
        assertEquals(Arrays.asList("extra.zlang", "root.zs", "sub/child.zs"), defaults.scripts());

        ZProject flat = ZProjectLoader.of(dir).extensions("zs").recursive(false).load();
        assertEquals(List.of("root.zs"), flat.scripts());

        ZProject withHidden = ZProjectLoader.of(dir).includeHidden(true).load();
        assertEquals(Arrays.asList(".dot.zs", ".hidden/secret.zs", "extra.zlang", "root.zs", "sub/child.zs"),
                withHidden.scripts());

        write(dir.resolve("sub/root.zs"), "6\n");
        ZLangException duplicate = assertThrows(ZLangException.class, () -> ZProjectLoader.of(dir).load());
        assertEquals("E_PROJECT", duplicate.code());
        assertTrue(duplicate.rawMessage().contains("脚本导入名重复: root"), duplicate.rawMessage());

        assertThrows(IllegalArgumentException.class, () -> ZProjectLoader.of(dir).extensions());
        assertThrows(IllegalArgumentException.class, () -> ZProjectLoader.of(null));
    }

    @Test
    public void loaderProjectKeepsScriptAttributionInSessionsAndDebug(@TempDir Path dir) throws IOException {
        write(dir.resolve("lib/math.zs"),
                "fn add(a, b) {\n  print(\"adding \" + a)\n  return a + b\n}\n");
        write(dir.resolve("app/main.zs"),
                "import math\nprint(\"start\")\nmath.add(1, 2)\n");

        ZProject project = ZProjectLoader.of(dir).entry("app/main.zs").load();
        ZSession session = project.session();
        assertEquals(3, session.run());
        assertTrue(session.logs().stream().anyMatch(l -> "start".equals(l.message())
                && "app/main.zs".equals(l.script())), session.logText());
        assertTrue(session.logs().stream().anyMatch(l -> "adding 1".equals(l.message())
                && "lib/math.zs".equals(l.script()) && l.line() == 2), session.logText());

        ZProject debugProject = ZProjectLoader.of(dir).entry("app/main.zs").load();
        ZDebugSession debug = debugProject.debugSession()
                .addBreakpoint(ZBreakpoint.builder()
                        .id("loader-bp").script("lib/math.zs").function("add").line(2).build());
        debug.start().awaitPaused();
        assertEquals("lib/math.zs", debug.snapshot().script());
        assertEquals("add", debug.snapshot().function());
        assertEquals(2, debug.snapshot().line());
        debug.resume().awaitTerminated();
        assertEquals(3, debug.result());
        assertEquals("lib/math.zs", debugProject.tree().findScript("lib/math.zs").path());
    }
}
