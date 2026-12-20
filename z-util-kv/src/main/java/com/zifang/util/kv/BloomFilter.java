package com.zifang.util.kv;

/** 无第三方依赖的布隆过滤器（双哈希）。 */
final class BloomFilter {

    private final byte[] bits;
    private final int numHashBits;
    private final int k;

    BloomFilter(byte[] bits, int numHashBits, int k) {
        this.bits = bits;
        this.numHashBits = numHashBits;
        this.k = k;
    }

    static BloomFilter create(Iterable<byte[]> keys, int bitsPerKey) {
        int n = 0;
        for (byte[] ignored : keys) {
            n++;
        }
        if (n == 0 || bitsPerKey <= 0) {
            return new BloomFilter(new byte[0], 0, 0);
        }
        int bitsCount = Math.max(64, n * bitsPerKey);
        // 取最小的 2 的幂个位（取模用位掩码，且保证按字节对齐）
        int p = 1;
        while (p < bitsCount) {
            p <<= 1;
        }
        bitsCount = p;
        double kReal = bitsPerKey * Math.log(2);
        int k = Math.max(1, Math.min(30, (int) Math.round(kReal)));
        byte[] bits = new byte[bitsCount / 8];
        for (byte[] key : keys) {
            long h = hash(key, 0, key.length);
            int delta = (int) (h >>> 17) | 1;
            int h1 = (int) h;
            for (int i = 0; i < k; i++) {
                int bitpos = h1 & (bitsCount - 1);
                bits[bitpos >>> 3] |= (byte) (1 << (bitpos & 7));
                h1 += delta;
            }
        }
        return new BloomFilter(bits, bitsCount, k);
    }

    static long hash(byte[] data, int off, int len) {
        // 64 位混合（FNV-1a + murmur 风格收尾）
        long h = 0xcbf29ce484222325L;
        for (int i = off; i < off + len; i++) {
            h ^= data[i] & 0xFFL;
            h *= 0x100000001b3L;
        }
        h ^= h >>> 33;
        h *= 0xff51afd7ed558ccdL;
        h ^= h >>> 33;
        h *= 0xc4ceb9fe1a85ec53L;
        h ^= h >>> 33;
        return h;
    }

    boolean mayContain(byte[] key) {
        if (bits.length == 0) {
            return true;
        }
        long h = hash(key, 0, key.length);
        int delta = (int) (h >>> 17) | 1;
        int h1 = (int) h;
        for (int i = 0; i < k; i++) {
            int bitpos = h1 & (numHashBits - 1);
            if ((bits[bitpos >>> 3] & (byte) (1 << (bitpos & 7))) == 0) {
                return false;
            }
            h1 += delta;
        }
        return true;
    }

    byte[] bits() {
        return bits;
    }

    int numHashBits() {
        return numHashBits;
    }

    int k() {
        return k;
    }
}
