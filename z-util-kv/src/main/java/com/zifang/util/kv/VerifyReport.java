package com.zifang.util.kv;

import java.util.Collections;
import java.util.List;

/** 完整性校验结果。 */
public final class VerifyReport {

    private final boolean ok;
    private final int filesChecked;
    private final long entriesChecked;
    private final List<String> errors;

    VerifyReport(boolean ok, int filesChecked, long entriesChecked, List<String> errors) {
        this.ok = ok;
        this.filesChecked = filesChecked;
        this.entriesChecked = entriesChecked;
        this.errors = Collections.unmodifiableList(errors);
    }

    public boolean ok() {
        return ok;
    }

    public int filesChecked() {
        return filesChecked;
    }

    public long entriesChecked() {
        return entriesChecked;
    }

    public List<String> errors() {
        return errors;
    }

    @Override
    public String toString() {
        return "VerifyReport{ok=" + ok + ", filesChecked=" + filesChecked
                + ", entriesChecked=" + entriesChecked + ", errors=" + errors + '}';
    }
}
