package com.zifang.util.serialize.core;

import com.zifang.util.serialize.annotation.ZEnum;
import com.zifang.util.serialize.annotation.ZField;
import com.zifang.util.serialize.annotation.ZMessage;
import com.zifang.util.serialize.annotation.ZMap;
import com.zifang.util.serialize.annotation.ZOneof;

import java.lang.reflect.Field;
import java.lang.reflect.Modifier;
import java.lang.reflect.ParameterizedType;
import java.lang.reflect.Type;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Schema 注册表：从 {@link ZMessage}/{@link ZField} 注解构建内存中的元数据。
 *
 * <p>反射序列化器、代码生成器、JSON 转码器都基于本类提供的元数据工作。
 * 因此 {@link SchemaRegistry} 是"schema-first"模型的单一真相源。</p>
 *
 * @author zifang
 */
public final class SchemaRegistry {

    private static final Map<Class<?>, SchemaDescriptor> CACHE = new ConcurrentHashMap<>();

    private SchemaRegistry() {}

    /** 从带 {@code @ZMessage} 注解的类构建 schema 描述符（带缓存）。 */
    public static SchemaDescriptor get(Class<?> messageClass) {
        SchemaDescriptor cached = CACHE.get(messageClass);
        if (cached != null) return cached;

        ZMessage ann = messageClass.getAnnotation(ZMessage.class);
        if (ann == null) {
            throw new IllegalArgumentException("Class " + messageClass.getName()
                    + " is not annotated with @ZMessage");
        }

        List<FieldDescriptor> fields = new ArrayList<>();
        Map<Integer, FieldDescriptor> byId = new LinkedHashMap<>();
        Map<String, FieldDescriptor> byName = new HashMap<>();

        for (Field f : messageClass.getDeclaredFields()) {
            if (Modifier.isStatic(f.getModifiers())) continue;
            if (Modifier.isTransient(f.getModifiers())) continue;

            ZField zf = f.getAnnotation(ZField.class);
            if (zf == null) continue;

            FieldDescriptor fd = buildFieldDescriptor(f, zf);
            fields.add(fd);
            if (fd.getId() > 0) {
                FieldDescriptor existing = byId.put(fd.getId(), fd);
                if (existing != null) {
                    throw new IllegalStateException("Duplicate field id " + fd.getId()
                            + " in " + messageClass.getName()
                            + ": " + existing.getName() + " and " + fd.getName());
                }
            }
            byName.put(fd.getName(), fd);
        }

        SchemaDescriptor desc = new SchemaDescriptor(
                messageClass, ann.id(), ann.name(), ann.version(),
                ann.compressed(), ann.compression(),
                ann.encrypted(), ann.index(),
                fields, byId, byName);
        CACHE.put(messageClass, desc);
        return desc;
    }

    /** 清除缓存（用于注解处理器或动态重载场景）。 */
    public static void invalidate() {
        CACHE.clear();
    }

    private static FieldDescriptor buildFieldDescriptor(Field f, ZField zf) {
        f.setAccessible(true);

        // 以字段原始类型判定集合/Map：原始类型（raw List/Map）没有泛型参数，同样是集合字段，
        // 否则会被当普通字段走标量写路径而失败。
        Class<?> rawType = f.getType();
        boolean isCollection = Collection.class.isAssignableFrom(rawType);
        boolean isMap = Map.class.isAssignableFrom(rawType);

        boolean isEnum = rawType.isEnum();
        Class<?> elementType = null;
        Class<?> keyType = null;
        if ((isCollection || isMap) && f.getGenericType() instanceof ParameterizedType pt) {
            Type[] args = pt.getActualTypeArguments();
            if (isMap) {
                if (args.length >= 1) {
                    keyType = rawClass(args[0]);
                }
                if (args.length >= 2) {
                    elementType = rawClass(args[1]);
                }
            } else if (args.length >= 1) {
                elementType = rawClass(args[args.length - 1]);
            }
        }

        // oneof 处理
        ZOneof oneof = f.getAnnotation(ZOneof.class);
        boolean isOneof = oneof != null;

        // map 处理
        ZMap mapAnn = f.getAnnotation(ZMap.class);
        boolean isMapField = mapAnn != null || isMap;

        return new FieldDescriptor(
                f, zf.id(), zf.type(),
                zf.deprecated(), zf.since(), zf.removed(),
                zf.packed(), zf.defaultValue(),
                isCollection, isMapField, isEnum, isOneof,
                elementType, keyType);
    }

