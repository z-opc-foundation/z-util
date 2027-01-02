package com.zifang.util.zlang.opt;

import com.zifang.util.zlang.bytecode.ZChunk;
import com.zifang.util.zlang.bytecode.ZFunctionProto;
import com.zifang.util.zlang.bytecode.ZInsn;
import com.zifang.util.zlang.bytecode.ZOpcode;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * ZScript 字节码优化管线：在编译（ZHandler 产码）与执行（ZVm）之间依次运行多趟优化算法，
 * 直到不动点。每趟只依赖 {@link ZOpcode} 的语义契约，不改可观察行为；
 * 所有改写都保持跳转目标（含 ITER_NEXT）一致。
 * <p>
 * 趟序：函数体递归 → 常量折叠 → 分支化简 → 跳转线程化 → 不可达代码清除 → 窥孔模式。
 */
public final class ZOptimizer {

    private ZOptimizer() {
    }

    /** 对 chunk（含常量池里的函数原型）反复跑优化趟直到不动点，返回执行的趟数 */
    public static int optimize(ZChunk chunk) {
        int rounds = 0;
        boolean changed = true;
        int guard = 0;
        while (changed && guard++ < 16) {
            changed = false;
            changed |= optimizeFunctions(chunk);
            changed |= foldConstants(chunk);
            changed |= simplifyBranches(chunk);
            changed |= threadJumps(chunk);
            changed |= eliminateDeadCode(chunk);
            changed |= peephole(chunk);
            if (changed) {
                rounds++;
            }
        }
        return rounds;
    }

    // ---------------------------------------------------------------- 趟 1：函数体递归

    private static boolean optimizeFunctions(ZChunk chunk) {
        boolean changed = false;
        for (Object c : chunk.constants) {
            if (c instanceof ZFunctionProto && optimize(((ZFunctionProto) c).body) > 0) {
                changed = true;
            }
        }
        return changed;
    }

    // ---------------------------------------------------------------- 趟 2：常量折叠

    private static boolean foldConstants(ZChunk chunk) {
        boolean changed = false;
        List<ZInsn> code = chunk.code;
        int pc = 0;
        while (pc < code.size()) {
            changed |= tryFoldAt(chunk, pc);
            pc++;
        }
        return changed;
    }

    private static boolean tryFoldAt(ZChunk chunk, int pc) {
        List<ZInsn> code = chunk.code;
        ZInsn first = code.get(pc);
        if (!isConstPush(first)) {
            return false;
        }
        if (pc + 1 >= code.size()) {
            return false;
        }
        Set<Integer> targets = jumpTargets(chunk);
        ZInsn second = code.get(pc + 1);
        if (isConstPush(second)) {
            if (pc + 2 >= code.size()) {
                return false;
            }
            ZInsn op = code.get(pc + 2);
            if (targets.contains(pc + 1) || targets.contains(pc + 2)) {
                return false;
            }
            Object folded = foldBinary(constValue(chunk, first), constValue(chunk, second), op.op);
            if (folded == FoldFailure.INSTANCE) {
                return false;
            }
            splice(chunk, pc, 3, List.of(constInsn(chunk, folded, op.line)));
            return true;
        }
        if ((second.op == ZOpcode.NEG || second.op == ZOpcode.NOT) && !targets.contains(pc + 1)) {
            Object folded = foldUnary(constValue(chunk, first), second.op);
            if (folded == FoldFailure.INSTANCE) {
                return false;
            }
            splice(chunk, pc, 2, List.of(constInsn(chunk, folded, second.line)));
            return true;
        }
        return false;
    }

    private static boolean isConstPush(ZInsn insn) {
        return insn.op == ZOpcode.CONST || insn.op == ZOpcode.NULL
                || insn.op == ZOpcode.TRUE || insn.op == ZOpcode.FALSE;
    }

    private static ZInsn constInsn(ZChunk chunk, Object value, int line) {
        if (value == null) {
            return new ZInsn(ZOpcode.NULL, 0, 0, line);
        }
        if (Boolean.TRUE.equals(value)) {
            return new ZInsn(ZOpcode.TRUE, 0, 0, line);
        }
        if (Boolean.FALSE.equals(value)) {
            return new ZInsn(ZOpcode.FALSE, 0, 0, line);
        }
        return new ZInsn(ZOpcode.CONST, chunk.addConst(value), 0, line);
    }

