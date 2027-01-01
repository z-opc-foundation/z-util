package com.zifang.util.json;

import com.zifang.util.json.annotation.JsonDeserialize;
import com.zifang.util.json.annotation.JsonSerialize;
import com.zifang.util.json.annotation.JsonType;
import com.zifang.util.json.define.TypeReference;
import com.zifang.util.json.exception.JsonTypeException;
import com.zifang.util.json.model.JsonArray;
import com.zifang.util.json.model.JsonObject;
import com.zifang.util.json.serializer.SerializerRegistry;
import com.zifang.util.json.serializer.ValueDeserializer;
import com.zifang.util.json.serializer.ValueSerializer;

import java.lang.reflect.Field;
import java.lang.reflect.Modifier;
import java.lang.reflect.ParameterizedType;
import java.lang.reflect.Type;
import java.lang.reflect.TypeVariable;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.MonthDay;
import java.time.OffsetDateTime;
import java.time.Period;
import java.time.Year;
import java.time.YearMonth;
import java.time.ZonedDateTime;
import java.time.temporal.TemporalAccessor;
import java.time.temporal.TemporalAmount;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;

/**
 * JSON 工具类，提供 JSON 序列化与反序列化、JSONPath 查询等功能。
 * <p>
 * 支持注解驱动的序列化控制：
 * <ul>
 *   <li>{@code @JsonSerialize(using=KeepLongSerializer.class)} — Long 序列化为字符串，避免 JS 精度丢失</li>
 *   <li>{@code @JsonSerialize(format="yyyy-MM-dd")} — Date 字段格式化</li>
 *   <li>{@code @JsonSerialize(ignore=true)} — 序列化时忽略字段</li>
 *   <li>{@code @JsonSerialize(name="alias")} — 序列化时使用别名</li>
 *   <li>{@code @JsonSerialize(nonNull=true)} — 仅该字段为 null 时不输出（逐字段，
 *       同类其他字段的 null 照常保留；与类级 {@code @JsonType(nonNull=true)} 的区别就在这）</li>
 *   <li>{@code @JsonDeserialize(alias={"a","b"})} — 反序列化额外接受备选属性名</li>
 *   <li>{@code @JsonDeserialize(ignore=true)} — 反序列化不回填该字段</li>
 *   <li>{@code @JsonType}（类级）— naming（类级 snake/kebab 命名策略）、
 *       nonNull（序列化跳过 null 字段）、exclude（类级忽略名单，双向）</li>
 * </ul>
 * <p>反序列化天然容忍未知键（按字段驱动查找，多出来的键不报错）；目标类没有
 * 无参构造器时走构造器绑定：取唯一的带参构造器按参数名（编译期 {@code -parameters}）
 * 对上字段回填，约定「参数名 = 字段名」。
 *
 * @author zifang
 */
public class JsonUtil {

    private static final JSONParser PARSER = new JSONParser();
    private static final SerializerRegistry REGISTRY = SerializerRegistry.getInstance();

    // ==================== Field Metadata Cache ====================

    /**
     * POJO 序列化时的字段元数据（注解信息、序列化器实例）。
     */
    private static final Map<Class<?>, List<FieldMeta>> serializeMetaCache = new ConcurrentHashMap<>();

    /**
     * POJO 反序列化时的字段元数据（注解信息、反序列化器实例）。
     */
    private static final Map<Class<?>, List<FieldMeta>> deserializeMetaCache = new ConcurrentHashMap<>();

    /**
     * 序列化时检测循环引用的 visited 集合（FEATURE008 P1 修复 2026-06-25）。
     * <p>用 {@link IdentityHashMap} 而非普通 Set，避免 POJO 自身 {@code equals/hashCode} 干扰；
     * 用 {@link ThreadLocal} 隔离并发调用，并在 {@link #toJson} 顶层清空。</p>
     * <p>命中循环引用时该字段序列化为 {@code "null"}，避免 {@link StackOverflowError}。
     * 该行为与 FastJSON 默认行为一致，比 Jackson 的"直接抛异常"更友好（不破坏业务流）。</p>
     */
    private static final ThreadLocal<Set<Object>> SERIALIZE_VISITED =
            ThreadLocal.withInitial(() -> Collections.newSetFromMap(new IdentityHashMap<>()));

    /**
     * 全局 Long 转字符串序列化开关，仅对未显式指定序列化器的字段生效。
     * <p>用 {@link ThreadLocal} 隔离并发调用，{@link #toJsonWithLongAsString} 用完即复位。</p>
     */
    private static final ThreadLocal<Boolean> LONG_AS_STRING_MODE =
            ThreadLocal.withInitial(() -> Boolean.FALSE);

    /**
     * 全局 null 剔除开关，仅对 POJO 字段与 Map 条目生效（集合/数组元素仍输出 null，与 Jackson
     * {@code JsonInclude.Include.NON_NULL} 语义一致）。
     * <p>用 {@link ThreadLocal} 隔离并发调用，{@link #toJsonExcludingNulls} 用完即复位。</p>
     */
    private static final ThreadLocal<Boolean> SKIP_NULL_MODE =
            ThreadLocal.withInitial(() -> Boolean.FALSE);

    private static class FieldMeta {
        final Field field;
        final String jsonName;           // 序列化后的 JSON 属性名
        final boolean ignore;
        final ValueSerializer serializer;
        final ValueDeserializer deserializer;
        final String dateFormat;         // 注解中的 format 值
        final String[] aliases;          // 反序列化备选属性名（@JsonDeserialize.alias）
        final boolean nonNull;           // 序列化时该字段为 null 则整个键不输出（@JsonSerialize.nonNull）

        FieldMeta(Field field,
                  String jsonName,
                  boolean ignore,
                  ValueSerializer serializer,
                  ValueDeserializer deserializer,
                  String dateFormat) {
            this(field, jsonName, ignore, serializer, deserializer, dateFormat, new String[0]);
        }

        FieldMeta(Field field,
                  String jsonName,
                  boolean ignore,
                  ValueSerializer serializer,
                  ValueDeserializer deserializer,
                  String dateFormat,
                  String[] aliases) {
            this(field, jsonName, ignore, serializer, deserializer, dateFormat, aliases, false);
        }

        FieldMeta(Field field,
                  String jsonName,
                  boolean ignore,
                  ValueSerializer serializer,
                  ValueDeserializer deserializer,
                  String dateFormat,
                  String[] aliases,
                  boolean nonNull) {
            this.field = field;
            this.jsonName = jsonName;
            this.ignore = ignore;
            this.serializer = serializer;
            this.deserializer = deserializer;
            this.dateFormat = dateFormat;
            this.aliases = aliases;
            this.nonNull = nonNull;
        }
    }

    // ==================== 解析入口 ====================

    /**
     * 解析为通用 Java 结构：对象给 {@link JsonObject}，数组给 {@link JsonArray}，
     * 标量给对应的 String/Number/Boolean/null。
     * <p>需要事先知道文档是对象还是数组时，用语义更明确的 {@link #parseObject(String)}
     * 或 {@link #parseArray(String)}，它们在类型不符时会抛 {@code JsonTypeException}。</p>
     *
     * @param json JSON字符串
     * @return 解析结果；json 为 null 或空白时返回 null
     */
    public static Object parse(String json) {
        if (json == null || json.trim().isEmpty()) return null;
        return PARSER.fromJSON(json.trim());
    }

    /**
     * 把 {@link JsonObject}/{@link JsonArray} 递归摊平成 plain 的 {@link LinkedHashMap}/{@link ArrayList}。
     * <p>解析器产出的是这两种容器，而 {@code JsonObject} 的 {@code toString()} 是缩进格式，
     * 直接把它交给 {@link #toJson} 会出多行空白；需要紧凑单行输出时必须先过这一层。</p>
     * <p>保序：{@code JsonObject} 内部用 {@code LinkedHashMap}，键序即 JSON 文档里的顺序，
     * 摊平后仍是文档顺序（嵌套层级同样保序）。</p>
     *
     * @param node 解析结果，或任意已知的 JSON 树节点
     * @return 摊平后的 plain 结构；非容器类型原样返回
     */
    public static Object toPlainValue(Object node) {
        if (node instanceof JsonObject) {
            Map<String, Object> m = new LinkedHashMap<>();
            for (Map.Entry<String, Object> e : ((JsonObject) node).getAllKeyValue()) {
                m.put(e.getKey(), toPlainValue(e.getValue()));
            }
            return m;
        }
        if (node instanceof JsonArray) {
            JsonArray a = (JsonArray) node;
            List<Object> l = new ArrayList<>(a.size());
            for (int i = 0; i < a.size(); i++) {
                l.add(toPlainValue(a.get(i)));
            }
            return l;
        }
        return node;
    }

