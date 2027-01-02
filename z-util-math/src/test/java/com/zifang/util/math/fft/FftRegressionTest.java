package com.zifang.util.math.fft;

import com.zifang.util.math.array.DType;
import com.zifang.util.math.array.NdArray;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class FftRegressionTest {

    @Test
    void testIfftRestoresComplexSignal() {
        double[] re = {1.0, 2.0, -1.0, 0.5};
        double[] im = {0.0, 1.0, 2.0, -1.0};
        Fft.ComplexNdArray spectrum = Fft.fft(new Fft.ComplexNdArray(re, im));
        Fft.ComplexNdArray back = Fft.ifft(spectrum);
        for (int i = 0; i < re.length; i++) {
            assertEquals(re[i], back.re(i), 1e-9);
            assertEquals(im[i], back.im(i), 1e-9);
        }
    }

    @Test
    void testFft2On2DRealArrayAndRoundTrip() {
        NdArray input = NdArray.array(new double[]{1, 2, 3, 4}, DType.FLOAT64).reshape(2, 2);
        Fft.ComplexNdArray transformed = Fft.fft2(input);
        assertEquals(2, transformed.rows());
        assertEquals(2, transformed.cols());
        // FFT2 of [[1,2],[3,4]]: [10, -2, -4, 0]
        assertEquals(10.0, transformed.re(0), 1e-9);
        assertEquals(-2.0, transformed.re(1), 1e-9);
        assertEquals(-4.0, transformed.re(2), 1e-9);
        assertEquals(0.0, transformed.re(3), 1e-9);

        Fft.ComplexNdArray back = Fft.ifft2(transformed);
        assertEquals(1.0, back.re(0), 1e-9);
        assertEquals(2.0, back.re(1), 1e-9);
        assertEquals(3.0, back.re(2), 1e-9);
        assertEquals(4.0, back.re(3), 1e-9);

        // ifft2 of real input [[1,2],[3,4]] applied as a complex spectrum yields [[2.5,-0.5],[-1,0]]
        Fft.ComplexNdArray ifftOfReal = Fft.ifft2(input);
        assertEquals(2.5, ifftOfReal.re(0), 1e-9);
        assertEquals(-0.5, ifftOfReal.re(1), 1e-9);
        assertEquals(-1.0, ifftOfReal.re(2), 1e-9);
        assertEquals(0.0, ifftOfReal.re(3), 1e-9);
    }

    @Test
    void testRfftOnColumnVectorUsesFullLength() {
        NdArray column = NdArray.array(new double[]{1, 2, 3, 4}, DType.FLOAT64).reshape(4, 1);
        Fft.ComplexNdArray r = Fft.rfft(column);
        assertEquals(3, r.length());
        assertEquals(10.0, r.re(0), 1e-9);
        assertEquals(-2.0, r.re(1), 1e-9);
        assertEquals(-2.0, r.re(2), 1e-9);
        assertEquals(0.0, r.im(2), 1e-9);
    }

    @Test
    void testComplexCopyPreserves2DShape() {
        NdArray input = NdArray.array(new double[]{1, 2, 3, 4}, DType.FLOAT64).reshape(2, 2);
        Fft.ComplexNdArray transformed = Fft.fft2(input);
        Fft.ComplexNdArray copy = transformed.copy();
        assertEquals(2, copy.rows());
        assertEquals(2, copy.cols());
        assertEquals(10.0, copy.re(0), 1e-9);
    }
}
