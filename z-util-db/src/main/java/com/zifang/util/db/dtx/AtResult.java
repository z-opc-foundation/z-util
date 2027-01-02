package com.zifang.util.db.dtx;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * AT 执行结果。
 */
public class AtResult {

    private final boolean success;
    private final List<String> applied;
    private final List<String> undone;
    private final List<Throwable> errors;

    AtResult(boolean success, List<String> applied, List<String> undone, List<Throwable> errors) {
        this.success = success;
        this.applied = Collections.unmodifiableList(new ArrayList<>(applied));
        this.undone = Collections.unmodifiableList(new ArrayList<>(undone));
        this.errors = Collections.unmodifiableList(new ArrayList<>(errors));
    }

    public boolean isSuccess() {
        return success;
    }

    public List<String> applied() {
        return applied;
    }

    public List<String> undone() {
        return undone;
    }

    public List<Throwable> errors() {
        return errors;
    }
}
