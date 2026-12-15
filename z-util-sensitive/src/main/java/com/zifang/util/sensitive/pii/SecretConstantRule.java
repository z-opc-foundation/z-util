package com.zifang.util.sensitive.pii;

import com.zifang.util.sensitive.SensitiveType;

/**
 * 代码里的疑似密钥常量（回灌自 z-security-sense {@code secret_constant}，凭据的第二道防线）。
 * <p>
 * 形如 {@code SECRET = "...."} / {@code PRIVATE_KEY = "...."} / {@code ACCESS_KEY = "...."}；
 * 报出来的是引号里的**值**（捕获组 1）。
 */
public class SecretConstantRule extends PiiRule {

    private static final String REGEX =
            "(?i)\\b(?:SECRET|PRIVATE_KEY|ACCESS_KEY)\\b\\s*=\\s*[\"']([^\"']{8,128})[\"']";

    public SecretConstantRule() {
        this("secret_constant");
    }

    public SecretConstantRule(String tag) {
        super(REGEX, tag, 1);
    }

    @Override
    public SensitiveType type() {
        return SensitiveType.CUSTOM;
    }

    @Override
    protected boolean accept(String candidate) {
        return candidate != null && candidate.length() >= 8;
    }
}
