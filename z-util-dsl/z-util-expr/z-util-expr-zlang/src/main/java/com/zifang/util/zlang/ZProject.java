package com.zifang.util.zlang;

import com.zifang.util.zlang.bytecode.ZChunk;
import com.zifang.util.zlang.bytecode.ZFunctionProto;
import com.zifang.util.zlang.bytecode.ZInsn;
import com.zifang.util.zlang.bytecode.ZOpcode;
import com.zifang.util.zlang.opt.ZOptimizer;
import com.zifang.util.zlang.vm.ZDebugSession;
import com.zifang.util.zlang.vm.ZDebugSnapshot;
import com.zifang.util.zlang.vm.ZSession;

import java.io.IOException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

/**
 * ZScript 多脚本工程（脚本集合）：把多个脚本文件当作一个工程来组织、编译与运行。
 * <p>
 * 能力：按工程相对路径注册脚本（默认以文件名去扩展名作为 {@code import} 模块名）、指定入口脚本、
 * 编译期校验全部脚本语法与跨文件 {@code import}（未知模块/循环导入报 {@link ZLangException}）、
 * 产出依赖图与拓扑执行顺序、工程级普通/调试会话（日志/错误/快照带来源脚本归属）、
 * 按脚本限定的断点（{@code ZBreakpoint.script(path)}）以及确定性 JSON 清单/导出。
 * <p>
 * 用法：
 * <pre>
 * ZProject project = ZProject.create()
 *     .script("lib/math.zs", "fn add(a, b) {\n  return a + b\n}\n")
 *     .script("app/main.zs", "import math\nprint(math.add(1, 2))\nmath.add(2, 3)")
 *     .entry("app/main.zs");
 * Object result = project.run();
 * ZDebugSession debug = project.debugSession()
 *     .addBreakpoint(ZBreakpoint.builder().script("lib/math.zs").line(2).build());
 * </pre>
 */
public final class ZProject {

    private final Map<String, ZScriptFile> scripts = new LinkedHashMap<>();
    private final Map<String, String> moduleToPath = new LinkedHashMap<>();
    private final Map<String, Object> bindings = new LinkedHashMap<>();
    private String entry;
    private String entryFunction;
    private long maxSteps;
    private int maxDepth = 512;
    private long timeoutMillis;

    private boolean compiled;
    private ZLang lang;
    private final Map<String, ZChunk> chunks = new LinkedHashMap<>();
    private final Map<String, List<String>> dependencies = new LinkedHashMap<>();
    private final Map<String, List<String>> importNames = new LinkedHashMap<>();
    private List<String> order = Collections.emptyList();
    private ZSession lastSession;

    private ZProject() {
    }

    public static ZProject create() {
        return new ZProject();
    }

    // ---------------------------------------------------------------- 脚本与入口

    /** 注册脚本（导入名默认取文件名去扩展名） */
    public ZProject script(String path, String source) {
        return script(path, null, source);
    }

    /** 注册脚本并显式指定跨脚本 import 使用的模块名 */
    public ZProject script(String path, String moduleName, String source) {
        String normalized = normalizePath(path);
        if (source == null) {
            throw new IllegalArgumentException("脚本源码不能为空: " + normalized);
        }
        if (scripts.containsKey(normalized)) {
            throw new IllegalArgumentException("脚本已存在: " + normalized);
        }
        String mod = moduleName == null ? defaultModuleName(normalized) : moduleName.trim();
        if (mod.isEmpty()) {
            throw new IllegalArgumentException("模块名不能为空: " + normalized);
        }
        String existing = moduleToPath.get(mod);
        if (existing != null) {
            throw new IllegalArgumentException("脚本导入名重复: " + mod + "（" + existing + " 与 "
                    + normalized + "），可用 script(path, moduleName, source) 指定唯一导入名");
        }
        scripts.put(normalized, new ZScriptFile(normalized, mod, source));
        moduleToPath.put(mod, normalized);
        invalidate();
        return this;
    }

