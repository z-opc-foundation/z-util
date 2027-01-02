package com.zifang.util.ml.rl;

import com.zifang.util.ml.nn.Dense;
import com.zifang.util.ml.nn.Sequential;
import com.zifang.util.ml.nn.activations.ReLU;
import com.zifang.util.ml.optim.Adam;
import com.zifang.util.math.array.DType;
import com.zifang.util.math.array.NdArray;

import java.util.IdentityHashMap;
import java.util.Map;
import java.util.Random;

/**
 * Policy Gradient (REINFORCE) algorithm implementation.
 * <p>
 * Algorithm:
 * - π(a|s;θ) = softmax over learned Q-values (policy network)
 * - Loss = -sum_t [log π(a_t|s_t) * G_t] where G_t = sum_{t'=t}^T γ^{t'-t} * r_{t'}
 * - Uses neural network to approximate the policy
 * <p>
 * This is a Monte Carlo policy gradient method that updates parameters
 * based on complete episode trajectories.
 */
public class PolicyGradient {
    private static final long DEFAULT_SEED = 42L;

    private int stateDim;
    private int actionCount;
    private Sequential policyNetwork;
    private Adam optimizer;

    private double learningRate;
    private double gamma;
    private Random random;
    private Map<NdArray, String> optimizerParameterNames;

    /**
     * Creates a new Policy Gradient (REINFORCE) agent.
     *
     * @param stateDim     Dimension of the state space
     * @param actionCount  Number of possible actions
     * @param hiddenLayers Number of neurons in hidden layers
     * @param learningRate Learning rate for the optimizer
     * @param gamma        Discount factor
     */
    public PolicyGradient(int stateDim, int actionCount, int hiddenLayers,
                          double learningRate, double gamma) {
        this.stateDim = stateDim;
        this.actionCount = actionCount;
        this.learningRate = learningRate;
        this.gamma = gamma;
        this.random = new Random(DEFAULT_SEED);
        this.optimizerParameterNames = new IdentityHashMap<>();

        // Build policy network: state -> Q-values -> softmax -> action probabilities
        this.policyNetwork = buildPolicyNetwork(stateDim, actionCount, hiddenLayers);

        // Setup optimizer for policy network parameters
        this.optimizer = new Adam(learningRate);
        for (NdArray param : policyNetwork.parameters()) {
            String name = "param_" + optimizer.numParameters();
            optimizer.addParameter(name, param);
            optimizerParameterNames.put(param, name);
        }
    }

    public void setSeed(long seed) {
        this.random.setSeed(seed);
    }

    /**
     * Computes discounted rewards from rewards array.
     *
     * @param rewards Array of rewards
     * @return Array of discounted rewards G_t
     */
    public static double[] computeDiscountedRewards(double[] rewards, double gamma) {
        int length = rewards.length;
        double[] discountedRewards = new double[length];
        double cumulative = 0.0;

        for (int t = length - 1; t >= 0; t--) {
            cumulative = rewards[t] + gamma * cumulative;
            discountedRewards[t] = cumulative;
        }

        return discountedRewards;
    }

    /**
     * Builds the policy network.
     * Architecture: state -> Dense -> ReLU -> Dense -> ReLU -> Dense -> actionScores -> softmax
     */
    private Sequential buildPolicyNetwork(int stateDim, int actionCount, int hiddenLayers) {
        Sequential network = new Sequential();
        network.add(new Dense(stateDim, hiddenLayers));
        network.add(new ReLU());
        network.add(new Dense(hiddenLayers, hiddenLayers));
        network.add(new ReLU());
        network.add(new Dense(hiddenLayers, actionCount));
        // Softmax is applied during action selection for numerical stability
        return network;
    }

    /**
     * Selects an action by sampling from the policy distribution.
     *
     * @param state The current state
     * @return The sampled action index
     */
    public int selectAction(NdArray state) {
        // Get action scores from network
        NdArray actionScores = policyNetwork.forward(state);

        // Apply softmax to get probabilities
        NdArray actionProbs = softmax(actionScores);

        // Sample from the distribution
        double r = random.nextDouble();
        double cumulative = 0.0;

        Object probData = actionProbs.getData();
        for (int i = 0; i < actionCount; i++) {
            double prob = ((Number) com.zifang.util.math.array.Array.get(probData, i)).doubleValue();
            cumulative += prob;
            if (r <= cumulative) {
                return i;
            }
        }

        // Fallback (should not reach here normally)
        return actionCount - 1;
    }

    /**
     * Applies softmax activation to the input.
     */
    private NdArray softmax(NdArray input) {
        int size = input.size();
        NdArray output = NdArray.zeros(input.getShape(), DType.FLOAT32);
        Object inData = input.getData();
        Object outData = output.getData();
        int rowWidth = input.ndim() > 1 ? input.getShape().get(input.ndim() - 1) : size;
        if (rowWidth <= 0) {
            rowWidth = size;
        }
        int rows = size / rowWidth;
        for (int row = 0; row < rows; row++) {
            int base = row * rowWidth;
            double maxVal = Double.NEGATIVE_INFINITY;
            for (int i = 0; i < rowWidth; i++) {
                double val = ((Number) com.zifang.util.math.array.Array.get(inData, base + i)).doubleValue();
                if (val > maxVal) {
                    maxVal = val;
                }
            }
            double sum = 0.0;
            double[] expVals = new double[rowWidth];
            for (int i = 0; i < rowWidth; i++) {
                double val = ((Number) com.zifang.util.math.array.Array.get(inData, base + i)).doubleValue();
                expVals[i] = Math.exp(val - maxVal);
                sum += expVals[i];
            }
            for (int i = 0; i < rowWidth; i++) {
                com.zifang.util.math.array.Array.set(outData, base + i, (float) (expVals[i] / sum));
            }
        }
        return output;
    }

