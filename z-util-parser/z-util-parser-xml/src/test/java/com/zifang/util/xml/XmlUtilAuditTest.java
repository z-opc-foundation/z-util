package com.zifang.util.xml;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;

/**
 * XML 解析错误契约回归：parse 失败抛运行时异常，parseQuietly 对同类失败返回 null。
 */
public class XmlUtilAuditTest {

    @Test
    public void parseQuietlyCatchesRuntimeParseFailures() {
        String bad = "<root><unclosed></root>";
        assertThrows(RuntimeException.class, () -> XmlUtil.parse(bad));
        assertNull(XmlUtil.parseQuietly(bad));
        assertNull(XmlUtil.parseQuietly("   "));
        assertNull(XmlUtil.parseQuietly(null));
        assertNotNull(XmlUtil.parseQuietly("<root/>"));
    }
}
