package com.zifang.util.zlang.bytecode;

import java.nio.ByteBuffer;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

/**
 * ZScript 执行码表：把 {@link ZChunk} 指令流编码成定长整型词表。
 * <p>
 * 每条指令占 4 个 int：{@code [opcode.code(), a, b, line]}；提供整型词表与字节数组
 * 两种无损编码（字节数组按大端 4 字节/int），可在不携带常量池/名字池对象的前提下
 * 还原指令序列，便于调试检查、保存与跨进程传输。常量池与名字池仍由 {@link ZChunk} 持有。
 */
public final class ZCodeTable {

    /** 每条指令的词数：opcode 编号、操作数 a、操作数 b、源码行号 */
    public static final int WORD_SIZE = 4;
    /** 字节码表单条指令字节数（4 int × 4 字节，大端） */
    public static final int INSTRUCTION_BYTES = WORD_SIZE * Integer.BYTES;

    private final int[] words;

    private ZCodeTable(int[] words) {
        this.words = words;
    }

    /** 从 chunk 当前指令流生成码表 */
    public static ZCodeTable of(ZChunk chunk) {
        if (chunk == null) {
            throw new IllegalArgumentException("chunk 不能为 null");
        }
        int[] words = new int[chunk.code.size() * WORD_SIZE];
        int i = 0;
        for (ZInsn insn : chunk.code) {
            words[i++] = insn.op.code();
            words[i++] = insn.a;
            words[i++] = insn.b;
            words[i++] = insn.line;
        }
        return new ZCodeTable(words);
    }

    /** 从整型词表还原码表；校验长度与每条指令的 opcode 编号 */
    public static ZCodeTable fromWords(int[] words) {
        if (words == null) {
            throw new IllegalArgumentException("码表词数组不能为 null");
        }
        if (words.length % WORD_SIZE != 0) {
            throw new IllegalArgumentException("码表词数必须是 " + WORD_SIZE + " 的倍数: " + words.length);
        }
        int[] copy = Arrays.copyOf(words, words.length);
        for (int i = 0; i < copy.length; i += WORD_SIZE) {
            ZOpcode.of(copy[i]);
        }
        return new ZCodeTable(copy);
    }

    /** 大端字节数组还原码表 */
    public static ZCodeTable fromBytes(byte[] bytes) {
        if (bytes == null) {
            throw new IllegalArgumentException("码表字节数组不能为 null");
        }
        if (bytes.length % INSTRUCTION_BYTES != 0) {
            throw new IllegalArgumentException("码表字节数必须是 " + INSTRUCTION_BYTES + " 的倍数: " + bytes.length);
        }
        ByteBuffer buffer = ByteBuffer.wrap(bytes);
        int[] words = new int[bytes.length / Integer.BYTES];
        for (int i = 0; i < words.length; i++) {
            words[i] = buffer.getInt();
        }
        return fromWords(words);
    }

    /** 返回码表词数组副本（每条指令 4 个 int） */
    public int[] toWordArray() {
        return Arrays.copyOf(words, words.length);
    }

    /** 返回大端字节码表副本（每条指令 16 字节） */
    public byte[] toByteArray() {
        ByteBuffer buffer = ByteBuffer.allocate(words.length * Integer.BYTES);
        for (int word : words) {
            buffer.putInt(word);
        }
        return buffer.array();
    }

    /** 指令条数 */
    public int size() {
        return words.length / WORD_SIZE;
    }

    /** 第 pc 条指令的 opcode */
    public ZOpcode opcodeAt(int pc) {
        return ZOpcode.of(words[offset(pc)]);
    }

    /** 第 pc 条指令还原为 ZInsn */
    public ZInsn instructionAt(int pc) {
        int base = offset(pc);
        return new ZInsn(ZOpcode.of(words[base]), words[base + 1], words[base + 2], words[base + 3]);
    }

    /** 还原全部指令（不可变列表） */
    public List<ZInsn> instructions() {
        List<ZInsn> out = new ArrayList<>(size());
        for (int pc = 0; pc < size(); pc++) {
            out.add(instructionAt(pc));
        }
        return Collections.unmodifiableList(out);
    }

    private int offset(int pc) {
        int count = size();
        if (pc < 0 || pc >= count) {
            throw new IndexOutOfBoundsException("pc 越界: " + pc + " / " + count);
        }
        return pc * WORD_SIZE;
    }

    @Override
    public boolean equals(Object o) {
        if (this == o) {
            return true;
        }
        if (!(o instanceof ZCodeTable)) {
            return false;
        }
        return Arrays.equals(words, ((ZCodeTable) o).words);
    }

    @Override
    public int hashCode() {
        return Arrays.hashCode(words);
    }

    @Override
    public String toString() {
        return "ZCodeTable{insns=" + size() + ", words=" + words.length + '}';
    }
}
