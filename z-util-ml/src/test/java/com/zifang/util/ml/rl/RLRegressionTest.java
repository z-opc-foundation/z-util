package com.zifang.util.ml.rl;

import com.zifang.util.ml.nn.Module;
import com.zifang.util.math.array.DType;
import com.zifang.util.math.array.NdArray;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Regression tests for DQN/PolicyGradient actually stepping optimizers.
 */
class RLRegressionTest {

    private static double[] snapshot(NdArray a) {
        double[] out = new double[a.size()];
        for (int i = 0; i < a.size(); i++) {
            out[i] = ((Number) com.zifang.util.math.array.Array.get(a.getData(), i)).doubleValue();
        }
        return out;
    }

    private static boolean anyDifferent(double[] a, double[] b) {
        for (int i = 0; i < a.length; i++) {
            if (Math.abs(a[i] - b[i]) > 1e-9) return true;
        }
        return false;
    }

    @Test
    void testDqnTrainingUpdatesOnlineNetworkAndMovesQ() {
        DQN dqn = new DQN(2, 2, 4, 0.05, 0.9, 0.0, 1.0, 0.0, 10, 1, 0);
        NdArray state = NdArray.array(new float[]{1.0f, 0.0f}, DType.FLOAT32).reshape(1, 2);
        NdArray nextState = NdArray.array(new float[]{0.0f, 1.0f}, DType.FLOAT32).reshape(1, 2);

        NdArray param = dqn.getOnlineNetwork().parameters().get(0);
        double[] beforeWeights = snapshot(param);
        NdArray qBefore = dqn.getOnlineNetwork().forward(state);
        double qAction0Before = ((Number) com.zifang.util.math.array.Array.get(qBefore.getData(), 0)).doubleValue();

        for (int i = 0; i < 100; i++) {
            dqn.train(state, 0, 10.0, nextState, true);
        }

        assertTrue(anyDifferent(beforeWeights, snapshot(param)), "DQN training must update network parameters");
        NdArray qAfter = dqn.getOnlineNetwork().forward(state);
        double qAction0After = ((Number) com.zifang.util.math.array.Array.get(qAfter.getData(), 0)).doubleValue();
        assertTrue(qAction0After > qAction0Before + 0.1,
                "DQN should move Q(s,a) toward reward target: before=" + qAction0Before + ", after=" + qAction0After);
    }

    @Test
    void testPolicyGradientUpdatesParametersInRewardDirection() {
        PolicyGradient agent = new PolicyGradient(2, 2, 4, 0.1, 0.9);
        NdArray state = NdArray.array(new float[]{1.0f, 0.5f}, DType.FLOAT32).reshape(1, 2);

        NdArray param = agent.getPolicyNetwork().parameters().get(0);
        double[] beforeWeights = snapshot(param);
        NdArray logitsBefore = agent.getPolicyNetwork().forward(state);
        double score1Before = ((Number) com.zifang.util.math.array.Array.get(logitsBefore.getData(), 1)).doubleValue();

        int T = 5;
        NdArray[] states = new NdArray[T];
        int[] actions = new int[T];
        double[] returns = new double[T];
        for (int t = 0; t < T; t++) {
            states[t] = state;
            actions[t] = 1; // always take action 1 with positive returns
            returns[t] = 1.0;
        }
        agent.fit(states, actions, returns);

        assertTrue(anyDifferent(beforeWeights, snapshot(param)), "PolicyGradient must update parameters");
        NdArray logitsAfter = agent.getPolicyNetwork().forward(state);
        double score1After = ((Number) com.zifang.util.math.array.Array.get(logitsAfter.getData(), 1)).doubleValue();
        assertTrue(score1After > score1Before,
                "PolicyGradient should increase logit of rewarded action: before=" + score1Before + ", after=" + score1After);
    }
}
