package com.zifang.util.core.lang.collection;

import com.zifang.util.core.lang.Preconditions;

import java.util.Comparator;

/**
 * 不可变区间（对标 Guava Range）：支持开闭边界、包含判定、交集、并集跨度和比较。
 *
 * @param <T> 可比较类型
 */
public final class Range<T extends Comparable> {

    private final T lower;

    private final BoundType lowerType;

    private final T upper;

    private final BoundType upperType;

    private Range(T lower, BoundType lowerType, T upper, BoundType upperType) {
        this.lower = lower;
        this.lowerType = lowerType == null ? BoundType.CLOSED : lowerType;
        this.upper = upper;
        this.upperType = upperType == null ? BoundType.CLOSED : upperType;
        if (lower != null && upper != null) {
            int cmp = compare(lower, upper);
            Preconditions.checkArgument(cmp < 0 || (cmp == 0
                            && this.lowerType == BoundType.CLOSED && this.upperType == BoundType.CLOSED),
                    "Invalid range: %s..%s", lower, upper);
        }
    }

    public static <C extends Comparable> Range<C> closed(C lower, C upper) {
        return new Range<>(lower, BoundType.CLOSED, upper, BoundType.CLOSED);
    }

    public static <C extends Comparable> Range<C> closedOpen(C lower, C upper) {
        return new Range<>(lower, BoundType.CLOSED, upper, BoundType.OPEN);
    }

    public static <C extends Comparable> Range<C> open(C lower, C upper) {
        return new Range<>(lower, BoundType.OPEN, upper, BoundType.OPEN);
    }

    public static <C extends Comparable> Range<C> openClosed(C lower, C upper) {
        return new Range<>(lower, BoundType.OPEN, upper, BoundType.CLOSED);
    }

    public static <C extends Comparable> Range<C> atLeast(C lower) {
        Preconditions.checkNotNull(lower, "lower");
        return new Range<>(lower, BoundType.CLOSED, null, BoundType.OPEN);
    }

    public static <C extends Comparable> Range<C> greaterThan(C lower) {
        Preconditions.checkNotNull(lower, "lower");
        return new Range<>(lower, BoundType.OPEN, null, BoundType.OPEN);
    }

    public static <C extends Comparable> Range<C> atMost(C upper) {
        Preconditions.checkNotNull(upper, "upper");
        return new Range<>(null, BoundType.OPEN, upper, BoundType.CLOSED);
    }

    public static <C extends Comparable> Range<C> lessThan(C upper) {
        Preconditions.checkNotNull(upper, "upper");
        return new Range<>(null, BoundType.OPEN, upper, BoundType.OPEN);
    }

    public static <C extends Comparable> Range<C> all() {
        return new Range<>(null, BoundType.OPEN, null, BoundType.OPEN);
    }

    public static <C extends Comparable> Range<C> singleton(C value) {
        Preconditions.checkNotNull(value, "value");
        return closed(value, value);
    }

    public static <C extends Comparable> Range<C> range(C lower, BoundType lowerType, C upper, BoundType upperType) {
        Preconditions.checkNotNull(lowerType, "lowerType");
        Preconditions.checkNotNull(upperType, "upperType");
        return new Range<>(lower, lowerType, upper, upperType);
    }

    public T lowerEndpoint() {
        return lower;
    }

    public BoundType lowerBoundType() {
        return lowerType;
    }

    public T upperEndpoint() {
        return upper;
    }

    public BoundType upperBoundType() {
        return upperType;
    }

    public boolean isConnected(Range<T> other) {
        Preconditions.checkNotNull(other, "other");
        return connects(lower, lowerType, other.upper, other.upperType)
                && connects(other.lower, other.lowerType, upper, upperType);
    }

    public boolean contains(T value) {
        Preconditions.checkNotNull(value, "value");
        if (lower != null) {
            int cmp = compare(value, lower);
            if (cmp < 0 || (cmp == 0 && lowerType == BoundType.OPEN)) {
                return false;
            }
        }
        if (upper != null) {
            int cmp = compare(value, upper);
            return cmp < 0 || (cmp == 0 && upperType == BoundType.CLOSED);
        }
        return true;
    }

    public boolean encloses(Range<T> other) {
        Preconditions.checkNotNull(other, "other");
        return lowerEncloses(other) && upperEncloses(other);
    }

    private boolean lowerEncloses(Range<T> other) {
        if (lower == null) {
            return true;
        }
        if (other.lower == null) {
            return false;
        }
        int cmp = compare(lower, other.lower);
        if (cmp != 0) {
            return cmp < 0;
        }
        return lowerType == BoundType.CLOSED || other.lowerType == BoundType.OPEN;
    }

    private boolean upperEncloses(Range<T> other) {
        if (upper == null) {
            return true;
        }
        if (other.upper == null) {
            return false;
        }
        int cmp = compare(upper, other.upper);
        if (cmp != 0) {
            return cmp > 0;
        }
        return upperType == BoundType.CLOSED || other.upperType == BoundType.OPEN;
    }