    /**
     * Computes the probability of a specific action given a state.
     */
    private double getActionProbability(NdArray state, int action) {
        NdArray actionScores = policyNetwork.forward(state);
        NdArray actionProbs = softmax(actionScores);

        Object probData = actionProbs.getData();
        return ((Number) com.zifang.util.math.array.Array.get(probData, action)).doubleValue();
    }

    /**
     * Updates the policy network using a trajectory.
     * <p>
     * Uses REINFORCE algorithm:
     * ∇θ J(θ) = E[∇θ log π(a|s;θ) * G_t]
     * where G_t is the discounted return from time t.
     *
     * @param trajectoryStates  Array of states in the trajectory
     * @param trajectoryActions Array of actions taken
     * @param trajectoryRewards Array of rewards received
     */
    public void update(NdArray[] trajectoryStates, int[] trajectoryActions, double[] trajectoryRewards) {
        int trajectoryLength = trajectoryStates.length;
        if (trajectoryLength == 0) {
            return;
        }
        double[] discountedReturns = new double[trajectoryLength];
        double cumulativeReturn = 0.0;
        for (int t = trajectoryLength - 1; t >= 0; t--) {
            cumulativeReturn = trajectoryRewards[t] + gamma * cumulativeReturn;
            discountedReturns[t] = cumulativeReturn;
        }
        double meanReturn = 0.0;
        for (int t = 0; t < trajectoryLength; t++) {
            meanReturn += discountedReturns[t];
        }
        meanReturn /= trajectoryLength;
        double sqDiffSum = 0.0;
        for (int t = 0; t < trajectoryLength; t++) {
            double diff = discountedReturns[t] - meanReturn;
            sqDiffSum += diff * diff;
        }
        double stdReturn = Math.sqrt(sqDiffSum / trajectoryLength);
        if (stdReturn > 1e-8) {
            for (int t = 0; t < trajectoryLength; t++) {
                discountedReturns[t] = (discountedReturns[t] - meanReturn) / stdReturn;
            }
        }
        applyPolicyGradientUpdate(trajectoryStates, trajectoryActions, discountedReturns);
    }

    /**
     * Applies the REINFORCE policy gradient update via backpropagation.
     * For loss = -sum_t log pi(a_t|s_t) * G_t and softmax policy pi,
     * dL/dlogits_t = G_t * (pi - onehot(a_t)).
     */
    private void applyPolicyGradientUpdate(NdArray[] states, int[] actions, double[] returns) {
        int trajectoryLength = states.length;
        if (trajectoryLength == 0) {
            return;
        }
        float[] flatStates = new float[trajectoryLength * stateDim];
        for (int t = 0; t < trajectoryLength; t++) {
            NdArray state = states[t];
            if (state.size() != stateDim) {
                throw new IllegalArgumentException("State size mismatch: expected " + stateDim + ", got " + state.size());
            }
            Object data = state.getData();
            for (int i = 0; i < stateDim; i++) {
                flatStates[t * stateDim + i] = ((Number) com.zifang.util.math.array.Array.get(data, i)).floatValue();
            }
        }
        NdArray stackedStates = NdArray.array(flatStates, DType.FLOAT32).reshape(trajectoryLength, stateDim);
        policyNetwork.train();
        NdArray actionScores = policyNetwork.forward(stackedStates);
        NdArray actionProbs = softmax(actionScores);

        NdArray gradOutput = NdArray.zeros(actionScores.getShape(), DType.FLOAT32);
        Object probData = actionProbs.getData();
        Object gradData = gradOutput.getData();
        for (int t = 0; t < trajectoryLength; t++) {
            int action = actions[t];
            double ret = returns[t] / trajectoryLength;
            for (int a = 0; a < actionCount; a++) {
                double prob = ((Number) com.zifang.util.math.array.Array.get(probData, t * actionCount + a)).doubleValue();
                double grad = ret * ((a == action) ? (prob - 1.0) : prob);
                com.zifang.util.math.array.Array.set(gradData, t * actionCount + a, (float) grad);
            }
        }

        policyNetwork.backward(gradOutput);

        optimizer.zeroGrad();
        for (int i = 0; i < policyNetwork.size(); i++) {
            com.zifang.util.ml.nn.Module module = policyNetwork.get(i);
            if (module instanceof Dense) {
                Dense dense = (Dense) module;
                NdArray weightGrad = dense.getGradient("weight");
                NdArray biasGrad = dense.getGradient("bias");
                if (weightGrad != null) {
                    optimizer.setGradient(optimizerParameterNames.get(dense.getWeight()), weightGrad);
                }
                if (biasGrad != null) {
                    optimizer.setGradient(optimizerParameterNames.get(dense.getBias()), biasGrad);
                }
            }
        }
        optimizer.step();
    }

    /**
     * Computes discounted rewards for a batch of trajectories.
     *
     * @param states            Array of state arrays (trajectories)
     * @param actions           Array of action arrays
     * @param discountedRewards Array to fill with discounted rewards
     */
    public void fit(NdArray[] states, int[] actions, double[] discountedRewards) {
        applyPolicyGradientUpdate(states, actions, discountedRewards);
    }

    /**
     * Gets the policy network.
     */
    public Sequential getPolicyNetwork() {
        return policyNetwork;
    }

    /**
     * Gets the learning rate.
     */
    public double getLearningRate() {
        return learningRate;
    }

    /**
     * Gets the discount factor.
     */
    public double getGamma() {
        return gamma;
    }
}
