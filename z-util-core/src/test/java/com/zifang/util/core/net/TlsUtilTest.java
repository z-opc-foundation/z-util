package com.zifang.util.core.net;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class TlsUtilTest {

    @Test
    void unreadableStoreRejected() {
        IllegalArgumentException e = assertThrows(IllegalArgumentException.class,
                () -> TlsUtil.loadKeyStore("/definitely/not/here.p12", "PKCS12", new char[0]));
        assertTrue(e.getMessage().contains("不可读"), e.getMessage());
    }

    @Test
    void blankPathRejected() {
        assertThrows(IllegalArgumentException.class,
                () -> TlsUtil.loadKeyStore("  ", null, new char[0]));
    }

    @Test
    void sslContextWithNullManagersWorks() {
        assertNotNull(TlsUtil.sslContext(null, null));
    }
}
