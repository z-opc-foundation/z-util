package com.zifang.util.zlang.bytecode;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * 编译产物：一段执行码 + 常量池 + 名字池。
 * <p>
 * 常量池装字面量、跳转目标与函数原型；名字池装变量名/成员名/函数名，
 * 二者分离便于优化器去重与回读。
 */
public final class ZChunk {

    public final List<ZInsn> code = new ArrayList<>();
    public final List<Object> constants = new ArrayList<>();
    public final List<String> names = new ArrayList<>();
    /** 表达式模式（单表达式求值）：仅此 chunk 启用表达式语义（真除、宽松变量、表达式口径真值/比较/访问） */
    public boolean expressionMode;
    /** 来源脚本名（工程内脚本路径/模块名；单脚本为 null），用于日志、错误、快照与按脚本断点归属 */
    public String sourceName;
    /** 程序级意图声明（intent "..."，null=未声明；仅顶层 chunk 使用） */
    public String intent;
    /** 程序级能力声明（caps [...], null=未声明=不受限；仅顶层 chunk 使用） */
    public java.util.Set<String> capabilities;
    /** 能力声明所在行号（错误定位用，-1=未声明） */
    public int capabilitiesLine = -1;
    /** try/catch/finally 异常处理表：按编译顺序排列（内层在前），异常时取第一条覆盖当前 PC 的处理器 */
    public final List<TryHandler> handlers = new ArrayList<>();
    /** 是否出现显式 export 声明（true 时模块只暴露显式导出；false 沿用顶层绑定自动导出的兼容口径） */
    public boolean explicitExports;
    /** 显式导出声明列表（模块顶层 export 语句的编译产物，由 VM 在模块加载结束时解析） */
    public final List<ZExport> exports = new ArrayList<>();

    /** 显式导出声明：本地导出 / 重导出命名 / 星号重导出 / 命名空间重导出 */
    public static final class ZExport {
        public enum Kind {
            LOCAL, REEXPORT, STAR, NAMESPACE
        }

        public final Kind kind;
        /** 对外的导出名（STAR 为 null） */
        public final String exportName;
        /** 本地绑定名（LOCAL）或来源模块中的导出名（REEXPORT） */
        public final String localName;
        /** 重导出/星号重导出的来源模块名 */
        public final String fromModule;
        public final int line;

        public ZExport(Kind kind, String exportName, String localName, String fromModule, int line) {
            this.kind = kind;
            this.exportName = exportName;
            this.localName = localName;
            this.fromModule = fromModule;
            this.line = line;
        }

        public static ZExport local(String name, int line) {
            return new ZExport(Kind.LOCAL, name, name, null, line);
        }

        public static ZExport localAs(String localName, String exportName, int line) {
            return new ZExport(Kind.LOCAL, exportName, localName, null, line);
        }

        public static ZExport reexport(String fromModule, String localName, String exportName, int line) {
            return new ZExport(Kind.REEXPORT, exportName, localName, fromModule, line);
        }

        public static ZExport star(String fromModule, int line) {
            return new ZExport(Kind.STAR, null, null, fromModule, line);
        }

        public static ZExport namespace(String exportName, String fromModule, int line) {
            return new ZExport(Kind.NAMESPACE, exportName, null, fromModule, line);
        }
    }

    /** 异常处理器表项：PC ∈ [start, end) 抛异常时清栈到 stackDepth 并把异常对象压栈后跳到 target */
    public static final class TryHandler {
        public int start;
        public int end;
        public int target;
        public int stackDepth;

        public TryHandler(int start, int end, int target, int stackDepth) {
            this.start = start;
            this.end = end;
            this.target = target;
            this.stackDepth = stackDepth;
        }
    }

    public int emit(ZOpcode op, int a, int b, int line) {
        code.add(new ZInsn(op, a, b, line));
        return code.size() - 1;
    }

    public int emit(ZOpcode op, int a, int line) {
        return emit(op, a, 0, line);
    }

    public int emit(ZOpcode op, int line) {
        return emit(op, 0, 0, line);
    }

    public int pc() {
        return code.size();
    }

