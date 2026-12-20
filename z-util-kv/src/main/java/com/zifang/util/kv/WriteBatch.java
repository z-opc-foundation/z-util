package com.zifang.util.kv;

import java.util.ArrayList;
import java.util.List;

/**
 * 原子写批：put/delete 组合；引擎内所有写都走批量提交，一次 WAL 帧 + 一次序号段。
 * 单批内同一键的多次操作按写入顺序生效。
 */
public final class WriteBatch {

    static final byte TYPE_PUT = 0;
    static final byte TYPE_DELETE = 1;

    static final class Op {
        final byte type;
        final byte[] key;
        final byte[] value;

        Op(byte type, byte[] key, byte[] value) {
            this.type = type;
            this.key = key;
            this.value = value;
        }
    }

    private final List<Op> ops = new ArrayList<>();

    public WriteBatch put(byte[] key, byte[] value) {
        if (key == null || value == null) {
            throw new KvException("put 键值不能为 null");
        }
        ops.add(new Op(TYPE_PUT, key.clone(), value.clone()));
        return this;
    }

    public WriteBatch delete(byte[] key) {
        if (key == null) {
            throw new KvException("delete 键不能为 null");
        }
        ops.add(new Op(TYPE_DELETE, key.clone(), null));
        return this;
    }

    public int count() {
        return ops.size();
    }

    public boolean isEmpty() {
        return ops.isEmpty();
    }

    List<Op> ops() {
        return ops;
    }
}
