package com.zifang.util.math.optim;

import com.zifang.util.math.filter.KalmanFilter;
import com.zifang.util.math.ode.OdeFunction;
import com.zifang.util.math.ode.OdeIntegrators;
import com.zifang.util.math.ode.OdeResult;
import org.junit.jupiter.api.Test;

import java.util.function.DoubleUnaryOperator;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class OptimOdeFilterTest {

    @Test
    void multivariateOptimization() {
        MultivariateFunction rosenbrock = x -> Math.pow(1.0 - x[0], 2.0) + 100.0 * Math.pow(x[1] - x[0] * x[0], 2.0);
        OptimizationResult nm = NelderMeadOptimizer.minimize(rosenbrock, new double[]{-1.2, 1.0}, 5000, 1.0e-8);
        assertEquals(1.0, nm.getPoint()[0], 1.0e-3);
        assertEquals(1.0, nm.getPoint()[1], 1.0e-3);
        assertTrue(nm.isConverged());

        MultivariateFunction quadratic = x -> (x[0] - 1.0) * (x[0] - 1.0) + (x[1] - 2.0) * (x[1] - 2.0);
        GradientFunction gradient = new GradientFunction() {
            @Override
            public double[] gradient(double[] x) {
                return new double[]{2.0 * (x[0] - 1.0), 2.0 * (x[1] - 2.0)};
            }

            @Override
            public double value(double[] x) {
                return quadratic.value(x);
            }
        };
        OptimizationResult gd = GradientDescentOptimizer.minimize(gradient, new double[]{0.0, 0.0});
        assertEquals(1.0, gd.getPoint()[0], 1.0e-3);
        assertEquals(2.0, gd.getPoint()[1], 1.0e-3);
        assertTrue(gd.isConverged());

        OptimizationResult numeric = GradientDescentOptimizer.minimize(quadratic, new double[]{0.0, 0.0},
                0.1, 1.0e-9, 1000);
        assertEquals(1.0, numeric.getPoint()[0], 1.0e-3);
        assertEquals(2.0, numeric.getPoint()[1], 1.0e-3);
    }

    @Test
    void univariateMinimization() {
        DoubleUnaryOperator f = x -> (x - 3.0) * (x - 3.0);
        assertEquals(3.0, UnivariateMinimizer.minimize(f, 0.0, 10.0, 1.0e-12), 1.0e-8);
        assertEquals(3.0, UnivariateMinimizer.minimize(f, 10.0, 0.0, 1.0e-12), 1.0e-8);
    }

    @Test
    void odeIntegrators() {
        OdeFunction exponential = (t, y) -> new double[]{y[0]};
        double expected = Math.E;
        OdeResult euler = OdeIntegrators.euler(exponential, 0.0, 1.0, new double[]{1.0}, 1000);
        assertEquals(1.0, euler.getT(), 1.0e-12);
        assertEquals(expected, euler.getY()[0], 1.0e-2);
        OdeResult rk4 = OdeIntegrators.rk4(exponential, 0.0, 1.0, new double[]{1.0}, 100);
        assertEquals(expected, rk4.getY()[0], 1.0e-7);
        assertEquals(100, rk4.getSteps());
        OdeResult rk45 = OdeIntegrators.rk45(exponential, 0.0, 1.0, new double[]{1.0}, 1.0e-9, 1.0e-6, 0.5);
        assertEquals(expected, rk45.getY()[0], 1.0e-6);
        assertEquals(1.0, rk45.getT(), 1.0e-12);

        OdeFunction harmonic = (t, y) -> new double[]{y[1], -y[0]};
        OdeResult oscillator = OdeIntegrators.rk4(harmonic, 0.0, Math.PI, new double[]{1.0, 0.0}, 200);
        assertEquals(-1.0, oscillator.getY()[0], 1.0e-8);
        assertEquals(0.0, oscillator.getY()[1], 1.0e-8);

        OdeResult backward = OdeIntegrators.rk4(exponential, 1.0, 0.0, new double[]{Math.E}, 100);
        assertEquals(0.0, backward.getT(), 1.0e-12);
        assertEquals(1.0, backward.getY()[0], 1.0e-6);
    }

    @Test
    void kalmanFilter() {
        double[][] f = {{1, 1}, {0, 1}};
        double[][] h = {{1, 0}};
        double[][] q = {{0.01, 0}, {0, 0.01}};
        double[][] r = {{0.25}};
        KalmanFilter filter = new KalmanFilter(f, h, q, r, new double[]{0.0, 0.0},
                new double[][]{{1, 0}, {0, 1}});
        double initialVariance = filter.getCovariance()[0][0];
        for (int i = 0; i < 30; i++) {
            filter.predict();
            filter.update(new double[]{2.0});
        }
        assertEquals(2.0, filter.getState()[0], 1.0e-2);
        assertEquals(0.0, filter.getState()[1], 0.1);
        assertTrue(filter.getCovariance()[0][0] < initialVariance);

        double[][] b = {{0.5}, {1.0}};
        KalmanFilter controlled = new KalmanFilter(f, b, h, q, r, new double[]{0.0, 0.0},
                new double[][]{{1, 0}, {0, 1}});
        controlled.predict(new double[]{2.0});
        assertEquals(1.0, controlled.getState()[0], 0.0);
        assertEquals(2.0, controlled.getState()[1], 0.0);
        assertFalse(Double.isNaN(controlled.getCovariance()[0][0]));
    }
}
