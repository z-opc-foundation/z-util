package com.zifang.util.doc.ole;

import com.zifang.util.doc.DocParseException;
import org.junit.jupiter.api.Test;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

public class CfbReaderTest {

    private static final int SECTOR = 512;
    private static final int FREE = 0xFFFFFFFF;
    private static final int ENDOFCHAIN = 0xFFFFFFFE;
    private static final int FATSECT = 0xFFFFFFFD;

    @Test
    public void rejectsTooSmallInput() {
        assertThrows(DocParseException.class, () -> new CfbReader(new byte[100]));
    }

    @Test
    public void rejectsNonOle2Header() {
        byte[] notCfb = new byte[SECTOR];
        DocParseException ex = assertThrows(DocParseException.class, () -> new CfbReader(notCfb));
        assertTrue(ex.getMessage().contains("OLE2"));
    }

    @Test
    public void listsEntriesAndReadsRegularStream() {
        byte[] content = new byte[4096];
        for (int i = 0; i < content.length; i++) {
            content[i] = (byte) (i * 31);
        }
        byte[] file = buildCfb("TestStream", content);

        CfbReader reader = new CfbReader(file);
        List<CfbReader.Entry> entries = reader.getEntries();
        assertEquals(2, entries.size());
        assertEquals("Root Entry", entries.get(0).name);
        assertFalse(entries.get(0).isStream());
        assertEquals("TestStream", entries.get(1).name);
        assertTrue(entries.get(1).isStream());
        assertEquals(content.length, entries.get(1).size);

        assertTrue(reader.hasStream("TestStream"));
        assertFalse(reader.hasStream("Root Entry"));
        assertFalse(reader.hasStream("Missing"));
        assertArrayEquals(content, reader.readStream("TestStream"));
        assertNull(reader.readStream("Missing"));
    }

    private static byte[] buildCfb(String streamName, byte[] content) {
        int dataSectors = (content.length + SECTOR - 1) / SECTOR;
        int totalSectors = 2 + dataSectors;
        ByteBuffer buf = ByteBuffer.allocate(SECTOR * (1 + totalSectors)).order(ByteOrder.LITTLE_ENDIAN);

        // 文件头
        byte[] sig = {(byte) 0xD0, (byte) 0xCF, 0x11, (byte) 0xE0, (byte) 0xA1, (byte) 0xB1, 0x1A, (byte) 0xE1};
        buf.put(sig);
        buf.position(26);
        buf.putShort((short) 3);
        buf.position(44);
        buf.putInt(1);
        buf.position(48);
        buf.putInt(1);
        buf.position(56);
        buf.putInt(4096);
        buf.position(60);
        buf.putInt(ENDOFCHAIN);
        buf.position(64);
        buf.putInt(0);
        buf.position(68);
        buf.putInt(ENDOFCHAIN);
        buf.position(72);
        buf.putInt(0);
        buf.position(76);
        buf.putInt(0);
        for (int i = 1; i < 109; i++) {
            buf.putInt(FREE);
        }

        // 扇区 0：FAT
        int base = SECTOR;
        int[] fat = new int[SECTOR / 4];
        java.util.Arrays.fill(fat, FREE);
        fat[0] = FATSECT;
        fat[1] = ENDOFCHAIN;
        for (int i = 0; i < dataSectors; i++) {
            fat[2 + i] = (i == dataSectors - 1) ? ENDOFCHAIN : (3 + i);
        }
        for (int i = 0; i < fat.length; i++) {
            buf.putInt(base + i * 4, fat[i]);
        }

        // 扇区 1：目录（根 + 一个流）
        int dir = SECTOR * 2;
        writeDirEntry(buf, dir, "Root Entry", 5, ENDOFCHAIN, 0);
        writeDirEntry(buf, dir + 128, streamName, 2, 2, content.length);

        // 扇区 2..：流内容
        int dataStart = SECTOR * 3;
        for (int i = 0; i < content.length; i++) {
            buf.put(dataStart + i, content[i]);
        }
        return buf.array();
    }

    private static void writeDirEntry(ByteBuffer buf, int off, String name, int type, int startSector, long size) {
        byte[] nameBytes = name.getBytes(StandardCharsets.UTF_16LE);
        for (int i = 0; i < nameBytes.length; i++) {
            buf.put(off + i, nameBytes[i]);
        }
        buf.putShort(off + 64, (short) ((name.length() + 1) * 2));
        buf.put(off + 66, (byte) type);
        buf.putInt(off + 116, startSector);
        buf.putLong(off + 120, size);
    }
}
