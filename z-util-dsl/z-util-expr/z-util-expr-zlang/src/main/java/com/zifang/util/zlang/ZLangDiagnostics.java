package com.zifang.util.zlang;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * ZLang 统一诊断输出：把任意异常归一为 Agent/调用方可消费的结构化诊断字段。
 */
public final class ZLangDiagnostics {

    private ZLangDiagnostics() {
    }

    /**
     * 转换异常为诊断 Map：ZLangException 保留 code/message/line/function/stack/hint；
     * 沙箱与超时异常映射为对应稳定错误码；其他异常归为 E_RUNTIME。
     */
    public static Map<String, Object> of(Throwable throwable) {
        if (throwable instanceof ZLangException) {
            Map<String, Object> out = new LinkedHashMap<>(
                    ((ZLangException) throwable).toDiagnostic());
            out.put("severity", "error");
            return out;
        }
        ZLangException zle = findZLangException(throwable);
        if (zle != null) {
            Map<String, Object> out = new LinkedHashMap<>(zle.toDiagnostic());
            out.put("severity", "error");
            return out;
        }
        String code = "E_RUNTIME";
        String hint = "查看异常类型与堆栈定位问题";
        if (throwable instanceof ZLangSecurityException) {
            code = ((ZLangSecurityException) throwable).code();
            hint = "移除危险宿主访问，或在脚本顶部用 caps [...] 声明所需能力";
        } else if (throwable instanceof ZLangTimeoutException) {
            code = "E_TIMEOUT";
            hint = "检查死循环或降低单次计算量，必要时调大超时时间";
        }
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("code", code);
        out.put("message", throwable == null ? null : throwable.getMessage());
        out.put("line", -1);
        out.put("function", null);
        out.put("stack", null);
        out.put("hint", hint);
        out.put("severity", "error");
        return out;
    }

    private static ZLangException findZLangException(Throwable t) {
        for (Throwable cur = t; cur != null; cur = cur.getCause() == cur ? null : cur.getCause()) {
            if (cur instanceof ZLangException) {
                return (ZLangException) cur;
            }
        }
        return null;
    }
}
