package com.zifang.util.db.sharding.sql;

/**
 * SQL 参数绑定：位置参数 {@code ?}（0 起）与命名参数 {@code :name} 取值。
 */
public interface ParameterBinder {

    /** 第 index 个（0 起）{@code ?} 位置参数的值；未绑定返回 null。 */
    Object valueAt(int index);

    /** 该位置参数是否已绑定（绑定值为 null 与未绑定区分开）。 */
    boolean hasValueAt(int index);

    /** 命名参数值。 */
    Object valueOf(String name);

    /** 命名参数是否已绑定。 */
    boolean hasValueOf(String name);

    ParameterBinder EMPTY = new ParameterBinder() {
        @Override
        public Object valueAt(int index) {
            return null;
        }

        @Override
        public boolean hasValueAt(int index) {
            return false;
        }

        @Override
        public Object valueOf(String name) {
            return null;
        }

        @Override
        public boolean hasValueOf(String name) {
            return false;
        }
    };
}
