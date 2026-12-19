package com.zifang.util.core.lang;

/**
 * 对象辅助方法（对标 Guava MoreObjects）：安全 toString、toStringHelper、firstNonNull。
 */
public final class MoreObjects {

    private MoreObjects() {
    }

    public static <T> T firstNonNull(T first, T second) {
        return first != null ? first : Preconditions.checkNotNull(second, "second");
    }

    public static ToStringHelper toStringHelper(Object self) {
        return new ToStringHelper(self.getClass().getSimpleName());
    }

    public static ToStringHelper toStringHelper(Class<?> clazz) {
        return new ToStringHelper(clazz.getSimpleName());
    }

    public static ToStringHelper toStringHelper(String className) {
        return new ToStringHelper(className);
    }

    public static final class ToStringHelper {
        private final StringBuilder builder = new StringBuilder(32);

        private boolean needsSeparator = false;

        private boolean omitNullValues = false;

        private ToStringHelper(String className) {
            Preconditions.checkNotNull(className, "className");
            builder.append(className).append('{');
        }

        private ToStringHelper append(String name, Object value) {
            if (omitNullValues && value == null) {
                return this;
            }
            if (needsSeparator) {
                builder.append(", ");
            }
            builder.append(name).append('=').append(value);
            needsSeparator = true;
            return this;
        }

        public ToStringHelper add(String name, Object value) {
            Preconditions.checkNotNull(name, "name");
            return append(name, value);
        }

        public ToStringHelper add(String name, boolean value) {
            Preconditions.checkNotNull(name, "name");
            return append(name, value);
        }

        public ToStringHelper add(String name, int value) {
            Preconditions.checkNotNull(name, "name");
            return append(name, value);
        }

        public ToStringHelper add(String name, long value) {
            Preconditions.checkNotNull(name, "name");
            return append(name, value);
        }

        public ToStringHelper add(String name, char value) {
            Preconditions.checkNotNull(name, "name");
            return append(name, value);
        }

        public ToStringHelper omitNullValues() {
            this.omitNullValues = true;
            return this;
        }

        @Override
        public String toString() {
            return builder.toString() + '}';
        }
    }
}
