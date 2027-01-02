package com.zifang.util.zlang;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * 工程内脚本文件描述：工程相对路径、可用于 {@code import} 的模块名与源码快照。
 */
public final class ZScriptFile {

    private final String path;
    private final String moduleName;
    private final String source;

    ZScriptFile(String path, String moduleName, String source) {
        this.path = path;
        this.moduleName = moduleName;
        this.source = source;
    }

    /** 工程内相对路径（统一用 {@code /} 分隔） */
    public String path() {
        return path;
    }

    /** 跨脚本 {@code import 模块名} 使用的导入名（默认取文件名去扩展名，可显式指定） */
    public String moduleName() {
        return moduleName;
    }

    public String source() {
        return source;
    }

    public int lineCount() {
        return (int) source.lines().count();
    }

    public Map<String, Object> toMap() {
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("path", path);
        out.put("module", moduleName);
        out.put("lines", lineCount());
        return out;
    }

    @Override
    public String toString() {
        return "ZScriptFile{" + path + " as " + moduleName + "}";
    }
}