    public static JsonObject parseObject(String json) {
        if (json == null || json.trim().isEmpty()) return new JsonObject();
        Object parsed = PARSER.fromJSON(json.trim());
        if (parsed instanceof JsonObject) return (JsonObject) parsed;
        throw new JsonTypeException("JSON is not an object: " + json);
    }

    public static JsonArray parseArray(String json) {
        if (json == null || json.trim().isEmpty()) return new JsonArray();
        Object parsed = PARSER.fromJSON(json.trim());
        if (parsed instanceof JsonArray) return (JsonArray) parsed;
        throw new JsonTypeException("JSON is not an array: " + json);
    }

    /**
     * 将JSON对象字符串安全解析为Map。
     * <p>
     * json为null、空白、解析失败、非对象结构或字面量null时返回空Map，不抛出异常，
     * 适用于扩展字段、配置串等来源不可信的场景。
     *
     * @param json JSON字符串
     * @return 键值映射；解析失败时返回空Map
     */
    public static Map<String, Object> parseToMap(String json) {
        Map<String, Object> result = new LinkedHashMap<>();
        if (json == null || json.trim().isEmpty()) {
            return result;
        }
        try {
            JsonObject jsonObject = parseObject(json);
            for (Map.Entry<String, Object> entry : jsonObject.getAllKeyValue()) {
                result.put(entry.getKey(), entry.getValue());
            }
        } catch (Exception e) {
            // 解析失败保持空Map
        }
        return result;
    }

    // ==================== 序列化 ====================

    public static <T> String toJson(T t) {
        if (t == null) return "null";
        // 仅在顶层调用时清空 visited；嵌套调用要保留祖先栈以正确检测循环引用。
        // (FEATURE008 P1 修复 2026-06-25 v2：原版每次都 clear() 会让 solvePojo 内部 toJson(value) 把栈清空，
        //  失去循环引用检测能力，StackOverflow 仍然会发生)
        Set<Object> visited = SERIALIZE_VISITED.get();
        boolean isTopCall = visited.isEmpty();
        if (isTopCall) {
            visited.clear();  // 防御性清空：上层调用者可能没在 finally 里清
        }
        try {
            if (t instanceof JsonObject || t instanceof JsonArray) return t.toString();
            if (t instanceof String) return "\"" + escapeString((String) t) + "\"";
            if (t instanceof Number || t instanceof Boolean) {
                if (t instanceof Double || t instanceof Float) {
                    double d = ((Number) t).doubleValue();
                    if (!Double.isFinite(d)) {
                        // NaN/Infinity 写出去就是非法 JSON（RFC 8259 禁止），读回来即解析失败——拒绝写出
                        throw new IllegalArgumentException("NaN/Infinity 不是合法 JSON 值，拒绝写出: " + t);
                    }
                }
                if (t instanceof Long && LONG_AS_STRING_MODE.get()) {
                    return "\"" + t + "\"";
                }
                return String.valueOf(t);
            }
            if (t instanceof Date) return String.valueOf(((Date) t).getTime());
            // java.time（JSR-310）：必须在此显式分派。
            // 缺这一分支时这些类型会掉进 solvePojo 反射其私有字段，后果分两档：
            //   JDK 9+ 抛 InaccessibleObjectException（module java.base 不 "opens java.time"）；
            //   JDK 8  不抛，但静默输出内部结构，ZonedDateTime 尤其糟——会把整张时区转换表
            //   （数千个数字）灌进 JSON。两者都实测过，不是推断。
            // 这里统一输出 ISO-8601 文本，与 java.time 自身的 toString() 一致，可读且跨时区无歧义。
            if (t instanceof TemporalAccessor || t instanceof TemporalAmount) {
                return "\"" + escapeString(t.toString()) + "\"";
            }
            if (t instanceof Collection) return solveList((Collection<?>) t);
            if (t instanceof Map) return solveMap((Map<?, ?>) t);
            if (t.getClass().isArray()) return solveArray(t);
            // 枚举输出 name() 字符串。缺这一支会掉进 solvePojo：name()/ordinal() 不是 bean
            // getter，于是被当成无属性对象输出成 {"name":null,"ordinal":null} —— 看着像有值，
            // 读回来却在 Enum.valueOf 上炸。Jackson 默认也是写 name，两边才对得上。
            if (t instanceof Enum) return "\"" + escapeString(((Enum<?>) t).name()) + "\"";
            return solvePojo(t);
        } finally {
            if (isTopCall) {
                visited.clear();  // 顶层结束清理，避免 ThreadLocal 内存泄漏 / 下次调用误判
            }
        }
    }

    public static <T> String toJsonPretty(T t) {
        return prettyPrint(toJson(t), 0);
    }

    /**
     * 全局 Long 转字符串序列化：对象中所有 Long（含嵌套集合/Map/POJO字段）序列化为字符串。
     * <p>
     * 避免 JavaScript 处理超过 2^53-1 的整数时丢失精度。
     * 与字段级注解 {@code @JsonSerialize(using=KeepLongSerializer.class)} 的区别：
     * 注解需要逐字段标注，本方法对整个对象的所有 Long 生效；
     * 已显式指定序列化器的字段仍以注解为准。
     *
     * @param value 待序列化对象
     * @return JSON字符串；value为null时返回"null"
     */
    public static String toJsonWithLongAsString(Object value) {
        LONG_AS_STRING_MODE.set(Boolean.TRUE);
        try {
            return toJson(value);
        } finally {
            LONG_AS_STRING_MODE.set(Boolean.FALSE);
        }
    }

    /**
     * 剔除 null 后序列化：POJO 中值为 null 的字段、以及 Map 中值为 null 的条目一律不输出。
     * <p>
     * 对应 Jackson 的 {@code JsonInclude.Include.NON_NULL}。集合与数组中的 null 元素仍然输出，
     * 与 Jackson 该配置的语义一致（它只作用于 bean 属性与 map entry，不作用于数组元素）。
     *
     * @param value 待序列化对象
     * @return JSON字符串；value为null时返回"null"
     */
    public static String toJsonExcludingNulls(Object value) {
        SKIP_NULL_MODE.set(Boolean.TRUE);
        try {
            return toJson(value);
        } finally {
            SKIP_NULL_MODE.set(Boolean.FALSE);
        }
    }

    // ==================== 反序列化 ====================

    public static <T> T fromJson(String jsonStr, TypeReference<T> typeRef) {
        if (jsonStr == null || jsonStr.trim().isEmpty()) return null;
        Object parsed = PARSER.fromJSON(jsonStr.trim());
        return convertValue(parsed, typeRef.getType());
    }

    public static <T> T fromJson(String jsonStr, Class<T> clazz) {
        if (jsonStr == null || jsonStr.trim().isEmpty()) return null;
        Object parsed = PARSER.fromJSON(jsonStr.trim());
        return convertValue(parsed, clazz);
    }

    // ==================== 字符串级便捷操作 ====================

    /**
     * 从JSON字符串中获取指定键的字符串值
     * <p>
     * 值为字符串时原样返回；值为数字、布尔、对象或数组时返回其JSON表示。
     *
     * @param json JSON字符串，为null或空白时视为空对象
     * @param key  键名
     * @return 字符串值；键不存在时返回null
     */
    public static String getString(String json, String key) {
        Object value = parseLenient(json).get(key);
        if (value == null) {
            return null;
        }
        return value instanceof String ? (String) value : toJson(value);
    }

    /**
     * 从JSON字符串中获取指定键的String值，键不存在时返回默认值
     *
     * @param json         JSON字符串，为null或空白时视为空对象
     * @param key          键名
     * @param defaultValue 键不存在时的默认返回值
     * @return 字符串值；键不存在时返回defaultValue
     */
    public static String getString(String json, String key, String defaultValue) {
        String value = getString(json, key);
        return value == null ? defaultValue : value;
    }

    /**
     * 从JSON字符串中获取指定键的Integer值
     *
     * @param json JSON字符串，为null或空白时视为空对象
     * @param key  键名
     * @return Integer值；值不是数字或数字字符串时返回null
     */
    public static Integer getInteger(String json, String key) {
        return toIntegerOrNull(parseLenient(json).get(key));
    }

