package com.zifang.util.zlang;

import com.zifang.util.zlang.bytecode.ZOpcode;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * ZLang 公共 manifest 能力：源码级程序清单（委托 {@link ZLang#manifest()}）与引擎能力清单。
 * 供 z-script、Agent 工具链以统一口径发现语言版本、能力、沙箱模式与诊断码。
 */
public final class ZLangManifest {

    /** manifest 结构版本。 */
    public static final int VERSION = 1;

    private ZLangManifest() {
    }

    /** 编译源码并返回机器可读程序 manifest（JSON 字符串）。语法/编译错误抛 {@link ZLangException}。 */
    public static String of(String sourceCode) {
        return ZLang.create().compile(sourceCode).manifest();
    }

    /** 引擎能力清单（结构化）。 */
    public static Map<String, Object> engine() {
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("language", "zlang");
        out.put("engine", "z-util-expr-zlang");
        out.put("manifestVersion", VERSION);
        out.put("modes", Arrays.asList("expression", "script"));
        out.put("pipeline", Arrays.asList("g4-lexer", "g4-parser", "ZHandler", "ZOpcode", "ZOptimizer", "ZVm"));
        out.put("handlers", ZHandler.values().length);
        out.put("opcodes", ZOpcode.values().length);
        out.put("capabilities", new ArrayList<>(ZCapabilities.KNOWN));
        Map<String, Object> sandbox = new LinkedHashMap<>();
        sandbox.put("expressionHostAccess", false);
        sandbox.put("scriptCapsEnforced", true);
        sandbox.put("timeoutSupported", true);
        out.put("sandbox", sandbox);
        List<String> codes = Arrays.asList(
                "E_SYNTAX", "E_UNDEFINED_VAR", "E_UNDEFINED_FN", "E_ARG_COUNT",
                "E_NOT_CALLABLE", "E_INDEX", "E_DIV_ZERO", "E_MOD_ZERO", "E_CONTRACT",
                "E_ASSERT", "E_CAP", "E_CAPS", "E_INTENT", "E_TYPE", "E_THROW",
                "E_LIMIT", "E_IMPORT", "E_DEBUG_ABORT", "E_SANDBOX");
        out.put("diagnosticCodes", codes);
        return out;
    }

    /** 引擎能力清单（JSON 字符串，便于跨语言/接口直接输出）。 */
    public static String engineJson() {
        StringBuilder sb = new StringBuilder();
        sb.append("{\"language\":\"zlang\",\"engine\":\"z-util-expr-zlang\"");
        sb.append(",\"manifestVersion\":").append(VERSION);
        sb.append(",\"modes\":[\"expression\",\"script\"]");
        sb.append(",\"pipeline\":[\"g4-lexer\",\"g4-parser\",\"ZHandler\",\"ZOpcode\",\"ZOptimizer\",\"ZVm\"]");
        sb.append(",\"handlers\":").append(ZHandler.values().length);
        sb.append(",\"opcodes\":").append(ZOpcode.values().length);
        sb.append(",\"capabilities\":[");
        boolean first = true;
        for (String cap : ZCapabilities.KNOWN) {
            if (!first) sb.append(',');
            sb.append('"').append(cap).append('"');
            first = false;
        }
        sb.append("],\"sandbox\":{\"expressionHostAccess\":false,\"scriptCapsEnforced\":true,\"timeoutSupported\":true}");
        sb.append(",\"diagnosticCodes\":[");
        first = true;
        for (String code : Arrays.asList(
                "E_SYNTAX", "E_UNDEFINED_VAR", "E_UNDEFINED_FN", "E_ARG_COUNT",
                "E_NOT_CALLABLE", "E_INDEX", "E_DIV_ZERO", "E_MOD_ZERO", "E_CONTRACT",
                "E_ASSERT", "E_CAP", "E_CAPS", "E_INTENT", "E_TYPE", "E_THROW",
                "E_LIMIT", "E_IMPORT", "E_DEBUG_ABORT", "E_SANDBOX")) {
            if (!first) sb.append(',');
            sb.append('"').append(code).append('"');
            first = false;
        }
        sb.append("]}");
        return sb.toString();
    }
}