    public Range<T> intersection(Range<T> connectedRange) {
        Preconditions.checkNotNull(connectedRange, "connectedRange");
        Preconditions.checkArgument(isConnected(connectedRange), "Disconnected range: %s", connectedRange);
        T newLower;
        BoundType newLowerType;
        if (lower == null) {
            newLower = connectedRange.lower;
            newLowerType = connectedRange.lowerType;
        } else if (connectedRange.lower == null) {
            newLower = lower;
            newLowerType = lowerType;
        } else {
            int cmp = compare(lower, connectedRange.lower);
            if (cmp > 0) {
                newLower = lower;
                newLowerType = lowerType;
            } else if (cmp < 0) {
                newLower = connectedRange.lower;
                newLowerType = connectedRange.lowerType;
            } else {
                newLower = lower;
                newLowerType = (lowerType == BoundType.OPEN || connectedRange.lowerType == BoundType.OPEN)
                        ? BoundType.OPEN : BoundType.CLOSED;
            }
        }
        T newUpper;
        BoundType newUpperType;
        if (upper == null) {
            newUpper = connectedRange.upper;
            newUpperType = connectedRange.upperType;
        } else if (connectedRange.upper == null) {
            newUpper = upper;
            newUpperType = upperType;
        } else {
            int cmp = compare(upper, connectedRange.upper);
            if (cmp < 0) {
                newUpper = upper;
                newUpperType = upperType;
            } else if (cmp > 0) {
                newUpper = connectedRange.upper;
                newUpperType = connectedRange.upperType;
            } else {
                newUpper = upper;
                newUpperType = (upperType == BoundType.OPEN || connectedRange.upperType == BoundType.OPEN)
                        ? BoundType.OPEN : BoundType.CLOSED;
            }
        }
        return new Range<>(newLower, newLowerType, newUpper, newUpperType);
    }

    public Range<T> span(Range<T> other) {
        Preconditions.checkNotNull(other, "other");
        T newLower;
        BoundType newLowerType;
        if (other.lower == null) {
            newLower = other.lower;
            newLowerType = other.lowerType;
        } else if (lower == null) {
            newLower = lower;
            newLowerType = lowerType;
        } else {
            int cmp = compare(lower, other.lower);
            if (cmp < 0) {
                newLower = lower;
                newLowerType = lowerType;
            } else if (cmp > 0) {
                newLower = other.lower;
                newLowerType = other.lowerType;
            } else {
                newLower = lower;
                newLowerType = (lowerType == BoundType.CLOSED || other.lowerType == BoundType.CLOSED)
                        ? BoundType.CLOSED : BoundType.OPEN;
            }
        }
        T newUpper;
        BoundType newUpperType;
        if (other.upper == null) {
            newUpper = other.upper;
            newUpperType = other.upperType;
        } else if (upper == null) {
            newUpper = upper;
            newUpperType = upperType;
        } else {
            int cmp = compare(upper, other.upper);
            if (cmp > 0) {
                newUpper = upper;
                newUpperType = upperType;
            } else if (cmp < 0) {
                newUpper = other.upper;
                newUpperType = other.upperType;
            } else {
                newUpper = upper;
                newUpperType = (upperType == BoundType.CLOSED || other.upperType == BoundType.CLOSED)
                        ? BoundType.CLOSED : BoundType.OPEN;
            }
        }
        return new Range<>(newLower, newLowerType, newUpper, newUpperType);
    }

    public boolean isEmpty() {
        return lower != null && upper != null && compare(lower, upper) == 0
                && !(lowerType == BoundType.CLOSED && upperType == BoundType.CLOSED);
    }

    @SuppressWarnings("unchecked")
    private int compare(T a, T b) {
        return ((Comparable<T>) a).compareTo(b);
    }

    private static <C extends Comparable> boolean connects(C lower, BoundType lowerType,
                                                          C upper, BoundType upperType) {
        if (lower == null || upper == null) {
            return true;
        }
        int cmp = lower.compareTo(upper);
        return cmp < 0 || (cmp == 0 && lowerType == BoundType.CLOSED && upperType == BoundType.CLOSED);
    }

    @Override
    public boolean equals(Object obj) {
        if (this == obj) {
            return true;
        }
        if (!(obj instanceof Range)) {
            return false;
        }
        Range<?> other = (Range<?>) obj;
        return ((lower == null && other.lower == null) || (lower != null && lower.equals(other.lower)))
                && lowerType == other.lowerType
                && ((upper == null && other.upper == null) || (upper != null && upper.equals(other.upper)))
                && upperType == other.upperType;
    }

    @Override
    public int hashCode() {
        int h = 0;
        h = 31 * h + (lower == null ? 0 : lower.hashCode());
        h = 31 * h + lowerType.hashCode();
        h = 31 * h + (upper == null ? 0 : upper.hashCode());
        h = 31 * h + upperType.hashCode();
        return h;
    }

    @Override
    public String toString() {
        String left = lower == null ? "(-∞" : (lowerType == BoundType.CLOSED ? "[" : "(") + lower;
        String right = upper == null ? "+∞)" : upper + (upperType == BoundType.CLOSED ? "]" : ")");
        return left + ".." + right;
    }
}