    /**
     * 从JSON字符串中获取指定键的Integer值，键不存在或无法解析时返回默认值
     *
     * @param json         JSON字符串，为null或空白时视为空对象
     * @param key          键名
     * @param defaultValue 键不存在或值无法解析时的默认返回值
     * @return Integer值；解析失败时返回defaultValue
     */
    public static Integer getInteger(String json, String key, Integer defaultValue) {
        Integer value = toIntegerOrNull(parseLenient(json).get(key));
        return value == null ? defaultValue : value;
    }

    /**
     * 从JSON字符串中获取指定键的Long值
     *
     * @param json JSON字符串，为null或空白时视为空对象
     * @param key  键名
     * @return Long值；值不是数字或数字字符串时返回null
     */
    public static Long getLong(String json, String key) {
        return toLongOrNull(parseLenient(json).get(key));
    }

    /**
     * 从JSON字符串中获取指定键的Double值
     *
     * @param json JSON字符串，为null或空白时视为空对象
     * @param key  键名
     * @return Double值；值不是数字或数字字符串时返回null
     */
    public static Double getDouble(String json, String key) {
        return toDoubleOrNull(parseLenient(json).get(key));
    }

    /**
     * 从JSON字符串中获取指定键的Boolean值
     *
     * @param json JSON字符串，为null或空白时视为空对象
     * @param key  键名
     * @return Boolean值；值不是布尔或布尔字符串（true/false，忽略大小写）时返回null
     */
    public static Boolean getBoolean(String json, String key) {
        return toBooleanOrNull(parseLenient(json).get(key));
    }

    /**
     * 从JSON字符串中获取指定键的Boolean值，键不存在或无法解析时返回默认值
     *
     * @param json         JSON字符串，为null或空白时视为空对象
     * @param key          键名
     * @param defaultValue 键不存在或值无法解析时的默认返回值
     * @return Boolean值；解析失败时返回defaultValue
     */
    public static Boolean getBoolean(String json, String key, Boolean defaultValue) {
        Boolean value = toBooleanOrNull(parseLenient(json).get(key));
        return value == null ? defaultValue : value;
    }

    /**
     * 从JSON字符串中获取指定键的嵌套值并转换为指定类型
     *
     * @param json  JSON字符串，为null或空白时视为空对象
     * @param key   键名
     * @param clazz 目标类型
     * @param <T>   目标类型
     * @return 转换结果；键不存在或无法转换时返回null
     */
    public static <T> T getObject(String json, String key, Class<T> clazz) {
        Object value = parseLenient(json).get(key);
        if (value == null) {
            return null;
        }
        return convertValue(value, clazz);
    }

    /**
     * 从JSON字符串中获取指定键的数组值并逐项转换为指定类型
     *
     * @param json  JSON字符串，为null或空白时视为空对象
     * @param key   键名
     * @param clazz 数组元素目标类型
     * @param <T>   数组元素目标类型
     * @return 转换后的列表；值不是数组时返回null
     */
    public static <T> List<T> getList(String json, String key, Class<T> clazz) {
        Object value = parseLenient(json).get(key);
        if (!(value instanceof JsonArray)) {
            return null;
        }
        List<T> result = new ArrayList<>();
        for (Object item : (JsonArray) value) {
            result.add(convertValue(item, clazz));
        }
        return result;
    }

    /**
     * 更新JSON字符串中指定键的值并返回新的JSON字符串
     * <p>
     * 原JSON为null或空白时视为空对象；键不存在时新增，存在时覆盖。
     *
     * @param json  原JSON字符串
     * @param key   键名
     * @param value 新值，支持基本类型、String、Map、Collection、POJO等
     * @return 更新后的紧凑JSON字符串
     */
    public static String updateJson(String json, String key, Object value) {
        JsonObject jsonObject = parseLenient(json);
        jsonObject.put(key, normalizeValue(value));
        return compactJson(jsonObject);
    }

    /**
     * 合并两个JSON字符串
     * <p>
     * 后者的同名键覆盖前者；任一为null或空白时直接返回另一个。
     *
     * @param jsonA 第一个JSON字符串
     * @param jsonB 第二个JSON字符串，其键值覆盖前者
     * @return 合并后的紧凑JSON字符串
     */
    public static String combineJsonString(String jsonA, String jsonB) {
        if (jsonA == null || jsonA.trim().isEmpty()) {
            return jsonB;
        }
        if (jsonB == null || jsonB.trim().isEmpty()) {
            return jsonA;
        }
        JsonObject merged = parseObject(jsonA);
        for (Map.Entry<String, Object> entry : parseObject(jsonB).getAllKeyValue()) {
            merged.put(entry.getKey(), entry.getValue());
        }
        return compactJson(merged);
    }

    /**
     * 移除JSON字符串中指定键后返回新JSON字符串
     *
     * @param json 原JSON字符串，为null或空白时视为空对象
     * @param key  待移除的键
     * @return 移除后的紧凑JSON字符串；key不存在时返回原内容
     */
    public static String removeJson(String json, String key) {
        JsonObject jsonObject = parseLenient(json);
        jsonObject.remove(key);
        return compactJson(jsonObject);
    }

    /**
     * 提取JSON字符串中未被指定类声明的字段，组装为Map
     * <p>
     * 遍历JSON中的键，剔除目标类（含父类）已声明的字段名，剩余键值对入结果。
     * 典型用途：从携带扩展字段的JSON中分离出类外字段。
     *
     * @param json        JSON字符串，为null或空白时返回空Map
     * @param targetClass 目标类，为null时返回空Map
     * @return 未被类声明的字段Map，保持JSON中的键顺序
     */
    public static Map<String, Object> getUndeclaredFields(String json, Class<?> targetClass) {
        Map<String, Object> result = new LinkedHashMap<>();
        if (json == null || json.trim().isEmpty() || targetClass == null) {
            return result;
        }
        Set<String> declaredFieldNames = new HashSet<>();
        for (Class<?> clazz = targetClass; clazz != null && clazz != Object.class; clazz = clazz.getSuperclass()) {
            for (Field field : clazz.getDeclaredFields()) {
                declaredFieldNames.add(field.getName());
            }
        }
        JsonObject jsonObject;
        try {
            jsonObject = parseObject(json);
        } catch (RuntimeException e) {
            return result;
        }
        for (Map.Entry<String, Object> entry : jsonObject.getAllKeyValue()) {
            if (!declaredFieldNames.contains(entry.getKey())) {
                result.put(entry.getKey(), entry.getValue());
            }
        }
        return result;
    }

    // ==================== 宽容解析与Map转换 ====================

    /**
     * 解析JSON字符串为JsonObject，解析失败时返回null而不抛出异常
     *
     * @param json JSON字符串，为null或空白时返回空对象
     * @return JsonObject；格式非法时返回null
     */
    public static JsonObject parseObjectQuietly(String json) {
        try {
            return parseObject(json);
        } catch (RuntimeException e) {
            return null;
        }
    }

    /**
     * 解析JSON字符串为JsonArray，解析失败时返回null而不抛出异常
     *
     * @param json JSON字符串，为null或空白时返回空数组
     * @return JsonArray；格式非法时返回null
     */
    public static JsonArray parseArrayQuietly(String json) {
        try {
            return parseArray(json);
        } catch (RuntimeException e) {
            return null;
        }
    }

    /**
     * 反序列化，解析或转换失败时返回null而不抛出异常
     *
     * @param jsonStr JSON字符串
     * @param clazz   目标类型
     * @param <T>     目标类型
     * @return 反序列化结果；失败时返回null
     */
    public static <T> T fromJsonQuietly(String jsonStr, Class<T> clazz) {
        try {
            return fromJson(jsonStr, clazz);
        } catch (RuntimeException e) {
            return null;
        }
    }

    /**
     * 反序列化，解析或转换失败时返回null而不抛出异常
     *
     * @param jsonStr JSON字符串
     * @param typeRef 目标类型引用
     * @param <T>     目标类型
     * @return 反序列化结果；失败时返回null
     */
    public static <T> T fromJsonQuietly(String jsonStr, TypeReference<T> typeRef) {
        try {
            return fromJson(jsonStr, typeRef);
        } catch (RuntimeException e) {
            return null;
        }
    }

    /**
     * 序列化，失败时返回"null"而不抛出异常
     *
     * @param value 待序列化对象
     * @return JSON字符串；失败时返回"null"
     */
    public static String toJsonQuietly(Object value) {
        try {
            return toJson(value);
        } catch (RuntimeException e) {
            return "null";
        }
    }

    /**
     * 将Map转换为指定类型的对象
     * <p>
     * 先将Map序列化为JSON再反序列化为目标类型，键名与目标类型字段名匹配。
     *
     * @param map  源Map，为null时返回null
     * @param clazz 目标类型
     * @param <T>  目标类型
     * @return 转换结果
     */
    public static <T> T fromMap(Map<?, ?> map, Class<T> clazz) {
        if (map == null) {
            return null;
        }
        return fromJson(toJson(map), clazz);
    }

