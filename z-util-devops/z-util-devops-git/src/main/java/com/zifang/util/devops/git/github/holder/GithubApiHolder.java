package com.zifang.util.devops.git.github.holder;

import com.zifang.util.devops.git.github.config.GithubConfig;
import com.zifang.util.devops.git.github.http.GithubHttpClient;

/**
 * GitHub 客户端单例持有者。
 *
 * <p>v0：客户端类型从原 github-api 的 {@code GitHub} 切换为自研 {@link GithubHttpClient}
 * （见 {@code _doc/001_arch/07-roadmap.md}）。测试用
 * {@code assertNotNull(holder.getGithub())} 仍兼容。
 */
public class GithubApiHolder {

    private static final String DEFAULT_API_URL = "https://api.github.com";

    /**
     * 单例实例。使用 private volatile 而不是 public 可变字段，避免外部绕过
     * {@link #init(GithubConfig)} / {@link #reset()} 直接替换实例造成竞态。
     */
    private static volatile GithubApiHolder INSTANCE = new GithubApiHolder(null);

    private final GithubHttpClient github;
    private final GithubConfig config;

    private GithubApiHolder(GithubConfig config) {
        this.config = config;
        // 未初始化时也提供一个匿名客户端（公开端点可匿名访问），避免 getGithub() 返回 null
        // 导致 GithubApiWrapper 构造 NPE。
        this.github = config == null ? new GithubHttpClient(DEFAULT_API_URL, null) : build(config);
    }

    public static GithubApiHolder getInstance() {
        return INSTANCE;
    }

    public static synchronized void init(GithubConfig config) {
        if (config == null) {
            throw new IllegalArgumentException("config must not be null");
        }
        if (INSTANCE.config != null) {
            throw new IllegalStateException("GithubApiHolder has already been initialized");
        }
        INSTANCE = new GithubApiHolder(config);
    }

    public static synchronized void reset() {
        INSTANCE = new GithubApiHolder(null);
    }

    private GithubHttpClient build(GithubConfig config) {
        return new GithubHttpClient(config.getApiUrl(), config.getToken());
    }

    /**
     * 获取 GitHub 客户端实例。未初始化时返回匿名客户端（非 null）。
     */
    public GithubHttpClient getGithub() {
        return github;
    }

    public GithubConfig getConfig() {
        return config;
    }
}