    /**
     * 泛型实参 → 原始 Class。嵌套泛型（如 {@code List<List<String>>} 的实参是
     * ParameterizedType）、通配符、类型变量都不能直接强转 Class，按类型边界降级返回。
     */
    private static Class<?> rawClass(Type type) {
        if (type instanceof Class<?> c) {
            return c;
        }
        if (type instanceof ParameterizedType pt && pt.getRawType() instanceof Class<?> c) {
            return c;
        }
        if (type instanceof java.lang.reflect.WildcardType wt) {
            Type[] lower = wt.getLowerBounds();
            if (lower.length > 0) {
                return rawClass(lower[0]);
            }
            Type[] upper = wt.getUpperBounds();
            return upper.length > 0 ? rawClass(upper[0]) : Object.class;
        }
        if (type instanceof java.lang.reflect.GenericArrayType gat) {
            Class<?> component = rawClass(gat.getGenericComponentType());
            return java.lang.reflect.Array.newInstance(component, 0).getClass();
        }
        if (type instanceof java.lang.reflect.TypeVariable<?> tv) {
            Type[] bounds = tv.getBounds();
            return bounds.length > 0 ? rawClass(bounds[0]) : Object.class;
        }
        return Object.class;
    }

    // ==================== 描述符 ====================

    /** Message 的完整 schema 描述符（不可变）。 */
    public static final class SchemaDescriptor {
        private final Class<?> messageClass;
        private final int id;
        private final String name;
        private final String version;
        private final boolean compressed;
        private final String compression;
        private final boolean encrypted;
        private final String index;
        private final List<FieldDescriptor> fields;
        private final Map<Integer, FieldDescriptor> fieldsById;
        private final Map<String, FieldDescriptor> fieldsByName;

        SchemaDescriptor(Class<?> messageClass, int id, String name, String version,
                         boolean compressed, String compression,
                         boolean encrypted, String index,
                         List<FieldDescriptor> fields,
                         Map<Integer, FieldDescriptor> fieldsById,
                         Map<String, FieldDescriptor> fieldsByName) {
            this.messageClass = messageClass;
            this.id = id;
            this.name = name;
            this.version = version;
            this.compressed = compressed;
            this.compression = compression;
            this.encrypted = encrypted;
            this.index = index;
            this.fields = fields;
            this.fieldsById = fieldsById;
            this.fieldsByName = fieldsByName;
        }

        public Class<?> getMessageClass() { return messageClass; }
        public int getId() { return id; }
        public String getName() { return name; }
        public String getVersion() { return version; }
        public boolean isCompressed() { return compressed; }
        public String getCompression() { return compression; }
        public boolean isEncrypted() { return encrypted; }
        public String getIndex() { return index; }
        public List<FieldDescriptor> getFields() { return fields; }
        public Map<Integer, FieldDescriptor> getFieldsById() { return fieldsById; }
        public Map<String, FieldDescriptor> getFieldsByName() { return fieldsByName; }
    }

    /** 单个字段的描述符（不可变）。 */
    public static final class FieldDescriptor {
        private final Field field;
        private final int id;
        private final com.zifang.util.serialize.annotation.FieldType type;
        private final boolean deprecated;
        private final String since;
        private final String removed;
        private final boolean packed;
        private final String defaultValue;
        private final boolean collection;
        private final boolean map;
        private final boolean isEnum;
        private final boolean oneof;
        private final Class<?> elementType;
        private final Class<?> keyType;

        FieldDescriptor(Field field, int id,
                        com.zifang.util.serialize.annotation.FieldType type,
                        boolean deprecated, String since, String removed,
                        boolean packed, String defaultValue,
                        boolean collection, boolean map, boolean isEnum,
                        boolean oneof, Class<?> elementType, Class<?> keyType) {
            this.field = field;
            this.id = id;
            this.type = type;
            this.deprecated = deprecated;
            this.since = since;
            this.removed = removed;
            this.packed = packed;
            this.defaultValue = defaultValue;
            this.collection = collection;
            this.map = map;
            this.isEnum = isEnum;
            this.oneof = oneof;
            this.elementType = elementType;
            this.keyType = keyType;
        }

        public Field getField() { return field; }
        public int getId() { return id; }
        public com.zifang.util.serialize.annotation.FieldType getType() { return type; }
        public boolean isDeprecated() { return deprecated; }
        public String getSince() { return since; }
        public String getRemoved() { return removed; }
        public boolean isPacked() { return packed; }
        public String getDefaultValue() { return defaultValue; }
        public boolean isCollection() { return collection; }
        public boolean isMap() { return map; }
        public boolean isEnum() { return isEnum; }
        public boolean isOneof() { return oneof; }
        public Class<?> getElementType() { return elementType; }

        /** Map 字段的 key 类型（仅 isMap() 时有意义，可能为 null）。 */
        public Class<?> getKeyType() { return keyType; }

        public String getName() { return field.getName(); }
        public Class<?> getDeclaringClass() { return field.getDeclaringClass(); }

        /** 字段的 Java 类型（去除 Optional/Collection/Map 包装）。 */
        public Class<?> getJavaType() {
            Class<?> t = field.getType();
            return t;
        }
    }
}
