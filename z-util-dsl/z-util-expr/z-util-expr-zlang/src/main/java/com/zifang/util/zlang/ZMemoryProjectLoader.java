package com.zifang.util.zlang;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

/**
 * 内存式工程加载器：脚本源直接保存在内存（如编辑器未保存缓冲区、DB 中脚本、动态生成脚本），
 * 不读磁盘；同样生成带目录树视图的 {@link ZProject}。
 * <p>
 * 与本地加载器共用入口、扩展名、递归、隐藏路径、绑定与预算配置；{@link #file(String, String)}
 * 可重复写入同一路径以更新脚本，再次 {@link #load()} 即加载最新内容。
 * <p>
 * 用法：
 * <pre>
 * ZProject project = ZProjectLoader.memory()
 *     .file("app/main.zs", "import math\nmath.add(1, 2)\n")
 *     .file("lib/math.zs", "fn add(a, b) { return a + b }\n")
 *     .entry("app/main.zs")
 *     .load();
 * </pre>
 */
public final class ZMemoryProjectLoader extends ZProjectLoader<ZMemoryProjectLoader> {

    private final Map<String, String> files = new LinkedHashMap<>();

    /** 写入（或覆盖）一个内存脚本；路径为工程内相对路径 */
    public ZMemoryProjectLoader file(String path, String source) {
        if (source == null) {
            throw new IllegalArgumentException("脚本源码不能为空: " + path);
        }
        files.put(ZProject.normalizePath(path), source);
        return this;
    }

    /** 批量写入内存脚本（路径→源码） */
    public ZMemoryProjectLoader files(Map<String, String> sources) {
        if (sources != null) {
            for (Map.Entry<String, String> entry : sources.entrySet()) {
                file(entry.getKey(), entry.getValue());
            }
        }
        return this;
    }

    /** 移除指定内存脚本；不存在时无操作 */
    public ZMemoryProjectLoader remove(String path) {
        files.remove(ZProject.normalizePath(path));
        return this;
    }

    /** 清空全部内存脚本 */
    public ZMemoryProjectLoader clear() {
        files.clear();
        return this;
    }

    /** 已写入的内存脚本路径（排序后） */
    public List<String> paths() {
        List<String> out = new ArrayList<>(files.keySet());
        Collections.sort(out);
        return Collections.unmodifiableList(out);
    }

    /** 指定路径的当前内存源码；不存在返回 null */
    public String source(String path) {
        return files.get(ZProject.normalizePath(path));
    }

    @Override
    public ZProject load() {
        try {
            return super.load();
        } catch (java.io.IOException e) {
            throw new IllegalStateException("内存加载器不应抛出 IO 异常", e);
        }
    }

    @Override
    public Object run() {
        return load().run();
    }

    @Override
    protected Map<String, String> collectSources() {
        Map<String, String> out = new TreeMap<>();
        for (Map.Entry<String, String> entry : files.entrySet()) {
            if (accepts(entry.getKey())) {
                out.put(entry.getKey(), entry.getValue());
            }
        }
        return out;
    }
}
