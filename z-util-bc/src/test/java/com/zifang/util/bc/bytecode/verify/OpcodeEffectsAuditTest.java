package com.zifang.util.bc.bytecode.verify;

import com.zifang.util.bc.bytecode.model.instruction.Opcodes;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * P1-4 回归：dup 家族四种栈型与 aaload 组件类型传播。
 */
public class OpcodeEffectsAuditTest {

    private static final VerificationType I1 = VerificationType.integer();
    private static final VerificationType I2 = VerificationType.floatType();
    private static final VerificationType O1 = VerificationType.object(101);
    private static final VerificationType O2 = VerificationType.object(102);
    private static final VerificationType L = VerificationType.longType();
    private static final VerificationType D = VerificationType.doubleType();

    private static final class FakeOps implements OpcodeEffects.StackOps {
        final List<VerificationType> stack = new ArrayList<>();
        VerificationType aaloadArray;
        VerificationType aaloadComponent = VerificationType.object(999);

        FakeOps(VerificationType... init) {
            Collections.addAll(stack, init);
        }

        List<VerificationType> result() {
            return stack;
        }

        @Override
        public void push(VerificationType type) {
            stack.add(type);
        }

        @Override
        public VerificationType pop(int pc) {
            return stack.remove(stack.size() - 1);
        }

        @Override
        public VerificationType popCat1(int pc) {
            VerificationType t = pop(pc);
            if (t.isWide()) {
                throw new AssertionError("期望 cat1: " + t);
            }
            return t;
        }

        @Override
        public void popSlots(int slots, int pc) {
            int width = 0;
            while (width < slots) {
                width += pop(pc).slotSize();
            }
        }

        @Override
        public List<VerificationType> popValues(int slots, int pc) {
            List<VerificationType> reversed = new ArrayList<>();
            int width = 0;
            while (width < slots) {
                reversed.add(pop(pc));
                width += reversed.get(reversed.size() - 1).slotSize();
            }
            Collections.reverse(reversed);
            return reversed;
        }

        @Override
        public boolean topIsWide() {
            return !stack.isEmpty() && stack.get(stack.size() - 1).isWide();
        }

        @Override
        public boolean secondIsWide() {
            return stack.size() >= 2 && stack.get(stack.size() - 2).isWide();
        }

        @Override
        public int stackDepth() {
            return stack.size();
        }

        @Override
        public VerificationType loadLocal(int slot, int pc) {
            throw new UnsupportedOperationException();
        }

        @Override
        public void storeLocal(int slot, VerificationType type) {
            throw new UnsupportedOperationException();
        }

        @Override
        public VerificationType typeOf(String descriptor) {
            return VerificationType.object(1000);
        }

        @Override
        public void pushArrayComponent(VerificationType array, int pc) {
            this.aaloadArray = array;
            push(aaloadComponent);
        }

        @Override
        public VerificationType constantType(int cpIndex, int pc) {
            throw new UnsupportedOperationException();
        }

        @Override
        public VerificationType arrayType(int atype) {
            throw new UnsupportedOperationException();
        }

        @Override
        public void pushArrayType(int componentClassIndex, int pc) {
            throw new UnsupportedOperationException();
        }

        @Override
        public void pushFieldType(int cpIndex, int pc) {
            throw new UnsupportedOperationException();
        }

        @Override
        public void popFieldType(int cpIndex, int pc) {
            throw new UnsupportedOperationException();
        }

        @Override
        public void invoke(int opcode, int cpIndex, int pc) {
            throw new UnsupportedOperationException();
        }
    }

    private static List<VerificationType> apply(int opcode, VerificationType... init) {
        FakeOps ops = new FakeOps(init);
        OpcodeEffects.apply(opcode, null, 0, ops);
        return ops.result();
    }

    @Test
    public void dupX2BothForms() {
        assertEquals(Arrays.asList(O1, I1, I2, O1),
                apply(Opcodes.DUP_X2, I1, I2, O1));
        assertEquals(Arrays.asList(I1, L, I1),
                apply(Opcodes.DUP_X2, L, I1));
    }

    @Test
    public void dup2X1BothForms() {
        assertEquals(Arrays.asList(I2, O1, I1, I2, O1),
                apply(Opcodes.DUP2_X1, I1, I2, O1));
        assertEquals(Arrays.asList(L, I1, L),
                apply(Opcodes.DUP2_X1, I1, L));
    }

    @Test
    public void dup2X2AllFourForms() {
        assertEquals(Arrays.asList(O1, O2, I1, I2, O1, O2),
                apply(Opcodes.DUP2_X2, I1, I2, O1, O2));
        assertEquals(Arrays.asList(I1, I2, L, I1, I2),
                apply(Opcodes.DUP2_X2, L, I1, I2));
        assertEquals(Arrays.asList(L, I1, I2, L),
                apply(Opcodes.DUP2_X2, I1, I2, L));
        assertEquals(Arrays.asList(D, L, D),
                apply(Opcodes.DUP2_X2, L, D));
    }

    @Test
    public void aaloadPushesResolvedComponentInsteadOfTop() {
        FakeOps ops = new FakeOps(VerificationType.object(50), VerificationType.integer());
        OpcodeEffects.apply(Opcodes.AALOAD, null, 0, ops);
        assertEquals(VerificationType.object(50), ops.aaloadArray);
        assertEquals(Collections.singletonList(VerificationType.object(999)), ops.result());
    }
}
