package com.zifang.util.ml.ga;

import java.util.Objects;
import java.util.Random;
import java.util.concurrent.atomic.AtomicLong;

/**
 * 个体 - 代表种群中的单个成员
 */
public class Individual {

    private static final AtomicLong SEED_COUNTER = new AtomicLong(42L);
    private final Object[] chromosome;
    private double fitness = -1;
    private Random random = new Random(SEED_COUNTER.getAndIncrement());

    /** Sets the seed for this individual's gene randomization RNG. */
    public void setSeed(long seed) {
        this.random = new Random(seed);
    }

    /**
     * 构造一个具有指定染色体长度的个体
     *
     * @param length 染色体长度
     */
    public Individual(int length) {
        this.chromosome = new Object[length];
    }

    /**
     * 构造一个具有给定染色体的个体
     *
     * @param chromosome 染色体数组，不能为null
     */
    public Individual(Object[] chromosome) {
        this.chromosome = Objects.requireNonNull(chromosome);
    }

    /**
     * 获取染色体的长度
     *
     * @return 染色体长度
     */
    public int length() {
        return chromosome.length;
    }

    /**
     * 获取指定位置的基因
     *
     * @param index 基因索引
     * @return 基因值
     */
    public Object getGene(int index) {
        return chromosome[index];
    }

    /**
     * 设置指定位置的基因
     *
     * @param index 基因索引
     * @param gene  基因值
     */
    public void setGene(int index, Object gene) {
        chromosome[index] = gene;
    }

    /**
     * 创建当前个体的深拷贝
     *
     * @return 个体的副本
     */
    public Individual copy() {
        Individual result = new Individual(this.chromosome.length);
        for (int i = 0; i < chromosome.length; i++) {
            result.setGene(i, this.chromosome[i]);
        }
        result.fitness = this.fitness;
        return result;
    }

    /**
     * 随机初始化个体的基因。
     * <p>
     * 默认按染色体中已出现的基因类型生成同类型随机值：{@link Boolean} 取随机布尔，
     * {@link Double}/{@link Float} 取 [0,1) 随机小数，整数类型取 0/1；若染色体为空或
     * 全是 null，则默认生成 0/1 整数基因（与 {@link BinaryGenotype} 的默认语义一致）。
     * 子类如有更具体的基因域（如范围整数、字符等）应覆写本方法。
     * </p>
     */
    public void randomize() {
        Class<?> geneType = detectGeneType();
        for (int i = 0; i < chromosome.length; i++) {
            Object existing = chromosome[i];
            Class<?> type = existing != null ? existing.getClass() : geneType;
            if (type == Boolean.class) {
                chromosome[i] = random.nextBoolean();
            } else if (type == Double.class) {
                chromosome[i] = random.nextDouble();
            } else if (type == Float.class) {
                chromosome[i] = random.nextFloat();
            } else if (type == Long.class) {
                chromosome[i] = random.nextBoolean() ? 1L : 0L;
            } else if (type == Short.class) {
                chromosome[i] = (short) (random.nextBoolean() ? 1 : 0);
            } else if (type == Byte.class) {
                chromosome[i] = (byte) (random.nextBoolean() ? 1 : 0);
            } else {
                chromosome[i] = random.nextBoolean() ? 1 : 0;
            }
        }
    }

    private Class<?> detectGeneType() {
        for (Object gene : chromosome) {
            if (gene != null) {
                return gene.getClass();
            }
        }
        return Integer.class;
    }

    /**
     * 获取个体的适应度值
     *
     * @return 适应度值
     */
    public double getFitness() {
        return fitness;
    }

    /**
     * 设置个体的适应度值
     *
     * @param fitness 适应度值
     */
    public void setFitness(double fitness) {
        this.fitness = fitness;
    }

    @Override
    /**
     * toString方法。
     * @return String类型返回值
     */
    public String toString() {
        StringBuilder sb = new StringBuilder();
        for (Object gene : chromosome) {
            sb.append(gene);
        }
        return sb.toString();
    }
}