package com.zifang.util.math.primes;

import org.junit.jupiter.api.Test;

import java.util.Arrays;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class PrimesTest {

    @Test
    void primality() {
        int[] primes = {2, 3, 5, 7, 11, 13, 17, 19, 23, 97, 1000000007};
        for (int p : primes) {
            assertTrue(Primes.isPrime(p), "expected prime " + p);
        }
        long[] composites = {-1, 0, 1, 4, 9, 15, 561, 1105, 1000000006L, 1000000007L * 1000000009L};
        for (long c : composites) {
            assertFalse(Primes.isPrime(c), "expected composite " + c);
        }
        assertTrue(Primes.isPrime(2305843009213693951L));
        assertFalse(Primes.isPrime(2305843009213693953L));
    }

    @Test
    void nextPrimeAndSieve() {
        assertEquals(2, Primes.nextPrime(0));
        assertEquals(2, Primes.nextPrime(1));
        assertEquals(3, Primes.nextPrime(2));
        assertEquals(5, Primes.nextPrime(3));
        assertEquals(101, Primes.nextPrime(100));
        assertEquals(101L, Primes.nextPrime(100L));
        assertTrue(Primes.isPrime(Primes.nextPrime(1000000000L)));
        int[] small = Primes.sieve(30);
        assertEquals(10, small.length);
        assertEquals(2, small[0]);
        assertEquals(29, small[9]);
        List<Integer> upTo = Primes.primesUpTo(10);
        assertEquals(Arrays.asList(2, 3, 5, 7), upTo);
        assertEquals(0, Primes.sieve(1).length);
    }

    @Test
    void factorizationAndGcd() {
        Map<Long, Integer> factors = Primes.factorize(360);
        assertEquals(3, factors.size());
        assertEquals(3, factors.get(2L));
        assertEquals(2, factors.get(3L));
        assertEquals(1, factors.get(5L));
        assertEquals(List.of(2L, 2L, 2L, 3L, 3L, 5L), Primes.primeFactors(360));
        assertEquals(List.of(1000000007L), Primes.primeFactors(1000000007L));
        Map<Long, Integer> semiprime = Primes.factorize(1000000007L * 1000000009L);
        assertEquals(2, semiprime.size());
        assertTrue(semiprime.containsKey(1000000007L));
        assertTrue(semiprime.containsKey(1000000009L));
        assertEquals(6L, Primes.gcd(54, 24));
        assertEquals(216L, Primes.lcm(54, 24));
        assertTrue(Primes.factorize(1).isEmpty());
    }
}
