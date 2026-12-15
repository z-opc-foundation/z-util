package com.zifang.util.sensitive.pii;

import com.zifang.util.sensitive.SensitiveType;

/**
 * 凭据键值对（回灌自 z-security-sense {@code credential_kv}）。
 * <p>
 * 只抓「键=值」形态里明显像凭据的值，避免误伤普通文本：
 * {@code password=...} / {@code api_key: ...} / {@code token=...} 等。
 * <p>
 * 报出来的是**值**（捕获组 1），不是「键=值」整段 —— 脱敏与告警都只关心值。
 */
public class CredentialKvRule extends PiiRule {

    private static final String REGEX =
            "(?i)\\b(?:password|passwd|pwd|secret|token|apikey|api_key|access_key)\\b"
                    + "\\s*[:=]\\s*[\"']?([^\\s\"',;]{6,64})";

    public CredentialKvRule() {
        this("credential_kv");
    }

    public CredentialKvRule(String tag) {
        super(REGEX, tag, 1);
    }

    @Override
    public SensitiveType type() {
        return SensitiveType.CUSTOM;
    }

    @Override
    protected boolean accept(String candidate) {
        return candidate != null && candidate.length() >= 6;
    }
}
