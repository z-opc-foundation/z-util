package com.zifang.util.ml.ga;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Individual 默认随机初始化测试。
 */
public class IndividualTest {

    @Test
    void defaultRandomizeFillsBinaryGenesWhenUnset() {
        Individual individual = new Individual(64);
        individual.randomize();
        boolean hasZero = false;
        boolean hasOne = false;
        for (int i = 0; i < individual.length(); i++) {
            Object gene = individual.getGene(i);
            assertNotNull(gene);
            assertTrue(gene instanceof Integer);
            int v = (Integer) gene;
            assertTrue(v == 0 || v == 1);
            hasZero |= v == 0;
            hasOne |= v == 1;
        }
        assertTrue(hasZero && hasOne, "64 个随机二进制基因不应全为同一值");
    }

    @Test
    void defaultRandomizeRespectsExistingGeneTypes() {
        Individual doubles = new Individual(new Object[]{0.0d, 0.0d, 0.0d});
        doubles.randomize();
        for (int i = 0; i < doubles.length(); i++) {
            Object gene = doubles.getGene(i);
            assertTrue(gene instanceof Double);
            double v = (Double) gene;
            assertTrue(v >= 0.0 && v < 1.0);
        }

        Individual bools = new Individual(new Object[]{Boolean.FALSE, Boolean.FALSE});
        bools.randomize();
        for (int i = 0; i < bools.length(); i++) {
            assertTrue(bools.getGene(i) instanceof Boolean);
            assertNotNull(bools.getGene(i));
        }

        Individual empty = new Individual(new Object[0]);
        empty.randomize();
        assertEquals(0, empty.length());
    }
}
