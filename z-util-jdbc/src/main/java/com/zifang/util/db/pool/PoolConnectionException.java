package com.zifang.util.db.pool;

import java.sql.SQLException;

/**
 * 底层物理连接创建/校验失败时在对象池工厂内部传递的运行时异常。
 */
class PoolConnectionException extends RuntimeException {

    PoolConnectionException(String message, SQLException cause) {
        super(message, cause);
    }

    SQLException getSqlException() {
        Throwable t = getCause();
        return t instanceof SQLException ? (SQLException) t : new SQLException(getMessage(), t);
    }
}
