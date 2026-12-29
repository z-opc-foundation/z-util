package com.zifang.util.core.jwt;

import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.fail;

/**
 * alg 混淆防线的正反两侧：头部缺 {@code alg} 默认必须被拒（历史实现是「缺 alg 就放过」），
 * 显式 {@code allowMissingHeaderAlgorithm()} 后才放行；alg 不匹配始终拒。
 */
public class JwtAlgStrictTest {

    /** 手工造一个签名合法、但头部不写 alg 的 token。 */
    private static String tokenWithoutAlgHeader(String secret) throws Exception {
        String header = Base64Url.encode("{\"typ\":\"JWT\"}");
        String payload = Base64Url.encode("{\"sub\":\"x\"}");
        String signingInput = header + "." + payload;
        byte[] sig = HmacSha256.INSTANCE.sign(signingInput.getBytes(StandardCharsets.UTF_8), secret);
        return signingInput + "." + Base64Url.encode(sig);
    }

    @Test
    public void missingAlgHeaderRejectedByDefault() throws Exception {
        String token = tokenWithoutAlgHeader("k");
        try {
            Jwt.parser().algorithm(Jwt.HS256).secret("k").parse(token);
            fail("头部缺 alg 必须被拒（防 alg 混淆）");
        } catch (JwtException expected) {
            assertTrue(
                    expected.getMessage() != null && expected.getMessage().contains("alg"), "异常信息应点明 alg，实际: " + expected.getMessage());
        }
    }

    @Test
    public void missingAlgHeaderAllowedExplicitly() throws Exception {
        String token = tokenWithoutAlgHeader("k");
        Claims claims = Jwt.parser().algorithm(Jwt.HS256).secret("k")
                .allowMissingHeaderAlgorithm()
                .parse(token);
        assertEquals("x", claims.sub());
    }

    @Test
    public void algMismatchStillRejected() {
        String token = Jwt.builder().algorithm(Jwt.HS256).secret("k").claims(new Claims().sub("x")).build();
        try {
            Jwt.parser().algorithm(Jwt.HS512).secret("k").parse(token);
            fail("alg 不匹配必须被拒");
        } catch (JwtException expected) {
            // 期望
        }
    }

    @Test
    public void builderTokensStillParse() {
        String token = Jwt.builder().algorithm(Jwt.HS256).secret("k").claims(new Claims().sub("x")).build();
        assertEquals("x", Jwt.parser().algorithm(Jwt.HS256).secret("k").parse(token).sub());
    }

    // ---------------- 时钟注入：exp/nbf/leeway 边界确定性 ----------------

    private static String tokenWithExpOrNbf(String secret, Long exp, Long nbf) throws Exception {
        Claims claims = new Claims().sub("x");
        if (exp != null) {
            claims.exp(exp);
        }
        if (nbf != null) {
            claims.nbf(nbf);
        }
        return Jwt.builder().algorithm(Jwt.HS256).secret(secret).claims(claims).build();
    }

    @Test
    public void leewayBoundaryWithInjectedClock() throws Exception {
        final long now = 1_700_000_000L;
        final long leeway = 60L;
        java.util.function.LongSupplier clock = () -> now;

        // exp：now-exp == leeway 放行；== leeway+1 拒绝
        assertEquals("x", Jwt.parser().algorithm(Jwt.HS256).secret("k").leeway(leeway).clock(clock)
                .parse(tokenWithExpOrNbf("k", now - leeway, null)).sub());
        try {
            Jwt.parser().algorithm(Jwt.HS256).secret("k").leeway(leeway).clock(clock)
                    .parse(tokenWithExpOrNbf("k", now - leeway - 1, null));
            fail("超出容差 1 秒必须拒");
        } catch (JwtException expected) {
            // 期望
        }

        // nbf：nbf-now == leeway 放行；== leeway+1 拒绝
        assertEquals("x", Jwt.parser().algorithm(Jwt.HS256).secret("k").leeway(leeway).clock(clock)
                .parse(tokenWithExpOrNbf("k", null, now + leeway)).sub());
        try {
            Jwt.parser().algorithm(Jwt.HS256).secret("k").leeway(leeway).clock(clock)
                    .parse(tokenWithExpOrNbf("k", null, now + leeway + 1));
            fail("未生效时间超出容差 1 秒必须拒");
        } catch (JwtException expected) {
            // 期望
        }
    }

    @Test
    public void defaultClockStillWorks() throws Exception {
        long now = System.currentTimeMillis() / 1000L;
        assertEquals("x", Jwt.parser().algorithm(Jwt.HS256).secret("k")
                .parse(tokenWithExpOrNbf("k", now + 3600, null)).sub());
    }
}
