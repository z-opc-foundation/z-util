package com.zifang.util.core.auth;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class TokenStoreTest {

    @Test
    void issueValidateAndRevoke() {
        TokenStore store = new TokenStore(60_000L);
        String token = store.issue();
        assertTrue(token.length() > 16);
        assertTrue(store.isValid(token));
        assertFalse(store.isValid(null));
        assertFalse(store.isValid(" "));
        assertFalse(store.isValid("missing"));
        store.revoke(token);
        assertFalse(store.isValid(token));
    }

    @Test
    void expiredTokenRejected() throws Exception {
        TokenStore store = new TokenStore(10L);
        String token = store.issue();
        Thread.sleep(40L);
        assertFalse(store.isValid(token));
    }

    @Test
    void bearerOfParsesAuthorizationHeader() {
        assertNull(TokenStore.bearerOf(null));
        assertEquals("abc", TokenStore.bearerOf("Bearer abc"));
        assertEquals("abc", TokenStore.bearerOf("  bearer   abc  "));
        assertEquals("raw", TokenStore.bearerOf(" raw "));
    }
}
