package com.zifang.util.zlang.bytecode;

/**
 * ZScript 最小指令集（完全枚举）：栈式虚拟机执行码。
 * <p>
 * 编码约定：每条指令为 {@code (opcode, a, b, line)}。
 * <ul>
 *   <li>{@code a}：常量池下标（CONST/LOAD/STORE/DEFINE/MEMBER_*...），或跳转目标 PC（JUMP*），或计数（MAKE_LIST/MAKE_MAP）</li>
 *   <li>{@code b}：附加操作数：调用参数个数（CALL*）</li>
 *   <li>{@code line}：源码行号，仅用于运行时错误定位</li>
 * </ul>
 * 除跳转外指令顺序执行，操作数栈是唯一的数据通道。
 */
public enum ZOpcode {
    // ---------- 栈与常量 ----------
    /** 压入常量池中的值（a=常量下标） */
    CONST,
    /** 压入 null */
    NULL,
    /** 压入 true */
    TRUE,
    /** 压入 false */
    FALSE,
    /** 弹出栈顶 */
    POP,
    /** 复制栈顶 */
    DUP,
    /** 复制栈顶两个值（栈 ... x y → ... x y x y） */
    DUP2,

    // ---------- 变量 ----------
    /** 读取变量（a=名字池下标） */
    LOAD,
    /** 首次赋值即声明；词法链上已存在则覆盖（a=名字池下标） */
    STORE,
    /** 在当前作用域定义/覆盖（a=名字池下标） */
    DEFINE,

    // ---------- 容器与成员 ----------
    /** 取值 target[key]：栈 [target, key] → [value] */
    INDEX_GET,
    /** 索引赋值 target[key] = value：栈 [target, key, value] → [] */
    INDEX_SET,
    /** 成员读取 target.name（a=名字池下标）：栈 [target] → [value] */
    MEMBER_GET,
    /** 安全成员读取：target 为 null 时返回 null（a=名字池下标） */
    MEMBER_GET_SAFE,
    /** Map 成员赋值 target.name = value（a=名字池下标）：栈 [target, value] → [] */
    MEMBER_SET,

    // ---------- 调用 ----------
    /** 调用函数值：栈 [callee, arg1..argN] → [result]（b=参数个数） */
    CALL,
    /** 具名调用：先查变量再回退内置白名单（a=名字池下标, b=参数个数）；栈 [arg1..argN] → [result] */
    CALL_NAMED,
    /** 成员方法调用：内置类型方法式优先，否则 Java 反射（a=名字池下标, b=参数个数）；栈 [receiver, arg1..argN] → [result] */
    CALL_MEMBER,

    // ---------- 运算符 ----------
    /** 加法（数值/字符串拼接/列表拼接） */
    ADD,
    /** 减法 */
    SUB,
    /** 乘法 */
    MUL,
    /** 除法（整数除零报错、浮点除零 NaN） */
    DIV,
    /** 取模 */
    MOD,
    /** 幂运算 */
    POW,
    /** 取负 */
    NEG,
    /** 逻辑非（真值取反） */
    NOT,
    /** 相等 */
    EQ,
    /** 不等 */
    NEQ,
    /** 小于 */
    LT,
    /** 大于 */
    GT,
    /** 小于等于 */
    LE,
    /** 大于等于 */
    GE,
    /** 成员判定 value in container：栈 [value, container] → [bool] */
    IN,

    // ---------- 集合构造与迭代 ----------
    /** 构造 list（a=元素个数） */
    MAKE_LIST,
    /** 构造 map（a=条目数，栈上为 key,value 交替共 2*a 个） */
    MAKE_MAP,
    /** 构造区间：栈 [from, to] → [ZRange] */
    MAKE_RANGE,
    /** 包装可迭代对象：栈 [iterable] → [iterator]；不可迭代时抛「类型 X 不可迭代」 */
    ITER_NEW,
    /** 取下一元素：无元素时弹出迭代器并跳到 a=目标 PC；否则压入元素 */
    ITER_NEXT,

    // ---------- 控制流 ----------
    /** 无条件跳转（a=目标 PC） */
    JUMP,
    /** 弹出条件，为假时跳转（a=目标 PC） */
    JUMP_IF_FALSE,
    /** 弹出条件，为真时跳转（a=目标 PC） */
    JUMP_IF_TRUE,
    /** 契约/断言校验：栈 [cond, msg] → []；a=种类（0=check 1=require 2=ensure），失败抛 ZLangException */
    ASSERT,
    /** 弹出条件，为 null 时跳转（a=目标 PC） */
    JUMP_IF_NULL,
    /** 弹出条件，不为 null 时跳转（a=目标 PC） */
    JUMP_IF_NOT_NULL,
    /** 抛出异常：栈 [value] → []；字符串为消息，Map 可携带 code/message/line；非可捕获码（E_LIMIT/E_DEBUG_ABORT）例外 */
    THROW,
    /** 导入模块：a=常量池中模块名下标，b=名字池中绑定名下标；执行模块后把其顶层导出绑成对象 */
    IMPORT,

    // ---------- 函数与返回 ----------
    /** 创建闭包（a=常量池中 ZFunctionProto 的下标） */
    MAKE_CLOSURE,
    /** 返回：弹出栈顶作为当前帧返回值 */
    RETURN,
    /** 弹出栈顶写入当前帧 lastValue（表达式语句） */
    SET_LAST,
    /** 返回当前帧 lastValue（隐式返回/程序结束） */
    RETURN_LAST,
    /** 具名导入：a=常量池中模块名下标，b=常量池中绑定表下标（[importedName, localName] 列表）；解析模块导出并按名绑定 */
    IMPORT_NAMED;

    /** 码表编号：按枚举声明顺序从 0 连续编号，供 ZCodeTable 整型/字节编码使用 */
    public int code() {
        return ordinal();
    }

    /** 按码表编号还原操作码；越界抛 IllegalArgumentException */
    public static ZOpcode of(int code) {
        ZOpcode[] all = values();
        if (code < 0 || code >= all.length) {
            throw new IllegalArgumentException("非法 ZOpcode 码表编号: " + code);
        }
        return all[code];
    }
}
