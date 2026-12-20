package com.zifang.util.db.dtx;

/**
 * 分布式事务通用异常。
 */
public class DtxException extends RuntimeException {

    public DtxException(String message) {
        super(message);
    }

    public DtxException(String message, Throwable cause) {
        super(message, cause);
    }
}
