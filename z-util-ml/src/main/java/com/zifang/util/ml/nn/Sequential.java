package com.zifang.util.ml.nn;

import com.zifang.util.math.array.NdArray;

import java.util.ArrayList;
import java.util.List;

/**
 * Sequential container that chains modules in order.
 * Data flows through each module sequentially.
 */
public class Sequential extends Module {

    private final List<Module> modules = new ArrayList<>();
    private final List<List<String>> moduleParameterKeys = new ArrayList<>();
    private final List<List<String>> moduleParameterNames = new ArrayList<>();

    /**
     * Sequential方法。
     * * @param modules Module...类型参数
     */
    public Sequential(Module... modules) {
        for (Module module : modules) {
            add(module);
        }
    }

    /**
     * Adds a module to the sequential container
     */
    public void add(Module module) {
        int moduleIndex = modules.size();
        modules.add(module);
        List<String> keys = new ArrayList<>();
        List<String> childNames = new ArrayList<>();
        for (java.util.Map.Entry<String, NdArray> entry : module.namedParameters().entrySet()) {
            String key = "m" + moduleIndex + "." + entry.getKey();
            registerParameter(key, entry.getValue());
            keys.add(key);
            childNames.add(entry.getKey());
        }
        moduleParameterKeys.add(keys);
        moduleParameterNames.add(childNames);
    }

    @Override
    /**
     * forward方法。
     *      * @param input NdArray类型参数
     * @return NdArray类型返回值
     */
    public NdArray forward(NdArray input) {
        NdArray current = input;
        for (Module module : modules) {
            current = module.forward(current);
        }
        return current;
    }

    @Override
    /**
     * backward方法。
     *      * @param gradOutput NdArray类型参数
     * @return NdArray类型返回值
     */
    public NdArray backward(NdArray gradOutput) {
        NdArray grad = gradOutput;

        // Backward through modules in reverse order
        for (int i = modules.size() - 1; i >= 0; i--) {
            Module module = modules.get(i);
            grad = module.backward(grad);
        }
        // Expose child gradients under this container's registered parameter names
        for (int i = 0; i < modules.size(); i++) {
            Module module = modules.get(i);
            List<String> keys = moduleParameterKeys.get(i);
            List<String> childNames = moduleParameterNames.get(i);
            for (int k = 0; k < keys.size(); k++) {
                gradients.put(keys.get(k), module.getGradient(childNames.get(k)));
            }
        }
        return grad;
    }

    @Override
    public void zeroGrad() {
        super.zeroGrad();
        for (Module module : modules) {
            module.zeroGrad();
        }
    }

    @Override
    /**
     * train方法。
     */
    public void train() {
        super.train();
        for (Module module : modules) {
            module.train();
        }
    }

    @Override
    /**
     * eval方法。
     */
    public void eval() {
        super.eval();
        for (Module module : modules) {
            module.eval();
        }
    }

    /**
     * Returns the number of modules in the sequential container
     */
    public int size() {
        return modules.size();
    }

    /**
     * Returns the module at the given index
     */
    public Module get(int index) {
        return modules.get(index);
    }
}
