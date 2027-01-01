package com.zifang.util.parser.csv;

import org.junit.jupiter.api.Test;

import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * CsvReader 回归：引号内换行不截断，默认按 UTF-8 解码输入流。
 */
public class CsvReaderAuditTest {

    @Test
    public void quotedEmbeddedNewlineAndUtf8ArePreserved() throws Exception {
        String csv = "姓名,简介\r\n张三,\"第一行\n第二行\"\r\n";
        CsvReader reader = CsvReader.builder().build(
                new ByteArrayInputStream(csv.getBytes(StandardCharsets.UTF_8)));

        assertTrue(reader.hasNext());
        assertArrayEquals(new String[]{"姓名", "简介"}, reader.next());
        assertTrue(reader.hasNext());
        assertArrayEquals(new String[]{"张三", "第一行\n第二行"}, reader.next());
        assertFalse(reader.hasNext());
        reader.close();
    }
}
