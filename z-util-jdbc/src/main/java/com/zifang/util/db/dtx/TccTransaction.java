package com.zifang.util.db.dtx;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * TCC 事务定义：有序的参与者列表。
 */
public class TccTransaction {

    private final String name;
    private final List<TccParticipant> participants = new ArrayList<>();

    public TccTransaction(String name) {
        this.name = name == null || name.isEmpty() ? "tcc" : name;
    }

    public static TccTransaction named(String name) {
        return new TccTransaction(name);
    }

    public TccTransaction participant(String id, TccAction action) {
        participants.add(new TccParticipant(id, action));
        return this;
    }

    public String name() {
        return name;
    }

    public List<TccParticipant> participants() {
        return Collections.unmodifiableList(participants);
    }
}
