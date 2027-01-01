package com.zifang.util.json.schema;

import java.util.Objects;

/**
 * 单条 JSON Schema 校验违规：实例路径、命中的关键字与说明。
 */
public final class SchemaViolation {

    private final String path;
    private final String keyword;
    private final String message;

    public SchemaViolation(String path, String keyword, String message) {
        this.path = path;
        this.keyword = keyword;
        this.message = message;
    }

    public String getPath() {
        return path;
    }

    public String getKeyword() {
        return keyword;
    }

    public String getMessage() {
        return message;
    }

    @Override
    public String toString() {
        return path + " [" + keyword + "]: " + message;
    }

    @Override
    public boolean equals(Object o) {
        if (this == o) return true;
        if (!(o instanceof SchemaViolation)) return false;
        SchemaViolation that = (SchemaViolation) o;
        return Objects.equals(path, that.path)
                && Objects.equals(keyword, that.keyword)
                && Objects.equals(message, that.message);
    }

    @Override
    public int hashCode() {
        return Objects.hash(path, keyword, message);
    }
}
