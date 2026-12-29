package com.zifang.util.zlang.ast;

import com.zifang.util.zlang.token.ZTokenType;
import com.zifang.util.zlang.token.ZToken;

import java.util.List;

/**
 * ZScript AST：语句与表达式节点
 * <p>
 * 用接口 + 嵌套静态类组织，解释器以 instanceof 分派（脚本语言规模下
 * visitor 抽象收益为负）。
 */
public final class ZAst {

    private ZAst() {
    }

    // ---------------------------------------------------------------- 语句

    /** 表达式语句 */
    public static final class ExprStmt implements ZStmt {
        public final ZExpr expr;

        public ExprStmt(ZExpr expr) {
            this.expr = expr;
        }
    }

    /** 独立块（块级作用域） */
    public static final class Block implements ZStmt {
        public final List<ZStmt> statements;

        public Block(List<ZStmt> statements) {
            this.statements = statements;
        }
    }

    /** 赋值：target 为 Ident/Index/Member 三种 LValue */
    public static final class Assign implements ZStmt {
        public final ZExpr target;
        public final ZExpr value;
        public final int line;

        public Assign(ZExpr target, ZExpr value, int line) {
            this.target = target;
            this.value = value;
            this.line = line;
        }
    }

    public static final class If implements ZStmt {
        public final ZExpr condition;
        public final List<ZStmt> thenBranch;
        /** elif 链：条件与块交替；为空表示无 */
        public final List<ZExpr> elifConditions;
        public final List<List<ZStmt>> elifBranches;
        public final List<ZStmt> elseBranch;

        public If(ZExpr condition, List<ZStmt> thenBranch, List<ZExpr> elifConditions,
                  List<List<ZStmt>> elifBranches, List<ZStmt> elseBranch) {
            this.condition = condition;
            this.thenBranch = thenBranch;
            this.elifConditions = elifConditions;
            this.elifBranches = elifBranches;
            this.elseBranch = elseBranch;
        }
    }

    public static final class While implements ZStmt {
        public final ZExpr condition;
        public final List<ZStmt> body;

        public While(ZExpr condition, List<ZStmt> body) {
            this.condition = condition;
            this.body = body;
        }
    }

    public static final class ForIn implements ZStmt {
        public final String varName;
        public final ZExpr iterable;
        public final List<ZStmt> body;
        public final int line;

        public ForIn(String varName, ZExpr iterable, List<ZStmt> body, int line) {
            this.varName = varName;
            this.iterable = iterable;
            this.body = body;
            this.line = line;
        }
    }

    /** 具名函数定义（语句级） */
    public static final class FnDecl implements ZStmt {
        public final String name;
        public final List<String> params;
        public final List<ZStmt> body;
        public final int line;

        public FnDecl(String name, List<String> params, List<ZStmt> body, int line) {
            this.name = name;
            this.params = params;
            this.body = body;
            this.line = line;
        }
    }

    /** return [expr] */
    public static final class Return implements ZStmt {
        public final ZExpr value;

        public Return(ZExpr value) {
            this.value = value;
        }
    }

    public enum LoopSignal {BREAK, CONTINUE}

    public static final class BreakOrContinue implements ZStmt {
        public final LoopSignal signal;

        public BreakOrContinue(LoopSignal signal) {
            this.signal = signal;
        }
    }

    // ---------------------------------------------------------------- 表达式

    public static final class Literal implements ZExpr {
        public final Object value;

        public Literal(Object value) {
            this.value = value;
        }
    }

    /** 花括号插值字符串：parts 元素为 String 字面段或 ZExpr */
    public static final class InterpString implements ZExpr {
        public final List<Object> parts;
        public final int line;

        public InterpString(List<Object> parts, int line) {
            this.parts = parts;
            this.line = line;
        }
    }

    public static final class Ident implements ZExpr {
        public final String name;
        public final int line;

        public Ident(String name, int line) {
            this.name = name;
            this.line = line;
        }
    }

    public static final class Binary implements ZExpr {
        public final ZTokenType op;
        public final ZExpr left;
        public final ZExpr right;
        public final int line;

        public Binary(ZTokenType op, ZExpr left, ZExpr right, int line) {
            this.op = op;
            this.left = left;
            this.right = right;
            this.line = line;
        }
    }

    public static final class Unary implements ZExpr {
        public final ZTokenType op;
        public final ZExpr operand;
        public final int line;

        public Unary(ZTokenType op, ZExpr operand, int line) {
            this.op = op;
            this.operand = operand;
            this.line = line;
        }
    }

    public static final class Ternary implements ZExpr {
        public final ZExpr condition;
        public final ZExpr thenExpr;
        public final ZExpr elseExpr;

        public Ternary(ZExpr condition, ZExpr thenExpr, ZExpr elseExpr) {
            this.condition = condition;
            this.thenExpr = thenExpr;
            this.elseExpr = elseExpr;
        }
    }

    public static final class Index implements ZExpr {
        public final ZExpr target;
        public final ZExpr index;
        public final int line;

        public Index(ZExpr target, ZExpr index, int line) {
            this.target = target;
            this.index = index;
            this.line = line;
        }
    }

    public static final class Member implements ZExpr {
        public final ZExpr target;
        public final String name;
        public final int line;

        public Member(ZExpr target, String name, int line) {
            this.target = target;
            this.name = name;
            this.line = line;
        }
    }

    /** 安全导航 a?.b：target 为 null 时整体取 null，否则同 {@link Member} */
    public static final class SafeMember implements ZExpr {
        public final ZExpr target;
        public final String name;
        public final int line;

        public SafeMember(ZExpr target, String name, int line) {
            this.target = target;
            this.name = name;
            this.line = line;
        }
    }

    public static final class Call implements ZExpr {
        /** callee 为 Ident（具名/内置）或 Member（对象方法）或任意表达式（fn 值） */
        public final ZExpr callee;
        public final List<ZExpr> args;
        public final int line;

        public Call(ZExpr callee, List<ZExpr> args, int line) {
            this.callee = callee;
            this.args = args;
            this.line = line;
        }
    }

    /** 列表字面量 */
    public static final class ListLit implements ZExpr {
        public final List<ZExpr> items;

        public ListLit(List<ZExpr> items) {
            this.items = items;
        }
    }

    /** 映射字面量：键支持 Ident/字符串/表达式 */
    public static final class MapLit implements ZExpr {
        public final List<ZExpr> keys;
        public final List<ZExpr> values;
        public final int line;

        public MapLit(List<ZExpr> keys, List<ZExpr> values, int line) {
            this.keys = keys;
            this.values = values;
            this.line = line;
        }
    }

    /** a..b 区间 */
    public static final class RangeLit implements ZExpr {
        public final ZExpr from;
        public final ZExpr to;

        public RangeLit(ZExpr from, ZExpr to) {
            this.from = from;
            this.to = to;
        }
    }

    /** 匿名函数（一等值） */
    public static final class FnExpr implements ZExpr {
        public final List<String> params;
        public final List<ZStmt> body;

        public FnExpr(List<String> params, List<ZStmt> body) {
            this.params = params;
            this.body = body;
        }
    }
}
