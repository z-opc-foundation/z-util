package com.zifang.util.math.distribution;

/**
 * 分布公共工具：通过二分法求逆 CDF。
 */
public final class DistributionUtils {

    private static final double DEFAULT_TOL = 1.0e-12;

    private DistributionUtils() {
    }

    public static double inverseCdf(RealDistribution distribution, double p, double lower, double upper) {
        validateProbability(p);
        double lo = lower;
        double hi = upper;
        while (distribution.cdf(lo) > p && lo > -1.0e300) {
            lo = lo <= 0 ? lo * 2 : lo / 2;
            lo = Math.max(lo, -1.0e300);
            if (lo == -1.0e300 || lo == 0) {
                break;
            }
        }
        while (distribution.cdf(hi) < p && hi < 1.0e300) {
            hi = hi >= 0 ? hi * 2 : hi / 2;
            hi = Math.min(hi, 1.0e300);
            if (hi == 1.0e300 || hi == 0) {
                break;
            }
        }
        for (int i = 0; i < 200; i++) {
            double mid = 0.5 * (lo + hi);
            double cdf = distribution.cdf(mid);
            if (Math.abs(cdf - p) <= DEFAULT_TOL || Math.abs(hi - lo) <= DEFAULT_TOL * Math.max(1.0, Math.abs(mid))) {
                return mid;
            }
            if (cdf < p) {
                lo = mid;
            } else {
                hi = mid;
            }
        }
        return 0.5 * (lo + hi);
    }

    public static void validateProbability(double p) {
        if (Double.isNaN(p) || p < 0.0 || p > 1.0) {
            throw new IllegalArgumentException("probability must be in [0, 1]: " + p);
        }
    }
}
