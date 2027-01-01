package com.zifang.util.core.net;

import javax.net.ssl.KeyManagerFactory;
import javax.net.ssl.SSLContext;
import javax.net.ssl.TrustManagerFactory;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.security.KeyStore;

/**
 * TLS 证书库加载与会话上下文构建工具。
 * <p>
 * 收敛各服务重复的 KeyStore / KeyManagerFactory / TrustManagerFactory 装配；
 * 口令由调用方从配置或环境变量解析后传入，工具本身不读取环境。
 */
public final class TlsUtil {

    private static final String DEFAULT_KEYSTORE_TYPE = "PKCS12";

    private TlsUtil() {
    }

    /**
     * 加载证书库；路径不可读或加载失败抛 IllegalArgumentException。
     *
     * @param path     证书库路径
     * @param type     证书库类型，空白时默认 PKCS12
     * @param password 证书库口令
     */
    public static KeyStore loadKeyStore(String path, String type, char[] password) {
        if (path == null || path.trim().isEmpty()) {
            throw new IllegalArgumentException("证书库路径为空");
        }
        Path p = Paths.get(path);
        if (!Files.isReadable(p)) {
            throw new IllegalArgumentException("证书库不可读: " + path);
        }
        String storeType = type == null || type.trim().isEmpty() ? DEFAULT_KEYSTORE_TYPE : type.trim();
        try (InputStream in = Files.newInputStream(p)) {
            KeyStore store = KeyStore.getInstance(storeType);
            store.load(in, password);
            return store;
        } catch (Exception e) {
            throw new IllegalArgumentException("证书库加载失败: " + path + " (" + e.getMessage() + ")", e);
        }
    }

    /**
     * 从证书库构建 KeyManagerFactory（用于服务端私钥/证书）。
     */
    public static KeyManagerFactory keyManagers(String path, String type, char[] password) {
        KeyStore keyStore = loadKeyStore(path, type, password);
        return keyManagers(keyStore, password);
    }

    /**
     * 从已加载证书库构建 KeyManagerFactory。
     */
    public static KeyManagerFactory keyManagers(KeyStore keyStore, char[] password) {
        try {
            KeyManagerFactory kmf = KeyManagerFactory.getInstance(
                    KeyManagerFactory.getDefaultAlgorithm());
            kmf.init(keyStore, password);
            return kmf;
        } catch (Exception e) {
            throw new IllegalArgumentException("KeyManagerFactory 初始化失败: " + e.getMessage(), e);
        }
    }

    /**
     * 从证书库构建 TrustManagerFactory（用于校验对端证书）。
     */
    public static TrustManagerFactory trustManagers(String path, String type, char[] password) {
        KeyStore trustStore = loadKeyStore(path, type, password);
        try {
            TrustManagerFactory tmf = TrustManagerFactory.getInstance(
                    TrustManagerFactory.getDefaultAlgorithm());
            tmf.init(trustStore);
            return tmf;
        } catch (Exception e) {
            throw new IllegalArgumentException("TrustManagerFactory 初始化失败: " + e.getMessage(), e);
        }
    }

    /**
     * 用给定的 KeyManagerFactory / TrustManagerFactory 构建 TLS SSLContext（null 表示使用 JVM 默认）。
     */
    public static SSLContext sslContext(KeyManagerFactory kmf, TrustManagerFactory tmf) {
        try {
            SSLContext ctx = SSLContext.getInstance("TLS");
            ctx.init(kmf == null ? null : kmf.getKeyManagers(),
                    tmf == null ? null : tmf.getTrustManagers(), null);
            return ctx;
        } catch (Exception e) {
            throw new IllegalArgumentException("SSLContext 初始化失败: " + e.getMessage(), e);
        }
    }
}
