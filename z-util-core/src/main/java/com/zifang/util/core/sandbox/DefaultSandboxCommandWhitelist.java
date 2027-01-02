package com.zifang.util.core.sandbox;

import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.Set;

/**
 * 默认沙箱命令白名单。
 * <p>
 * 复刻自 z-team commit a64972fa 的 {@code DefaultSandboxCommandWhitelist}：
 * 作为兜底实现，避免沙箱在未配置时完全失控。
 * <p>
 * 实际生产环境应通过 {@code SandboxCommandWhitelistLoader} 从
 * {@code z_team_generic_config} 加载，key 为 {@code sandbox_allowed_commands}。
 */
public class DefaultSandboxCommandWhitelist implements SandboxCommandWhitelist {

    public static final String DEFAULT_AGENT_CODE = "*";

    /** 无配置时的只读集合：与 terminal 工具描述里承诺的「合法 basename」对齐。 */
    private static final Set<String> READ_ONLY_COMMANDS = Collections.unmodifiableSet(
            new LinkedHashSet<String>(Arrays.asList(
                    "ls", "tree", "grep", "head", "tail", "jq", "find", "sort", "cat", "uniq", "wc")));

    /**
     * 全局只读白名单：工具描述承诺的探查命令全集（全部只读）。
     * <p>写入越界仍由 bwrap/Seatbelt 在 OS 层拒绝，扩大只读集合不放宽写入面。
     */
    public static final SandboxCommandWhitelist READ_ONLY = new DefaultSandboxCommandWhitelist(READ_ONLY_COMMANDS);

    /**
     * 严格白名单：仅 grep。用于需要最小权限的场景。
     */
    public static final SandboxCommandWhitelist GREP_ONLY =
            new DefaultSandboxCommandWhitelist(Collections.singleton("grep"));

    private final Set<String> commands;

    public DefaultSandboxCommandWhitelist() {
        this(Collections.singleton("grep"));
    }

    public DefaultSandboxCommandWhitelist(Set<String> commands) {
        this.commands = commands == null ? Collections.<String>emptySet() : commands;
    }

    @Override
    public boolean isEnabled() {
        return true;
    }

    @Override
    public String agentCode() {
        return DEFAULT_AGENT_CODE;
    }

    @Override
    public Set<String> allowedCommands() {
        return commands;
    }
}