    // ==================== 通用宽松解析（文本入库/配置快照常用） ====================

    /**
     * 解析 JSON 数组 → {@code List<Object>}（不假设元素类型）；null/空白返回空列表。
     * 解析失败或顶层不是数组抛 {@link IllegalStateException}，消息带原始内容预览。
     */
    @SuppressWarnings("unchecked")
    public static List<Object> parseRawList(String jsonStr) {
        if (jsonStr == null || jsonStr.trim().isEmpty()) {
            return new ArrayList<>();
        }
        try {
            Object parsed = JsonUtil.toPlainValue(JsonUtil.parse(jsonStr));
            if (parsed == null) {
                return new ArrayList<>();
            }
            if (!(parsed instanceof List)) {
                throw new IllegalStateException("期望 JSON 数组，实际是: " + preview(jsonStr));
            }
            return (List<Object>) parsed;
        } catch (Exception e) {
            throw new IllegalStateException("JSON 数组解析失败: " + e.getMessage()
                    + "；原始内容前 200 字符=[" + preview(jsonStr) + "]", e);
        }
    }

    /**
     * 解析 JSON 数组 → {@code List<Map<String,Object>>}；null/空白返回空列表。
     * 数组元素若为标量（如 {@code ["A","B"]}），包成 {@code {"_value": "A"}}，
     * 避免调用方强转 {@code Map} 时运行期 ClassCastException。
     */
    public static List<Map<String, Object>> parseArrayMaps(String jsonStr) {
        List<Map<String, Object>> out = new ArrayList<>();
        for (Object item : parseRawList(jsonStr)) {
            if (item instanceof Map) {
                @SuppressWarnings("unchecked")
                Map<String, Object> m = (Map<String, Object>) item;
                out.add(m);
            } else {
                Map<String, Object> wrapper = new LinkedHashMap<>();
                wrapper.put("_value", item);
                out.add(wrapper);
            }
        }
        return out;
    }

    /**
     * 解析 JSON 对象 → {@code Map<String,Object>}；null/空白返回空 Map。
     * 解析失败或顶层不是对象抛 {@link IllegalStateException}，消息带原始内容预览。
     */
    @SuppressWarnings("unchecked")
    public static Map<String, Object> parseObjectMap(String jsonStr) {
        if (jsonStr == null || jsonStr.trim().isEmpty()) {
            return new LinkedHashMap<>();
        }
        try {
            Object parsed = JsonUtil.toPlainValue(JsonUtil.parse(jsonStr));
            if (parsed == null) {
                return new LinkedHashMap<>();
            }
            if (!(parsed instanceof Map)) {
                throw new IllegalStateException("期望 JSON 对象，实际是: " + preview(jsonStr));
            }
            return (Map<String, Object>) parsed;
        } catch (Exception e) {
            throw new IllegalStateException("JSON 对象解析失败: " + e.getMessage()
                    + "；原始内容前 200 字符=[" + preview(jsonStr) + "]", e);
        }
    }

    /**
     * 宽松提取字符串列表（去重、保序），兼容三种写法：
     * {@code ["A","B"]} / {@code [{"code":"A"}]} / {@code [{"A":1}]}。
     */
    public static List<String> stringListFlexible(String jsonStr) {
        List<String> out = new ArrayList<>();
        for (Object item : parseRawList(jsonStr)) {
            String s = null;
            if (item instanceof Map) {
                Map<?, ?> m = (Map<?, ?>) item;
                Object code = m.get("code");
                if (code != null) {
                    s = String.valueOf(code).trim();
                } else if (m.containsKey("_value")) {
                    s = String.valueOf(m.get("_value")).trim();
                } else if (m.size() == 1) {
                    s = String.valueOf(m.values().iterator().next()).trim();
                }
            } else if (item != null) {
                s = String.valueOf(item).trim();
            }
            if (s != null && !s.isEmpty() && !out.contains(s)) {
                out.add(s);
            }
        }
        return out;
    }

    /** 截断长文本用于异常消息/日志，最多保留前 200 字符。 */
    public static String preview(String s) {
        if (s == null) {
            return "";
        }
        return s.length() <= 200 ? s : s.substring(0, 200) + "…(共 " + s.length() + " 字符)";
    }

    /**
     * 宽松解析JSON字符串：null或空白时返回空对象而不是抛出异常
     *
     * @param json JSON字符串
     * @return JsonObject
     */
    private static JsonObject parseLenient(String json) {
        if (json == null || json.trim().isEmpty()) {
            return new JsonObject();
        }
        return parseObject(json);
    }

    /**
     * 将待写入的值规范化为JSON模型支持的类型
     *
     * @param value 原始值
     * @return 基本类型/String/JsonObject/JsonArray之一
     */
    private static Object normalizeValue(Object value) {
        if (value == null || value instanceof String || value instanceof Number
                || value instanceof Boolean || value instanceof JsonObject || value instanceof JsonArray) {
            return value;
        }
        if (value instanceof Collection || value.getClass().isArray()) {
            return parseArray(toJson(value));
        }
        // 枚举走 name 字符串。必须在这里单独短路：下面那行 parseObject(toJson(value)) 拿到的是
        // "\"NAME\"" 这个 JSON 字符串标量，parseObject 会当对象解析并抛。
        if (value instanceof Enum) {
            return ((Enum<?>) value).name();
        }
        return parseObject(toJson(value));
    }

    /**
     * 值转Integer，支持Number与数字字符串
     */
    private static Integer toIntegerOrNull(Object value) {
        if (value instanceof Number) {
            return ((Number) value).intValue();
        }
        if (value instanceof String) {
            try {
                return Integer.parseInt(((String) value).trim());
            } catch (NumberFormatException e) {
                try {
                    return (int) Double.parseDouble(((String) value).trim());
                } catch (NumberFormatException e2) {
                    return null;
                }
            }
        }
        return null;
    }

    /**
     * 值转Long，支持Number与数字字符串
     */
    private static Long toLongOrNull(Object value) {
        if (value instanceof Number) {
            return ((Number) value).longValue();
        }
        if (value instanceof String) {
            try {
                return Long.parseLong(((String) value).trim());
            } catch (NumberFormatException e) {
                try {
                    return (long) Double.parseDouble(((String) value).trim());
                } catch (NumberFormatException e2) {
                    return null;
                }
            }
        }
        return null;
    }

    /**
     * 值转Double，支持Number与数字字符串
     */
    private static Double toDoubleOrNull(Object value) {
        if (value instanceof Number) {
            return ((Number) value).doubleValue();
        }
        if (value instanceof String) {
            try {
                return Double.parseDouble(((String) value).trim());
            } catch (NumberFormatException e) {
                return null;
            }
        }
        return null;
    }

    /**
     * 值转Boolean，支持Boolean与布尔字符串
     */
    private static Boolean toBooleanOrNull(Object value) {
        if (value instanceof Boolean) {
            return (Boolean) value;
        }
        if (value instanceof String) {
            String text = ((String) value).trim();
            if ("true".equalsIgnoreCase(text)) {
                return Boolean.TRUE;
            }
            if ("false".equalsIgnoreCase(text)) {
                return Boolean.FALSE;
            }
        }
        return null;
    }

    /**
     * 将JsonObject序列化为紧凑JSON字符串（无缩进换行）
     *
     * @param jsonObject JsonObject
     * @return 紧凑JSON字符串
     */
    private static String compactJson(JsonObject jsonObject) {
        List<Map.Entry<String, Object>> entries = jsonObject.getAllKeyValue();
        StringBuilder sb = new StringBuilder("{");
        for (int i = 0; i < entries.size(); i++) {
            if (i > 0) {
                sb.append(",");
            }
            Map.Entry<String, Object> entry = entries.get(i);
            sb.append("\"").append(escapeString(entry.getKey())).append("\":");
            sb.append(compactValue(entry.getValue()));
        }
        return sb.append("}").toString();
    }

    /**
     * 将JsonArray序列化为紧凑JSON字符串
     *
     * @param jsonArray JsonArray
     * @return 紧凑JSON字符串
     */
    private static String compactArray(JsonArray jsonArray) {
        StringBuilder sb = new StringBuilder("[");
        for (int i = 0; i < jsonArray.size(); i++) {
            if (i > 0) {
                sb.append(",");
            }
            sb.append(compactValue(jsonArray.get(i)));
        }
        return sb.append("]").toString();
    }

