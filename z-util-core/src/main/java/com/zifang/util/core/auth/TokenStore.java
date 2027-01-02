package com.zifang.util.core.auth;

import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * 内存 Token 存储：颁发随机 token，按 TTL 过期，支持撤销与 Bearer 头解析。
 * <p>
 * 单实例会话足够；多实例需换共享存储（如 Redis）。
 */
public class TokenStore {

    private final long ttlMillis;
    private final Map<String, Long> tokens = new ConcurrentHashMap<>();

    public TokenStore(long ttlMillis) {
        this.ttlMillis = ttlMillis;
    }

    public String issue() {
        purgeExpired();
        String token = UUID.randomUUID().toString().replace("-", "");
        tokens.put(token, System.currentTimeMillis() + ttlMillis);
        return token;
    }

    public boolean isValid(String token) {
        if (token == null || token.isBlank()) {
            return false;
        }
        Long expireAt = tokens.get(token);
        if (expireAt == null) {
            return false;
        }
        if (expireAt <= System.currentTimeMillis()) {
            tokens.remove(token);
            return false;
        }
        return true;
    }

    public void revoke(String token) {
        if (token != null && !token.isBlank()) {
            tokens.remove(token);
        }
    }

    /**
     * 从 Authorization 头解析 Bearer 令牌；非 Bearer 形式返回去空白后的原值。
     */
    public static String bearerOf(String authorization) {
        if (authorization == null) {
            return null;
        }
        String trimmed = authorization.trim();
        if (trimmed.regionMatches(true, 0, "Bearer ", 0, 7)) {
            return trimmed.substring(7).trim();
        }
        return trimmed;
    }

    private void purgeExpired() {
        long now = System.currentTimeMillis();
        tokens.entrySet().removeIf(e -> e.getValue() <= now);
    }
}
