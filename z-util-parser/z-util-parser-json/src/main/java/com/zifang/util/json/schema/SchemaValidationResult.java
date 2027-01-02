package com.zifang.util.json.schema;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * JSON Schema 校验结果：收集全部违规，便于一次反馈多个字段错误。
 */
public final class SchemaValidationResult {

    private static final SchemaValidationResult VALID =
            new SchemaValidationResult(Collections.<SchemaViolation>emptyList());

    private final List<SchemaViolation> violations;

    private SchemaValidationResult(List<SchemaViolation> violations) {
        this.violations = Collections.unmodifiableList(violations);
    }

    public static SchemaValidationResult valid() {
        return VALID;
    }

    public static SchemaValidationResult of(List<SchemaViolation> violations) {
        if (violations == null || violations.isEmpty()) {
            return VALID;
        }
        return new SchemaValidationResult(new ArrayList<>(violations));
    }

    public boolean isValid() {
        return violations.isEmpty();
    }

    public List<SchemaViolation> getViolations() {
        return violations;
    }

    /** 首条违规的可读描述；校验通过返回 null。 */
    public String firstMessage() {
        return violations.isEmpty() ? null : violations.get(0).toString();
    }
}