    /**
     * 将任意JSON模型值序列化为紧凑JSON片段
     *
     * @param value JsonObject/JsonArray/基本类型/null
     * @return 紧凑JSON片段
     */
    private static String compactValue(Object value) {
        if (value instanceof JsonObject) {
            return compactJson((JsonObject) value);
        }
        if (value instanceof JsonArray) {
            return compactArray((JsonArray) value);
        }
        return toJson(value);
    }

    // ==================== 序列化内部实现 ====================

    private static String solveList(Collection<?> list) {
        if (list == null) return "null";
        StringBuilder sb = new StringBuilder("[");
        int i = 0, size = list.size();
        for (Object item : list) {
            sb.append(toJson(item));
            if (++i < size) sb.append(",");
        }
        sb.append("]");
        return sb.toString();
    }

    private static String solveMap(Map<?, ?> map) {
        if (map == null) return "null";
        boolean skipNull = SKIP_NULL_MODE.get();
        StringBuilder sb = new StringBuilder("{");
        int i = 0;
        for (Map.Entry<?, ?> entry : map.entrySet()) {
            Object v = entry.getValue();
            if (skipNull && v == null) continue;
            if (i > 0) sb.append(",");
            sb.append("\"").append(escapeString(String.valueOf(entry.getKey()))).append("\":");
            sb.append(toJson(v));
            i++;
        }
        sb.append("}");
        return sb.toString();
    }

    private static String solveArray(Object arr) {
        int len = java.lang.reflect.Array.getLength(arr);
        StringBuilder sb = new StringBuilder("[");
        for (int i = 0; i < len; i++) {
            sb.append(toJson(java.lang.reflect.Array.get(arr, i)));
            if (i < len - 1) sb.append(",");
        }
        sb.append("]");
        return sb.toString();
    }

    private static String solvePojo(Object obj) {
        // 循环引用检测：当前 obj 已在祖先栈中，序列化为 null 避免 StackOverflow
        Set<Object> visited = SERIALIZE_VISITED.get();
        if (!visited.add(obj)) {
            return "null";
        }
        try {
        List<FieldMeta> metas = getSerializeMetas(obj.getClass());
        JsonType type = jsonTypeOf(obj.getClass());
        boolean classNonNull = type != null && type.nonNull();
        StringBuilder sb = new StringBuilder("{");
        int i = 0;
        for (FieldMeta meta : metas) {
            if (meta.ignore) continue;
            Object value;
            try {
                // setAccessible 必须放进 try：JDK 9+ 对未 opens 的包抛的是
                // InaccessibleObjectException（RuntimeException），放在 try 外会整段序列化失败。
                // 取不到就按 null 输出，与下方 field.get 失败的处理保持一致。
                meta.field.setAccessible(true);
                value = meta.field.get(obj);
            } catch (Exception e) {
                value = null;
            }
            if (value == null && (SKIP_NULL_MODE.get() || classNonNull || meta.nonNull)) continue;
            if (i > 0) sb.append(",");
            sb.append("\"").append(escapeString(meta.jsonName)).append("\":");
            if (value == null) {
                sb.append("null");
            } else if (meta.serializer != null) {
                sb.append(serializeWithSerializer(value, meta.serializer, meta.dateFormat));
            } else {
                sb.append(toJson(value));
            }
            i++;
        }
        sb.append("}");
        return sb.toString();
        } finally {
            // 退出该 POJO 的递归层级，从 visited 中移除（让兄弟节点/复用节点能正常序列化）
            visited.remove(obj);
        }
    }

    private static String serializeWithSerializer(Object value, ValueSerializer serializer, String format) {
        try {
            return serializer.serialize(value, format);
        } catch (Exception e) {
            throw new RuntimeException("Serializer error: " + serializer.getClass().getSimpleName(), e);
        }
    }

    // ==================== 反序列化内部实现 ====================

    @SuppressWarnings("unchecked")
    private static <T> T convertValue(Object parsed, java.lang.reflect.Type targetType) {
        if (parsed == null) return null;

        // 目标类型就是 Object（Map<String,Object> 的值、Object 字段）时返回摊平后的 plain 值。
        // 缺这一句，嵌套对象会掉进下面的 POJO 分支被 deserializePojo(Object.class) 重新造一遍，
        // 结果是一个内容全丢的空 Object —— Map<String,Object> 读嵌套结构时必踩。
        //
        // 这里必须 toPlainValue 而不能直接返回 parsed：直接返回会把嵌套容器原样留成
        // JsonObject/JsonArray，于是 Map<String,Object> 里的嵌套值强转 Map 抛 ClassCastException。
        // Jackson 的等价行为给的是 LinkedHashMap/ArrayList，迁 Jackson 时这个差异会变成静默回归。
        if (targetType == Object.class) return (T) toPlainValue(parsed);

        // java.time（JSR-310）：与 toJson 的 java.time 分支配对，保证 ISO-8601 能读回来。
        // 缺这一分支时 parsed(String) 会一路落到末尾的 return (T) parsed，
        // 随后 field.set(String) 抛 IllegalArgumentException，报错还指向"值格式不对"，很难查。
        if (targetType instanceof Class && isJavaTimeType((Class<?>) targetType)) {
            return (T) parseJavaTime((Class<?>) targetType, parsed);
        }

        if (targetType == JsonObject.class) {
            if (parsed instanceof JsonObject) return (T) parsed;
            throw new JsonTypeException("Cannot convert to JsonObject: " + parsed.getClass());
        }
        if (targetType == JsonArray.class) {
            if (parsed instanceof JsonArray) return (T) parsed;
            throw new JsonTypeException("Cannot convert to JsonArray: " + parsed.getClass());
        }
        if (targetType == String.class) {
            return (T) (parsed instanceof String ? (String) parsed : parsed.toString());
        }
        if (targetType == Integer.class || targetType == int.class) {
            return (T) Integer.valueOf(toInteger(parsed));
        }
        if (targetType == Long.class || targetType == long.class) {
            return (T) Long.valueOf(toLong(parsed));
        }
        if (targetType == Double.class || targetType == double.class) {
            return (T) Double.valueOf(toDouble(parsed));
        }
        if (targetType == Boolean.class || targetType == boolean.class) {
            return (T) Boolean.valueOf(toBoolean(parsed));
        }

        // 枚举（兼容"枚举值字符串"格式，直接传 "GET"）：让接口更友好
        if (targetType instanceof Class && ((Class<?>) targetType).isEnum() && parsed instanceof String) {
            @SuppressWarnings({"unchecked", "rawtypes"})
            T enumValue = (T) Enum.valueOf((Class<Enum>) ((Class<?>) targetType).asSubclass(Enum.class), (String) parsed);
            return enumValue;
        }

        // List<T>
        if (targetType instanceof java.lang.reflect.ParameterizedType) {
            java.lang.reflect.ParameterizedType pt = (java.lang.reflect.ParameterizedType) targetType;
            if (pt.getRawType() == List.class || pt.getRawType() == Collection.class) {
                if (parsed instanceof JsonArray) {
                    JsonArray arr = (JsonArray) parsed;
                    java.lang.reflect.Type elemType = pt.getActualTypeArguments()[0];
                    List<Object> list = new ArrayList<>(arr.size());
                    for (int i = 0; i < arr.size(); i++) {
                        list.add(convertValue(arr.get(i), elemType));
                    }
                    return (T) list;
                }
            }
            if (pt.getRawType() == Map.class) {
                if (parsed instanceof JsonObject) {
                    JsonObject obj = (JsonObject) parsed;
                    java.lang.reflect.Type keyType = pt.getActualTypeArguments()[0];
                    java.lang.reflect.Type valType = pt.getActualTypeArguments()[1];
                    Map<Object, Object> map = new LinkedHashMap<>();
                    for (Map.Entry<String, Object> e : obj.getAllKeyValue()) {
                        map.put(convertValue(e.getKey(), keyType), convertValue(e.getValue(), valType));
                    }
                    return (T) map;
                }
            }
        }

        // 数组
        if (targetType instanceof Class && ((Class<?>) targetType).isArray()) {
            if (parsed instanceof JsonArray) {
                JsonArray arr = (JsonArray) parsed;
                Class<?> compType = ((Class<?>) targetType).getComponentType();
                Object array = java.lang.reflect.Array.newInstance(compType, arr.size());
                for (int i = 0; i < arr.size(); i++) {
                    java.lang.reflect.Array.set(array, i, convertValue(arr.get(i), compType));
                }
                return (T) array;
            }
        }

        // POJO
        if (parsed instanceof JsonObject) {
            // 泛型 POJO（Pageable<T> / Result<T> 这类非 List/Map 的包装类型）：
            // List/Map 的 ParameterizedType 已在上面处理完，落到这里的 raw type 一定是普通类。
            // 旧实现直接 (Class<T>) targetType —— unchecked 转换不改变运行时对象，
            // 到 deserializePojo 里调 clazz.getDeclaredConstructor() 就抛
            // ClassCastException: ParameterizedTypeImpl cannot be cast to Class。
            if (targetType instanceof ParameterizedType) {
                return deserializeParameterizedPojo((JsonObject) parsed, (ParameterizedType) targetType);
            }
            return deserializePojo((JsonObject) parsed, (Class<T>) targetType);
        }
        if (parsed instanceof JsonArray && targetType == List.class) {
            JsonArray arr = (JsonArray) parsed;
            List<Object> list = new ArrayList<>(arr.size());
            for (Object item : arr) {
                list.add(item);
            }
            return (T) list;
        }

        return (T) parsed;
    }

