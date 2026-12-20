package com.zifang.util.kv;

import java.io.ByteArrayOutputStream;
import java.util.zip.CRC32;

/** 字节序 / varint / CRC 工具：键按无符号字节字典序比较。 */
public final class Bytes {

    private Bytes() {
    }

    public static int compare(byte[] a, byte[] b) {
        int n = Math.min(a.length, b.length);
        for (int i = 0; i < n; i++) {
            int x = a[i] & 0xFF;
            int y = b[i] & 0xFF;
            if (x != y) {
                return x < y ? -1 : 1;
            }
        }
        return Integer.compare(a.length, b.length);
    }

    public static boolean startsWith(byte[] key, byte[] prefix) {
        if (key.length < prefix.length) {
            return false;
        }
        for (int i = 0; i < prefix.length; i++) {
            if (key[i] != prefix[i]) {
                return false;
            }
        }
        return true;
    }

    public static int commonPrefix(byte[] a, byte[] b) {
        int n = Math.min(a.length, b.length);
        int i = 0;
        while (i < n && a[i] == b[i]) {
            i++;
        }
        return i;
    }

    public static byte[] copy(byte[] b) {
        return b == null ? null : b.clone();
    }

    public static int crc32(byte[] data, int off, int len) {
        CRC32 crc = new CRC32();
        crc.update(data, off, len);
        return (int) crc.getValue();
    }

    public static int crc32(byte[] data) {
        return crc32(data, 0, data.length);
    }

    public static void writeVarInt(ByteArrayOutputStream out, int v) {
        int x = v;
        while ((x & ~0x7F) != 0) {
            out.write((x & 0x7F) | 0x80);
            x >>>= 7;
        }
        out.write(x);
    }

    public static int varIntSize(int v) {
        int n = 1;
        int x = v;
        while ((x & ~0x7F) != 0) {
            n++;
            x >>>= 7;
        }
        return n;
    }

    /** 从 data[pos] 解一个无符号 varint，写入 cursor[0] 为新位置。 */
    public static int readVarInt(byte[] data, int pos, int[] cursor) {
        int result = 0;
        int shift = 0;
        int p = pos;
        while (true) {
            if (p >= data.length) {
                throw new KvException("varint 越界");
            }
            int b = data[p++] & 0xFF;
            result |= (b & 0x7F) << shift;
            if ((b & 0x80) == 0) {
                break;
            }
            shift += 7;
            if (shift > 35) {
                throw new KvException("varint 过长");
            }
        }
        cursor[0] = p;
        return result;
    }

    public static void putInt(byte[] b, int off, int v) {
        b[off] = (byte) (v >>> 24);
        b[off + 1] = (byte) (v >>> 16);
        b[off + 2] = (byte) (v >>> 8);
        b[off + 3] = (byte) v;
    }

    public static int getInt(byte[] b, int off) {
        return ((b[off] & 0xFF) << 24) | ((b[off + 1] & 0xFF) << 16)
                | ((b[off + 2] & 0xFF) << 8) | (b[off + 3] & 0xFF);
    }

    public static void putLong(byte[] b, int off, long v) {
        for (int i = 0; i < 8; i++) {
            b[off + i] = (byte) (v >>> (56 - 8 * i));
        }
    }

    public static long getLong(byte[] b, int off) {
        long v = 0;
        for (int i = 0; i < 8; i++) {
            v = (v << 8) | (b[off + i] & 0xFFL);
        }
        return v;
    }
}
