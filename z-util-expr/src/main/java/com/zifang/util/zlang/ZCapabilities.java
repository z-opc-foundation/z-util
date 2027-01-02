package com.zifang.util.zlang;

import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.Set;

/**
 * ZScript 显式能力模型（AI-friendly：效果声明与最小权限）。
 * <p>
 * 脚本可在顶层用 {@code caps [io, clock, host]} 声明允许的效果；
 * 未声明 caps 的脚本不受限（向后兼容）。
 * <ul>
 *   <li>{@code io}：标准输出（内置 print）</li>
 *   <li>{@code clock}：时钟读取（内置 now）</li>
 *   <li>{@code host}：宿主 Java 对象互操作（成员读取 / Java 方法调用）</li>
 * </ul>
 */
public final class ZCapabilities {

    public static final String IO = "io";
    public static final String CLOCK = "clock";
    public static final String HOST = "host";

    /** 合法能力名（有序，用于错误提示） */
    public static final Set<String> KNOWN;

    static {
        Set<String> known = new LinkedHashSet<>();
        known.add(IO);
        known.add(CLOCK);
        known.add(HOST);
        KNOWN = Collections.unmodifiableSet(known);
    }

    private ZCapabilities() {
    }

    /** 内置函数所需能力；null=纯计算无需声明 */
    public static String builtinCapability(String builtinName) {
        if ("print".equals(builtinName)) {
            return IO;
        }
        if ("now".equals(builtinName)) {
            return CLOCK;
        }
        return null;
    }

    /** 能力检查：declared 为 null 表示脚本未声明 caps（不受限） */
    public static void requireAllowed(Set<String> declared, String capability, String what, int line) {
        if (declared == null || capability == null || declared.contains(capability)) {
            return;
        }
        throw ZLangException.of("E_CAP",
                "能力未声明: " + what + " 需要能力 \"" + capability + "\"（在顶层用 caps 声明）", line);
    }
}
