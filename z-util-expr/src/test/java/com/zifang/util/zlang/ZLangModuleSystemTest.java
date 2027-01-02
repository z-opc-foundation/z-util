package com.zifang.util.zlang;

import com.zifang.util.zlang.bytecode.ZInsn;
import com.zifang.util.zlang.bytecode.ZOpcode;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 多脚本模块系统：显式 export、具名/别名导入、重导出（export ... from / export * / export * as）、
 * 显式导出优先与星号冲突、导入导出错误定位，以及兼容旧口径的隐式自动导出。
 */
public class ZLangModuleSystemTest {

    private static ZProject project(String main, Map<String, String> modules) {
        ZMemoryProjectLoader loader = ZProjectLoader.memory().file("main.zs", main);
        for (Map.Entry<String, String> entry : modules.entrySet()) {
            loader.file(entry.getKey() + ".zs", entry.getValue());
        }
        return loader.entry("main.zs").load();
    }

    @Test
    public void explicitExportsHidePrivateBindingsAndSupportNamedImportAliasAndMultiline() {
        String math = """
                SECRET = 99
                fn helper(x) { return x * 2 }
                export fn add(a, b) { return a + b }
                export fn double(x) { return helper(x) }
                export BASE = 10
                export { SECRET as hidden }
                """;
        ZLangException privateImport = assertThrows(ZLangException.class,
                () -> project("import { helper } from math\nhelper(1)\n", Map.of("math", math)).run());
        assertEquals("E_IMPORT", privateImport.code());
        assertTrue(privateImport.rawMessage().contains("helper"), privateImport.rawMessage());
        assertTrue(privateImport.rawMessage().contains("未导出"), privateImport.rawMessage());
        assertThrows(ZLangException.class,
                () -> project("import math\nmath.helper(1)\n", Map.of("math", math)).run());
        assertEquals(null, project("import math\nmath.SECRET\n", Map.of("math", math)).run());

        ZProject ok = project("import math\nimport { add } from math\nadd(1, 1) + math.BASE\n",
                Map.of("math", math));
        assertEquals(12, ok.run());
    }

    @Test
    public void namedImportsWorkAcrossFilesWithAliasAndMultiline() {
        ZProject project = project("""
                import {
                  add,
                  double as twice,
                  BASE,
                  hidden
                } from math
                twice(BASE) + hidden
                """, Map.of("math", """
                SECRET = 99
                fn helper(x) { return x * 2 }
                export fn add(a, b) { return a + b }
                export fn double(x) { return helper(x) }
                export BASE = 10
                export { SECRET as hidden }
                """));
        assertEquals(119, project.run());
    }

    @Test
    public void legacyModulesWithoutExportStatementStillAutoExportTopLevelBindings() {
        ZProject project = project("""
                import { add, BASE } from math
                add(BASE, 5)
                """, Map.of("math", "fn add(a, b) { return a + b }\nBASE = 10\n"));
        assertEquals(15, project.run());

        ZProject namespace = project("import math\nmath.add(1, 2)\n",
                Map.of("math", "export fn add(a, b) { return a + b }\n"));
        ZLangException notCallable = assertThrows(ZLangException.class,
                () -> project("import math\nmath(1)\n", Map.of("math", "export fn add(a, b) { return a + b }\n")).run());
        assertEquals("E_NOT_CALLABLE", notCallable.code());
        assertEquals(3, namespace.run());
    }

    @Test
    public void reexportFormsForwardBindingsAndNamespace() {
        String base = "export fn add(a, b) { return a + b }\nexport VALUE = 7\n";
        String facades = """
                export { add as plus } from base
                export * from base
                export * as baseNs from base
                """;
        ZProject project = project("""
                import { plus, add, VALUE, baseNs } from facades
                plus(1, 2) + add(3, 4) + VALUE + baseNs.VALUE
                """, Map.of("base", base, "facades", facades));
        assertEquals(24, project.run());

        ZProject deps = project("import { plus } from facades\nplus(1, 2)\n",
                Map.of("base", base, "facades", facades));
        assertEquals(3, deps.run());
        assertEquals(List.of("facades.zs"), deps.dependencies().get("main.zs"));
        assertEquals(List.of("base.zs"), deps.dependencies().get("facades.zs"));
        assertEquals(List.of("base.zs", "facades.zs", "main.zs"), deps.executionOrder());
        assertTrue(deps.imports().get("facades.zs").containsAll(List.of("base")), deps.imports().toString());

        boolean namedImport = false;
        for (ZInsn insn : deps.chunk("main.zs").code) {
            if (insn.op == ZOpcode.IMPORT_NAMED) {
                namedImport = true;
            }
        }
        assertTrue(namedImport);
        assertTrue(deps.chunk("facades.zs").exports.size() == 3);
    }

