package com.zifang.util.math.primes;

import java.math.BigInteger;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 素数判定、枚举、相邻素数查找与质因数分解。
 */
public final class Primes {

    private static final int[] SMALL_PRIMES = {2, 3, 5, 7, 11, 13, 17, 19, 23, 29, 31, 37, 41, 43, 47, 53,
            59, 61, 67, 71, 73, 79, 83, 89, 97, 101, 103, 107, 109, 113};

    private Primes() {
    }

    public static boolean isPrime(long n) {
        if (n < 2) {
            return false;
        }
        if (n < 4) {
            return true;
        }
        if ((n & 1L) == 0 || n % 3 == 0) {
            return n == 2 || n == 3;
        }
        long d = n - 1;
        int s = 0;
        while ((d & 1L) == 0) {
            d >>= 1;
            s++;
        }
        for (long a : new long[]{2, 325, 9375, 28178, 450775, 9780504, 1795265022}) {
            long base = a % n;
            if (base == 0) {
                continue;
            }
            long x = modPow(base, d, n);
            if (x == 1 || x == n - 1) {
                continue;
            }
            boolean composite = true;
            for (int r = 1; r < s; r++) {
                x = mulMod(x, x, n);
                if (x == n - 1) {
                    composite = false;
                    break;
                }
            }
            if (composite) {
                return false;
            }
        }
        return true;
    }

    public static boolean isPrime(int n) {
        return isPrime((long) n);
    }

    public static int nextPrime(int n) {
        long candidate = Math.max(2L, (long) n + 1);
        if (candidate > Integer.MAX_VALUE) {
            throw new ArithmeticException("next prime overflows int");
        }
        if (candidate > 2 && (candidate & 1L) == 0) {
            candidate++;
        }
        while (!isPrime(candidate)) {
            candidate += candidate == 2 ? 1 : 2;
            if (candidate > Integer.MAX_VALUE) {
                throw new ArithmeticException("next prime overflows int");
            }
        }
        return (int) candidate;
    }

    public static long nextPrime(long n) {
        long candidate = Math.max(2L, n == Long.MAX_VALUE ? n : n + 1);
        if (candidate > 2 && (candidate & 1L) == 0) {
            candidate++;
        }
        while (!isPrime(candidate)) {
            candidate += candidate == 2 ? 1 : 2;
        }
        return candidate;
    }

    public static int[] sieve(int limit) {
        if (limit < 2) {
            return new int[0];
        }
        boolean[] composite = new boolean[limit + 1];
        for (int i = 2; (long) i * i <= limit; i++) {
            if (!composite[i]) {
                for (int j = i * i; j <= limit; j += i) {
                    composite[j] = true;
                }
            }
        }
        int count = 0;
        for (int i = 2; i <= limit; i++) {
            if (!composite[i]) {
                count++;
            }
        }
        int[] result = new int[count];
        int idx = 0;
        for (int i = 2; i <= limit; i++) {
            if (!composite[i]) {
                result[idx++] = i;
            }
        }
        return result;
    }

    public static List<Integer> primesUpTo(int limit) {
        int[] values = sieve(limit);
        List<Integer> list = new ArrayList<>(values.length);
        for (int value : values) {
            list.add(value);
        }
        return list;
    }

    public static Map<Long, Integer> factorize(long n) {
        long x = Math.abs(n);
        if (x < 2) {
            return Collections.emptyMap();
        }
        Map<Long, Integer> factors = new LinkedHashMap<>();
        for (long p = 2; p <= x / p; p += (p == 2 ? 1 : 2)) {
            if (x % p == 0) {
                int count = 0;
                while (x % p == 0) {
                    x /= p;
                    count++;
                }
                factors.put(p, count);
            }
        }
        if (x > 1) {
            factors.put(x, factors.getOrDefault(x, 0) + 1);
        }
        return factors;
    }

    public static List<Long> primeFactors(long n) {
        Map<Long, Integer> factors = factorize(n);
        List<Long> result = new ArrayList<>();
        for (Map.Entry<Long, Integer> entry : factors.entrySet()) {
            for (int i = 0; i < entry.getValue(); i++) {
                result.add(entry.getKey());
            }
        }
        return result;
    }

    public static long gcd(long a, long b) {
        long x = Math.abs(a);
        long y = Math.abs(b);
        while (y != 0) {
            long t = x % y;
            x = y;
            y = t;
        }
        return x;
    }

    public static long lcm(long a, long b) {
        if (a == 0 || b == 0) {
            return 0;
        }
        return Math.abs(a / gcd(a, b) * b);
    }

    private static long modPow(long base, long exponent, long mod) {
        BigInteger b = BigInteger.valueOf(base).mod(BigInteger.valueOf(mod));
        BigInteger e = BigInteger.valueOf(exponent);
        return b.modPow(e, BigInteger.valueOf(mod)).longValue();
    }

    private static long mulMod(long a, long b, long mod) {
        return BigInteger.valueOf(a).multiply(BigInteger.valueOf(b)).mod(BigInteger.valueOf(mod)).longValue();
    }
}
