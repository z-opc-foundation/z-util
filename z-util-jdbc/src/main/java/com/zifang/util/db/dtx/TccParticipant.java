package com.zifang.util.db.dtx;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * TCC 参与者：一个标识 + 一个 {@link TccAction}。
 */
public class TccParticipant {

    private final String id;
    private final TccAction action;

    public TccParticipant(String id, TccAction action) {
        if (id == null || id.isEmpty()) {
            throw new IllegalArgumentException("participant id 不能为空");
        }
        if (action == null) {
            throw new IllegalArgumentException("action 不能为空");
        }
        this.id = id;
        this.action = action;
    }

    public String id() {
        return id;
    }

    public TccAction action() {
        return action;
    }
}
