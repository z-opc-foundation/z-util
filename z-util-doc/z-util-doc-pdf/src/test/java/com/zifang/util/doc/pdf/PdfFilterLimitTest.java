package com.zifang.util.doc.pdf;

import com.zifang.util.doc.DocParseException;
import org.junit.jupiter.api.Test;

import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.util.zip.Deflater;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** 审计修复：Flate 解压输出受上限保护，超过上限抛 DocParseException。 */
class PdfFilterLimitTest {

    private static byte[] deflate(byte[] data) {
        Deflater deflater = new Deflater();
        deflater.setInput(data);
        deflater.finish();
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        byte[] buf = new byte[1024];
        while (!deflater.finished()) {
            out.write(buf, 0, deflater.deflate(buf));
        }
        deflater.end();
        return out.toByteArray();
    }

    @Test
    void flateRejectsOutputAboveLimit() {
        byte[] original = new byte[4096];
        java.util.Arrays.fill(original, (byte) 'A');
        byte[] compressed = deflate(original);
        DocParseException ex = assertThrows(DocParseException.class,
                () -> PdfFilters.flate(compressed, 1024));
        assertTrue(ex.getMessage().contains("上限"), ex.getMessage());
    }

    @Test
    void flateAllowsOutputWithinLimit() {
        byte[] original = "small flate payload".getBytes(StandardCharsets.ISO_8859_1);
        byte[] compressed = deflate(original);
        assertArrayEquals(original, PdfFilters.flate(compressed, 1024));
        assertArrayEquals(original, PdfFilters.apply("FlateDecode", compressed, null));
    }
}
