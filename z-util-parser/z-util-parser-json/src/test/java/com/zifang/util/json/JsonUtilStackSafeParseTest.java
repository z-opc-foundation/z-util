package com.zifang.util.json;

import com.zifang.util.json.exception.JsonParseException;
import com.zifang.util.json.model.JsonArray;
import com.zifang.util.json.model.JsonObject;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.fail;

/**
 * 栈安全解析能力（IterativeJsonParser）回归：
 * 大响应数据量不爆栈且线性耗时、深嵌套不爆栈、非法输入与转义语义保持既有契约。
 * 背景：旧 G4 动态文法解析 ~900KB 报文耗时 20s+，3000 层嵌套直接 StackOverflowError。
 */
public class JsonUtilStackSafeParseTest {

    /** 大报文数据量：~900KB / 4000 组嵌套对象数组，毫秒级完成且内容完整。 */
    @Test
    public void 大数据量报文解析不爆栈且不慢() {
        StringBuilder sb = new StringBuilder("{\"groups\":[");
        for (int i = 0; i < 4000; i++) {
            if (i > 0) sb.append(',');
            sb.append("{\"groupKey\":\"group-").append(i)
                    .append("\",\"displayName\":\"display-name-").append(i)
                    .append("\",\"repoCount\":").append(i % 7)
                    .append(",\"repos\":[\"repo-alpha-").append(i).append("\",\"repo-beta-").append(i)
                    .append("\"],\"desc\":\"population line ").append(i)
                    .append(" lorem ipsum dolor sit amet consectetur adipiscing elit sed do eiusmod tempor\"}");
        }
        sb.append("]}");
        String big = sb.toString();
        assertTrue( big.length() > 500_000, "测试报文应达到数百 KB 量级，实际 " + big.length());

        long t0 = System.currentTimeMillis();
        Object parsed = JsonUtil.parse(big);
        long cost = System.currentTimeMillis() - t0;

        JsonObject root = (JsonObject) parsed;
        JsonArray groups = root.getJsonArray("groups");
        assertEquals(4000, groups.size());
        JsonObject g = groups.getJsonObject(3999);
        assertEquals("group-3999", g.get("groupKey"));
        assertEquals(2, g.getJsonArray("repos").size());
        assertTrue( cost < 10_000, "线性解析 900KB 应在数秒内完成，实际 " + cost + "ms");
    }

    /** 深嵌套数组：6000 层显式栈解析不爆栈。 */
    @Test
    public void 深嵌套数组解析不爆栈() {
        int depth = 6000;
        StringBuilder sb = new StringBuilder(depth * 2 + 1);
        for (int i = 0; i < depth; i++) sb.append('[');
        sb.append("42");
        for (int i = 0; i < depth; i++) sb.append(']');

        Object cur = JsonUtil.parse(sb.toString());
        for (int i = 0; i < depth; i++) {
            assertTrue( cur instanceof JsonArray, "第 " + i + " 层应为 JsonArray");
            JsonArray arr = (JsonArray) cur;
            assertEquals(1, arr.size());
            cur = arr.get(0);
        }
        assertEquals(Integer.valueOf(42), cur);
    }

    /** 深嵌套对象：3000 层 {"a":...} 不爆栈。 */
    @Test
    public void 深嵌套对象解析不爆栈() {
        int depth = 3000;
        StringBuilder sb = new StringBuilder(depth * 6 + 10);
        for (int i = 0; i < depth; i++) sb.append("{\"a\":");
        sb.append("1");
        for (int i = 0; i < depth; i++) sb.append('}');

        Object cur = JsonUtil.parse(sb.toString());
        for (int i = 0; i < depth; i++) {
            assertTrue( cur instanceof JsonObject, "第 " + i + " 层应为 JsonObject");
            cur = ((JsonObject) cur).get("a");
        }
        assertEquals(Integer.valueOf(1), cur);
    }

    /** 深嵌套结果的 toJson/toString（美化输出）同样走显式栈迭代，不爆栈且可回读。 */
    @Test
    public void 深嵌套结果美化输出不爆栈且可回读() {
        int depth = 1500;
        StringBuilder sb = new StringBuilder(depth * 2 + 1);
        for (int i = 0; i < depth; i++) sb.append('[');
        sb.append("42");
        for (int i = 0; i < depth; i++) sb.append(']');
        Object parsed = JsonUtil.parse(sb.toString());

        String pretty = JsonUtil.toJson(parsed);
        assertTrue( pretty.startsWith("[\n"), "美化输出应包含开括号");
        Object back = JsonUtil.parse(pretty);
        for (int i = 0; i < depth; i++) {
            assertTrue( back instanceof JsonArray, "第 " + i + " 层应为 JsonArray");
            back = ((JsonArray) back).get(0);
        }
        assertEquals(Integer.valueOf(42), back);
    }

    /** 整数/浮点/长整型边界类型与旧 parseScalar 契约一致。 */
    @Test
    public void 数字类型映射保持既有契约() {
        JsonObject obj = JsonUtil.parseObject(
                "{\"i\":2147483647,\"l\":2147483648,\"d\":1.5e3,\"neg\":-7}");
        assertEquals(Integer.valueOf(2147483647), obj.get("i"));
        assertEquals(Long.valueOf(2147483648L), obj.get("l"));
        assertEquals(1500.0, ((Number) obj.get("d")).doubleValue(), 0.0);
        assertEquals(Integer.valueOf(-7), obj.get("neg"));
    }

    /** 字符串转义：unicode 转义与 UTF-16 代理对合并。 */
    @Test
    public void unicode代理对转义正确合并() {
        String json = "{\"emoji\":\"\\" + "ud83d\\" + "ude00\",\"cn\":\"\\" + "u4e2d\\" + "u6587\"}";
        JsonObject obj = JsonUtil.parseObject(json);
        assertEquals(new String(Character.toChars(0x1F600)), obj.get("emoji"));
        assertEquals("中文", obj.get("cn"));
    }

    /** 非法 JSON 抛 JsonParseException；quiet 入口吞掉返回 null。 */
    @Test
    public void 非法输入抛JsonParseException() {
        String[] bad = {"{\"a\":1,}", "[1,]", "{\"a\":}", "{\"a\":1} extra", "{\"a\":\"unterminated", "{'a':1}"};
        for (String json : bad) {
            try {
                JsonUtil.parseObject(json);
                fail("应拒绝非法 JSON: " + json);
            } catch (JsonParseException expected) {
                // ok
            }
        }
        assertNull(JsonUtil.parseObjectQuietly("{invalid}"));
    }
}
