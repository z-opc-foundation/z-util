package com.zifang.util.core.lang;

/**
 * 整数运算辅助（对标 Guava IntMath）：饱和运算与安全向上取整。
 */
public final class IntMath {

    private IntMath() {
    }

    public static int saturatedAdd(int a, int b) {
        long sum = (long) a + (long) b;
        return sum > Integer.MAX_VALUE ? Integer.MAX_VALUE : (sum < Integer.MIN_VALUE ? Integer.MIN_VALUE : (int) sum);
    }

    public static int saturatedSubtract(int a, int b) {
        long diff = (long) a - (long) b;
        return diff > Integer.MAX_VALUE ? Integer.MAX_VALUE : (diff < Integer.MIN_VALUE ? Integer.MIN_VALUE : (int) diff);
    }

    public static int saturatedMultiply(int a, int b) {
        long prod = (long) a * (long) b;
        return prod > Integer.MAX_VALUE ? Integer.MAX_VALUE : (prod < Integer.MIN_VALUE ? Integer.MIN_VALUE : (int) prod);
    }

    public static int saturatedPow(int base, int exponent) {
        Preconditions.checkArgument(exponent >= 0, "exponent (%s) must be >= 0", exponent);
        if (exponent == 0) {
            return 1;
        }
        if (base == 0) {
            return 0;
        }
        if (base == 1) {
            return 1;
        }
        if (base == -1) {
            return (exponent & 1) == 0 ? 1 : -1;
        }
        if (base == Integer.MIN_VALUE) {
            return (exponent & 1) == 0 ? saturatedPow(1 << 30, exponent) : Integer.MIN_VALUE;
        }
        if (base < 0) {
            int result = saturatedPow(-base, exponent);
            if ((exponent & 1) == 0) {
                return result;
            }
            return result == Integer.MAX_VALUE ? Integer.MIN_VALUE : -result;
        }
        long result = 1;
        long b = base;
        int exp = exponent;
        while (exp > 0) {
            if ((exp & 1) == 1) {
                result *= b;
                if (result > Integer.MAX_VALUE) {
                    return Integer.MAX_VALUE;
                }
            }
            exp >>= 1;
            if (exp > 0) {
                b *= b;
                if (b > Integer.MAX_VALUE) {
                    b = Integer.MAX_VALUE;
                }
            }
        }
        return (int) result;
    }

    public static int divide(int p, int q, java.math.RoundingMode mode) {
        Preconditions.checkNotNull(mode, "mode");
        Preconditions.checkArgument(q != 0, "divisor (%s) must not be 0", q);
        Preconditions.checkArgument(p != Integer.MIN_VALUE || q != -1, "overflow: %s / %s", p, q);
        switch (mode) {
            case UNNECESSARY:
                Preconditions.checkArgument(p % q == 0, "rounding necessary");
                return p / q;
            case DOWN:
                return p / q;
            case UP:
                return p % q == 0 ? p / q : p / q + ((p ^ q) >= 0 ? 1 : -1);
            case FLOOR: {
                int q0 = p / q;
                if (p % q != 0 && ((p ^ q) < 0)) {
                    q0--;
                }
                return q0;
            }
            case CEILING: {
                int q0 = p / q;
                if (p % q != 0 && ((p ^ q) >= 0)) {
                    q0++;
                }
                return q0;
            }
            case HALF_DOWN:
            case HALF_UP:
            case HALF_EVEN: {
                int q0 = p / q;
                int rem = p % q;
                if (rem == 0) {
                    return q0;
                }
                long absRem = Math.abs((long) rem);
                long absQ = Math.abs((long) q);
                long cmpRemToHalfDivisor = absRem - (absQ - absRem);
                if (cmpRemToHalfDivisor == 0) {
                    int rounded = mode == java.math.RoundingMode.HALF_UP
                            ? q0 + ((p ^ q) >= 0 ? 1 : -1)
                            : (mode == java.math.RoundingMode.HALF_EVEN ? (q0 & 1) == 0 ? q0 : q0 + ((p ^ q) >= 0 ? 1 : -1) : q0);
                    return rounded;
                }
                return cmpRemToHalfDivisor > 0 ? q0 + ((p ^ q) >= 0 ? 1 : -1) : q0;
            }
            default:
                throw new AssertionError("impossible");
        }
    }
}
