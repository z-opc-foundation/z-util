package com.zifang.util.db.dtx;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * TCC 执行结果。
 */
public class TccResult {

    private final boolean success;
    private final List<String> tried;
    private final List<String> confirmed;
    private final List<String> cancelled;
    private final List<Throwable> errors;

    TccResult(boolean success, List<String> tried, List<String> confirmed,
              List<String> cancelled, List<Throwable> errors) {
        this.success = success;
        this.tried = Collections.unmodifiableList(new ArrayList<>(tried));
        this.confirmed = Collections.unmodifiableList(new ArrayList<>(confirmed));
        this.cancelled = Collections.unmodifiableList(new ArrayList<>(cancelled));
        this.errors = Collections.unmodifiableList(new ArrayList<>(errors));
    }

    public boolean isSuccess() {
        return success;
    }

    public List<String> tried() {
        return tried;
    }

    public List<String> confirmed() {
        return confirmed;
    }

    public List<String> cancelled() {
        return cancelled;
    }

    public List<Throwable> errors() {
        return errors;
    }
}
