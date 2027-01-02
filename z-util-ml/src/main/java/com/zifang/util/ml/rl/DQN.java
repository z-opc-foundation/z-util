package com.zifang.util.ml.rl;

import com.zifang.util.ml.nn.Dense;
import com.zifang.util.ml.nn.Module;
import com.zifang.util.ml.nn.Sequential;
import com.zifang.util.ml.nn.activations.ReLU;
import com.zifang.util.ml.optim.Adam;
import com.zifang.util.math.array.DType;
import com.zifang.util.math.array.NdArray;

import java.util.IdentityHashMap;
import java.util.Map;
import java.util.Random;

/**
 * Deep Q-Network (DQN) implementation with experience replay and fixed target.
 * <p>
 * Algorithm:
 * - Online network predicts Q-values
 * - Target network provides fixed Q-targets (updated every targetUpdateFreq steps)
 * - Experience replay buffer stores transitions for batch training
 * - Epsilon-greedy exploration with decay
 */
public class DQN {
    private static final long DEFAULT_SEED = 42L;

    private int stateDim;
    private int actionCount;
    private Sequential onlineNetwork;
    private Sequential targetNetwork;
    private Adam optimizer;

    private double learningRate;
    private double gamma;
    private double epsilon;
    private double epsilonDecay;
    private double epsilonMin;

    private int replayBufferSize;
    private int batchSize;
    private int targetUpdateFreq;

    private ExperienceReplayBuffer replayBuffer;
    private int totalSteps;
    private Random random;
    private Map<NdArray, String> optimizerParameterNames;

    /**
     * Creates a new DQN agent.
     *
     * @param stateDim         Dimension of the state space
     * @param actionCount      Number of possible actions
     * @param hiddenLayers     Number of neurons in hidden layers
     * @param learningRate     Learning rate for the optimizer
     * @param gamma            Discount factor
     * @param epsilon          Initial exploration rate
     * @param epsilonDecay     Exploration rate decay
     * @param epsilonMin       Minimum exploration rate
     * @param replayBufferSize Size of the experience replay buffer
     * @param batchSize        Batch size for training
     * @param targetUpdateFreq Frequency of target network updates (in steps)
     */
    public DQN(int stateDim, int actionCount, int hiddenLayers, double learningRate,
               double gamma, double epsilon, double epsilonDecay, double epsilonMin,
               double replayBufferSize, int batchSize, double targetUpdateFreq) {
        this.stateDim = stateDim;
        this.actionCount = actionCount;
        this.learningRate = learningRate;
        this.gamma = gamma;
        this.epsilon = epsilon;
        this.epsilonDecay = epsilonDecay;
        this.epsilonMin = epsilonMin;
        this.replayBufferSize = (int) replayBufferSize;
        this.batchSize = batchSize;
        this.targetUpdateFreq = (int) targetUpdateFreq;
        this.totalSteps = 0;
        this.random = new Random(DEFAULT_SEED);
        this.optimizerParameterNames = new IdentityHashMap<>();

        // Build networks
        this.onlineNetwork = buildNetwork(stateDim, actionCount, hiddenLayers);
        this.targetNetwork = buildNetwork(stateDim, actionCount, hiddenLayers);

        // Copy weights to target network
        copyNetworkWeights(onlineNetwork, targetNetwork);

        // Setup optimizer for online network parameters
        this.optimizer = new Adam(learningRate);
        for (NdArray param : onlineNetwork.parameters()) {
            String name = "param_" + optimizer.numParameters();
            optimizer.addParameter(name, param);
            optimizerParameterNames.put(param, name);
        }

        // Initialize replay buffer
        this.replayBuffer = new ExperienceReplayBuffer(this.replayBufferSize);
    }

    public void setSeed(long seed) {
        this.random.setSeed(seed);
    }

    /**
     * Builds a Q-network with the specified architecture.
     */
    private Sequential buildNetwork(int stateDim, int actionCount, int hiddenLayers) {
        Sequential network = new Sequential();
        network.add(new Dense(stateDim, hiddenLayers));
        network.add(new ReLU());
        network.add(new Dense(hiddenLayers, hiddenLayers));
        network.add(new ReLU());
        network.add(new Dense(hiddenLayers, actionCount));
        return network;
    }

