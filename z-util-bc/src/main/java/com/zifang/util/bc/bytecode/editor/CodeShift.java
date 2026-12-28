package com.zifang.util.bc.bytecode.editor;

import com.zifang.util.bc.bytecode.model.instruction.Opcodes;

import java.util.Arrays;

/**
 * 方法体头部插入指令的重排器
 * <p>
 * 在方法体开头插入字节后，所有既有指令整体后移；但 switch 指令的操作数要求
 * 4 字节对齐（相对方法体首字节），平移后 pad 数量可能变化，其后指令的实际偏移
 * 与「整体平移」不再一致。本类按重排后的真实布局重建指令流：switch 重排 pad，
 * 各类分支与 switch 的相对偏移按新旧 pc 差回填，并产出老偏移到新偏移的映射
 * 供调用方平移异常表与行号/局部变量表。
 * <p>
 * jsr/ret 时代（JDK 6 前）的方法体虽也能重排，但配合栈帧重算不支持，调用方
 * 应先用 {@link #usesLegacyJsr(byte[])} 过滤。
 */
public final class CodeShift {

    private CodeShift() {
    }

    /** 重排结果：新指令字节与老偏移到新偏移的映射 */
    public static final class Shifted {

        public final byte[] code;

        /** 长度为老方法体长度 + 1（末位是块尾的映射）；非指令起点处为 -1 */
        public final int[] mapping;

        Shifted(byte[] code, int[] mapping) {
            this.code = code;
            this.mapping = mapping;
        }
    }

    /**
     * 在方法体开头插入 prefix 字节并整体重排
     *
     * @param oldCode 原指令字节
     * @param prefix  插入到头部的指令字节
     * @return Shifted类型返回值
     * @throws IllegalArgumentException 指令流解析失败或分支目标未落在指令边界
     */
    public static Shifted insertAtStart(byte[] oldCode, byte[] prefix) {
        int n = oldCode.length;
        int[] map = new int[n + 1];
        Arrays.fill(map, -1);

        // 第一遍：算每个老 pc 的新 pc；switch 按「新布局的 pad」累计新长度，
        // 老长度只在老 pc 推进时使用
        int delta = prefix.length;
        int pc = 0;
        while (pc < n) {
            map[pc] = delta;
            int op = oldCode[pc] & 0xFF;
            if (op == Opcodes.TABLESWITCH || op == Opcodes.LOOKUPSWITCH) {
                int body = switchBody(oldCode, pc);
                int oldPad = (-(pc + 1)) & 3;
                int newPad = (-(delta + 1)) & 3;
                delta += 1 + newPad + body;
                pc += 1 + oldPad + body;
            } else {
                int len = length(oldCode, pc);
                delta += len;
                pc += len;
            }
        }
        if (pc != n) {
            throw new IllegalArgumentException("方法体指令流未对齐到末尾: " + pc + " > " + n);
        }
        map[n] = delta;

        // 第二遍：按新布局重发射
        byte[] out = new byte[delta];
        System.arraycopy(prefix, 0, out, 0, prefix.length);
        pc = 0;
        while (pc < n) {
            int op = oldCode[pc] & 0xFF;
            int newPc = map[pc];
            int len = length(oldCode, pc);
            if (op == Opcodes.TABLESWITCH || op == Opcodes.LOOKUPSWITCH) {
                pc = rewriteSwitch(oldCode, out, map, pc, newPc, len);
            } else if (op == Opcodes.WIDE) {
                // 只有 wide goto_w 带偏移，其余 wide 形态无跳转语义
                out[newPc] = (byte) op;
                out[newPc + 1] = oldCode[pc + 1];
                if ((oldCode[pc + 1] & 0xFF) == Opcodes.GOTO_W) {
                    putS4(out, newPc + 2, req(map, pc + getS4(oldCode, pc + 2)) - newPc);
                } else {
                    System.arraycopy(oldCode, pc + 2, out, newPc + 2, len - 2);
                }
                pc += len;
            } else if (Opcodes.isConditionalJump(op) || op == Opcodes.GOTO || op == Opcodes.GOTO_W
                    || op == Opcodes.JSR || op == Opcodes.JSR_W) {
                boolean wide4 = op == Opcodes.GOTO_W || op == Opcodes.JSR_W;
                int target = pc + (wide4 ? getS4(oldCode, pc + 1) : getS2(oldCode, pc + 1));
                int offset = req(map, target) - newPc;
                out[newPc] = (byte) op;
                if (wide4) {
                    putS4(out, newPc + 1, offset);
                } else {
                    putS2(out, newPc + 1, offset);
                }
                pc += len;
            } else {
                System.arraycopy(oldCode, pc, out, newPc, len);
                pc += len;
            }
        }
        return new Shifted(out, map);
    }

