package com.zifang.util.core.sandbox;

import java.io.File;
import java.util.*;

/**
 * 沙箱安全策略与敏感路径规则。
 */
public final class SandboxPolicies {

    public static final List<String> DANGEROUS_FILES = Collections.unmodifiableList(Arrays.asList(
            ".gitconfig",
            ".gitmodules",
            ".bashrc",
            ".bash_profile",
            ".zshrc",
            ".zprofile",
            ".profile",
            ".ripgreprc",
            ".mcp.json"
    ));

    public static final List<String> DANGEROUS_DIRECTORIES = Collections.unmodifiableList(Arrays.asList(
            ".vscode",
            ".idea",
            ".claude/commands",
            ".claude/agents"
    ));

    private SandboxPolicies() {
    }

    /**
     * 工作区内需屏蔽读写的敏感路径（挂载为 /dev/null 或 Seatbelt deny）。
     */
    public static List<String> mandatoryDenyPaths(String workDir) {
        Set<String> paths = new LinkedHashSet<String>();
        String home = System.getenv("HOME");
        if (home == null || home.isEmpty()) {
            home = System.getProperty("user.home", "");
        }

        if (home != null && !home.isEmpty()) {
            paths.add(join(home, ".ssh"));
            paths.add(join(home, ".aws"));
            paths.add(join(home, ".gnupg"));
            paths.add(join(home, ".gitconfig"));
            paths.add(join(home, ".netrc"));
            paths.add(join(home, ".docker"));
        }
        paths.add("/root");
        paths.add("/root/.ssh");

        String resolvedWork = SandboxPathUtil.normalize(workDir);
        for (String name : DANGEROUS_FILES) {
            paths.add(join(resolvedWork, name));
            if (home != null && !home.isEmpty()) {
                paths.add(join(home, name));
            }
        }
        for (String dir : DANGEROUS_DIRECTORIES) {
            paths.add(join(resolvedWork, dir));
        }

        File dotGit = new File(resolvedWork, ".git");
        if (dotGit.isDirectory()) {
            paths.add(join(resolvedWork, ".git", "hooks"));
            paths.add(join(resolvedWork, ".git", "config"));
        }

        List<String> result = new ArrayList<String>();
        for (String p : paths) {
            String normalized = SandboxPathUtil.normalize(p);
            // ⚠ 祖先路径不能屏蔽：屏蔽是实现成 tmpfs 覆盖，盖住祖先目录会把工作区一起罩掉
            //   ⇒ bwrap --chdir 直接 ENOENT（实测：agents 基目录在 /root/z_team 下时，
            //      /root 被 tmpfs 盖住，终端每次执行都报
            //      "Can't chdir to /root/z_team/agents/...: No such file or directory"）。
            //   工作区本身及其下的敏感文件仍由下面的 DANGEROUS_* 逐条屏蔽。
            if (isAncestorOf(normalized, resolvedWork)) {
                continue;
            }
            result.add(normalized);
        }
        return result;
    }

    /** {@code ancestor} 是否是 {@code path} 的严格祖先目录（同路径不算）。 */
    private static boolean isAncestorOf(String ancestor, String path) {
        if (ancestor == null || ancestor.isEmpty() || "/".equals(ancestor)) {
            return false;
        }
        String prefix = ancestor.endsWith("/") ? ancestor : ancestor + "/";
        return path != null && path.startsWith(prefix);
    }

    /**
     * 除工作目录外，命令运行通常需要的可写系统路径。
     */
    public static List<String> defaultWritePaths(String workDir) {
        List<String> paths = new ArrayList<String>();
        paths.add("/dev/stdout");
        paths.add("/dev/stderr");
        paths.add("/dev/null");
        paths.add("/dev/tty");
        paths.add("/dev/dtracehelper");
        paths.add("/tmp");
        paths.add("/private/tmp");
        paths.add("/var/tmp");
        paths.add("/private/var/tmp");

        String home = System.getenv("HOME");
        if (home == null || home.isEmpty()) {
            home = System.getProperty("user.home", "");
        }
        if (home != null && !home.isEmpty()) {
            paths.add(join(home, ".npm", "_logs"));
        }
        paths.add(SandboxPathUtil.normalize(workDir));
        return paths;
    }

    private static String join(String base, String... parts) {
        File f = new File(base);
        for (String part : parts) {
            f = new File(f, part);
        }
        return f.getPath();
    }
}