    /** 指定入口脚本路径（必须已注册）；也可用 {@code path#function} 同时指定入口函数 */
    public ZProject entry(String path) {
        String normalized = normalizeEntrySpec(path);
        int hash = normalized.indexOf('#');
        this.entry = hash < 0 ? normalized : normalized.substring(0, hash);
        this.entryFunction = hash < 0 ? null : normalized.substring(hash + 1);
        invalidate();
        return this;
    }

    /** 指定入口脚本与入口函数（工程可含多个 main 函数，按入口选择执行哪一个） */
    public ZProject entry(String path, String function) {
        if (function == null || function.trim().isEmpty()) {
            return entry(path);
        }
        return entry(path + "#" + function.trim());
    }

    /** 宿主绑定变量（脚本内以名字访问） */
    public ZProject bind(String name, Object value) {
        bindings.put(name, value);
        invalidate();
        return this;
    }

    public ZProject maxSteps(long maxSteps) {
        this.maxSteps = maxSteps < 0 ? 0 : maxSteps;
        invalidate();
        return this;
    }

    public ZProject maxDepth(int maxDepth) {
        this.maxDepth = maxDepth < 0 ? 0 : maxDepth;
        invalidate();
        return this;
    }

    public ZProject timeoutMillis(long timeoutMillis) {
        this.timeoutMillis = timeoutMillis < 0 ? 0 : timeoutMillis;
        invalidate();
        return this;
    }

    /** 已注册脚本路径列表（注册顺序） */
    public List<String> scripts() {
        return Collections.unmodifiableList(new ArrayList<>(scripts.keySet()));
    }

    /** 按路径取脚本描述；不存在返回 null */
    public ZScriptFile script(String path) {
        return scripts.get(normalizePath(path));
    }

    public boolean hasScript(String path) {
        return scripts.containsKey(normalizePath(path));
    }

    /** 目录树视图（按脚本路径归纳为文件夹与脚本叶子，文件夹与脚本均按名称排序） */
    public ZProjectFolder tree() {
        return buildFolder("", "", new ArrayList<>(scripts.values()));
    }

    private static ZProjectFolder buildFolder(String name, String path, List<ZScriptFile> files) {
        List<ZScriptFile> direct = new ArrayList<>();
        Map<String, List<ZScriptFile>> subFolders = new TreeMap<>();
        for (ZScriptFile file : files) {
            String relative = path.isEmpty() ? file.path() : file.path().substring(path.length() + 1);
            int slash = relative.indexOf('/');
            if (slash < 0) {
                direct.add(file);
            } else {
                subFolders.computeIfAbsent(relative.substring(0, slash), k -> new ArrayList<>()).add(file);
            }
        }
        direct.sort(Comparator.comparing(ZScriptFile::path));
        List<ZProjectFolder> folders = new ArrayList<>();
        for (Map.Entry<String, List<ZScriptFile>> entry : subFolders.entrySet()) {
            String childPath = path.isEmpty() ? entry.getKey() : path + "/" + entry.getKey();
            folders.add(buildFolder(entry.getKey(), childPath, entry.getValue()));
        }
        return new ZProjectFolder(name, path, folders, direct);
    }

    /** 解析后的入口脚本路径（未显式指定时：单脚本即入口，或多脚本存在 main.zs / main.zlang） */
    public String entryPath() {
        return resolveEntry();
    }

    /** 入口函数名（未指定返回 null；指定后 run 会在执行入口脚本顶层代码后调用它） */
    public String entryFunction() {
        return entryFunction;
    }

    /** 入口声明：{@code path} 或 {@code path#function} */
    public String entrySpec() {
        String path = resolveEntry();
        return entryFunction == null ? path : path + "#" + entryFunction;
    }

    // ---------------------------------------------------------------- 编译与依赖

