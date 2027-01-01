package com.zifang.util.expression.instruction;

import java.lang.reflect.Method;
import java.util.HashMap;
import java.util.Map;

/**
 * 指令定义类
 * 通过注解方式定义所有可用的指令，并提供指令注册初始化功能
 *
 * @author zifang
 * @version 1.0
 */
public class InstructionDefine {

    /**
     * 指令码到处理方法的映射表（静态初始化后只读发布，避免并发 clear+fill 竞争）
     */
    public static final Map<String, Method> instructionMap = buildInstructionMap();

    /**
     * 示例指令：idda
     */
    @CommandAnnotation("idda")
    public static void idda() {

    }

    private static Map<String, Method> buildInstructionMap() {
        Map<String, Method> map = new HashMap<>();
        for (Method method : InstructionDefine.class.getMethods()) {
            CommandAnnotation annotation = method.getAnnotation(CommandAnnotation.class);
            if (annotation != null) {
                map.put(annotation.value(), method);
            }
        }
        return java.util.Collections.unmodifiableMap(map);
    }

    /**
     * 初始化指令注册表
     * 扫描所有带有{@link CommandAnnotation}注解的方法，并注册到指令映射表中。
     * 映射表由静态初始化一次性构造并只读发布，重复调用无副作用且并发安全。
     */
    public static void init() {
        // 指令映射已在类初始化时构建完成，无需清空重填
    }
}