    /**
     * 判断目标类型是否属于 {@code java.time} 的受支持集合。
     * <p>只认白名单里的具体类型，不认 {@code TemporalAccessor}/{@code TemporalAmount} 接口——
     * 接口无法定位到具体实现，认了也构造不出来。</p>
     */
    private static boolean isJavaTimeType(Class<?> type) {
        return type == LocalDate.class
                || type == LocalDateTime.class
                || type == LocalTime.class
                || type == OffsetDateTime.class
                || type == ZonedDateTime.class
                || type == Instant.class
                || type == Year.class
                || type == YearMonth.class
                || type == MonthDay.class
                || type == Duration.class
                || type == Period.class;
    }

    /**
     * 把 JSON 值转成 {@code java.time} 类型。
     * <p>字符串按 ISO-8601 解析（与 {@link #toJson} 的输出配对）；{@link Instant} 额外接受
     * 数字型 epoch 毫秒，因为时间戳是它最常见的传输形态。</p>
     *
     * @param type   目标 java.time 类型，必须已在 {@link #isJavaTimeType} 白名单内
     * @param parsed 已解析的 JSON 值（ISO 字符串，或 Instant 允许的数字）
     * @return 转换结果；无法转换时返回 null，由调用方按"字段缺失"处理
     */
    private static Object parseJavaTime(Class<?> type, Object parsed) {
        try {
            if (type == Instant.class && parsed instanceof Number) {
                return Instant.ofEpochMilli(((Number) parsed).longValue());
            }
            String text = parsed instanceof String ? (String) parsed : String.valueOf(parsed);
            if (type == LocalDate.class) return LocalDate.parse(text);
            if (type == LocalDateTime.class) return LocalDateTime.parse(text);
            if (type == LocalTime.class) return LocalTime.parse(text);
            if (type == OffsetDateTime.class) return OffsetDateTime.parse(text);
            if (type == ZonedDateTime.class) return ZonedDateTime.parse(text);
            if (type == Instant.class) return Instant.parse(text);
            if (type == Year.class) return Year.parse(text);
            if (type == YearMonth.class) return YearMonth.parse(text);
            if (type == MonthDay.class) return MonthDay.parse(text);
            if (type == Duration.class) return Duration.parse(text);
            if (type == Period.class) return Period.parse(text);
        } catch (RuntimeException e) {
            // 解析失败返回 null：与"字段缺失"同等处理，避免把格式问题升级成整次反序列化失败
            return null;
        }
        return null;
    }

    private static <T> T deserializePojo(JsonObject obj, Class<T> clazz) {
        return deserializePojo(obj, clazz, Collections.<TypeVariable<?>, Type>emptyMap());
    }

    /**
     * 反序列化泛型 POJO：把 {@code Pageable<ZConfigDTO>} 这类实参绑到字段声明里的类型变量上。
     * <p>例如 {@code Pageable<T>} 的 {@code records} 字段声明为 {@code List<T>}，
     * 直接用 {@code field.getGenericType()} 拿到的是 {@code List<T>}（T 未定），
     * 元素会被当成裸 Object 填成 LinkedHashMap；绑定后才是 {@code List<ZConfigDTO>}。</p>
     */
    @SuppressWarnings("unchecked")
    private static <T> T deserializeParameterizedPojo(JsonObject obj, ParameterizedType pt) {
        Class<?> raw = (Class<?>) pt.getRawType();
        TypeVariable<?>[] params = raw.getTypeParameters();
        Type[] args = pt.getActualTypeArguments();
        Map<TypeVariable<?>, Type> bindings = new HashMap<>();
        for (int i = 0; i < params.length && i < args.length; i++) {
            bindings.put(params[i], args[i]);
        }
        return (T) deserializePojo(obj, raw, bindings);
    }

    private static <T> T deserializePojo(JsonObject obj, Class<T> clazz,
                                         Map<TypeVariable<?>, Type> bindings) {
        try {
            // 枚举类型特殊处理：用 "name" 字段 + Enum.valueOf（FEATURE008 P1 修复 v4 2026-06-25）
            // 修复原因：枚举没有无参构造器，clazz.getDeclaredConstructor() 会抛 NoSuchMethodException
            // 同时枚举序列化时输出 {"name":"GET","ordinal":0,"hash":0}，反序列化应提取 name
            if (clazz.isEnum()) {
                Object nameVal = obj.get("name");
                if (nameVal == null) {
                    throw new RuntimeException("Enum name not found in JSON: " + obj);
                }
                @SuppressWarnings({"unchecked", "rawtypes"})
                T enumValue = (T) Enum.valueOf((Class<Enum>) clazz.asSubclass(Enum.class), nameVal.toString());
                return enumValue;
            }

            // setAccessible 不能省：目标类可能是包私有（package-private 的嵌套类、
            // 包私有的 DTO），而 JsonUtil 在别的包里，不 setAccessible 直接 newInstance
            // 抛 IllegalAccessException。Jackson 走 canAccess/forceAccess 不会踩这条。
            List<FieldMeta> metas = getDeserializeMetas(clazz);
            T instance;
            try {
                java.lang.reflect.Constructor<T> ctor = clazz.getDeclaredConstructor();
                ctor.setAccessible(true);
                instance = ctor.newInstance();
            } catch (NoSuchMethodException noNoArg) {
                // 无参构造器不存在 → 构造器绑定：取唯一的带参构造器，按 -parameters
                // 编译进字节码的真实参数名对上字段（构造器参数名=字段名是约定）。
                // 多个带参构造器时无法确定该用哪个，宁可报错也不瞎猜。
                instance = deserializeViaConstructor(obj, clazz, metas, bindings);
            }
            for (FieldMeta meta : metas) {
                if (meta.ignore) continue;
                // 优先用注解 name 查找字段（支持别名）
                Object rawValue = obj.get(meta.jsonName);
                if (rawValue == null && meta.aliases.length > 0) {
                    for (String alias : meta.aliases) {
                        rawValue = obj.get(alias);
                        if (rawValue != null) break;
                    }
                }
                if (rawValue == null) continue;
                // 关键：用 field.getGenericType() 而非 getType() — 这样 List<InputParam> 能保留泛型
                // (FEATURE008 P1 修复 v5 2026-06-25)
                // 再经 bindings 把类型变量替换成实参：List<T> → List<ZConfigDTO>
                Type targetType = resolveType(meta.field.getGenericType(), bindings);
                Object converted;
                if (meta.deserializer != null) {
                    converted = deserializeWithDeserializer(rawValue, meta.deserializer, meta.dateFormat, meta.field.getType());
                } else {
                    converted = convertValue(rawValue, targetType);
                }
                meta.field.setAccessible(true);
                meta.field.set(instance, converted);
            }
            return instance;
        } catch (Exception e) {
            throw new RuntimeException("deserializePojo failed: " + clazz.getName(), e);
        }
    }

