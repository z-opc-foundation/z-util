package com.zifang.util.core.lang;

/**
 * 长整数运算辅助（对标 Guava LongMath）：饱和运算与安全除法。
 */
public final class LongMath {

    private LongMath() {
    }

    public static long saturatedAdd(long a, long b) {
        long naiveSum = a + b;
        if (((a ^ b) < 0L) || ((a ^ naiveSum) >= 0L)) {
            return naiveSum;
        }
        return naiveSum < 0L ? Long.MAX_VALUE : Long.MIN_VALUE;
    }

    public static long saturatedSubtract(long a, long b) {
        long naiveDifference = a - b;
        if (((a ^ b) >= 0L) || ((a ^ naiveDifference) >= 0L)) {
            return naiveDifference;
        }
        return naiveDifference < 0L ? Long.MAX_VALUE : Long.MIN_VALUE;
    }

    public static long saturatedMultiply(long a, long b) {
        if (a == 0L || b == 0L) {
            return 0L;
        }
        long result = a * b;
        if (a == Long.MIN_VALUE && b == -1L || b == Long.MIN_VALUE && a == -1L) {
            return Long.MAX_VALUE;
        }
        if (result / a == b && !(a == Long.MIN_VALUE && b == -1L) && !(b == Long.MIN_VALUE && a == -1L)) {
            return result;
        }
        boolean negative = (a < 0L) != (b < 0L);
        return negative ? Long.MIN_VALUE : Long.MAX_VALUE;
    }

    public static long saturatedPow(long base, int exponent) {
        Preconditions.checkArgument(exponent >= 0, "exponent (%s) must be >= 0", exponent);
        if (exponent == 0) {
            return 1L;
        }
        if (base == 0L) {
            return 0L;
        }
        if (base == 1L) {
            return 1L;
        }
        if (base == -1L) {
            return (exponent & 1) == 0 ? 1L : -1L;
        }
        if (base == Long.MIN_VALUE) {
            return (exponent & 1) == 0 ? saturatedPow(1L << 31, exponent) : Long.MIN_VALUE;
        }
        if (base < 0L) {
            long result = saturatedPow(-base, exponent);
            if ((exponent & 1) == 0) {
                return result;
            }
            return result == Long.MAX_VALUE ? Long.MIN_VALUE : -result;
        }
        long result = 1L;
        long b = base;
        int exp = exponent;
        while (exp > 0) {
            if ((exp & 1) == 1) {
                if (b != 0 && result > Long.MAX_VALUE / b) {
                    return Long.MAX_VALUE;
                }
                result *= b;
            }
            exp >>= 1;
            if (exp > 0) {
                if (b > Long.MAX_VALUE / b) {
                    b = Long.MAX_VALUE;
                } else {
                    b *= b;
                }
            }
        }
        return result;
    }

    public static long divide(long p, long q, java.math.RoundingMode mode) {
        Preconditions.checkNotNull(mode, "mode");
        Preconditions.checkArgument(q != 0L, "divisor (%s) must not be 0", q);
        Preconditions.checkArgument(p != Long.MIN_VALUE || q != -1L, "overflow: %s / %s", p, q);
        switch (mode) {
            case UNNECESSARY:
                Preconditions.checkArgument(p % q == 0L, "rounding necessary");
                return p / q;
            case DOWN:
                return p / q;
            case UP:
                return p % q == 0L ? p / q : p / q + ((p ^ q) >= 0L ? 1L : -1L);
            case FLOOR: {
                long q0 = p / q;
                if (p % q != 0L && ((p ^ q) < 0L)) {
                    q0--;
                }
                return q0;
            }
            case CEILING: {
                long q0 = p / q;
                if (p % q != 0L && ((p ^ q) >= 0L)) {
                    q0++;
                }
                return q0;
            }
            case HALF_DOWN:
            case HALF_UP:
            case HALF_EVEN: {
                java.math.BigInteger biP = java.math.BigInteger.valueOf(p);
                java.math.BigInteger biQ = java.math.BigInteger.valueOf(q);
                java.math.BigInteger[] qr = biP.divideAndRemainder(biQ);
                java.math.BigInteger q0 = qr[0];
                java.math.BigInteger rem = qr[1];
                if (rem.signum() == 0) {
                    return q0.longValue();
                }
                java.math.BigInteger twiceRem = rem.abs().shiftLeft(1);
                java.math.BigInteger absQ = biQ.abs();
                int cmp = twiceRem.compareTo(absQ);
                if (cmp == 0) {
                    if (mode == java.math.RoundingMode.HALF_UP) {
                        return q0.add(biP.signum() * biQ.signum() > 0 ? java.math.BigInteger.ONE : java.math.BigInteger.ONE.negate()).longValue();
                    }
                    if (mode == java.math.RoundingMode.HALF_EVEN) {
                        if (!q0.testBit(0)) {
                            return q0.longValue();
                        }
                        return q0.add(biP.signum() * biQ.signum() > 0 ? java.math.BigInteger.ONE : java.math.BigInteger.ONE.negate()).longValue();
                    }
                    return q0.longValue();
                }
                if (cmp > 0) {
                    return q0.add(biP.signum() * biQ.signum() > 0 ? java.math.BigInteger.ONE : java.math.BigInteger.ONE.negate()).longValue();
                }
                return q0.longValue();
            }
            default:
                throw new AssertionError("impossible");
        }
    }
}
