package com.zifang.util.sensitive;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 默认规则集必须包含凭据键值（credential_kv）与密钥常量（secret_constant）两条规则，
 * 否则 create()/create(dict) 对 password=... 与 PRIVATE_KEY = "..." 完全无感。
 */
class SensitiveDetectorCredentialDefaultsTest {

    @Test
    void defaultRulesDetectCredentialKv() {
        SensitiveResult r = SensitiveDetector.create().detect("日志里 password=abc12345 泄露了");
        assertTrue(r.hasType(SensitiveType.CUSTOM), r.toString());
        assertTrue(r.matches().stream().anyMatch(m -> "credential_kv".equals(m.tag())
                && "abc12345".equals(m.value())), r.toString());
    }

    @Test
    void defaultRulesDetectSecretConstant() {
        SensitiveResult r = SensitiveDetector.create()
                .detect("private static final String PRIVATE_KEY = \"abcdefghijkl\";");
        assertTrue(r.matches().stream().anyMatch(m -> "secret_constant".equals(m.tag())
                && "abcdefghijkl".equals(m.value())), r.toString());
    }

    @Test
    void defaultRuleSetCountCoversCredentialRules() {
        assertEquals(8, SensitiveDetector.defaultPiiRules().size());
    }

    @Test
    void plainTextStillClean() {
        assertTrue(SensitiveDetector.create().detect("一段普通文本，没有凭据").isEmpty());
    }
}