    @Test
    public void explicitExportWinsStarAndStarConflictsAreReported() {
        String shared = "export fn shared() { return 'star' }\nexport fn onlyStar() { return 1 }\n";
        ZProject explicit = project("""
                import { shared, onlyStar } from facade
                shared() + onlyStar()
                """, Map.of("shared", shared, "facade", """
                export fn shared() { return 'explicit' }
                export * from shared
                """));
        assertEquals("explicit1", explicit.run());

        ZLangException conflict = assertThrows(ZLangException.class, () -> project(
                "import { dup } from facade\ndup\n", Map.of(
                        "a", "export fn dup() { return 1 }\n",
                        "b", "export fn dup() { return 1 }\n",
                        "facade", "export * from a\nexport * from b\n")).run());
        assertEquals("E_IMPORT", conflict.code());
        assertTrue(conflict.rawMessage().contains("dup"), conflict.rawMessage());
    }

    @Test
    public void importAndExportErrorsHaveCodesAndScriptAttribution() {
        ZLangException missingExport = assertThrows(ZLangException.class, () -> project(
                "import { nope } from math\nnope\n", Map.of("math", "export X = 1\n")).run());
        assertEquals("E_IMPORT", missingExport.code());
        assertEquals("main.zs", missingExport.script());
        assertTrue(missingExport.rawMessage().contains("nope"), missingExport.rawMessage());

        ZLangException missingLocal = assertThrows(ZLangException.class, () -> project(
                "import { X } from math\nX\n", Map.of("math", "export { NOT_DEFINED }\n")).run());
        assertEquals("E_IMPORT", missingLocal.code());
        assertTrue(missingLocal.rawMessage().contains("NOT_DEFINED"), missingLocal.rawMessage());

        ZLangException missingReexport = assertThrows(ZLangException.class, () -> project(
                "import { X } from facade\nX\n", Map.of(
                        "math", "export X = 1\n",
                        "facade", "export { Y } from math\n")).run());
        assertEquals("E_IMPORT", missingReexport.code());
        assertTrue(missingReexport.rawMessage().contains("Y"), missingReexport.rawMessage());

        ZLangException duplicate = assertThrows(ZLangException.class, () -> project(
                "export A = 1\nexport A = 2\n", Map.of()).compile());
        assertEquals("E_SYNTAX", duplicate.code());

        ZLangException inFn = assertThrows(ZLangException.class, () -> project(
                "export fn f() { export X = 1 }\n", Map.of()).compile());
        assertEquals("E_SYNTAX", inFn.code());

        ZLangException inBlock = assertThrows(ZLangException.class, () -> project(
                "if true {\n  export X = 1\n}\n", Map.of()).compile());
        assertEquals("E_SYNTAX", inBlock.code());

        ZLangException inSwitch = assertThrows(ZLangException.class, () -> project(
                "switch 1 {\n  case 1:\n    export X = 1\n}\n", Map.of()).compile());
        assertEquals("E_SYNTAX", inSwitch.code());

        ZLangException duplicateImport = assertThrows(ZLangException.class, () -> project(
                "import { a, a } from math\na\n", Map.of("math", "export a = 1\n")).compile());
        assertEquals("E_SYNTAX", duplicateImport.code());

        ZLangException cycle = assertThrows(ZLangException.class, () -> project(
                "import { a } from a\na\n", Map.of("a", "export { b as a } from b\n",
                        "b", "export { a as b } from a\n")).run());
        assertEquals("E_IMPORT", cycle.code());
    }
}
