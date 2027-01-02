package com.zifang.util.zlang;

import java.io.IOException;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Set;

/**
 * 工程加载器抽象：像 IDEA 打开工程一样，把一组脚本源加载为 {@link ZProject}。
 * <p>
 * 本地文件式见 {@link ZLocalProjectLoader}（{@link #of(Path)} / {@link #local(Path)}），
 * 内存式见 {@link ZMemoryProjectLoader}（{@link #memory()}）。两者共用入口、扩展名、递归、
 * 隐藏路径、绑定与预算配置，以及重复导入名校验与工程构建流程。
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
public abstract class ZProjectLoader<S extends ZProjectLoader<S>> {

    private final Set<String> extensions = new LinkedHashSet<>(Arrays.asList(".zs", ".zlang"));
    private final Map<String, Object> bindings = new LinkedHashMap<>();
    private boolean recursive = true;
    private boolean includeHidden;
    private String entry;
    private long maxSteps;
    private int maxDepth = 512;
    private long timeoutMillis;

    /** 指向工程目录或单个脚本文件的本地加载器 */
    public static ZLocalProjectLoader of(Path root) {
        return new ZLocalProjectLoader(root);
    }

    /** 本地文件式加载器（{@link #of(Path)} 的别称） */
    public static ZLocalProjectLoader local(Path root) {
        return new ZLocalProjectLoader(root);
    }

    /** 内存式加载器：脚本源由 {@link ZMemoryProjectLoader#file(String, String)} 等直接提供，不读磁盘 */
    public static ZMemoryProjectLoader memory() {
        return new ZMemoryProjectLoader();
    }

    @SuppressWarnings("unchecked")
    private S self() {
        return (S) this;
    }

    /** 指定入口脚本（工程内相对路径）；未指定时沿用入口默认规则 */
    public S entry(String path) {
        this.entry = ZProject.normalizePath(path);
        return self();
    }

    /** 替换扫描的脚本扩展名（自动补前导点，如 {@code "zs"} 等价 {@code ".zs"}） */
    public S extensions(String... extensions) {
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
        return self();
    }

    /** 是否递归子目录（默认 true；false 只加载根目录直属脚本） */
    public S recursive(boolean recursive) {
        this.recursive = recursive;
        return self();
    }

    /** 是否包含隐藏目录/文件（默认 false，跳过 . 开头的路径段） */
    public S includeHidden(boolean includeHidden) {
        this.includeHidden = includeHidden;
        return self();
    }

    public S bind(String name, Object value) {
        bindings.put(name, value);
        return self();
    }

    public S maxSteps(long maxSteps) {
        this.maxSteps = maxSteps < 0 ? 0 : maxSteps;
        return self();
    }

    public S maxDepth(int maxDepth) {
        this.maxDepth = maxDepth < 0 ? 0 : maxDepth;
        return self();
    }

    public S timeoutMillis(long timeoutMillis) {
        this.timeoutMillis = timeoutMillis < 0 ? 0 : timeoutMillis;
        return self();
    }

    /** 收集候选脚本源（路径→源码），由具体加载器实现；每次 {@link #load()} 重新获取 */
    protected abstract Map<String, String> collectSources() throws IOException;

    /** 按相对路径判断是否纳入工程：扩展名、隐藏路径段与递归开关的统一口径 */
    protected boolean accepts(String relativePath) {
        if (!recursive && relativePath.contains("/")) {
            return false;
        }
        if (!includeHidden && hasHiddenSegment(relativePath)) {
            return false;
        }
        return matchesExtension(relativePath);
    }

    private boolean matchesExtension(String path) {
        for (String extension : extensions) {
            if (path.endsWith(extension)) {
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

    protected boolean isRecursive() {
        return recursive;
    }

    /** 按统一校验与配置构建工程：注册脚本、校验入口、绑定与预算 */
    public ZProject load() throws IOException {
        Map<String, String> sources = collectSources();
        ZProject project = ZProject.create();
        for (Map.Entry<String, String> source : sources.entrySet()) {
            try {
                project.script(source.getKey(), source.getValue());
            } catch (IllegalArgumentException e) {
                throw ZLangException.of("E_PROJECT", e.getMessage(), -1);
            }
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
}