    /** 编译全部脚本与入口：语法、未知模块、循环导入在此一次性校验；可重复调用（重新构建） */
    public ZProject compile() {
        invalidate();
        String entryPath = resolveEntry();

        Map<String, ZChunk> compiledChunks = new LinkedHashMap<>();
        for (ZScriptFile file : scripts.values()) {
            ZChunk chunk = compileScript(file);
            compiledChunks.put(file.path(), chunk);
        }

        Map<String, List<String>> deps = new LinkedHashMap<>();
        Map<String, List<String>> imports = new LinkedHashMap<>();
        for (ZScriptFile file : scripts.values()) {
            ZChunk chunk = compiledChunks.get(file.path());
            List<ImportRef> refs = collectImports(chunk);
            List<String> depPaths = new ArrayList<>();
            List<String> modList = new ArrayList<>();
            for (ImportRef ref : refs) {
                String depPath = moduleToPath.get(ref.name);
                if (depPath == null) {
                    throw ZLangException.of("E_IMPORT",
                            "未知模块: " + ref.name + "（脚本 " + file.path() + " 导入）", ref.line);
                }
                modList.add(ref.name);
                if (!depPaths.contains(depPath)) {
                    depPaths.add(depPath);
                }
            }
            deps.put(file.path(), Collections.unmodifiableList(depPaths));
            imports.put(file.path(), Collections.unmodifiableList(modList));
        }

        if (entryFunction != null) {
            ZChunk entryChunk = compiledChunks.get(entryPath);
            if (!hasTopLevelFunction(entryChunk, entryFunction)) {
                ZLangException e = ZLangException.of("E_PROJECT",
                        "入口函数未找到: " + entryPath + "#" + entryFunction, -1);
                e.enrich(null, null, entryPath);
                throw e;
            }
        }

        List<String> topo = computeOrder(scripts.keySet(), deps, entryPath);

        ZLang next = ZLang.of(new LinkedHashMap<>(bindings));
        next.maxSteps(maxSteps).maxDepth(maxDepth).timeoutMillis(timeoutMillis);
        if (entryFunction != null) {
            next.entryFunction(entryFunction);
        }
        for (ZScriptFile file : scripts.values()) {
            next.module(file.moduleName(), file.source(), file.path());
        }
        try {
            next.compile(scripts.get(entryPath).source(), entryPath);
        } catch (ZLangException e) {
            if (e.script() == null) {
                e.enrich(null, null, entryPath);
            }
            throw e;
        }

        this.lang = next;
        this.chunks.putAll(compiledChunks);
        this.dependencies.putAll(deps);
        this.importNames.putAll(imports);
        this.order = topo;
        this.compiled = true;
        return this;
    }

    private ZChunk compileScript(ZScriptFile file) {
        try {
            ZChunk chunk = ZCompiler.compile(file.source(), file.path());
            ZOptimizer.optimize(chunk);
            return chunk;
        } catch (ZLangException e) {
            if (e.script() == null) {
                e.enrich(null, null, file.path());
            }
            throw e;
        }
    }

    private static boolean hasTopLevelFunction(ZChunk chunk, String functionName) {
        if (chunk == null) {
            return false;
        }
        for (Object constant : chunk.constants) {
            if (constant instanceof ZFunctionProto && functionName.equals(((ZFunctionProto) constant).name)) {
                return true;
            }
        }
        return false;
    }

    private static final class ImportRef {
        final String name;
        final int line;

        ImportRef(String name, int line) {
            this.name = name;
            this.line = line;
        }
    }

    private static List<ImportRef> collectImports(ZChunk root) {
        LinkedHashMap<String, ImportRef> found = new LinkedHashMap<>();
        scanImports(root, found);
        return new ArrayList<>(found.values());
    }

