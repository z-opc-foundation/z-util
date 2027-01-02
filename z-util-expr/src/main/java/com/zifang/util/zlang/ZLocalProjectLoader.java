package com.zifang.util.zlang;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.stream.Stream;

/**
 * 本地文件式工程加载器：从磁盘目录树或单个脚本文件加载工程。
 * <p>
 * 目录树按相对路径扫描（默认递归 {@code .zs}/{@code .zlang}，跳过隐藏路径段），
 * 每次 {@link #load()} 重新读取磁盘，可用于刷新工程。
 */
public final class ZLocalProjectLoader extends ZProjectLoader<ZLocalProjectLoader> {

    private final Path root;

    public ZLocalProjectLoader(Path root) {
        if (root == null) {
            throw new IllegalArgumentException("工程路径不能为空");
        }
        this.root = root;
    }

    /** 工程根目录或单个脚本文件路径 */
    public Path root() {
        return root;
    }

    @Override
    protected Map<String, String> collectSources() throws IOException {
        Path base = root.toAbsolutePath().normalize();
        if (!Files.exists(base)) {
            throw new IOException("工程路径不存在: " + base);
        }
        Map<String, String> out = new TreeMap<>();
        if (Files.isRegularFile(base)) {
            out.put(base.getFileName().toString(), readFile(base));
            return out;
        }
        if (!Files.isDirectory(base)) {
            throw new IOException("工程路径既不是文件也不是目录: " + base);
        }
        List<String> relativePaths = new ArrayList<>();
        if (isRecursive()) {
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
            out.put(relative, readFile(base.resolve(relative)));
        }
        return out;
    }

    private void collect(Path base, Path file, List<String> out) {
        String relative = base.relativize(file).toString().replace('\\', '/');
        if (accepts(relative)) {
            out.add(relative);
        }
    }

    private static String readFile(Path file) throws IOException {
        return new String(Files.readAllBytes(file), StandardCharsets.UTF_8);
    }
}
