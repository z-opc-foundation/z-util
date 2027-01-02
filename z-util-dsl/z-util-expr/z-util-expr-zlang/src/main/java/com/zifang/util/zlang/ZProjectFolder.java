package com.zifang.util.zlang;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 工程目录树节点（IDEA 工程视图口径）：文件夹递归包含子文件夹与脚本叶子。
 * 路径均为工程内相对路径，根节点 path 为空串。
 */
public final class ZProjectFolder {

    private final String name;
    private final String path;
    private final List<ZProjectFolder> folders;
    private final List<ZScriptFile> scripts;

    ZProjectFolder(String name, String path, List<ZProjectFolder> folders, List<ZScriptFile> scripts) {
        this.name = name == null ? "" : name;
        this.path = path == null ? "" : path;
        this.folders = Collections.unmodifiableList(new ArrayList<>(folders));
        this.scripts = Collections.unmodifiableList(new ArrayList<>(scripts));
    }

    /** 文件夹名（根节点为空串） */
    public String name() {
        return name;
    }

    /** 工程内相对目录路径（根节点为空串） */
    public String path() {
        return path;
    }

    public boolean isRoot() {
        return path.isEmpty();
    }

    public List<ZProjectFolder> folders() {
        return folders;
    }

    public List<ZScriptFile> scripts() {
        return scripts;
    }

    public boolean isEmpty() {
        return folders.isEmpty() && scripts.isEmpty();
    }

    /** 递归脚本总数 */
    public int scriptCount() {
        int count = scripts.size();
        for (ZProjectFolder folder : folders) {
            count += folder.scriptCount();
        }
        return count;
    }

    /** 按工程内目录路径查找子文件夹；空路径返回自身，找不到返回 null */
    public ZProjectFolder folder(String relativePath) {
        String normalized = normalizeQuery(relativePath);
        if (normalized.isEmpty()) {
            return this;
        }
        if (path.equals(normalized)) {
            return this;
        }
        for (ZProjectFolder folder : folders) {
            ZProjectFolder found = folder.folder(normalized);
            if (found != null) {
                return found;
            }
        }
        return null;
    }

    /** 按工程内脚本路径递归查找脚本；找不到返回 null */
    public ZScriptFile findScript(String relativePath) {
        String normalized = normalizeQuery(relativePath);
        for (ZScriptFile script : scripts) {
            if (script.path().equals(normalized)) {
                return script;
            }
        }
        for (ZProjectFolder folder : folders) {
            ZScriptFile found = folder.findScript(normalized);
            if (found != null) {
                return found;
            }
        }
        return null;
    }

    /** 深度优先展开全部脚本（文件夹在前、同级脚本按路径排序） */
    public List<ZScriptFile> allScripts() {
        List<ZScriptFile> out = new ArrayList<>();
        collectScripts(out);
        return Collections.unmodifiableList(out);
    }

    private void collectScripts(List<ZScriptFile> out) {
        for (ZProjectFolder folder : folders) {
            folder.collectScripts(out);
        }
        out.addAll(scripts);
    }

    public Map<String, Object> toMap() {
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("name", name);
        out.put("path", path);
        List<Map<String, Object>> folderMaps = new ArrayList<>();
        for (ZProjectFolder folder : folders) {
            folderMaps.add(folder.toMap());
        }
        out.put("folders", folderMaps);
        List<Map<String, Object>> scriptMaps = new ArrayList<>();
        for (ZScriptFile script : scripts) {
            scriptMaps.add(script.toMap());
        }
        out.put("scripts", scriptMaps);
        return out;
    }

    private static String normalizeQuery(String query) {
        if (query == null) {
            return "";
        }
        String normalized = query.trim().replace('\\', '/');
        while (normalized.startsWith("./")) {
            normalized = normalized.substring(2);
        }
        while (normalized.startsWith("/")) {
            normalized = normalized.substring(1);
        }
        while (normalized.endsWith("/")) {
            normalized = normalized.substring(0, normalized.length() - 1);
        }
        return normalized;
    }

    @Override
    public String toString() {
        return "ZProjectFolder{" + (path.isEmpty() ? "/" : path) + ", folders=" + folders.size()
                + ", scripts=" + scripts.size() + "}";
    }
}
