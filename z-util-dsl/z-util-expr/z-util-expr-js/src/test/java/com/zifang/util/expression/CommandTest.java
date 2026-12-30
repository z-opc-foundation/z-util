package com.zifang.util.expression;

import com.zifang.util.expression.instruction.CommandParser;
import com.zifang.util.expression.instruction.Instruction;
import com.zifang.util.expression.instruction.InstructionExecutor;
import com.zifang.util.expression.instruction.InstructionExpressionEngine;
import com.zifang.util.expression.instruction.InstructionRegister;
import com.zifang.util.expression.instruction.OperatorStack;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

public class CommandTest {

    @Test
    public void test001() {
        OperatorStack stack = new OperatorStack();
        List<Instruction> commandList = new ArrayList<>();

        InstructionExecutor instructionExecutor = new InstructionExecutor();
        assertNotNull(stack);
        assertNotNull(commandList);
        assertTrue(commandList.isEmpty());
        assertDoesNotThrow(instructionExecutor::loadInstructionSet);
        List<Instruction> instructions = CommandParser.parser("2+3*5");
        assertNotNull(instructions);
        assertEquals(17, instructionExecutor.execute(stack, instructions));
    }

    @Test
    public void parsesArithmeticWithPrecedence() {
        List<Instruction> instructions = CommandParser.parser("2+3*5");
        assertNotNull(instructions);
        assertTrue(instructions.size() >= 4);
        Object result = new InstructionExecutor().execute(new OperatorStack(), instructions);
        assertEquals(17, result);
    }

    @Test
    public void executesUnaryComparisonBooleanAndStrings() {
        InstructionExpressionEngine engine = new InstructionExpressionEngine();
        assertEquals(-3, engine.evaluate("-5 + 2"));
        assertEquals(Boolean.TRUE, engine.evaluate("2 < 3"));
        assertEquals(Boolean.TRUE, engine.evaluate("2 < 3 && 4 >= 4"));
        assertEquals(Boolean.FALSE, engine.evaluate("!(2 == 2)"));
        assertEquals("ab", engine.evaluate("\"a\" + \"b\""));
        assertEquals(3, engine.evaluate("max(1, 3)"));
        assertEquals(4.0, engine.evaluate("sqrt(16)"));
        assertEquals(5, engine.evaluate("length(\"hello\")"));
    }

    @Test
    public void supportsVariablesAndStatements() {
        InstructionExpressionEngine engine = new InstructionExpressionEngine();
        assertEquals(2, engine.evaluate("let a = 2;"));
        assertEquals(6, engine.evaluate("a * 3"));
        assertEquals(9, engine.evaluate("b = a + 7; b"));
        assertEquals(9, engine.getVariable("b"));
    }

    @Test
    public void invalidExpressionReturnsNullAndEngineRejects() {
        assertNull(CommandParser.parser("2 + (3 *"));
        assertNull(CommandParser.parser("1 $ 2"));
        InstructionExpressionEngine engine = new InstructionExpressionEngine();
        assertFalse(engine.validate("2 +"));
        assertTrue(engine.validate("2 + 3"));
        assertThrows(IllegalArgumentException.class, () -> engine.evaluate("2 +"));
    }

    @Test
    public void registerLookupAndUnregisterWork() {
        InstructionRegister.register("CUSTOM_NOOP",
                (InstructionRegister.InstructionHandler) (stack, p) -> "ok");
        assertTrue(InstructionRegister.contains("CUSTOM_NOOP"));
        assertNotNull(InstructionRegister.lookup("CUSTOM_NOOP"));
        assertTrue(InstructionRegister.unregister("CUSTOM_NOOP"));
        assertFalse(InstructionRegister.contains("CUSTOM_NOOP"));
    }
}
