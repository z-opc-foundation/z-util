package com.zifang.util.expression.instruction;

import com.zifang.util.expression.define.ExpressionEngine;

import java.util.List;

/**
 * 基于指令流的表达式引擎实现。
 */
public class InstructionExpressionEngine implements ExpressionEngine {

    private final InstructionExecutor executor = new InstructionExecutor();

    public InstructionExpressionEngine() {
        executor.loadInstructionSet();
    }

    @Override
    public Object evaluate(String expression) {
        List<Instruction> instructions = CommandParser.parser(expression);
        if (instructions == null) {
            throw new IllegalArgumentException("表达式解析失败: " + expression);
        }
        return executor.execute(new OperatorStack(), instructions);
    }

    @Override
    public boolean validate(String expression) {
        List<Instruction> instructions = CommandParser.parser(expression);
        return instructions != null;
    }

    public void setVariable(String name, Object value) {
        executor.setVariable(name, value);
    }

    public Object getVariable(String name) {
        return executor.getVariable(name);
    }

    public InstructionExecutor getExecutor() {
        return executor;
    }
}