    private static void scanImports(ZChunk chunk, Map<String, ImportRef> out) {
        for (ZInsn insn : chunk.code) {
            if ((insn.op == ZOpcode.IMPORT || insn.op == ZOpcode.IMPORT_NAMED)
                    && insn.a >= 0 && insn.a < chunk.constants.size()) {
                Object constant = chunk.constants.get(insn.a);
                if (constant instanceof String && !out.containsKey(constant)) {
                    out.put((String) constant, new ImportRef((String) constant, insn.line));
                }
            }
        }
        for (ZChunk.ZExport spec : chunk.exports) {
            if (spec.fromModule != null && !out.containsKey(spec.fromModule)) {
                out.put(spec.fromModule, new ImportRef(spec.fromModule, spec.line));
            }
        }
        for (Object constant : chunk.constants) {
            if (constant instanceof ZFunctionProto) {
                scanImports(((ZFunctionProto) constant).body, out);
            }
        }
    }

    private static List<String> computeOrder(Collection<String> paths, Map<String, List<String>> deps,
                                              String entryPath) {
        List<String> candidates = new ArrayList<>(paths);
        candidates.remove(entryPath);
        candidates.add(entryPath);
        LinkedHashSet<String> visited = new LinkedHashSet<>();
        LinkedHashSet<String> inProgress = new LinkedHashSet<>();
        List<String> result = new ArrayList<>();
        for (String path : candidates) {
            visit(path, deps, visited, inProgress, result);
        }
        return Collections.unmodifiableList(result);
    }

    private static void visit(String path, Map<String, List<String>> deps,
                              LinkedHashSet<String> visited, LinkedHashSet<String> inProgress,
                              List<String> result) {
        if (visited.contains(path)) {
            return;
        }
        if (!inProgress.add(path)) {
            List<String> chain = new ArrayList<>(inProgress);
            int start = chain.indexOf(path);
            List<String> cycle = new ArrayList<>(chain.subList(start < 0 ? 0 : start, chain.size()));
            cycle.add(path);
            throw ZLangException.of("E_IMPORT", "循环导入模块: " + String.join(" -> ", cycle), -1);
        }
        for (String dep : deps.getOrDefault(path, Collections.emptyList())) {
            visit(dep, deps, visited, inProgress, result);
        }
        inProgress.remove(path);
        visited.add(path);
        result.add(path);
    }

    /** 编译产物字节码（路径 → chunk，含优化后指令；按脚本自身 chunk，不含入口执行态） */
    public Map<String, ZChunk> chunks() {
        ensureCompiled();
        return Collections.unmodifiableMap(new LinkedHashMap<>(chunks));
    }

    public ZChunk chunk(String path) {
        ensureCompiled();
        return chunks.get(normalizePath(path));
    }

    /** 跨脚本依赖图：脚本路径 → 直接导入的工程内脚本路径列表（按 import 顺序去重） */
    public Map<String, List<String>> dependencies() {
        ensureCompiled();
        Map<String, List<String>> copy = new LinkedHashMap<>();
        for (Map.Entry<String, List<String>> e : dependencies.entrySet()) {
            copy.put(e.getKey(), Collections.unmodifiableList(new ArrayList<>(e.getValue())));
        }
        return Collections.unmodifiableMap(copy);
    }

    /** 脚本路径 → 直接 import 的模块名列表 */
    public Map<String, List<String>> imports() {
        ensureCompiled();
        Map<String, List<String>> copy = new LinkedHashMap<>();
        for (Map.Entry<String, List<String>> e : importNames.entrySet()) {
            copy.put(e.getKey(), Collections.unmodifiableList(new ArrayList<>(e.getValue())));
        }
        return Collections.unmodifiableMap(copy);
    }

    /** 拓扑顺序（被依赖脚本在前、入口靠后；无环由 compile 保证） */
    public List<String> executionOrder() {
        ensureCompiled();
        return order;
    }

    // ---------------------------------------------------------------- 执行与会话

    public ZLang lang() {
        ensureCompiled();
        return lang;
    }

    /** 同步运行入口脚本并返回结果（首次自动编译；配置了入口函数时以其为最终入口） */
    public Object run() {
        return run(new Object[0]);
    }