    /**
     * Copies weights from one network to another.
     */
    private void copyNetworkWeights(Sequential source, Sequential target) {
        for (int i = 0; i < source.size() && i < target.size(); i++) {
            Module sourceModule = source.get(i);
            Module targetModule = target.get(i);
            if (sourceModule instanceof Dense && targetModule instanceof Dense) {
                Dense sourceDense = (Dense) sourceModule;
                Dense targetDense = (Dense) targetModule;
                NdArray sourceWeight = sourceDense.getWeight();
                NdArray sourceBias = sourceDense.getBias();
                NdArray targetWeight = targetDense.getWeight();
                NdArray targetBias = targetDense.getBias();

                // Copy weights
                Object srcWData = sourceWeight.getData();
                Object tgtWData = targetWeight.getData();
                int wSize = sourceWeight.size();
                for (int j = 0; j < wSize; j++) {
                    float val = ((Number) com.zifang.util.math.array.Array.get(srcWData, j)).floatValue();
                    com.zifang.util.math.array.Array.set(tgtWData, j, val);
                }

                // Copy biases
                Object srcBData = sourceBias.getData();
                Object tgtBData = targetBias.getData();
                int bSize = sourceBias.size();
                for (int j = 0; j < bSize; j++) {
                    float val = ((Number) com.zifang.util.math.array.Array.get(srcBData, j)).floatValue();
                    com.zifang.util.math.array.Array.set(tgtBData, j, val);
                }
            }
        }
    }

    /**
     * Selects an action using epsilon-greedy exploration.
     *
     * @param state The current state
     * @return The selected action index
     */
    public int selectAction(NdArray state) {
        if (random.nextDouble() < epsilon) {
            // Explore: select a random action
            return random.nextInt(actionCount);
        } else {
            // Exploit: select the best action
            return getBestAction(state);
        }
    }

    /**
     * Gets the best action for a state (argmax of Q-values).
     */
    private int getBestAction(NdArray state) {
        NdArray qValues = onlineNetwork.forward(state);
        int bestAction = 0;
        double bestValue = Double.NEGATIVE_INFINITY;

        Object data = qValues.getData();
        for (int i = 0; i < actionCount; i++) {
            double val = ((Number) com.zifang.util.math.array.Array.get(data, i)).doubleValue();
            if (val > bestValue) {
                bestValue = val;
                bestAction = i;
            }
        }

        return bestAction;
    }

    /**
     * Trains the DQN on a single transition.
     *
     * @param state     The current state
     * @param action    The action taken
     * @param reward    The reward received
     * @param nextState The resulting state
     * @param done      Whether the episode is done
     */
    public void train(NdArray state, int action, double reward, NdArray nextState, boolean done) {
        // Store transition in replay buffer
        replayBuffer.add(state, action, reward, nextState, done);

        // Increment step counter
        totalSteps++;

        // Decay epsilon
        if (epsilon > epsilonMin) {
            epsilon = Math.max(epsilonMin, epsilon * epsilonDecay);
        }

        // Train if we have enough samples
        if (replayBuffer.size() >= batchSize) {
            trainBatch();
        }

        // Update target network periodically
        if (targetUpdateFreq > 0 && totalSteps % targetUpdateFreq == 0) {
            copyNetworkWeights(onlineNetwork, targetNetwork);
        }
    }

