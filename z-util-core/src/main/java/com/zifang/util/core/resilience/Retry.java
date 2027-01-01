package com.zifang.util.core.resilience;

import java.util.Objects;
import java.util.concurrent.Callable;
import java.util.concurrent.ThreadLocalRandom;
import java.util.function.Predicate;

/**
 * 重试器（对标 Spring Retry / Failsafe）。
 *
 * <p>默认对 {@link RuntimeException} 重试 3 次（含首次），使用 100ms 固定退避；
 * 耗尽或命中不可重试异常时原样抛出最后一次异常，保留异常类型与栈信息。
 */
public final class Retry {

    private final int maxAttempts;
    private final Backoff backoff;
    private final Predicate<Throwable> retryPredicate;

    private Retry(Builder builder) {
        this.maxAttempts = builder.maxAttempts;
        this.backoff = builder.backoff;
        this.retryPredicate = builder.retryPredicate;
    }

    public static Builder builder() {
        return new Builder();
    }

    /**
     * 执行带重试的操作。中断与 {@link Error} 不重试，保留中断标记并直接传播。
     *
     * @throws Exception 操作最后一次失败的异常
     */
    public <T> T execute(Callable<T> action) throws Exception {
        Objects.requireNonNull(action, "action");
        for (int attempt = 1; ; attempt++) {
            try {
                return action.call();
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                throw e;
            } catch (Exception e) {
                if (attempt >= maxAttempts || !retryPredicate.test(e)) {
                    throw e;
                }
                long delayMillis = backoff.delayMillis(attempt);
                if (delayMillis > 0) {
                    try {
                        Thread.sleep(delayMillis);
                    } catch (InterruptedException interrupted) {
                        Thread.currentThread().interrupt();
                        throw interrupted;
                    }
                }
            }
        }
    }

    /** 退避策略，返回第 {@code attempt} 次失败后应等待的毫秒数（attempt 从 1 开始）。 */
    @FunctionalInterface
    public interface Backoff {
        long delayMillis(int attempt);
    }

    /** 固定间隔退避。 */
    public static final class FixedBackoff implements Backoff {
        private final long baseMillis;

        public FixedBackoff(long baseMillis) {
            if (baseMillis < 0) {
                throw new IllegalArgumentException("baseMillis must be >= 0");
            }
            this.baseMillis = baseMillis;
        }

        @Override
        public long delayMillis(int attempt) {
            return baseMillis;
        }
    }

    /** 指数退避，可选半幅加性 jitter（[delay/2, delay]）。 */
    public static final class ExponentialBackoff implements Backoff {
        private final long baseMillis;
        private final double multiplier;
        private final long maxMillis;
        private final boolean jitter;

        public ExponentialBackoff(long baseMillis, double multiplier, long maxMillis) {
            this(baseMillis, multiplier, maxMillis, false);
        }

        public ExponentialBackoff(long baseMillis, double multiplier, long maxMillis, boolean jitter) {
            if (baseMillis < 0) {
                throw new IllegalArgumentException("baseMillis must be >= 0");
            }
            if (!(multiplier >= 1.0) || Double.isInfinite(multiplier)) {
                throw new IllegalArgumentException("multiplier must be finite and >= 1.0");
            }
            if (maxMillis < 0) {
                throw new IllegalArgumentException("maxMillis must be >= 0");
            }
            this.baseMillis = baseMillis;
            this.multiplier = multiplier;
            this.maxMillis = maxMillis;
            this.jitter = jitter;
        }

        @Override
        public long delayMillis(int attempt) {
            if (attempt < 1) {
                throw new IllegalArgumentException("attempt must be >= 1");
            }
            double raw = baseMillis * Math.pow(multiplier, attempt - 1);
            long delay = (long) Math.min(raw, maxMillis);
            if (jitter && delay > 0) {
                long low = delay / 2;
                long span = delay - low + 1;
                delay = low + ThreadLocalRandom.current().nextLong(span);
            }
            return delay;
        }
    }

    public static final class Builder {
        private int maxAttempts = 3;
        private Backoff backoff = new FixedBackoff(100L);
        private Predicate<Throwable> retryPredicate = e -> e instanceof RuntimeException;

        public Builder maxAttempts(int n) {
            if (n < 1) {
                throw new IllegalArgumentException("maxAttempts must be >= 1");
            }
            this.maxAttempts = n;
            return this;
        }

        public Builder backoff(Backoff backoff) {
            this.backoff = Objects.requireNonNull(backoff, "backoff");
            return this;
        }

        @SafeVarargs
        public final Builder retryOn(Class<? extends Throwable>... types) {
            if (types == null || types.length == 0) {
                throw new IllegalArgumentException("at least one exception type is required");
            }
            for (Class<? extends Throwable> type : types) {
                Objects.requireNonNull(type, "exception type");
            }
            this.retryPredicate = t -> {
                for (Class<? extends Throwable> type : types) {
                    if (type.isInstance(t)) {
                        return true;
                    }
                }
                return false;
            };
            return this;
        }

        public Builder retryIf(Predicate<Throwable> predicate) {
            this.retryPredicate = Objects.requireNonNull(predicate, "retryIf predicate");
            return this;
        }

        public Retry build() {
            return new Retry(this);
        }
    }
}
