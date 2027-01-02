package com.zifang.util.math.window;

import com.zifang.util.math.series.Series;

/**
 * EWM (Exponentially Weighted Moving) 类 - 指数加权移动窗口计算
 * 对标 pandas.Series.ewm
 */
public class EWM {

    private final Series series;
    private final double alpha;
    private final double com;
    private final double span;
    private final double halflife;
    private final boolean adjust;
    private final boolean ignoreNaN;
    private final int minPeriods;

    public EWM(Series series, double alpha) {
        this(series, alpha, -1, -1, -1, true, false, 0);
    }

    public EWM(Series series, double alpha, double com, double span, double halflife,
               boolean adjust, boolean ignoreNaN, int minPeriods) {
        double a = alpha;
        if (!(a > 0.0 && a <= 1.0)) {
            if (com >= 0) {
                a = 1.0 / (1.0 + com);
            } else if (span >= 1) {
                a = 2.0 / (span + 1.0);
            } else if (halflife > 0) {
                a = 1.0 - Math.exp(-Math.log(2.0) / halflife);
            } else {
                throw new IllegalArgumentException("alpha must be in (0, 1]");
            }
        }
        if (!(a > 0.0 && a <= 1.0)) {
            throw new IllegalArgumentException("alpha must be in (0, 1]");
        }
        if (minPeriods < 0) {
            throw new IllegalArgumentException("minPeriods must be >= 0");
        }
        this.series = series;
        this.alpha = a;
        this.com = com;
        this.span = span;
        this.halflife = halflife;
        this.adjust = adjust;
        this.ignoreNaN = ignoreNaN;
        this.minPeriods = minPeriods;
    }

    public static EWM com(Series series, double com) {
        if (com < 0) throw new IllegalArgumentException("com must be >= 0");
        double alpha = 1.0 / (1.0 + com);
        return new EWM(series, alpha, com, -1, -1, true, false, 0);
    }

    public static EWM span(Series series, double span) {
        if (span < 1) throw new IllegalArgumentException("span must be >= 1");
        double alpha = 2.0 / (span + 1.0);
        return new EWM(series, alpha, -1, span, -1, true, false, 0);
    }

    public static EWM halflife(Series series, double halflife) {
        if (halflife <= 0) throw new IllegalArgumentException("halflife must be > 0");
        double alpha = 1.0 - Math.exp(-Math.log(2.0) / halflife);
        return new EWM(series, alpha, -1, -1, halflife, true, false, 0);
    }

    private int requiredPeriods() {
        return Math.max(1, minPeriods);
    }

    /** 指数加权移动平均，adjust=true 为加权平均，adjust=false 为递推平滑。 */
    public Series mean() {
        double[] data = series.toArray();
        double[] result = new double[data.length];
        double decay = 1.0 - alpha;
        double num = 0.0;
        double den = 0.0;
        double smooth = 0.0;
        int valid = 0;

        for (int i = 0; i < data.length; i++) {
            boolean isNaN = Double.isNaN(data[i]);
            if (adjust) {
                if (i > 0 && (!ignoreNaN ? true : (!isNaN && valid > 0))) {
                    num *= decay;
                    den *= decay;
                }
                if (isNaN) {
                    result[i] = Double.NaN;
                    continue;
                }
                num += data[i];
                den += 1.0;
                valid++;
                result[i] = valid >= requiredPeriods() ? num / den : Double.NaN;
            } else {
                if (isNaN) {
                    result[i] = Double.NaN;
                    continue;
                }
                valid++;
                if (valid == 1) {
                    smooth = data[i];
                } else {
                    smooth = decay * smooth + alpha * data[i];
                }
                result[i] = valid >= requiredPeriods() ? smooth : Double.NaN;
            }
        }
        return new Series(result, series.index(), series.name(), null);
    }

    /** 指数加权移动方差（默认 bias=false，使用偏差修正）。 */
    public Series var() {
        return var(false);
    }

    public Series var(boolean bias) {
        double[] data = series.toArray();
        double[] result = new double[data.length];
        double decay = 1.0 - alpha;
        double num1 = 0.0;   // sum w*x
        double num2 = 0.0;   // sum w*x^2
        double wSum = 0.0;   // sum w
        double w2Sum = 0.0;  // sum w^2
        int valid = 0;

        for (int i = 0; i < data.length; i++) {
            boolean isNaN = Double.isNaN(data[i]);
            if (adjust) {
                if (i > 0 && (!ignoreNaN ? true : (!isNaN && valid > 0))) {
                    num1 *= decay;
                    num2 *= decay;
                    wSum *= decay;
                    w2Sum *= decay * decay;
                }
                if (isNaN) {
                    result[i] = Double.NaN;
                    continue;
                }
                num1 += data[i];
                num2 += data[i] * data[i];
                wSum += 1.0;
                w2Sum += 1.0;
                valid++;
            } else {
                if (isNaN) {
                    result[i] = Double.NaN;
                    continue;
                }
                if (valid == 0) {
                    num1 = data[i];
                    num2 = data[i] * data[i];
                    wSum = 1.0;
                    w2Sum = 1.0;
                } else {
                    num1 = decay * num1 + alpha * data[i];
                    num2 = decay * num2 + alpha * data[i] * data[i];
                    wSum = decay * wSum + alpha;
                    w2Sum = decay * decay * w2Sum + alpha * alpha;
                }
                valid++;
            }
            if (valid < requiredPeriods()) {
                result[i] = Double.NaN;
                continue;
            }
            double mean = num1 / wSum;
            double m2 = num2 - wSum * mean * mean;
            if (m2 < 0 && m2 > -1e-12 * Math.max(1.0, num2)) m2 = 0.0;
            if (m2 < 0) m2 = 0.0;
            double variance = m2 / wSum;
            if (!bias) {
                double denominator = wSum * wSum - w2Sum;
                if (wSum * wSum - w2Sum > 1e-12 * wSum * wSum) {
                    variance *= (wSum * wSum) / denominator;
                } else {
                    variance = 0.0;
                }
            }
            result[i] = variance;
        }
        return new Series(result, series.index(), series.name(), null);
    }

    public Series std() {
        return std(false);
    }

    public Series std(boolean bias) {
        Series variance = var(bias);
        return variance.apply(x -> Double.isNaN(x) ? Double.NaN : Math.sqrt(Math.max(0.0, x)));
    }

    /** 指数加权移动和。 */
    public Series sum() {
        double[] data = series.toArray();
        double[] result = new double[data.length];
        double decay = 1.0 - alpha;
        double sum = 0.0;
        int valid = 0;

        for (int i = 0; i < data.length; i++) {
            boolean isNaN = Double.isNaN(data[i]);
            if (adjust) {
                if (i > 0 && (!ignoreNaN ? true : (!isNaN && valid > 0))) {
                    sum *= decay;
                }
                if (isNaN) {
                    result[i] = Double.NaN;
                    continue;
                }
                sum += data[i];
                valid++;
                result[i] = valid >= requiredPeriods() ? sum : Double.NaN;
            } else {
                if (isNaN) {
                    result[i] = Double.NaN;
                    continue;
                }
                if (valid == 0) {
                    sum = data[i];
                } else {
                    sum = decay * sum + data[i];
                }
                valid++;
                result[i] = valid >= requiredPeriods() ? sum : Double.NaN;
            }
        }
        return new Series(result, series.index(), series.name(), null);
    }
}