    /** 以参数运行入口函数并返回结果（入口函数参数按位置传入；未指定入口函数时不允许传参） */
    public Object run(Object... args) {
        ensureCompiled();
        Object[] actual = args == null ? new Object[0] : args;
        if (entryFunction == null) {
            if (actual.length > 0) {
                throw ZLangException.of("E_PROJECT",
                        "未指定入口函数，不能传入运行参数（请使用 entry(path#function) 指定入口函数）", -1);
            }
            return lang.run();
        }
        return lang.entryFunction(entryFunction, actual).run();
    }

    /** 基于工程编译产物创建普通执行会话 */
    public ZSession session() {
        ensureCompiled();
        if (entryFunction != null) {
            lang.entryFunction(entryFunction);
        }
        ZSession session = lang.session();
        lastSession = session;
        return session;
    }

    /** 基于工程编译产物创建交互式调试会话（可按 {@code ZBreakpoint.script(path)} 跨脚本下断点） */
    public ZDebugSession debugSession() {
        ensureCompiled();
        if (entryFunction != null) {
            lang.entryFunction(entryFunction);
        }
        ZDebugSession session = lang.debugSession();
        lastSession = session;
        return session;
    }

    /** 最近一次通过工程创建的会话（未创建为 null） */
    public ZSession lastSession() {
        return lastSession;
    }

    // ---------------------------------------------------------------- 清单与导出

    private Map<String, Object> manifestMap() {
        ensureCompiled();
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("language", "zscript-project");
        out.put("version", 1);
        out.put("entry", resolveEntry());
        if (entryFunction != null) {
            out.put("entryFunction", entryFunction);
        }
        List<Map<String, Object>> scriptList = new ArrayList<>();
        for (ZScriptFile file : scripts.values()) {
            Map<String, Object> item = file.toMap();
            item.put("imports", importNames.getOrDefault(file.path(), Collections.emptyList()));
            item.put("dependencies", dependencies.getOrDefault(file.path(), Collections.emptyList()));
            ZChunk chunk = chunks.get(file.path());
            item.put("instructions", chunk == null ? 0 : chunk.code.size());
            scriptList.add(item);
        }
        out.put("scripts", scriptList);
        out.put("tree", tree().toMap());
        out.put("order", order);
        out.put("dependencies", dependencies);
        return out;
    }

    /** 确定性 JSON 工程清单：入口、脚本列表（模块名/行数/导入/依赖/指令数）、拓扑顺序、依赖图 */
    public String manifest() {
        return ZDebugSnapshot.writeJson(manifestMap());
    }

    /** 工程完整导出：清单 + 最近一次会话（若已创建） */
    public Map<String, Object> export() {
        Map<String, Object> out = manifestMap();
        if (lastSession != null) {
            out.put("session", lastSession.export());
        }
        return out;
    }

    public String exportJson() {
        return ZDebugSnapshot.writeJson(export());
    }

    // ---------------------------------------------------------------- 目录加载

    /**
     * 从目录递归加载 {@code .zs}/{@code .zlang} 脚本（UTF-8，相对路径作为脚本路径），
     * 入口沿用默认规则（单脚本或 main.zs/main.zlang）；等价于 {@code ZProjectLoader.of(root).load()}。
     */
    public static ZProject load(Path root) throws IOException {
        return ZProjectLoader.of(root).load();
    }

    /** 从目录加载并指定入口脚本路径 */
    public static ZProject load(Path root, String entryPath) throws IOException {
        return ZProjectLoader.of(root).entry(entryPath).load();
    }

    // ---------------------------------------------------------------- 内部

    private void invalidate() {
        compiled = false;
        lang = null;
        chunks.clear();
        dependencies.clear();
        importNames.clear();
        order = Collections.emptyList();
    }

    private void ensureCompiled() {
        if (!compiled) {
            compile();
        }
    }

