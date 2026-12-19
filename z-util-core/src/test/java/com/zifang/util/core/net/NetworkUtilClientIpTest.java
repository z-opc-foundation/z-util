package com.zifang.util.core.net;

import jakarta.servlet.http.HttpServletRequest;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Proxy;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class NetworkUtilClientIpTest {

    private static HttpServletRequest fakeRequest(String remoteAddr, String xff) {
        return (HttpServletRequest) Proxy.newProxyInstance(
                HttpServletRequest.class.getClassLoader(),
                new Class<?>[]{HttpServletRequest.class},
                (proxy, method, args) -> {
                    if ("getRemoteAddr".equals(method.getName())) {
                        return remoteAddr;
                    }
                    if ("getHeader".equals(method.getName()) && args != null && args.length > 0
                            && "X-Forwarded-For".equalsIgnoreCase(String.valueOf(args[0]))) {
                        return xff;
                    }
                    return null;
                });
    }

    @Test
    void IP粗判与私网判定() {
        assertFalse(NetworkUtil.looksLikeIp(null));
        assertFalse(NetworkUtil.looksLikeIp(""));
        assertFalse(NetworkUtil.looksLikeIp("abc"));
        assertFalse(NetworkUtil.looksLikeIp(".x"));
        assertTrue(NetworkUtil.looksLikeIp("1.2.3.4"));
        assertTrue(NetworkUtil.looksLikeIp("2001:db8::1"));

        assertTrue(NetworkUtil.isPrivateAddress("127.0.0.1"));
        assertTrue(NetworkUtil.isPrivateAddress("10.1.2.3"));
        assertTrue(NetworkUtil.isPrivateAddress("172.16.0.1"));
        assertTrue(NetworkUtil.isPrivateAddress("172.31.255.1"));
        assertFalse(NetworkUtil.isPrivateAddress("172.15.0.1"));
        assertFalse(NetworkUtil.isPrivateAddress("172.32.0.1"));
        assertTrue(NetworkUtil.isPrivateAddress("192.168.1.1"));
        assertTrue(NetworkUtil.isPrivateAddress("169.254.1.1"));
        assertTrue(NetworkUtil.isPrivateAddress("::1"));
        assertTrue(NetworkUtil.isPrivateAddress("fe80::1"));
        assertTrue(NetworkUtil.isPrivateAddress("fc00::1"));
        assertTrue(NetworkUtil.isPrivateAddress("fd00::1"));
        assertFalse(NetworkUtil.isPrivateAddress("8.8.8.8"));
        assertFalse(NetworkUtil.isPrivateAddress(null));
    }

    @Test
    void 客户端IP按最后一跳可信地址解析() {
        assertNull(NetworkUtil.resolveClientIp(null));
        assertNull(NetworkUtil.resolveClientIp(fakeRequest(null, null)));
        assertEquals("10.42.0.7", NetworkUtil.resolveClientIp(fakeRequest("10.42.0.7", null)));
        assertEquals("203.0.113.9", NetworkUtil.resolveClientIp(fakeRequest("10.42.0.7", "203.0.113.9")));
        assertEquals("198.51.100.23",
                NetworkUtil.resolveClientIp(fakeRequest("10.42.0.7", "6.6.6.6, 198.51.100.23")));
        assertEquals("10.1.2.3",
                NetworkUtil.resolveClientIp(fakeRequest("10.42.0.7", "10.1.2.3, 10.42.0.7")));
    }
}