    /**
     * Trains on a batch of samples from the replay buffer.
     */
    private void trainBatch() {
        ExperienceReplayBuffer.Transition[] batch = replayBuffer.sample(batchSize, random);
        int actualBatch = batch.length;

        double[] targets = new double[actualBatch];
        for (int i = 0; i < actualBatch; i++) {
            if (batch[i].done) {
                targets[i] = batch[i].reward;
            } else {
                NdArray nextQValues = targetNetwork.forward(batch[i].nextState);
                double maxNextQ = Double.NEGATIVE_INFINITY;
                Object nextQData = nextQValues.getData();
                for (int a = 0; a < actionCount; a++) {
                    double val = ((Number) com.zifang.util.math.array.Array.get(nextQData, a)).doubleValue();
                    if (val > maxNextQ) {
                        maxNextQ = val;
                    }
                }
                targets[i] = batch[i].reward + gamma * maxNextQ;
            }
        }

        // Stack states into [batch, stateDim] and run one batched forward pass.
        float[] flatStates = new float[actualBatch * stateDim];
        for (int i = 0; i < actualBatch; i++) {
            NdArray state = batch[i].state;
            Object data = state.getData();
            if (state.size() != stateDim) {
                throw new IllegalArgumentException("State size mismatch: expected " + stateDim + ", got " + state.size());
            }
            for (int d = 0; d < stateDim; d++) {
                flatStates[i * stateDim + d] = ((Number) com.zifang.util.math.array.Array.get(data, d)).floatValue();
            }
        }
        NdArray stackedStates = NdArray.array(flatStates, DType.FLOAT32).reshape(actualBatch, stateDim);
        onlineNetwork.train();
        NdArray qValues = onlineNetwork.forward(stackedStates);

        // d(0.5*mean((Q(s,a)-target)^2))/dQ = (Q(s,a)-target)/batch
        NdArray gradOutput = NdArray.zeros(qValues.getShape(), DType.FLOAT32);
        Object qData = qValues.getData();
        Object gradData = gradOutput.getData();
        for (int i = 0; i < actualBatch; i++) {
            int action = batch[i].action;
            double currentQ = ((Number) com.zifang.util.math.array.Array.get(qData, i * actionCount + action)).doubleValue();
            double grad = (currentQ - targets[i]) / actualBatch;
            com.zifang.util.math.array.Array.set(gradData, i * actionCount + action, (float) grad);
        }

        onlineNetwork.backward(gradOutput);

        // Transfer layer gradients into optimizer and apply the update.
        optimizer.zeroGrad();
        for (int i = 0; i < onlineNetwork.size(); i++) {
            Module module = onlineNetwork.get(i);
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
     * Trains the DQN for multiple episodes.
     *
     * @param states     Array of state arrays (one episode per array element)
     * @param actions    Array of action arrays
     * @param rewards    Array of reward arrays
     * @param nextStates Array of next state arrays
     * @param dones      Array of done flags
     * @param episodes   Number of episodes to train
     */
    public void fit(NdArray[] states, int[] actions, double[] rewards,
                    NdArray[] nextStates, boolean[] dones, int episodes) {
        // This method expects the data to be provided in a specific format
        // For each step in each episode, we train the network
        for (int episode = 0; episode < episodes; episode++) {
            // Process each transition
            for (int step = 0; step < states.length; step++) {
                train(states[step], actions[step], rewards[step], nextStates[step], dones[step]);
            }
        }
    }

    /**
     * Gets the current exploration rate.
     */
    public double getEpsilon() {
        return epsilon;
    }

    /**
     * Gets the online network.
     */
    public Sequential getOnlineNetwork() {
        return onlineNetwork;
    }

    /**
     * Gets the target network.
     */
    public Sequential getTargetNetwork() {
        return targetNetwork;
    }

    /**
     * Experience Replay Buffer implementation.
     * Fixed-size circular buffer for storing transitions.
     */
    private static class ExperienceReplayBuffer {
        private final Transition[] buffer;
        private final int capacity;
        private int position;
        private int size;

        /**
         * Creates a new experience replay buffer.
         *
         * @param capacity Maximum number of transitions to store
         */
        public ExperienceReplayBuffer(int capacity) {
            this.capacity = capacity;
            this.buffer = new Transition[capacity];
            this.position = 0;
            this.size = 0;

            // Pre-allocate transitions
            for (int i = 0; i < capacity; i++) {
                buffer[i] = new Transition();
            }
        }

        /**
         * Adds a transition to the buffer.
         */
        public void add(NdArray state, int action, double reward, NdArray nextState, boolean done) {
            buffer[position].state = state.copy();
            buffer[position].action = action;
            buffer[position].reward = reward;
            buffer[position].nextState = nextState.copy();
            buffer[position].done = done;

            position = (position + 1) % capacity;
            if (size < capacity) {
                size++;
            }
        }

        /**
         * Samples a batch of transitions from the buffer.
         */
        public Transition[] sample(int batchSize, Random random) {
            int count = Math.min(batchSize, size);
            Transition[] batch = new Transition[count];
            for (int i = 0; i < count; i++) {
                int idx = random.nextInt(size);
                batch[i] = buffer[idx];
            }
            return batch;
        }

        /**
         * Returns the current size of the buffer.
         */
        public int size() {
            return size;
        }

        /**
         * Transition data structure.
         */
        private static class Transition {
            NdArray state;
            int action;
            double reward;
            NdArray nextState;
            boolean done;
        }
    }
}
