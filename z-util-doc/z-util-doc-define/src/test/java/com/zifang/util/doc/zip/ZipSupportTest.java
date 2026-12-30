package com.zifang.util.doc.zip;

import org.junit.jupiter.api.Test;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ZipSupportTest {

    private static byte[] text(String s) {
        return s.getBytes(StandardCharsets.UTF_8);
    }

    private static byte[] zipWithDuplicates() throws IOException {
        // ZipOutputStream 会拒绝同名条目，这里手写 STORED 本地头构造真实重复条目 zip
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        writeStoredEntry(out, "dir/", new byte[0]);
        writeStoredEntry(out, "a.txt", text("first"));
        writeStoredEntry(out, "dup.txt", text("one"));
        writeStoredEntry(out, "dup.txt", text("two"));
        return out.toByteArray();
    }

    private static void writeStoredEntry(ByteArrayOutputStream out, String name, byte[] data) {
        byte[] nameBytes = name.getBytes(StandardCharsets.UTF_8);
        java.util.zip.CRC32 crc = new java.util.zip.CRC32();
        crc.update(data);
        writeLeInt(out, 0x04034b50);
        writeLeShort(out, 20);
        writeLeShort(out, 0);
        writeLeShort(out, 0);
        writeLeShort(out, 0);
        writeLeShort(out, 0);
        writeLeInt(out, (int) crc.getValue());
        writeLeInt(out, data.length);
        writeLeInt(out, data.length);
        writeLeShort(out, nameBytes.length);
        writeLeShort(out, 0);
        out.writeBytes(nameBytes);
        out.writeBytes(data);
    }

    private static void writeLeShort(ByteArrayOutputStream out, int v) {
        out.write(v & 0xFF);
        out.write((v >> 8) & 0xFF);
    }

    private static void writeLeInt(ByteArrayOutputStream out, int v) {
        out.write(v & 0xFF);
        out.write((v >> 8) & 0xFF);
        out.write((v >> 16) & 0xFF);
        out.write((v >> 24) & 0xFF);
    }

    @Test
    void roundTripSkipsDirectoriesAndKeepsOrder() throws IOException {
        Map<String, byte[]> entries = new LinkedHashMap<>();
        entries.put("a.txt", text("hello"));
        entries.put("b/c.txt", text("world"));
        Map<String, byte[]> read = ZipSupport.read(ZipSupport.write(entries));
        assertEquals(2, read.size());
        assertArrayEquals(text("hello"), read.get("a.txt"));
        assertArrayEquals(text("world"), read.get("b/c.txt"));
        assertEquals("[a.txt, b/c.txt]", read.keySet().toString());
    }

    @Test
    void defaultDuplicatePolicyReplaces() throws IOException {
        Map<String, byte[]> read = ZipSupport.read(zipWithDuplicates());
        assertFalse(read.containsKey("dir/"));
        assertArrayEquals(text("two"), read.get("dup.txt"));
    }

    @Test
    void duplicatePoliciesKeepFirstAndError() throws IOException {
        byte[] data = zipWithDuplicates();
        Map<String, byte[]> keepFirst = ZipSupport.read(data,
                ZipSupport.ReadOptions.builder()
                        .duplicatePolicy(ZipSupport.DuplicateEntryPolicy.KEEP_FIRST).build());
        assertArrayEquals(text("one"), keepFirst.get("dup.txt"));

        IOException e = assertThrows(IOException.class, () -> ZipSupport.read(data,
                ZipSupport.ReadOptions.builder()
                        .duplicatePolicy(ZipSupport.DuplicateEntryPolicy.ERROR).build()));
        assertTrue(e.getMessage().contains("重复条目"));
        assertTrue(e.getMessage().contains("dup.txt"));
    }

    @Test
    void entrySizeLimitRejected() throws IOException {
        byte[] data = ZipSupport.write(Map.of("big.txt", text("0123456789")));
        IOException e = assertThrows(IOException.class, () -> ZipSupport.read(data,
                ZipSupport.ReadOptions.builder().maxEntryBytes(4).maxTotalBytes(1024).build()));
        assertTrue(e.getMessage().contains("big.txt"));
        assertTrue(e.getMessage().contains("单条目上限"));
    }

    @Test
    void totalSizeLimitRejected() throws IOException {
        Map<String, byte[]> entries = new LinkedHashMap<>();
        entries.put("a.txt", text("12345"));
        entries.put("b.txt", text("67890"));
        byte[] data = ZipSupport.write(entries);
        IOException e = assertThrows(IOException.class, () -> ZipSupport.read(data,
                ZipSupport.ReadOptions.builder().maxEntryBytes(100).maxTotalBytes(7).build()));
        assertTrue(e.getMessage().contains("总解压体积") && e.getMessage().contains("上限"), e.getMessage());
    }

    @Test
    void defaultsExposeBoundsAndInvalidOptionsFailFast() {
        ZipSupport.ReadOptions defaults = ZipSupport.ReadOptions.defaults();
        assertEquals(ZipSupport.DEFAULT_MAX_ENTRY_BYTES, defaults.getMaxEntryBytes());
        assertEquals(ZipSupport.DEFAULT_MAX_TOTAL_BYTES, defaults.getMaxTotalBytes());
        assertEquals(ZipSupport.DuplicateEntryPolicy.REPLACE, defaults.getDuplicatePolicy());
        assertThrows(IllegalArgumentException.class,
                () -> ZipSupport.ReadOptions.builder().maxEntryBytes(0).build());
        assertThrows(IllegalArgumentException.class,
                () -> ZipSupport.ReadOptions.builder().maxTotalBytes(-1).build());
        assertThrows(NullPointerException.class,
                () -> ZipSupport.ReadOptions.builder().duplicatePolicy(null).build());
    }
}
