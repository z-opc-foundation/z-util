package com.zifang.util.db.routing;

/**
 * 读写路由目标。
 */
public enum RouteHint {
    /** 主库：读写均可，写操作默认走这里。 */
    MASTER,
    /** 从库：只读路由，仅在显式进入读上下文时生效。 */
    SLAVE
}
