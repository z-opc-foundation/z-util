package com.zifang.util.core.lang;

import java.util.concurrent.TimeUnit;
import java.util.function.Function;
import java.util.function.Supplier;

/**
 * Supplier 工具（对标 Guava Suppliers）：实例供应、线程安全记忆化、带过期时间记忆化。
 */
public final class Suppliers {

    private Suppliers() {
    }

    public static <T> Supplier<T> ofInstance(T instance) {
        return () -> instance;
    }

    public static <T> Supplier<T> memoize(Supplier<T> delegate) {
        Preconditions.checkNotNull(delegate, "delegate");
        return new MemoizingSupplier<>(delegate);
    }

    public static <T> Supplier<T> memoizeWithExpiration(Supplier<T> delegate, long duration, TimeUnit unit) {
        Preconditions.checkNotNull(delegate, "delegate");
        Preconditions.checkNotNull(unit, "unit");
        return new ExpiringMemoizingSupplier<>(delegate, duration, unit);
    }

    public static <T> Supplier<T> synchronizedSupplier(Supplier<T> delegate) {
        Preconditions.checkNotNull(delegate, "delegate");
        return new SynchronizedSupplier<>(delegate);
    }

    public static <F, T> Supplier<T> compose(Function<? super F, ? extends T> function,
                                             Supplier<? extends F> supplier) {
        Preconditions.checkNotNull(function, "function");
        Preconditions.checkNotNull(supplier, "supplier");
        return () -> function.apply(supplier.get());
    }

    private static final class MemoizingSupplier<T> implements Supplier<T> {
        private final Supplier<T> delegate;
        private volatile boolean initialized;
        private T value;

        MemoizingSupplier(Supplier<T> delegate) {
            this.delegate = delegate;
        }

        @Override
        public T get() {
            if (!initialized) {
                synchronized (this) {
                    if (!initialized) {
                        T t = delegate.get();
                        value = t;
                        initialized = true;
                        return t;
                    }
                }
            }
            return value;
        }

        @Override
        public String toString() {
            return "Suppliers.memoize(" + delegate + ")";
        }
    }

    private static final class ExpiringMemoizingSupplier<T> implements Supplier<T> {
        private final Supplier<T> delegate;
        private final long durationNanos;
        private volatile T value;
        private volatile long expirationNanos;

        ExpiringMemoizingSupplier(Supplier<T> delegate, long duration, TimeUnit unit) {
            this.delegate = delegate;
            this.durationNanos = unit.toNanos(duration);
            Preconditions.checkArgument(durationNanos > 0, "duration (%s %s) must be positive", duration, unit);
        }

        @Override
        public T get() {
            long nanos = expirationNanos;
            long now = System.nanoTime();
            if (nanos == 0 || now - nanos >= 0) {
                synchronized (this) {
                    if (nanos == expirationNanos) {
                        T t = delegate.get();
                        value = t;
                        now = System.nanoTime();
                        expirationNanos = now + durationNanos;
                        if (expirationNanos == 0) {
                            expirationNanos = 1;
                        }
                        return t;
                    }
                }
            }
            return value;
        }

        @Override
        public String toString() {
            return "Suppliers.memoizeWithExpiration(" + delegate + ", " + durationNanos + "ns)";
        }
    }

    private static final class SynchronizedSupplier<T> implements Supplier<T> {
        private final Supplier<T> delegate;

        SynchronizedSupplier(Supplier<T> delegate) {
            this.delegate = delegate;
        }

        @Override
        public synchronized T get() {
            return delegate.get();
        }

        @Override
        public String toString() {
            return "Suppliers.synchronizedSupplier(" + delegate + ")";
        }
    }
}