    /**
     * 方法体是否使用了 jsr/ret 老式子程序跳转
     *
     * @param code 指令字节
     * @return boolean类型返回值
     */
    public static boolean usesLegacyJsr(byte[] code) {
        int pc = 0;
        while (pc < code.length) {
            int op = code[pc] & 0xFF;
            if (op == Opcodes.JSR || op == Opcodes.JSR_W || op == Opcodes.RET) {
                return true;
            }
            if (op == Opcodes.WIDE && (code[pc + 1] & 0xFF) == Opcodes.RET) {
                return true;
            }
            pc += length(code, pc);
        }
        return false;
    }

    /**
     * 单条指令总长（字节）：switch 含对齐 pad，wide 展开，其余查宽度表
     */
    private static int length(byte[] code, int pc) {
        int op = code[pc] & 0xFF;
        if (op == Opcodes.TABLESWITCH || op == Opcodes.LOOKUPSWITCH) {
            int body = switchBody(code, pc);
            int pad = (-(pc + 1)) & 3;
            return 1 + pad + body;
        }
        int size = Opcodes.operandSize(op);
        if (size >= 0) {
            return 1 + size;
        }
        if (size == -2) {
            int widened = code[pc + 1] & 0xFF;
            return (widened == Opcodes.IINC || widened == Opcodes.RET || widened == Opcodes.GOTO_W) ? 6 : 4;
        }
        throw new IllegalArgumentException("不支持的指令流: pc=" + pc + " opcode=0x"
                + Integer.toHexString(op));
    }

    /**
     * switch 操作数字段总长（default 与各 case，不含 opcode 与 pad），畸形输入夹到剩余长度
     */
    private static int switchBody(byte[] code, int pc) {
        int aligned = (pc + 4) & ~3;
        if (aligned + 8 > code.length) {
            return 0;
        }
        if ((code[pc] & 0xFF) == Opcodes.TABLESWITCH) {
            long entries = (long) getS4(code, aligned + 8) - getS4(code, aligned + 4) + 1;
            long budget = (code.length - aligned - 12) / 4L;
            return 12 + (int) Math.max(0, Math.min(entries, budget)) * 4;
        }
        long npairs = getS4(code, aligned + 4) & 0xFFFFFFFFL;
        long budget = (code.length - aligned - 8) / 8L;
        return 8 + (int) Math.max(0, Math.min(npairs, budget)) * 8;
    }

    private static int rewriteSwitch(byte[] oldCode, byte[] out, int[] map, int pc, int newPc, int len) {
        int op = oldCode[pc] & 0xFF;
        int body = len - 1 - ((-(pc + 1)) & 3);
        int oldPad = (-(pc + 1)) & 3;
        int newPad = (-(newPc + 1)) & 3;
        int oldAligned = pc + 1 + oldPad;
        int newAligned = newPc + 1 + newPad;
        out[newPc] = (byte) op;
        for (int i = 0; i < newPad; i++) {
            out[newPc + 1 + i] = 0;
        }
        // switch 偏移字段是相对 switch 指令起点的差值，写回前要减掉新起点
        putS4(out, newAligned, req(map, pc + getS4(oldCode, oldAligned)) - newPc);
        if (op == Opcodes.TABLESWITCH) {
            putS4(out, newAligned + 4, getS4(oldCode, oldAligned + 4));
            putS4(out, newAligned + 8, getS4(oldCode, oldAligned + 8));
            int entries = (body - 12) / 4;
            for (int i = 0; i < entries; i++) {
                int target = pc + getS4(oldCode, oldAligned + 12 + i * 4);
                putS4(out, newAligned + 12 + i * 4, req(map, target) - newPc);
            }
        } else {
            putS4(out, newAligned + 4, getS4(oldCode, oldAligned + 4));
            int npairs = (body - 8) / 8;
            for (int i = 0; i < npairs; i++) {
                putS4(out, newAligned + 8 + i * 8, getS4(oldCode, oldAligned + 8 + i * 8));
                int target = pc + getS4(oldCode, oldAligned + 8 + i * 8 + 4);
                putS4(out, newAligned + 8 + i * 8 + 4, req(map, target) - newPc);
            }
        }
        return pc + len;
    }

    private static int req(int[] map, int oldPc) {
        if (oldPc < 0 || oldPc >= map.length || map[oldPc] < 0) {
            throw new IllegalArgumentException("分支目标未落在指令边界: " + oldPc);
        }
        return map[oldPc];
    }

    private static int getS2(byte[] code, int at) {
        return (short) ((code[at] & 0xFF) << 8 | (code[at + 1] & 0xFF));
    }

    private static int getS4(byte[] code, int at) {
        return (code[at] & 0xFF) << 24 | (code[at + 1] & 0xFF) << 16
                | (code[at + 2] & 0xFF) << 8 | (code[at + 3] & 0xFF);
    }

    private static void putS2(byte[] out, int at, int value) {
        out[at] = (byte) (value >>> 8);
        out[at + 1] = (byte) value;
    }

    private static void putS4(byte[] out, int at, int value) {
        out[at] = (byte) (value >>> 24);
        out[at + 1] = (byte) (value >>> 16);
        out[at + 2] = (byte) (value >>> 8);
        out[at + 3] = (byte) value;
    }
}