    /**
     * 构造器绑定：目标类没有无参构造器时（不可变对象/record 风格），取**唯一**的
     * 带参构造器按参数名回填。参数名来自编译期 {@code -parameters}（z-util 根 pom
     * 已开），约定「构造器参数名 = 字段名」；参数对不上字段时退回「参数名即 JSON 属性名」。
     * <p>缺参给默认值：引用类型 null、基本类型 0/false，与无参路径下字段缺省一致。
     * 嵌套 List&lt;POJO&gt; 等泛型以字段声明为准（构造器泛型签名同样带，但字段是绑定权威）。</p>
     */
    @SuppressWarnings("unchecked")
    private static <T> T deserializeViaConstructor(JsonObject obj, Class<T> clazz,
                                                   List<FieldMeta> metas,
                                                   Map<TypeVariable<?>, Type> bindings) throws Exception {
        java.lang.reflect.Constructor<?>[] ctors = clazz.getDeclaredConstructors();
        java.lang.reflect.Constructor<?> chosen = null;
        for (java.lang.reflect.Constructor<?> c : ctors) {
            if (c.getParameterTypes().length == 0) continue;
            if (chosen != null) {
                throw new IllegalStateException(
                        "类 " + clazz.getName() + " 没有无参构造器且有多个带参构造器，"
                                + "无法确定绑定目标；请补一个无参构造器或只保留一个带参构造器");
            }
            chosen = c;
        }
        if (chosen == null) {
            throw new IllegalStateException("类 " + clazz.getName() + " 没有任何构造器可用");
        }
        chosen.setAccessible(true);

        java.lang.reflect.Type[] genericTypes = chosen.getGenericParameterTypes();
        Object[] args = new Object[genericTypes.length];
        for (int i = 0; i < genericTypes.length; i++) {
            String paramName = chosen.getParameters()[i].getName();
            FieldMeta match = null;
            for (FieldMeta meta : metas) {
                if (meta.field.getName().equals(paramName) || meta.jsonName.equals(paramName)) {
                    match = meta;
                    break;
                }
            }
            // 值的键：对上字段就用字段的 JSON 名（含别名），否则参数名本身就是键
            String key = match != null ? match.jsonName : paramName;
            Object rawValue = obj.get(key);
            if (rawValue == null && match != null) {
                for (String alias : match.aliases) {
                    rawValue = obj.get(alias);
                    if (rawValue != null) break;
                }
            }
            Type targetType = match != null
                    ? resolveType(match.field.getGenericType(), bindings)
                    : resolveType(genericTypes[i], bindings);
            if (rawValue == null) {
                args[i] = genericTypes[i] instanceof Class && ((Class<?>) genericTypes[i]).isPrimitive()
                        ? defaultValue((Class<?>) genericTypes[i]) : null;
                continue;
            }
            if (match != null && match.deserializer != null) {
                args[i] = deserializeWithDeserializer(
                        rawValue, match.deserializer, match.dateFormat, match.field.getType());
            } else {
                args[i] = convertValue(rawValue, targetType);
            }
        }
        return (T) chosen.newInstance(args);
    }

    private static Object defaultValue(Class<?> primitive) {
        if (primitive == boolean.class) return Boolean.FALSE;
        if (primitive == char.class) return Character.MIN_VALUE;
        if (primitive == byte.class) return (byte) 0;
        if (primitive == short.class) return (short) 0;
        if (primitive == int.class) return 0;
        if (primitive == long.class) return 0L;
        if (primitive == float.class) return 0f;
        return 0d;
    }

    /**
     * 把字段声明里的类型变量按 bindings 替换成实际类型参数。
     * <p>{@code List<T>} + T→{@code ZConfigDTO} ⇒ {@code List<ZConfigDTO>}；
     * 没有可替换内容时原样返回（含 bindings 为空的情况，不做任何额外分配）。</p>
     */
    private static Type resolveType(Type type, Map<TypeVariable<?>, Type> bindings) {
        if (bindings.isEmpty()) return type;
        if (type instanceof TypeVariable) {
            Type resolved = bindings.get(type);
            return resolved != null ? resolved : type;
        }
        if (type instanceof ParameterizedType) {
            ParameterizedType pt = (ParameterizedType) type;
            Type[] args = pt.getActualTypeArguments();
            Type[] resolvedArgs = new Type[args.length];
            boolean changed = false;
            for (int i = 0; i < args.length; i++) {
                resolvedArgs[i] = resolveType(args[i], bindings);
                if (resolvedArgs[i] != args[i]) changed = true;
            }
            return changed ? new ResolvedParameterizedType(pt.getRawType(), resolvedArgs, pt.getOwnerType()) : pt;
        }
        return type;
    }

    /** 替换过类型实参的 {@link ParameterizedType}，供 {@link #convertValue} 继续读取 getActualTypeArguments()。 */
    private static final class ResolvedParameterizedType implements ParameterizedType {
        private final Type rawType;
        private final Type[] actualTypeArguments;
        private final Type ownerType;

        ResolvedParameterizedType(Type rawType, Type[] actualTypeArguments, Type ownerType) {
            this.rawType = rawType;
            this.actualTypeArguments = actualTypeArguments;
            this.ownerType = ownerType;
        }

        @Override
        public Type[] getActualTypeArguments() {
            return actualTypeArguments.clone();
        }

        @Override
        public Type getRawType() {
            return rawType;
        }

        @Override
        public Type getOwnerType() {
            return ownerType;
        }

        @Override
        public boolean equals(Object o) {
            if (!(o instanceof ParameterizedType)) return false;
            ParameterizedType other = (ParameterizedType) o;
            return java.util.Objects.equals(rawType, other.getRawType())
                    && java.util.Arrays.equals(actualTypeArguments, other.getActualTypeArguments())
                    && java.util.Objects.equals(ownerType, other.getOwnerType());
        }

        @Override
        public int hashCode() {
            return java.util.Arrays.hashCode(actualTypeArguments)
                    ^ java.util.Objects.hashCode(ownerType)
                    ^ java.util.Objects.hashCode(rawType);
        }

        @Override
        public String toString() {
            StringBuilder sb = new StringBuilder(rawType.getTypeName()).append('<');
            for (int i = 0; i < actualTypeArguments.length; i++) {
                if (i > 0) sb.append(", ");
                sb.append(actualTypeArguments[i].getTypeName());
            }
            return sb.append('>').toString();
        }
    }

    private static Object deserializeWithDeserializer(Object rawValue, ValueDeserializer deserializer,
                                                     String format, Class<?> targetType) {
        try {
            String strVal;
            if (rawValue instanceof String) {
                strVal = (String) rawValue;
            } else {
                strVal = String.valueOf(rawValue);
            }
            return deserializer.deserialize(strVal, targetType, format);
        } catch (Exception e) {
            throw new RuntimeException("Deserializer error: " + deserializer.getClass().getSimpleName(), e);
        }
    }

    // ==================== Field Metadata ====================

    private static List<FieldMeta> getSerializeMetas(Class<?> clazz) {
        List<FieldMeta> cached = serializeMetaCache.get(clazz);
        if (cached != null) return cached;

        JsonType type = jsonTypeOf(clazz);
        List<String> excludes = type == null
                ? Collections.<String>emptyList() : Arrays.asList(type.exclude());

        List<FieldMeta> metas = new ArrayList<>();
        for (Field field : getAllFields(clazz)) {
            if (excludes.contains(field.getName())) continue;
            JsonSerialize ann = field.getAnnotation(JsonSerialize.class);
            String jsonName;
            boolean ignore;
            ValueSerializer serializer = null;
            String dateFormat = "";

            // transient 与 Jackson 默认口径对齐：靠 transient 声明"这是运行时状态、别落盘"。
            // 不跳的后果不是少个字段，而是运行时缓存被写进配置文件，读回来还可能因缺无参
            // 构造器直接炸（z-bot 的 CronJob.parsed 就踩过）。显式 @JsonSerialize 视为
            // 作者有意要它，照 Jackson 的做法让注解盖过 transient。
            if ((Modifier.isTransient(field.getModifiers()) || Modifier.isStatic(field.getModifiers()))
                    && ann == null) {
                continue;
            }

            if (ann != null) {
                jsonName = ann.name().isEmpty()
                        ? applyNaming(field.getName(), type) : ann.name();
                ignore = ann.ignore();
                if (!ann.using().equals(JsonSerialize.NONE.class)) {
                    @SuppressWarnings("unchecked")
                    Class<? extends ValueSerializer> serClass = (Class<? extends ValueSerializer>) ann.using();
                    serializer = REGISTRY.getSerializer(serClass);
                }
                dateFormat = ann.format();
            } else {
                jsonName = applyNaming(field.getName(), type);
                ignore = false;
            }

            metas.add(new FieldMeta(field, jsonName, ignore, serializer, null, dateFormat,
                    new String[0], ann != null && ann.nonNull()));
        }

        serializeMetaCache.put(clazz, metas);
        return metas;
    }