    private String resolveEntry() {
        if (entry != null) {
            if (!scripts.containsKey(entry)) {
                throw ZLangException.of("E_PROJECT", "入口脚本未注册: " + entry
                        + "（已注册脚本: " + scripts.keySet() + "）", -1);
            }
            return entry;
        }
        if (scripts.isEmpty()) {
            throw ZLangException.of("E_PROJECT", "工程尚未注册任何脚本", -1);
        }
        if (scripts.size() == 1) {
            return scripts.keySet().iterator().next();
        }
        if (scripts.containsKey("main.zs")) {
            return "main.zs";
        }
        if (scripts.containsKey("main.zlang")) {
            return "main.zlang";
        }
        throw ZLangException.of("E_PROJECT",
                "未指定入口脚本：多脚本工程请调用 entry(path)（或提供 main.zs / main.zlang）", -1);
    }

    /** 入口声明规范化：支持 {@code path} 或 {@code path#function}，校验函数名为合法标识符 */
    public static String normalizeEntrySpec(String spec) {
        if (spec == null) {
            throw new IllegalArgumentException("入口脚本不能为空");
        }
        String raw = spec.trim();
        if (raw.isEmpty()) {
            throw new IllegalArgumentException("入口脚本不能为空");
        }
        int hash = raw.indexOf('#');
        if (hash < 0) {
            return normalizePath(raw);
        }
        if (raw.indexOf('#', hash + 1) >= 0) {
            throw new IllegalArgumentException("入口声明只能包含一个 #: " + spec);
        }
        String path = normalizePath(raw.substring(0, hash));
        String function = raw.substring(hash + 1).trim();
        if (function.isEmpty()) {
            throw new IllegalArgumentException("入口函数名不能为空: " + spec);
        }
        if (!isIdentifier(function)) {
            throw new IllegalArgumentException("入口函数名不合法: " + function);
        }
        return path + "#" + function;
    }

    /** 取入口声明中的脚本路径（{@code path#function} 返回 path） */
    public static String entryScriptPath(String spec) {
        String normalized = normalizeEntrySpec(spec);
        int hash = normalized.indexOf('#');
        return hash < 0 ? normalized : normalized.substring(0, hash);
    }

    /** 取入口声明中的函数名（无 {@code #function} 返回 null） */
    public static String entryFunctionName(String spec) {
        String normalized = normalizeEntrySpec(spec);
        int hash = normalized.indexOf('#');
        return hash < 0 ? null : normalized.substring(hash + 1);
    }

    private static boolean isIdentifier(String value) {
        if (value.isEmpty() || !(Character.isLetter(value.charAt(0)) || value.charAt(0) == '_')) {
            return false;
        }
        for (int i = 1; i < value.length(); i++) {
            char c = value.charAt(i);
            if (!(Character.isLetterOrDigit(c) || c == '_')) {
                return false;
            }
        }
        return true;
    }

    /** 工程路径规范化：统一 {@code /}、去掉 {@code ./}、拒绝绝对路径与 {@code ..} */
    public static String normalizePath(String path) {
        if (path == null) {
            throw new IllegalArgumentException("脚本路径不能为空");
        }
        String raw = path.trim().replace('\\', '/');
        if (raw.startsWith("/")) {
            throw new IllegalArgumentException("脚本路径须为工程内相对路径: " + path);
        }
        List<String> segments = new ArrayList<>();
        for (String segment : raw.split("/")) {
            if (segment.isEmpty() || ".".equals(segment)) {
                continue;
            }
            if ("..".equals(segment)) {
                throw new IllegalArgumentException("脚本路径不能包含 ..: " + path);
            }
            segments.add(segment);
        }
        if (segments.isEmpty()) {
            throw new IllegalArgumentException("脚本路径不能为空");
        }
        return String.join("/", segments);
    }

    private static String defaultModuleName(String normalizedPath) {
        int slash = normalizedPath.lastIndexOf('/');
        String base = slash >= 0 ? normalizedPath.substring(slash + 1) : normalizedPath;
        int dot = base.lastIndexOf('.');
        return dot > 0 ? base.substring(0, dot) : base;
    }
}
