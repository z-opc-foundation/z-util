package com.zifang.util.ml.nn;

import com.zifang.util.math.array.Array;
import com.zifang.util.math.array.DType;
import com.zifang.util.math.array.NdArray;

import java.util.Random;

/**
 * Dropout layer (inverted dropout).
 * During training, randomly drops values with probability p and scales the
 * surviving activations by 1/(1-p). During inference, it is the identity.
 */
public class Dropout extends Module {

    private final float p;
    private final Random random;
    /** Indicator mask: 1.0 for kept elements, 0.0 for dropped elements. */
    private final ThreadLocal<NdArray> mask = new ThreadLocal<>();

    public Dropout(float p) {
        this(p, new Random(42L));
    }

    public Dropout(float p, Random random) {
        if (p < 0 || p > 1) {
            throw new IllegalArgumentException("Dropout probability must be between 0 and 1");
        }
        this.p = p;
        this.random = random;
    }

    @Override
    public NdArray forward(NdArray input) {
        if (!training) {
            return input.copy();
        }
        NdArray output = NdArray.zeros(input.getShape(), DType.FLOAT32);
        NdArray newMask = NdArray.zeros(input.getShape(), DType.FLOAT32);
        Object outData = output.getData();
        Object maskData = newMask.getData();
        Object inData = input.getData();
        int size = input.size();
        float scale = p >= 1.0f ? 0.0f : 1.0f / (1.0f - p);

        synchronized (random) {
            for (int i = 0; i < size; i++) {
                float val = ((Number) Array.get(inData, i)).floatValue();
                if (p >= 1.0f || random.nextFloat() < p) {
                    Array.set(maskData, i, 0.0f);
                    Array.set(outData, i, 0.0f);
                } else {
                    Array.set(maskData, i, 1.0f);
                    Array.set(outData, i, val * scale);
                }
            }
        }
        this.mask.set(newMask);
        return output;
    }

    @Override
    public NdArray backward(NdArray gradOutput) {
        if (!training) {
            return gradOutput.copy();
        }
        NdArray currentMask = this.mask.get();
        if (currentMask == null) {
            throw new IllegalStateException("Dropout backward called before forward");
        }
        try {
            NdArray gradInput = NdArray.zeros(gradOutput.getShape(), DType.FLOAT32);
            Object gInData = gradInput.getData();
            Object gOutData = gradOutput.getData();
            Object maskData = currentMask.getData();
            int size = gradOutput.size();
            float scale = p >= 1.0f ? 0.0f : 1.0f / (1.0f - p);

            for (int i = 0; i < size; i++) {
                float keep = ((Number) Array.get(maskData, i)).floatValue();
                if (keep != 0.0f) {
                    float gOut = ((Number) Array.get(gOutData, i)).floatValue();
                    Array.set(gInData, i, gOut * scale);
                }
            }
            return gradInput;
        } finally {
            this.mask.remove();
        }
    }

    public float getP() {
        return p;
    }
}
