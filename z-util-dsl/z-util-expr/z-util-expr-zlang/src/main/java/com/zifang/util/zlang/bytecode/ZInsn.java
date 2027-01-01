package com.zifang.util.zlang.bytecode;

/**
 * 单条执行码：操作码 + 至多两个整数操作数 + 源码行号。
 * <p>
 * 操作数含义随 {@link ZOpcode} 而定：
 * 常量池下标（CONST/LOAD/STORE/DEFINE/MEMBER_*）、跳转目标 PC（JUMP*）、
 * 计数（MAKE_* 的 a）、参数个数（CALL* 的 b）。
 */
public final class ZInsn {

    public final ZOpcode op;
    public final int a;
    public final int b;
    public final int line;

    public ZInsn(ZOpcode op, int a, int b, int line) {
        this.op = op;
        this.a = a;
        this.b = b;
        this.line = line;
    }

    public ZInsn(ZOpcode op) {
        this(op, 0, 0, -1);
    }

    public ZInsn withTarget(int target) {
        return new ZInsn(op, target, b, line);
    }

    @Override
    public String toString() {
        StringBuilder sb = new StringBuilder(op.name());
        switch (op) {
            case JUMP:
            case JUMP_IF_FALSE:
            case JUMP_IF_TRUE:
            case JUMP_IF_NULL:
            case JUMP_IF_NOT_NULL:
            case ITER_NEXT:
                sb.append(' ').append(a);
                break;
            case CONST:
            case LOAD:
            case STORE:
            case DEFINE:
            case MEMBER_GET:
            case MEMBER_GET_SAFE:
            case MEMBER_SET:
            case MAKE_LIST:
            case MAKE_MAP:
            case MAKE_CLOSURE:
                sb.append(' ').append(a);
                break;
            case CALL:
                sb.append(' ').append(b);
                break;
            case CALL_NAMED:
            case CALL_MEMBER:
            case IMPORT:
                sb.append(' ').append(a).append(',').append(b);
                break;
            case ASSERT:
                sb.append(' ').append(a == 1 ? "require" : a == 2 ? "ensure" : "check");
                break;
            case THROW:
                break;
            default:
                break;
        }
        if (line >= 0) {
            sb.append(" ;@").append(line);
        }
        return sb.toString();
    }
}
