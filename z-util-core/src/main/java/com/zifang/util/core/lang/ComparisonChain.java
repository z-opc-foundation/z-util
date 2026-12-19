package com.zifang.util.core.lang;

import java.util.Comparator;

/**
 * 链式比较器（对标 Guava ComparisonChain）：按声明顺序比较，首次非零即短路。
 */
public abstract class ComparisonChain {

    private static final ComparisonChain ACTIVE = new ComparisonChain() {
        @Override
        public ComparisonChain compare(Comparable<?> left, Comparable<?> right) {
            return classify(compareNullSafe(left, right));
        }

        @Override
        @SuppressWarnings({"unchecked", "rawtypes"})
        public ComparisonChain compare(Object left, Object right, Comparator comparator) {
            Preconditions.checkNotNull(comparator, "comparator");
            return classify(comparator.compare(left, right));
        }

        @Override
        public ComparisonChain compare(int left, int right) {
            return classify(Integer.compare(left, right));
        }

        @Override
        public ComparisonChain compare(long left, long right) {
            return classify(Long.compare(left, right));
        }

        @Override
        public ComparisonChain compare(double left, double right) {
            return classify(Double.compare(left, right));
        }

        @Override
        public ComparisonChain compareFalseFirst(boolean left, boolean right) {
            return classify(Boolean.compare(left, right));
        }

        @Override
        public int result() {
            return 0;
        }
    };

    private static final ComparisonChain LESS = new InactiveComparisonChain(-1);

    private static final ComparisonChain GREATER = new InactiveComparisonChain(1);

    private ComparisonChain() {
    }

    public static ComparisonChain start() {
        return ACTIVE;
    }

    public abstract ComparisonChain compare(Comparable<?> left, Comparable<?> right);

    public abstract <T> ComparisonChain compare(T left, T right, Comparator<T> comparator);

    public abstract ComparisonChain compare(int left, int right);

    public abstract ComparisonChain compare(long left, long right);

    public abstract ComparisonChain compare(double left, double right);

    public abstract ComparisonChain compareFalseFirst(boolean left, boolean right);

    public abstract int result();

    private static ComparisonChain classify(int result) {
        return result < 0 ? LESS : result > 0 ? GREATER : ACTIVE;
    }

    @SuppressWarnings("unchecked")
    private static <T extends Comparable<?>> int compareNullSafe(T left, T right) {
        if (left == right) {
            return 0;
        }
        if (left == null) {
            return -1;
        }
        if (right == null) {
            return 1;
        }
        return ((Comparable<Object>) left).compareTo(right);
    }

    private static final class InactiveComparisonChain extends ComparisonChain {
        private final int result;

        InactiveComparisonChain(int result) {
            this.result = result;
        }

        @Override
        public ComparisonChain compare(Comparable<?> left, Comparable<?> right) {
            return this;
        }

        @Override
        public <T> ComparisonChain compare(T left, T right, Comparator<T> comparator) {
            return this;
        }

        @Override
        public ComparisonChain compare(int left, int right) {
            return this;
        }

        @Override
        public ComparisonChain compare(long left, long right) {
            return this;
        }

        @Override
        public ComparisonChain compare(double left, double right) {
            return this;
        }

        @Override
        public ComparisonChain compareFalseFirst(boolean left, boolean right) {
            return this;
        }

        @Override
        public int result() {
            return result;
        }
    }
}