    private static Object constValue(ZChunk chunk, ZInsn insn) {
        switch (insn.op) {
            case NULL:
                return null;
            case TRUE:
                return Boolean.TRUE;
            case FALSE:
                return Boolean.FALSE;
            case CONST:
                return chunk.constants.get(insn.a);
            default:
                throw new IllegalArgumentException("非常量指令: " + insn.op);
        }
    }

    private enum FoldFailure {INSTANCE}

    private static Object foldBinary(Object l, Object r, ZOpcode op) {
        switch (op) {
            case ADD:
                if (l instanceof String && r instanceof String) {
                    return (String) l + (String) r;
                }
                if (l instanceof String || r instanceof String) {
                    return FoldFailure.INSTANCE;
                }
                return foldNumeric(l, r, '+');
            case SUB:
                return foldNumeric(l, r, '-');
            case MUL:
                return foldNumeric(l, r, '*');
            case DIV:
                if (isInt(l) && isInt(r)) {
                    long b = ((Number) r).longValue();
                    return b == 0 ? FoldFailure.INSTANCE : narrow(((Number) l).longValue() / b);
                }
                if (isNum(l) && isNum(r)) {
                    double b = ((Number) r).doubleValue();
                    if (b == 0) {
                        return FoldFailure.INSTANCE;
                    }
                    return ((Number) l).doubleValue() / b;
                }
                return FoldFailure.INSTANCE;
            case MOD:
                if (isInt(l) && isInt(r)) {
                    long b = ((Number) r).longValue();
                    return b == 0 ? FoldFailure.INSTANCE : narrow(((Number) l).longValue() % b);
                }
                if (isNum(l) && isNum(r)) {
                    double b = ((Number) r).doubleValue();
                    return b == 0 ? FoldFailure.INSTANCE : ((Number) l).doubleValue() % b;
                }
                return FoldFailure.INSTANCE;
            case POW:
                if (isInt(l) && isInt(r)) {
                    long e = ((Number) r).longValue();
                    if (e < 0 || e > 62) {
                        return FoldFailure.INSTANCE;
                    }
                    long b = ((Number) l).longValue();
                    long result = 1;
                    for (long n = e; n > 0; n--) {
                        result *= b;
                    }
                    return narrow(result);
                }
                if (isNum(l) && isNum(r)) {
                    return Math.pow(((Number) l).doubleValue(), ((Number) r).doubleValue());
                }
                return FoldFailure.INSTANCE;
            case EQ:
                return valuesEqual(l, r);
            case NEQ:
                return !valuesEqual(l, r);
            case LT:
            case GT:
            case LE:
            case GE:
                return compare(l, r, op);
            default:
                return FoldFailure.INSTANCE;
        }
    }

    private static Object foldNumeric(Object l, Object r, char op) {
        if (!isNum(l) || !isNum(r)) {
            return FoldFailure.INSTANCE;
        }
        if (l instanceof Double || r instanceof Double) {
            double a = ((Number) l).doubleValue();
            double b = ((Number) r).doubleValue();
            switch (op) {
                case '+':
                    return a + b;
                case '-':
                    return a - b;
                default:
                    return a * b;
            }
        }
        long a = ((Number) l).longValue();
        long b = ((Number) r).longValue();
        switch (op) {
            case '+':
                return narrow(a + b);
            case '-':
                return narrow(a - b);
            default:
                return narrow(a * b);
        }
    }

    private static Object compare(Object l, Object r, ZOpcode op) {
        if (isNum(l) && isNum(r)) {
            double a = ((Number) l).doubleValue();
            double b = ((Number) r).doubleValue();
            return switch (op) {
                case LT -> a < b;
                case GT -> a > b;
                case LE -> a <= b;
                default -> a >= b;
            };
        }
        if (l instanceof String && r instanceof String) {
            int cmp = ((String) l).compareTo((String) r);
            return switch (op) {
                case LT -> cmp < 0;
                case GT -> cmp > 0;
                case LE -> cmp <= 0;
                default -> cmp >= 0;
            };
        }
        return FoldFailure.INSTANCE;
    }

