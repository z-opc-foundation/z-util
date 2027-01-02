package com.zifang.util.zlang.bytecode;

import com.zifang.util.zlang.ZLang;
import com.zifang.util.zlang.ZLangManifest;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 码表：ZChunk 指令流可无损编码为整型词表/大端字节数组，并能还原出逐条 ZInsn。
 */
public class ZCodeTableTest {

    @Test
    public void codeTableRoundTripsThroughWordsAndBytes() {
        ZLang lang = ZLang.create().compile(
                "fn add(a, b) { return a + b }\n"
                        + "x = 1\n"
                        + "for i in 1..3 { x = add(x, i) }\n"
                        + "x");
        ZChunk chunk = lang.chunk();
        ZCodeTable table = chunk.codeTable();

        assertEquals(chunk.code.size(), table.size());
        assertEquals(table, ZCodeTable.fromWords(table.toWordArray()));
        assertEquals(table, ZCodeTable.fromBytes(table.toByteArray()));
        assertArrayEquals(table.toWordArray(), ZCodeTable.fromBytes(table.toByteArray()).toWordArray());
        assertEquals(table.size() * ZCodeTable.INSTRUCTION_BYTES, table.toByteArray().length);

        List<ZInsn> decoded = table.instructions();
        assertEquals(chunk.code.size(), decoded.size());
        for (int pc = 0; pc < chunk.code.size(); pc++) {
            ZInsn original = chunk.code.get(pc);
            ZInsn restored = decoded.get(pc);
            assertEquals(original.op, restored.op, "op @" + pc);
            assertEquals(original.op.code(), table.opcodeAt(pc).code(), "opcode code @" + pc);
            assertEquals(original.a, restored.a, "a @" + pc);
            assertEquals(original.b, restored.b, "b @" + pc);
            assertEquals(original.line, restored.line, "line @" + pc);
        }
        assertEquals(lang.run(), 7);
    }

    @Test
    public void opcodeCodesCoverEntireEnumAndRejectOutOfRange() {
        ZOpcode[] all = ZOpcode.values();
        for (int i = 0; i < all.length; i++) {
            assertEquals(i, all[i].code());
            assertEquals(all[i], ZOpcode.of(i));
        }
        assertThrows(IllegalArgumentException.class, () -> ZOpcode.of(-1));
        assertThrows(IllegalArgumentException.class, () -> ZOpcode.of(all.length));
    }

    @Test
    public void invalidCodeTablesAreRejected() {
        assertThrows(IllegalArgumentException.class, () -> ZCodeTable.fromWords(new int[]{0, 0, 0}));
        assertThrows(IllegalArgumentException.class, () -> ZCodeTable.fromWords(new int[]{9999, 0, 0, 0}));
        assertThrows(IllegalArgumentException.class, () -> ZCodeTable.fromBytes(new byte[3]));
        ZCodeTable empty = ZCodeTable.fromWords(new int[0]);
        assertEquals(0, empty.size());
        assertTrue(empty.instructions().isEmpty());
        assertThrows(IndexOutOfBoundsException.class, () -> empty.instructionAt(0));
    }

    @Test
    public void engineManifestAdvertisesPipelineAndCodeTableScale() {
        Map<String, Object> engine = ZLangManifest.engine();
        assertEquals(List.of("g4-lexer", "g4-parser", "ZHandler", "ZOpcode", "ZOptimizer", "ZVm"),
                engine.get("pipeline"));
        assertEquals(43, engine.get("handlers"));
        assertEquals(50, engine.get("opcodes"));
        String json = ZLangManifest.engineJson();
        assertTrue(json.contains("\"handlers\":43"), json);
        assertTrue(json.contains("\"opcodes\":50"), json);
    }
}
