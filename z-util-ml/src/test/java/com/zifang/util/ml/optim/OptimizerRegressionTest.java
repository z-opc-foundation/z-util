package com.zifang.util.ml.optim;

import com.zifang.util.math.array.DType;
import com.zifang.util.math.array.NdArray;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Regression tests for optimizer update formulas and in-place parameter mutation.
 */
class OptimizerRegressionTest {

    private static double get(NdArray a, int i) {
        return ((Number) com.zifang.util.math.array.Array.get(a.getData(), i)).doubleValue();
    }

    @Test
    void testRMSpropInPlaceMixedDtypeAndFormula() {
        NdArray param = NdArray.array(new float[]{1.0f}, DType.FLOAT32);
        Object originalDataRef = param.getData();
        RMSprop opt = new RMSprop(0.1, 0.9, 1e-8, 0.0, false);
        opt.addParameter("w", param);
        opt.setGradient("w", NdArray.array(new double[]{2.0}, DType.FLOAT64));

        opt.step();

        assertSame(originalDataRef, param.getData());
        double expected = 1.0 - 0.1 * 2.0 / (Math.sqrt(0.1 * 4.0) + 1e-8);
        assertEquals(expected, get(param, 0), 2e-4);
    }

    @Test
    void testAdagradInitialAccumulatorAndInPlaceMutation() {
        NdArray param = NdArray.array(new float[]{1.0f}, DType.FLOAT32);
        Object originalDataRef = param.getData();
        Adagrad opt = new Adagrad(0.1, 0.0, 0.0);
        opt.setInitialAccumulatorValue(1.0);
        opt.addParameter("w", param);
        // Float64 gradient against Float32 parameter used to throw dtype mismatch
        opt.setGradient("w", NdArray.array(new double[]{2.0}, DType.FLOAT64));

        opt.step();

        assertSame(originalDataRef, param.getData());
        double expected = 1.0 - 0.1 * 2.0 / Math.sqrt(1.0 + 4.0);
        assertEquals(expected, get(param, 0), 2e-4);
    }

    @Test
    void testAdamFirstStepBiasCorrectionAndAdamWDecay() {
        NdArray p = NdArray.array(new double[]{1.0}, DType.FLOAT64);
        Adam adam = new Adam(0.1);
        adam.addParameter("w", p);
        adam.setGradient("w", NdArray.array(new double[]{1.0}, DType.FLOAT64));
        adam.step();
        // First Adam step with g=1 is ~lr, not lr*sqrt(bc2)/bc1 * corrected ~ 0.316*lr
        assertEquals(0.9, get(p, 0), 1e-4);

        NdArray pw = NdArray.array(new double[]{1.0}, DType.FLOAT64);
        Adam adamw = Adam.AdamW(0.1);
        adamw.setWeightDecay(0.5);
        adamw.addParameter("w", pw);
        adamw.setGradient("w", NdArray.array(new double[]{0.0}, DType.FLOAT64));
        adamw.step();
        // Decoupled weight decay: p *= (1 - lr * weight_decay)
        assertEquals(0.95, get(pw, 0), 1e-6);
    }

    @Test
    void testSgdMomentumNesterovDampeningAndGradientUnchanged() {
        NdArray grad = NdArray.array(new double[]{1.0}, DType.FLOAT64);
        NdArray p = NdArray.array(new double[]{100.0}, DType.FLOAT64);
        SGD sgd = new SGD(0.1, 0.9, 0.0, false);
        sgd.addParameter("w", p);
        sgd.setGradient("w", grad);
        sgd.step();
        sgd.step();
        assertEquals(99.71, get(p, 0), 1e-9);
        assertEquals(1.0, get(grad, 0), 1e-12); // gradients must not be modified in place

        NdArray pn = NdArray.array(new double[]{100.0}, DType.FLOAT64);
        SGD nesterov = new SGD(0.1, 0.9, 0.0, true);
        nesterov.addParameter("w", pn);
        nesterov.setGradient("w", grad);
        nesterov.step();
        nesterov.step();
        assertEquals(99.539, get(pn, 0), 1e-9);

        NdArray pd = NdArray.array(new double[]{100.0}, DType.FLOAT64);
        SGD damp = new SGD(0.1, 0.9, 0.0, false);
        damp.setDampening(0.5);
        damp.addParameter("w", pd);
        damp.setGradient("w", grad);
        damp.step();
        damp.step();
        assertEquals(99.76, get(pd, 0), 1e-9);
    }

    @Test
    void testReduceLROnPlateauModeMaxAndStepSemantics() {
        SGD sgd = new SGD(0.1);
        ReduceLROnPlateau scheduler = new ReduceLROnPlateau(
                sgd, ReduceLROnPlateau.Mode.MAX, 0.5, 2, 0.0, 0.0, false);

        scheduler.step(1.0); // better
        assertEquals(0.1, sgd.getLearningRate(), 1e-12);
        scheduler.step(2.0); // better
        assertEquals(0.1, sgd.getLearningRate(), 1e-12);
        scheduler.step(2.0); // bad 1
        assertEquals(0.1, sgd.getLearningRate(), 1e-12);
        assertEquals(1, scheduler.getNumBadEpochs());
        scheduler.step(2.0); // bad 2 -> reduce
        assertEquals(0.05, sgd.getLearningRate(), 1e-12);

        int epochBefore = scheduler.getEpoch();
        scheduler.step(); // reuse last metric
        assertEquals(epochBefore + 1, scheduler.getEpoch());

        ReduceLROnPlateau fresh = new ReduceLROnPlateau(new SGD(0.1));
        assertThrows(IllegalStateException.class, fresh::step);
    }
}