    private static Object foldUnary(Object v, ZOpcode op) {
        if (op == ZOpcode.NOT) {
            return !(v != null && !Boolean.FALSE.equals(v));
        }
        if (op == ZOpcode.NEG) {
            if (v instanceof Integer) {
                return -((Integer) v);
            }
            if (v instanceof Long) {
                return -((Long) v);
            }
            if (v instanceof Double) {
                return -((Double) v);
            }
        }
        return FoldFailure.INSTANCE;
    }

    private static boolean isNum(Object v) {
        return v instanceof Integer || v instanceof Long || v instanceof Double;
    }

    private static boolean isInt(Object v) {
        return v instanceof Integer || v instanceof Long;
    }

    private static boolean valuesEqual(Object a, Object b) {
        if (a == null) {
            return b == null;
        }
        if (isNum(a) && isNum(b)) {
            return ((Number) a).doubleValue() == ((Number) b).doubleValue();
        }
        return a.equals(b);
    }

    private static Object narrow(long v) {
        return v >= Integer.MIN_VALUE && v <= Integer.MAX_VALUE ? (Object) (int) v : (Object) v;
    }

    // ---------------------------------------------------------------- 跳转工具

    static boolean isJump(ZOpcode op) {
        switch (op) {
            case JUMP:
            case JUMP_IF_FALSE:
            case JUMP_IF_TRUE:
            case JUMP_IF_NULL:
            case JUMP_IF_NOT_NULL:
            case ITER_NEXT:
                return true;
            default:
                return false;
        }
    }

    static Set<Integer> jumpTargets(ZChunk chunk) {
        Set<Integer> targets = new HashSet<>();
        for (ZInsn insn : chunk.code) {
            if (isJump(insn.op) && insn.a >= 0) {
                targets.add(insn.a);
            }
        }
        // 异常处理器入口是运行时跳转目标：死代码清除与常量折叠不能把它们当作不可达代码删掉
        for (ZChunk.TryHandler handler : chunk.handlers) {
            if (handler.target >= 0) {
                targets.add(handler.target);
            }
        }
        return targets;
    }

    /**
     * 把 [pc, pc+removeLen) 替换为 replacements，并同步重映射所有跳转目标。
     * 被移除窗口内部不应含跳转目标（调用方先检查）；若目标恰好落在窗口首 pc 则保持指向 pc。
     */
    static void splice(ZChunk chunk, int pc, int removeLen, List<ZInsn> replacements) {
        int delta = replacements.size() - removeLen;
        List<ZInsn> next = new ArrayList<>(chunk.code.size() + delta);
        for (int i = 0; i < pc; i++) {
            next.add(remap(chunk.code.get(i), pc, pc + removeLen, delta));
        }
        next.addAll(replacements);
        for (int i = pc + removeLen; i < chunk.code.size(); i++) {
            next.add(remap(chunk.code.get(i), pc, pc + removeLen, delta));
        }
        chunk.code.clear();
        chunk.code.addAll(next);
        for (ZChunk.TryHandler handler : chunk.handlers) {
            handler.start = remapBoundary(handler.start, pc, pc + removeLen, delta);
            handler.end = remapBoundary(handler.end, pc, pc + removeLen, delta);
            handler.target = remapBoundary(handler.target, pc, pc + removeLen, delta);
        }
    }

    private static int remapBoundary(int pc, int from, int end, int delta) {
        if (pc >= from && pc < end) {
            return from;
        }
        return pc >= end ? pc + delta : pc;
    }

    private static ZInsn remap(ZInsn insn, int from, int end, int delta) {
        if (!isJump(insn.op)) {
            return insn;
        }
        int target = insn.a;
        if (target >= from && target < end) {
            target = from;
        } else if (target >= end) {
            target += delta;
        }
        return target == insn.a ? insn : insn.withTarget(target);
    }

    // ---------------------------------------------------------------- 趟 3：分支化简