    public int addConst(Object value) {
        for (int i = 0; i < constants.size(); i++) {
            Object existing = constants.get(i);
            if (existing == null ? value == null : existing.equals(value)) {
                return i;
            }
        }
        constants.add(value);
        return constants.size() - 1;
    }

    public int addName(String name) {
        int idx = names.indexOf(name);
        if (idx >= 0) {
            return idx;
        }
        names.add(name);
        return names.size() - 1;
    }

    public int constIndex(Object value) {
        return addConst(value);
    }

    public int nameIndex(String name) {
        return addName(name);
    }

    public List<ZInsn> insns() {
        return Collections.unmodifiableList(code);
    }

    /** 导出当前指令流的扁平码表（opcode 编号 + a + b + line），用于字节码检查与持久化 */
    public ZCodeTable codeTable() {
        return ZCodeTable.of(this);
    }

    public String disassemble() {
        StringBuilder sb = new StringBuilder();
        for (int pc = 0; pc < code.size(); pc++) {
            ZInsn insn = code.get(pc);
            sb.append(String.format("%4d  %-18s", pc, insn.op.name()));
            switch (insn.op) {
                case JUMP:
                case JUMP_IF_FALSE:
                case JUMP_IF_TRUE:
                case JUMP_IF_NULL:
                case JUMP_IF_NOT_NULL:
                case ITER_NEXT:
                    sb.append(" -> ").append(insn.a);
                    break;
                case CONST: {
                    Object c = insn.a < constants.size() ? constants.get(insn.a) : "<bad>";
                    sb.append(' ').append(insn.a).append(" (").append(describeConst(c)).append(')');
                    break;
                }
                case LOAD:
                case STORE:
                case DEFINE:
                case MEMBER_GET:
                case MEMBER_GET_SAFE:
                case MEMBER_SET: {
                    String n = insn.a < names.size() ? names.get(insn.a) : "<bad>";
                    sb.append(' ').append(insn.a).append(" (").append(n).append(')');
                    break;
                }
                case CALL:
                    sb.append(" argc=").append(insn.b);
                    break;
                case CALL_NAMED:
                case CALL_MEMBER: {
                    String n = insn.a < names.size() ? names.get(insn.a) : "<bad>";
                    sb.append(' ').append(n).append(" argc=").append(insn.b);
                    break;
                }
                case IMPORT: {
                    Object mod = insn.a < constants.size() ? constants.get(insn.a) : "<bad>";
                    String alias = insn.b < names.size() ? names.get(insn.b) : "<bad>";
                    sb.append(' ').append(mod).append(" as ").append(alias);
                    break;
                }
                case IMPORT_NAMED: {
                    Object mod = insn.a < constants.size() ? constants.get(insn.a) : "<bad>";
                    Object spec = insn.b < constants.size() ? constants.get(insn.b) : "<bad>";
                    sb.append(' ').append(mod).append(' ').append(spec);
                    break;
                }
                case MAKE_LIST:
                case MAKE_MAP:
                    sb.append(" n=").append(insn.a);
                    break;
                case MAKE_CLOSURE: {
                    Object c = insn.a < constants.size() ? constants.get(insn.a) : "<bad>";
                    sb.append(' ').append(insn.a).append(" (").append(describeConst(c)).append(')');
                    break;
                }
                case ASSERT:
                    sb.append(' ').append(insn.a == 1 ? "require" : insn.a == 2 ? "ensure" : "check");
                    break;
                default:
                    if (insn.a != 0 || insn.b != 0) {
                        sb.append(' ').append(insn.a).append(',').append(insn.b);
                    }
                    break;
            }
            if (insn.line >= 0) {
                sb.append("  ;@").append(insn.line);
            }
            sb.append('\n');
        }
        return sb.toString();
    }

    private static String describeConst(Object c) {
        if (c == null) {
            return "null";
        }
        if (c instanceof String) {
            return "\"" + c + "\"";
        }
        if (c instanceof Integer || c instanceof Long || c instanceof Double || c instanceof Boolean) {
            return String.valueOf(c);
        }
        return String.valueOf(c);
    }
}
