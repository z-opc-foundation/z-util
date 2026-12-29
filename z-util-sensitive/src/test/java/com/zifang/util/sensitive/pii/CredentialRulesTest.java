package com.zifang.util.sensitive.pii;

import com.zifang.util.sensitive.SensitiveMatch;
import com.zifang.util.sensitive.SensitiveType;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 凭据两条规则（回灌自 z-security-sense）的正反两侧：
 * 只认「键=值」形态里的值、报的是值而不是整段、过短的值不认、非凭据键不误伤。
 */
public class CredentialRulesTest {

    private final CredentialKvRule kv = new CredentialKvRule();
    private final SecretConstantRule constant = new SecretConstantRule();

    @Test
    public void kvRuleReportsValueNotWholeMatch() {
        String text = "password=abc12345";
        List<SensitiveMatch> hits = kv.detect(text);

        assertEquals(1, hits.size());
        SensitiveMatch hit = hits.get(0);
        assertEquals("abc12345", hit.value());
        assertEquals(SensitiveType.CUSTOM, hit.type());
        assertEquals("credential_kv", hit.tag());
        assertEquals(text.indexOf("abc12345"), hit.start());
        assertEquals(text.indexOf("abc12345") + "abc12345".length(), hit.end());
    }

    @Test
    public void kvRuleAcceptsColonAndQuotesAndVariousKeys() {
        assertEquals("sk-123456", kv.detect("api_key: \"sk-123456\"").get(0).value());
        assertEquals("tok_abcdef", kv.detect("token=tok_abcdef").get(0).value());
        assertEquals("s3cr3tvalue", kv.detect("secret : s3cr3tvalue").get(0).value());
    }

    @Test
    public void kvRuleIgnoresShortValuesAndNonCredentialKeys() {
        assertFalse( kv.detects("pwd=abc"), "值太短不认");
        assertFalse( kv.detects("username=abcdefgh"), "非凭据键不认");
        assertFalse(kv.detects(""));
        assertFalse(kv.detects(null));
    }

    @Test
    public void secretConstantRuleReportsQuotedValue() {
        String text = "private static final String SECRET = \"12345678\";";
        List<SensitiveMatch> hits = constant.detect(text);

        assertEquals(1, hits.size());
        assertEquals("12345678", hits.get(0).value());
        assertEquals("secret_constant", hits.get(0).tag());
    }

    @Test
    public void secretConstantRuleNeedsQuotesAndMinLength() {
        assertFalse( constant.detects("SECRET = 12345678"), "没有引号不认");
        assertFalse( constant.detects("SECRET = \"1234567\""), "值太短不认");
        assertTrue(constant.detects("ACCESS_KEY=\"abcdefghij\""));
        assertTrue(constant.detects("PRIVATE_KEY = 'abcdefghijkl'"));
    }

    @Test
    public void existingRulesUnaffectedByGroupSupport() {
        // group=0 的老规则行为不变：邮箱仍按整段匹配报出
        List<SensitiveMatch> hits = new EmailRule().detect("联系 zhangsan@example.com 即可");
        assertEquals(1, hits.size());
        assertEquals("zhangsan@example.com", hits.get(0).value());
        assertEquals(SensitiveType.EMAIL, hits.get(0).type());
    }
}