    private static boolean simplifyBranches(ZChunk chunk) {
        List<ZInsn> code = chunk.code;
        boolean changed = false;
        for (int pc = 0; pc < code.size(); pc++) {
            ZInsn insn = code.get(pc);
            int nextPc = pc + 1;
            if (insn.a == nextPc) {
                switch (insn.op) {
                    case JUMP:
                        // 跳到下一条：直接删除（splice 同步映射后续目标）
                        splice(chunk, pc, 1, List.of());
                        pc--;
                        changed = true;
                        continue;
                    case JUMP_IF_FALSE:
                    case JUMP_IF_TRUE:
                    case JUMP_IF_NULL:
                    case JUMP_IF_NOT_NULL:
                        // 条件跳转到下一条 = 只弹栈
                        code.set(pc, new ZInsn(ZOpcode.POP, 0, 0, insn.line));
                        changed = true;
                        continue;
                    default:
                        break;
                }
            }
            if (insn.op == ZOpcode.JUMP_IF_FALSE) {
                // 假分支下一句是 RETURN → 改造成「真则 RETURN」？不改语义复杂度，跳过
                continue;
            }
        }
        return changed;
    }

    // ---------------------------------------------------------------- 趟 4：跳转线程化

    private static boolean threadJumps(ZChunk chunk) {
        List<ZInsn> code = chunk.code;
        boolean changed = false;
        for (int pc = 0; pc < code.size(); pc++) {
            ZInsn insn = code.get(pc);
            if (!isJump(insn.op) || insn.op == ZOpcode.ITER_NEXT) {
                continue;
            }
            int target = follow(chunk, insn.a);
            if (target != insn.a) {
                code.set(pc, insn.withTarget(target));
                changed = true;
            }
        }
        return changed;
    }

    /** 沿无条件 JUMP 链追到最终落点（带环保护） */
    private static int follow(ZChunk chunk, int target) {
        int cur = target;
        int guard = 0;
        while (cur >= 0 && cur < chunk.code.size() && guard++ < chunk.code.size()) {
            ZInsn at = chunk.code.get(cur);
            if (at.op != ZOpcode.JUMP) {
                break;
            }
            cur = at.a;
        }
        return cur;
    }

    // ---------------------------------------------------------------- 趟 5：不可达代码清除

    private static boolean eliminateDeadCode(ZChunk chunk) {
        List<ZInsn> code = chunk.code;
        Set<Integer> targets = jumpTargets(chunk);
        boolean[] dead = new boolean[code.size()];
        boolean unreachable = false;
        boolean any = false;
        for (int pc = 0; pc < code.size(); pc++) {
            if (targets.contains(pc)) {
                unreachable = false;
            }
            ZInsn insn = code.get(pc);
            if (unreachable) {
                dead[pc] = true;
                any = true;
                continue;
            }
            if (insn.op == ZOpcode.JUMP || insn.op == ZOpcode.RETURN || insn.op == ZOpcode.RETURN_LAST) {
                unreachable = true;
            }
        }
        if (!any) {
            return false;
        }
        // 从后往前逐条删除（保持索引有效，splice 同步映射目标）
        for (int pc = code.size() - 1; pc >= 0; pc--) {
            if (dead[pc]) {
                splice(chunk, pc, 1, List.of());
            }
        }
        return true;
    }

    // ---------------------------------------------------------------- 趟 6：窥孔模式

    private static boolean peephole(ZChunk chunk) {
        List<ZInsn> code = chunk.code;
        boolean changed = false;
        int pc = 0;
        while (pc < code.size()) {
            ZInsn a = code.get(pc);
            if (pc + 1 < code.size()) {
                ZInsn b = code.get(pc + 1);
                // 纯压栈紧跟 POP → 整对删除（压栈无副作用）
                if (isConstPush(a) && b.op == ZOpcode.POP) {
                    splice(chunk, pc, 2, List.of());
                    changed = true;
                    continue;
                }
                // DUP; POP → 删除
                if (a.op == ZOpcode.DUP && b.op == ZOpcode.POP) {
                    splice(chunk, pc, 2, List.of());
                    changed = true;
                    continue;
                }
                // 表达式语句结果直接作为隐式返回：SET_LAST; RETURN_LAST → RETURN
                if (a.op == ZOpcode.SET_LAST && b.op == ZOpcode.RETURN_LAST) {
                    splice(chunk, pc, 2, List.of(new ZInsn(ZOpcode.RETURN, 0, 0, a.line)));
                    changed = true;
                    continue;
                }
                // 自赋值 x = x：LOAD x; STORE x → 删除（两者都只读写同一变量）
                if (a.op == ZOpcode.LOAD && b.op == ZOpcode.STORE && a.a == b.a) {
                    splice(chunk, pc, 2, List.of());
                    changed = true;
                    continue;
                }
            }
            pc++;
        }
        return changed;
    }
}
