package com.zifang.util.doc.txt;

import com.zifang.util.doc.DocBlock;
import com.zifang.util.doc.DocDocument;
import org.junit.jupiter.api.Test;

import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** 审计修复：UTF-8 BOM 剥离、二进制与无 BOM UTF-16 不再被 GBK 回退误当文本。 */
class TxtDocReaderAuditTest {

    private final TxtDocReader reader = new TxtDocReader();

    private static byte[] concat(byte[] a, byte[] b) {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        out.writeBytes(a);
        out.writeBytes(b);
        return out.toByteArray();
    }

    @Test
    void utf8BomIsSupportedAndStripped() throws Exception {
        byte[] body = "第一段\n\n第二段".getBytes(StandardCharsets.UTF_8);
        byte[] data = concat(new byte[]{(byte) 0xEF, (byte) 0xBB, (byte) 0xBF}, body);
        assertTrue(reader.supports(data));
        DocDocument doc = reader.read(data);
        assertEquals(2, doc.getBlocks().size());
        String first = ((DocBlock.Paragraph) doc.getBlocks().get(0)).spans().get(0).text();
        assertEquals("第一段", first);
        assertFalse(first.startsWith("\uFEFF"));
    }

    @Test
    void binaryAndUtf16WithoutBomRejectedOrDecodedCorrectly() throws Exception {
        assertFalse(reader.supports(new byte[]{'a', 0, 'b', 0, 'c'}));
        assertFalse(reader.supports(new byte[]{1, 2, 3, 4, 5, 6, 7}));
        // 无 BOM UTF-16LE（含 ASCII 产生 NUL）必须被拒绝
        assertFalse(reader.supports("hello world".getBytes(StandardCharsets.UTF_16LE)));
        assertFalse(reader.supports("hello world".getBytes(StandardCharsets.UTF_16BE)));

        // 有 BOM 的 UTF-16 正常读取，不按 GBK 解成乱码
        byte[] le = concat(new byte[]{(byte) 0xFF, (byte) 0xFE},
                "中文UTF16".getBytes(StandardCharsets.UTF_16LE));
        assertTrue(reader.supports(le));
        DocDocument doc = reader.read(le);
        assertEquals("中文UTF16",
                ((DocBlock.Paragraph) doc.getBlocks().get(0)).spans().get(0).text());

        byte[] be = concat(new byte[]{(byte) 0xFE, (byte) 0xFF},
                "中文UTF16".getBytes(StandardCharsets.UTF_16BE));
        assertTrue(reader.supports(be));
        assertEquals("中文UTF16",
                ((DocBlock.Paragraph) reader.read(be).getBlocks().get(0)).spans().get(0).text());
    }
}
