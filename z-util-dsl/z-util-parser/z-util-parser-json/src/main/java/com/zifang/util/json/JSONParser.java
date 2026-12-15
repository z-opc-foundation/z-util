package com.zifang.util.json;

import com.zifang.util.json.exception.JsonParseException;
import com.zifang.util.json.model.JsonArray;
import com.zifang.util.json.model.JsonObject;

/**
 * JSON 解析入口（模型层）。
 * <p>
 * 实际解析委托给 {@link IterativeJsonParser}（单遍扫描 + 显式栈）：
 * 大响应（数百 KB~MB）与深嵌套（数千层）都不会 StackOverflowError，性能为 O(n)。
 * 旧版基于 G4 动态文法（DynamicLexer / DynamicParser）的解释路径已退役；
 * {@code JsonLexer.g4 / JsonParser.g4} 仅作文法参考保留，不再被运行时加载。
 * <p>
 * 对标 {@code fromJSON(String)} / {@code parseObject(String)} / {@code parseArray(String)} 三个入口。
 */
public class JSONParser {

    /**
     * 将 JSON 字符串解析为 Java 对象（JsonObject / JsonArray / 标量）。
     *
     * @param json JSON 字符串
     * @return JsonObject、JsonArray 或标量值（String/Number/Boolean/null）
     * @throws JsonParseException 如果格式非法
     */
    public Object fromJSON(String json) {
        return IterativeJsonParser.parse(json);
    }

    /**
     * 将 JSON 字符串解析为 JsonObject。
     *
     * @param json JSON 字符串
     * @return JsonObject
     * @throws JsonParseException 如果根节点不是对象
     */
    public JsonObject parseObject(String json) {
        Object result = fromJSON(json);
        if (result instanceof JsonObject) return (JsonObject) result;
        if (result instanceof JsonArray) {
            throw new JsonParseException("JSON is an array, not an object");
        }
        throw new JsonParseException("Unexpected root type: " + result.getClass().getSimpleName());
    }

    /**
     * 将 JSON 字符串解析为 JsonArray。
     *
     * @param json JSON 字符串
     * @return JsonArray
     * @throws JsonParseException 如果根节点不是数组
     */
    public JsonArray parseArray(String json) {
        Object result = fromJSON(json);
        if (result instanceof JsonArray) return (JsonArray) result;
        if (result instanceof JsonObject) {
            throw new JsonParseException("JSON is an object, not an array");
        }
        throw new JsonParseException("Unexpected root type: " + result.getClass().getSimpleName());
    }
}