    private static List<FieldMeta> getDeserializeMetas(Class<?> clazz) {
        List<FieldMeta> cached = deserializeMetaCache.get(clazz);
        if (cached != null) return cached;

        JsonType type = jsonTypeOf(clazz);
        List<String> excludes = type == null
                ? Collections.<String>emptyList() : Arrays.asList(type.exclude());

        List<FieldMeta> metas = new ArrayList<>();
        for (Field field : getAllFields(clazz)) {
            if (excludes.contains(field.getName())) continue;
            JsonDeserialize ann = field.getAnnotation(JsonDeserialize.class);
            String jsonName;
            boolean ignore;
            ValueDeserializer deserializer = null;
            String dateFormat = "";
            String[] aliases = new String[0];

            if (ann != null) {
                jsonName = ann.name().isEmpty()
                        ? applyNaming(field.getName(), type) : ann.name();
                ignore = ann.ignore();
                aliases = ann.alias();
                if (!ann.using().equals(JsonDeserialize.NONE.class)) {
                    @SuppressWarnings("unchecked")
                    Class<? extends ValueDeserializer> deserClass = (Class<? extends ValueDeserializer>) ann.using();
                    deserializer = REGISTRY.getDeserializer(deserClass);
                }
                dateFormat = ann.format();
            } else {
                jsonName = applyNaming(field.getName(), type);
                ignore = false;
            }

            metas.add(new FieldMeta(field, jsonName, ignore, null, deserializer, dateFormat, aliases));
        }

        deserializeMetaCache.put(clazz, metas);
        return metas;
    }

    // ==================== 类级绑定配置（@JsonType） ====================

    private static final Map<Class<?>, JsonType> jsonTypeCache = new ConcurrentHashMap<>();

    /** 取类级 {@link JsonType}，没有则 null；结果按类缓存。 */
    private static JsonType jsonTypeOf(Class<?> clazz) {
        JsonType cached = jsonTypeCache.get(clazz);
        if (cached != null) return cached == ABSENT_JSON_TYPE ? null : cached;
        JsonType found = clazz.getAnnotation(JsonType.class);
        jsonTypeCache.put(clazz, found == null ? ABSENT_JSON_TYPE : found);
        return found;
    }

    /** jsonTypeCache 的「没有注解」哨兵：ConcurrentHashMap 不收 null 值。 */
    private static final JsonType ABSENT_JSON_TYPE = SentinelJsonType.INSTANCE;

    /** 只为占住缓存槽位的哨兵，任何绑定路径都不该调用它的方法。 */
    private enum SentinelJsonType implements JsonType {
        INSTANCE;
        @Override public Naming naming() { throw new IllegalStateException("sentinel"); }
        @Override public boolean nonNull() { throw new IllegalStateException("sentinel"); }
        @Override public String[] exclude() { throw new IllegalStateException("sentinel"); }
        @Override public Class<? extends java.lang.annotation.Annotation> annotationType() { return JsonType.class; }
    }

    /** 字段名过类级命名策略；无策略（IDENTITY / 无注解）原样返回。 */
    private static String applyNaming(String fieldName, JsonType type) {
        if (type == null || type.naming() == JsonType.Naming.IDENTITY) return fieldName;
        String sep = type.naming() == JsonType.Naming.KEBAB_CASE ? "-" : "_";
        StringBuilder sb = new StringBuilder(fieldName.length() + 4);
        for (int i = 0; i < fieldName.length(); i++) {
            char c = fieldName.charAt(i);
            if (Character.isUpperCase(c)) {
                boolean prevIsLowerOrDigit = i > 0
                        && (Character.isLowerCase(fieldName.charAt(i - 1)) || Character.isDigit(fieldName.charAt(i - 1)));
                boolean nextIsLower = i + 1 < fieldName.length() && Character.isLowerCase(fieldName.charAt(i + 1));
                // 大写缩写词中间不插分隔符（APIKey → api_key 而不是 a_p_i_key）
                if ((prevIsLowerOrDigit || nextIsLower) && i > 0) sb.append(sep);
                sb.append(Character.toLowerCase(c));
            } else {
                sb.append(c);
            }
        }
        return sb.toString();
    }

    private static List<Field> getAllFields(Class<?> clazz) {
        List<Field> fields = new ArrayList<>();
        Class<?> current = clazz;
        while (current != null && current != Object.class) {
            for (Field f : current.getDeclaredFields()) {
                // 跳过 static 字段（FEATURE008 P1 修复 v3 2026-06-25）：
                //   - 枚举类的 $VALUES / $ENTRIES 静态数组会触发指数级膨胀
                //     （def.toJson() 从 200 字节爆到 197 MB）
                //   - 普通类的 static 字段也不属于"实例状态"，不应序列化
                // 同时跳过 synthetic 字段（compiler 生成的 this$0 / 桥接方法等）
                if (Modifier.isStatic(f.getModifiers())) continue;
                if (f.isSynthetic()) continue;
                fields.add(f);
            }
            current = current.getSuperclass();
        }
        return fields;
    }

    // ==================== 工具方法 ====================

    static String escapeString(String s) {
        if (s == null) return "";
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < s.length(); i++) {
            char ch = s.charAt(i);
            switch (ch) {
                case '"':  sb.append("\\\""); break;
                case '\\': sb.append("\\\\"); break;
                case '\n': sb.append("\\n"); break;
                case '\r': sb.append("\\r"); break;
                case '\t': sb.append("\\t"); break;
                case '\b': sb.append("\\b"); break;
                case '\f': sb.append("\\f"); break;
                default:
                    // RFC 8259：0x00-0x1F 控制字符必须转义（裸写出去就是非法 JSON）；
                    // 未配对代理项按 backslash-uXXXX 转义，否则下游 UTF-8 编码会变乱码，往返丢失
                    if (ch < 0x20) {
                        appendUnicodeEscape(sb, ch);
                    } else if (Character.isHighSurrogate(ch)) {
                        if (i + 1 < s.length() && Character.isLowSurrogate(s.charAt(i + 1))) {
                            sb.append(ch).append(s.charAt(i + 1));
                            i++;
                        } else {
                            appendUnicodeEscape(sb, ch);
                        }
                    } else if (Character.isLowSurrogate(ch)) {
                        appendUnicodeEscape(sb, ch);
                    } else {
                        sb.append(ch);
                    }
            }
        }
        return sb.toString();
    }

    private static void appendUnicodeEscape(StringBuilder sb, char ch) {
        sb.append("\\u");
        String hex = Integer.toHexString(ch);
        for (int i = hex.length(); i < 4; i++) {
            sb.append('0');
        }
        sb.append(hex);
    }

    private static String prettyPrint(String json, int indent) {
        if (json == null || json.isEmpty()) return json;
        StringBuilder sb = new StringBuilder();
        int depth = 0;
        boolean inString = false;
        boolean escaped = false;
        for (int i = 0; i < json.length(); i++) {
            char ch = json.charAt(i);
            // 字符串字面量整段原样拷贝。缺这一段会把值里的 ',' ':' '{' 当成结构符号重排：
            // "cli:54353:1" 会被写成 "cli: 54353: 1"，落盘即数据损坏。
            if (inString) {
                sb.append(ch);
                if (escaped) escaped = false;
                else if (ch == '\\') escaped = true;
                else if (ch == '"') inString = false;
                continue;
            }
            if (ch == '"') {
                inString = true;
                sb.append(ch);
            } else if (ch == '{' || ch == '[') {
                sb.append(ch).append('\n');
                depth++;
                sb.append(indent(depth));
            } else if (ch == '}' || ch == ']') {
                sb.append('\n');
                depth--;
                sb.append(indent(depth)).append(ch);
            } else if (ch == ',') {
                sb.append(ch).append('\n');
                sb.append(indent(depth));
            } else if (ch == ':') {
                sb.append(ch).append(' ');
            } else {
                sb.append(ch);
            }
        }
        return sb.toString();
    }

    private static String indent(int depth) {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < depth; i++) sb.append("  ");
        return sb.toString();
    }

    private static int toInteger(Object v) {
        if (v == null) return 0;
        if (v instanceof Number) return ((Number) v).intValue();
        try { return Integer.parseInt(String.valueOf(v)); }
        catch (NumberFormatException e) { return 0; }
    }

    private static long toLong(Object v) {
        if (v == null) return 0L;
        if (v instanceof Number) return ((Number) v).longValue();
        try { return Long.parseLong(String.valueOf(v)); }
        catch (NumberFormatException e) { return 0L; }
    }

    private static double toDouble(Object v) {
        if (v == null) return 0.0;
        if (v instanceof Number) return ((Number) v).doubleValue();
        try { return Double.parseDouble(String.valueOf(v)); }
        catch (NumberFormatException e) { return 0.0; }
    }

    private static boolean toBoolean(Object v) {
        if (v == null) return false;
        if (v instanceof Boolean) return (Boolean) v;
        return Boolean.parseBoolean(String.valueOf(v));
    }
}
