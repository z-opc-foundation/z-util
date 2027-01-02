package com.zifang.util.zlang;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Stream;

/**
 * 工程加载器：像 IDEA 打开工程一样，把一个目录树（或单个脚本文件）加载为 {@link ZProject}。
 * <p>
 * 默认递归扫描 {@code .zs}/{@code .zlang}（跳过隐藏目录/文件），工程相对路径作为脚本路径，
 * 默认入口沿用工程规则（单脚本、main.zs/main.zlang），也可 {@link #entry(String)} 指定运行入口；
 * 支持 {@link #bind(String, Object)} 与预算配置；重复调用 {@link #load()} 会重新读取磁盘，可用于刷新工程。
 * <p>
 * 用法：
 * <pre>
 * ZProject project = ZProjectLoader.of(Path.of("my-scripts"))
 *     .entry("app/main.zs")
 *     .bind("env", "dev")
 *     .load();
 * ZProjectFolder tree = project.tree();
 * </pre>
 */
public final class ZProjectLoader {

    private final Path root;
    private final Set<String> extensions = new LinkedHashSet<>(Arrays.asList(".zs", ".zlang"));
    private final Map<String, Object> bindings = new LinkedHashMap<>();
    private boolean recursive = true;
    private boolean includeHidden;
    private String entry;
    private long maxSteps;
    private int maxDepth = 512;
    private long timeoutMillis;

    private ZProjectLoader(Path root) {
        if (root == null) {
            throw new IllegalArgumentException("工程路径不能为空");
        }
        this.root = root;
    }

    /** 指向工程目录或单个脚本文件 */
    public static ZProjectLoader of(Path root) {
        return new ZProjectLoader(root);
    }

    public Path root() {
        return root;
    }

    /** 指定入口脚本（工程内相对路径）；未指定时沿用入口默认规则 */
    public ZProjectLoader entry(String path) {
        this.entry = ZProject.normalizePath(path);
        return this;
    }

    /** 替换扫描的脚本扩展名（自动补前导点，如 {@code "zs"} 等价 {@code ".zs"}） */
    public ZProjectLoader extensions(String... extensions) {
        if (extensions == null || extensions.length == 0) {
            throw new IllegalArgumentException("至少指定一个脚本扩展名");
        }
        Set<String> next = new LinkedHashSet<>();
        for (String extension : extensions) {
            if (extension == null || extension.trim().isEmpty()) {
                throw new IllegalArgumentException("脚本扩展名不能为空");
            }
            String trimmed = extension.trim();
            next.add(trimmed.startsWith(".") ? trimmed : "." + trimmed);
        }
        this.extensions.clear();
        this.extensions.addAll(next);
        return this;
    }

    /** 是否递归子目录（默认 true；false 只扫描根目录直属脚本） */
    public ZProjectLoader recursive(boolean recursive) {
        this.recursive = recursive;
        return this;
    }

    /** 是否包含隐藏目录/文件（默认 false，跳过 . 开头的路径段） */
    public ZProjectLoader includeHidden(boolean includeHidden) {
        this.includeHidden = includeHidden;
        return this;
    }

    public ZProjectLoader bind(String name, Object value) {
        bindings.put(name, value);
        return this;
    }

    public ZProjectLoader maxSteps(long maxSteps) {
        this.maxSteps = maxSteps < 0 ? 0 : maxSteps;
        return this;
    }

    public ZProjectLoader maxDepth(int maxDepth) {
        this.maxDepth = maxDepth < 0 ? 0 : maxDepth;
        return this;
    }

    public ZProjectLoader timeoutMillis(long timeoutMillis) {
        this.timeoutMillis = timeoutMillis < 0 ? 0 : timeoutMillis;
        return this;
    }

    /** 读取目录树/单文件并构建工程（每次调用都重新读盘） */
    public ZProject load() throws IOException {
        Path base = root.toAbsolutePath().normalize();
        if (!Files.exists(base)) {
            throw new IOException("工程路径不存在: " + base);
        }
        ZProject project = ZProject.create();
        if (Files.isRegularFile(base)) {
            loadSingleFile(project, base);
        } else if (Files.isDirectory(base)) {
            loadDirectory(project, base);
        } else {
            throw new IOException("工程路径既不是文件也不是目录: " + base);
        }
        if (entry != null) {
            if (!project.hasScript(entry)) {
                throw ZLangException.of("E_PROJECT", "入口脚本未找到: " + entry
                        + "（已加载脚本: " + project.scripts() + "）", -1);
            }
            project.entry(entry);
        }
        for (Map.Entry<String, Object> binding : bindings.entrySet()) {
            project.bind(binding.getKey(), binding.getValue());
        }
        project.maxSteps(maxSteps).maxDepth(maxDepth).timeoutMillis(timeoutMillis);
        return project;
    }

    private void loadSingleFile(ZProject project, Path base) throws IOException {
        String fileName = base.getFileName().toString();
        addScript(project, fileName, base);
        if (entry == null) {
            project.entry(fileName);
        }
    }

    private void loadDirectory(ZProject project, Path base) throws IOException {
        List<String> relativePaths = new ArrayList<>();
        if (recursive) {
            try (Stream<Path> stream = Files.walk(base)) {
                stream.filter(Files::isRegularFile).forEach(path -> collect(base, path, relativePaths));
            }
        } else {
            try (Stream<Path> stream = Files.list(base)) {
                stream.filter(Files::isRegularFile).forEach(path -> collect(base, path, relativePaths));
            }
        }
        Collections.sort(relativePaths);
        for (String relative : relativePaths) {
            addScript(project, relative, base.resolve(relative));
        }
    }

    private void collect(Path base, Path file, List<String> out) {
        String relative = base.relativize(file).toString().replace('\\', '/');
        String fileName = file.getFileName().toString();
        if (!matchesExtension(fileName)) {
            return;
        }
        if (!includeHidden && hasHiddenSegment(relative)) {
            return;
        }
        out.add(relative);
    }

    private boolean matchesExtension(String fileName) {
        for (String extension : extensions) {
            if (fileName.endsWith(extension)) {
                return true;
            }
        }
        return false;
    }

    private static boolean hasHiddenSegment(String relativePath) {
        for (String segment : relativePath.split("/")) {
            if (segment.startsWith(".")) {
                return true;
            }
        }
        return false;
    }

    private void addScript(ZProject project, String relativePath, Path file) throws IOException {
        String source = new String(Files.readAllBytes(file), StandardCharsets.UTF_8);
        try {
            project.script(relativePath, source);
        } catch (IllegalArgumentException e) {
            throw ZLangException.of("E_PROJECT", e.getMessage(), -1);
        }
    }
}
