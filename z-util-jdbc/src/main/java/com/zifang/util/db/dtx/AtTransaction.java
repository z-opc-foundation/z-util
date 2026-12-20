package com.zifang.util.db.dtx;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * AT 事务定义：有序的 {@link AtAction} 列表。
 */
public class AtTransaction {

    private final String name;
    private final List<AtAction> actions = new ArrayList<>();

    public AtTransaction(String name) {
        this.name = name == null || name.isEmpty() ? "at-tx" : name;
    }

    public static AtTransaction named(String name) {
        return new AtTransaction(name);
    }

    public AtTransaction action(AtAction action) {
        if (action == null) {
            throw new IllegalArgumentException("action 不能为空");
        }
        actions.add(action);
        return this;
    }

    public String name() {
        return name;
    }

    public List<AtAction> actions() {
        return Collections.unmodifiableList(actions);
    }
}
