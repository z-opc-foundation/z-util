package com.zifang.util.expression.instruction;

import java.util.Collections;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/**
 * 指令注册器
 * 负责将操作码与对应的处理方法进行关联注册
 *
 * @author zifang
 * @version 1.0
 */
public class InstructionRegister {

    /** 指令处理器契约 */
    @FunctionalInterface
    public interface InstructionHandler {
        Object execute(OperatorStack stack, Object[] params);
    }

    private static final Map<String, Object> HANDLERS = new ConcurrentHashMap<>();

    /**
     * 注册一个操作码与对应的处理引用
     *
     * @param opCode 操作码，标识指令类型
     * @param ref    处理方法的引用，用于执行对应的操作
     */
    public static void register(String opCode, Object ref) {
        if (opCode == null || opCode.trim().isEmpty()) {
            throw new IllegalArgumentException("opCode 不能为空");
        }
        if (ref == null) {
            throw new IllegalArgumentException("指令处理器不能为 null: " + opCode);
        }
        HANDLERS.put(opCode, ref);
    }

    /**
     * 取指定操作码的处理器，不存在返回 null
     */
    public static Object lookup(String opCode) {
        return opCode == null ? null : HANDLERS.get(opCode);
    }

    /**
     * 是否已注册指定操作码
     */
    public static boolean contains(String opCode) {
        return opCode != null && HANDLERS.containsKey(opCode);
    }

    /**
     * 已注册操作码快照
     */
    public static Set<String> registeredCodes() {
        return Collections.unmodifiableSet(Set.copyOf(HANDLERS.keySet()));
    }

    /**
     * 注销指定操作码
     */
    public static boolean unregister(String opCode) {
        return opCode != null && HANDLERS.remove(opCode) != null;
    }

    /**
     * 清空注册表
     */
    public static void clear() {
        HANDLERS.clear();
    }
}
