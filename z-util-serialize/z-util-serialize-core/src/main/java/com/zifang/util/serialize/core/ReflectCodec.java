package com.zifang.util.serialize.core;

import com.zifang.util.serialize.annotation.ZMessage;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.lang.reflect.Field;
import java.nio.charset.StandardCharsets;
import java.util.Collection;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;

/**
 * 基于 {@link SchemaRegistry} 元数据的反射编解码器。
 *
 * <p>这是"动态模式"的实现，性能比 codegen 慢 2~5 倍，但不需要 APT。
 * 适合开发期快速迭代，生产环境建议切换到 codegen。</p>
 *
 * <p><b>线程安全：</b>无状态，可共享。</p>
 */
public final class ReflectCodec implements Codec {

    public static final ReflectCodec INSTANCE = new ReflectCodec();

    private ReflectCodec() {}

    // ==================== Encode ====================

    @Override
    public void write(ZOutput out, Object message) throws IOException {
        SchemaRegistry.SchemaDescriptor schema = SchemaRegistry.get(message.getClass());
        writeMessage(out, message, schema);
    }

    private void writeMessage(ZOutput out, Object message,
                              SchemaRegistry.SchemaDescriptor schema) throws IOException {
        for (SchemaRegistry.FieldDescriptor fd : schema.getFields()) {
            if (!fd.getRemoved().isEmpty()) continue;  // 已移除字段不写

            Object value;
            try {
                value = fd.getField().get(message);
            } catch (IllegalAccessException e) {
                throw new IOException("Cannot read field " + fd.getName(), e);
            }
            if (value == null) continue;

            if (fd.isCollection()) {
                writeCollection(out, fd, (Collection<?>) value);
            } else if (fd.isMap()) {
                writeMap(out, fd, (Map<?, ?>) value);
            } else {
                writeField(out, fd, value);
            }
        }
    }

    private void writeField(ZOutput out, SchemaRegistry.FieldDescriptor fd,
                            Object value) throws IOException {
        writeField(out, fd, fd.getJavaType(), value);
    }

    private void writeField(ZOutput out, SchemaRegistry.FieldDescriptor fd, Class<?> type,
                            Object value) throws IOException {
        int fieldId = fd.getId();

        switch (fd.getType()) {
            case VARINT:
                out.writeTag(fieldId, WireType.VARINT);
                writeVarIntValue(out, type, value);
                break;

            case FIXED32:
                out.writeTag(fieldId, WireType.FIXED32);
                if (type == float.class || type == Float.class) {
                    out.writeFloat(((Number) value).floatValue());
                } else {
                    out.writeFixed32(((Number) value).intValue());
                }
                break;

            case FIXED64:
                out.writeTag(fieldId, WireType.FIXED64);
                if (type == double.class || type == Double.class) {
                    out.writeDouble(((Number) value).doubleValue());
                } else {
                    out.writeFixed64(((Number) value).longValue());
                }
                break;

            case LENGTH_DELIMITED:
                out.writeTag(fieldId, WireType.LENGTH_DELIMITED);
                if (type == String.class) {
                    out.writeLengthDelimited(((String) value).getBytes(StandardCharsets.UTF_8));
                } else if (type == byte[].class) {
                    out.writeLengthDelimited((byte[]) value);
                } else if (type.isAnnotationPresent(ZMessage.class)) {
                    ByteArrayOutputStream baos = new ByteArrayOutputStream(64);
                    ZOutput nested = new ZOutput(baos);
                    writeMessage(nested, value, SchemaRegistry.get(type));
                    out.writeLengthDelimited(baos.toByteArray());
                } else {
                    throw new IOException("Unsupported LENGTH_DELIMITED type: " + type);
                }
                break;

            default:
                throw new IOException("Unsupported field type: " + fd.getType());
        }
    }

    private void writeVarIntValue(ZOutput out, Class<?> type, Object value) throws IOException {
        if (type == boolean.class || type == Boolean.class) {
            out.writeVarInt(((Boolean) value) ? 1 : 0);
        } else if (type == int.class || type == Integer.class) {
            out.writeSignedVarInt((Integer) value);
        } else if (type == long.class || type == Long.class) {
            out.writeSignedVarLong((Long) value);
        } else if (type.isEnum()) {
            out.writeSignedVarInt(((Enum<?>) value).ordinal());
        } else {
            throw new IOException("Unsupported VARINT Java type: " + type);
        }
    }

    private void writeCollection(ZOutput out, SchemaRegistry.FieldDescriptor fd,
                                 Collection<?> values) throws IOException {
        // 支持 packed repeated：仅对 VARINT 元素生效
        boolean canPack = fd.getType() == com.zifang.util.serialize.annotation.FieldType.VARINT;
        if (canPack) {
            // 一次性写到 buffer
            ByteArrayOutputStream packed = new ByteArrayOutputStream();
            ZOutput p = new ZOutput(packed);
            for (Object v : values) {
                writeVarIntValue(p, fd.getElementType() != null ? fd.getElementType() : v.getClass(), v);
            }
            out.writeTag(fd.getId(), WireType.LENGTH_DELIMITED);
            out.writeLengthDelimited(packed.toByteArray());
        } else {
            for (Object v : values) {
                if (v == null) continue;
                Class<?> elemType = fd.getElementType() != null
                        ? fd.getElementType() : v.getClass();
                writeField(out, fd, elemType, v);
            }
        }
    }

    private void writeMap(ZOutput out, SchemaRegistry.FieldDescriptor fd,
                          Map<?, ?> map) throws IOException {
        // Map 编码：每个 entry 作为 length-delimited message
        // entry 内: tag(1) key + tag(2) value；null key/value 不写对应字段（读侧保持 null）
        for (Map.Entry<?, ?> e : map.entrySet()) {
            ByteArrayOutputStream entry = new ByteArrayOutputStream(64);
            ZOutput nested = new ZOutput(entry);
            if (e.getKey() != null) {
                writeMapComponent(nested, 1, fd.getKeyType(), e.getKey());
            }
            if (e.getValue() != null) {
                writeMapComponent(nested, 2, fd.getElementType(), e.getValue());
            }
            out.writeTag(fd.getId(), WireType.LENGTH_DELIMITED);
            out.writeLengthDelimited(entry.toByteArray());
        }
    }

    private void writeMapComponent(ZOutput nested, int fieldId, Class<?> declaredType,
                                   Object value) throws IOException {
        Class<?> type = declaredType != null && declaredType != Object.class
                ? declaredType : value.getClass();
        if (type == String.class) {
            nested.writeTag(fieldId, WireType.LENGTH_DELIMITED);
            nested.writeLengthDelimited(((String) value).getBytes(StandardCharsets.UTF_8));
        } else if (type == byte[].class) {
            nested.writeTag(fieldId, WireType.LENGTH_DELIMITED);
            nested.writeLengthDelimited((byte[]) value);
        } else if (type.isAnnotationPresent(ZMessage.class)) {
            ByteArrayOutputStream baos = new ByteArrayOutputStream(64);
            ZOutput child = new ZOutput(baos);
            writeMessage(child, value, SchemaRegistry.get(type));
            nested.writeTag(fieldId, WireType.LENGTH_DELIMITED);
            nested.writeLengthDelimited(baos.toByteArray());
        } else if (type == boolean.class || type == Boolean.class) {
            nested.writeTag(fieldId, WireType.VARINT);
            nested.writeVarInt(((Boolean) value) ? 1 : 0);
        } else if (type == int.class || type == Integer.class) {
            nested.writeTag(fieldId, WireType.VARINT);
            nested.writeSignedVarInt(((Number) value).intValue());
        } else if (type == long.class || type == Long.class) {
            nested.writeTag(fieldId, WireType.VARINT);
            nested.writeSignedVarLong(((Number) value).longValue());
        } else if (type.isEnum()) {
            nested.writeTag(fieldId, WireType.VARINT);
            nested.writeSignedVarInt(((Enum<?>) value).ordinal());
        } else if (type == float.class || type == Float.class) {
            nested.writeTag(fieldId, WireType.FIXED32);
            nested.writeFloat(((Number) value).floatValue());
        } else if (type == double.class || type == Double.class) {
            nested.writeTag(fieldId, WireType.FIXED64);
            nested.writeDouble(((Number) value).doubleValue());
        } else {
            // fallback: toString
            nested.writeTag(fieldId, WireType.LENGTH_DELIMITED);
            nested.writeLengthDelimited(value.toString().getBytes(StandardCharsets.UTF_8));
        }
    }

    // ==================== Decode ====================

    @Override
    public <T> T read(ZInput in, Class<T> messageClass) throws IOException {
        SchemaRegistry.SchemaDescriptor schema = SchemaRegistry.get(messageClass);
        T message;
        try {
            message = messageClass.getDeclaredConstructor().newInstance();
        } catch (ReflectiveOperationException e) {
            throw new IOException("Cannot instantiate " + messageClass.getName()
                    + " (requires public no-arg constructor)", e);
        }
        readMessage(in, message, schema);
        return message;
    }

    private void readMessage(ZInput in, Object message,
                             SchemaRegistry.SchemaDescriptor schema) throws IOException {
        Set<Integer> seenFieldIds = new HashSet<>();
        // 消息体本身是自描述的 tag-value 序列，使用 ZInput 的单字节预读判断结束（不依赖 mark）
        while (in.hasMore()) {
            int tag = in.readTag();
            int fieldId = ZInput.fieldId(tag);
            int wireType = ZInput.wireTypeOf(tag);

            SchemaRegistry.FieldDescriptor fd = schema.getFieldsById().get(fieldId);
            if (fd == null) {
                skipUnknown(in, wireType);
                continue;
            }
            seenFieldIds.add(fieldId);
            readField(in, message, fd, wireType);
        }
        applyDefaults(message, schema, seenFieldIds);
    }

    private void applyDefaults(Object message, SchemaRegistry.SchemaDescriptor schema,
                               Set<Integer> seenFieldIds) throws IOException {
        for (SchemaRegistry.FieldDescriptor fd : schema.getFields()) {
            if (fd.getRemoved() != null && !fd.getRemoved().isEmpty()) {
                continue;
            }
            if (seenFieldIds.contains(fd.getId())) {
                continue;
            }
            if (!DefaultValueParser.hasDefault(fd)) {
                continue;
            }
            Object value = DefaultValueParser.parse(fd);
            if (value == null && fd.getJavaType().isPrimitive()) {
                // 原始类型无法赋 null，保留 Java 字段默认值
                continue;
            }
            try {
                fd.getField().set(message, value);
            } catch (IllegalAccessException | IllegalArgumentException e) {
                throw new IOException("Cannot apply defaultValue to field " + fd.getName(), e);
            }
        }
    }

    private void skipUnknown(ZInput in, int wireType) throws IOException {
        switch (wireType) {
            case WireType.VARINT:          in.readVarLong(); break;
            case WireType.FIXED64:         in.readFixed64(); break;
            case WireType.FIXED32:         in.readFixed32(); break;
            case WireType.LENGTH_DELIMITED: in.skipLengthDelimited(); break;
            default: throw new IOException("Cannot skip unknown wire type: " + wireType);
        }
    }

    private void readField(ZInput in, Object message, SchemaRegistry.FieldDescriptor fd,
                           int wireType) throws IOException {
        Class<?> type = fd.getJavaType();
        Field f = fd.getField();

        if (fd.isCollection()) {
            readCollection(in, message, fd, wireType);
            return;
        }
        if (fd.isMap()) {
            readMap(in, message, fd, wireType);
            return;
        }

        Object value;
        switch (fd.getType()) {
            case VARINT:
                value = readVarIntValue(in, type);
                break;

            case FIXED32:
                if (type == float.class || type == Float.class) value = in.readFloat();
                else value = in.readFixed32();
                break;

            case FIXED64:
                if (type == double.class || type == Double.class) value = in.readDouble();
                else value = in.readFixed64();
                break;

            case LENGTH_DELIMITED:
                if (type == String.class) {
                    value = new String(in.readLengthDelimited(), StandardCharsets.UTF_8);
                } else if (type == byte[].class) {
                    value = in.readLengthDelimited();
                } else if (type.isAnnotationPresent(ZMessage.class)) {
                    byte[] bytes = in.readLengthDelimited();
                    value = read(new ZInput(new ByteArrayInputStream(bytes)), type);
                } else {
                    throw new IOException("Unsupported LENGTH_DELIMITED type: " + type);
                }
                break;

            default:
                throw new IOException("Unsupported field type: " + fd.getType());
        }

        try {
            f.set(message, value);
        } catch (IllegalAccessException e) {
            throw new IOException("Cannot set field " + fd.getName(), e);
        }
    }

    private Object readVarIntValue(ZInput in, Class<?> type) throws IOException {
        if (type == boolean.class || type == Boolean.class) return in.readVarInt() != 0;
        if (type == int.class || type == Integer.class) return in.readSignedVarInt();
        if (type == long.class || type == Long.class) return in.readSignedVarLong();
        if (type.isEnum()) {
            int ord = in.readSignedVarInt();
            Object[] constants = type.getEnumConstants();
            if (ord < 0 || ord >= constants.length) {
                throw new IOException("Invalid enum ordinal: " + ord + " for " + type.getName());
            }
            return constants[ord];
        }
        throw new IOException("Unsupported VARINT type: " + type);
    }

    @SuppressWarnings("unchecked")
    private void readCollection(ZInput in, Object message, SchemaRegistry.FieldDescriptor fd,
                                int wireType) throws IOException {
        Field f = fd.getField();
        try {
            Collection<Object> coll = (Collection<Object>) f.get(message);
            if (coll == null) {
                coll = new java.util.ArrayList<>();
                f.set(message, coll);
            }

            Class<?> elemType = fd.getElementType() != null ? fd.getElementType() : Object.class;

            // packed: length-delimited 包含多个 varint
            if (fd.getType() == com.zifang.util.serialize.annotation.FieldType.VARINT
                    && wireType == WireType.LENGTH_DELIMITED) {
                byte[] bytes = in.readLengthDelimited();
                ZInput nested = new ZInput(new ByteArrayInputStream(bytes));
                while (nested.hasMore()) {
                    coll.add(readVarIntValue(nested, elemType));
                }
                return;
            }

            // 非 packed：按元素类型 + wireType 解码单个元素
            if (wireType == WireType.VARINT) {
                coll.add(readVarIntValue(in, elemType));
            } else if (wireType == WireType.FIXED32) {
                if (elemType == float.class || elemType == Float.class) {
                    coll.add(in.readFloat());
                } else {
                    coll.add(in.readFixed32());
                }
            } else if (wireType == WireType.FIXED64) {
                if (elemType == double.class || elemType == Double.class) {
                    coll.add(in.readDouble());
                } else {
                    coll.add(in.readFixed64());
                }
            } else if (wireType == WireType.LENGTH_DELIMITED) {
                if (elemType == String.class) {
                    coll.add(new String(in.readLengthDelimited(), StandardCharsets.UTF_8));
                } else if (elemType == byte[].class) {
                    coll.add(in.readLengthDelimited());
                } else if (elemType.isAnnotationPresent(ZMessage.class)) {
                    byte[] bytes = in.readLengthDelimited();
                    coll.add(read(new ZInput(new ByteArrayInputStream(bytes)), elemType));
                } else if (elemType == Object.class) {
                    coll.add(in.readLengthDelimited());
                } else {
                    throw new IOException("Unsupported collection element type: "
                            + elemType.getName());
                }
            } else {
                throw new IOException("Unsupported collection wire type: " + wireType);
            }
        } catch (IllegalAccessException e) {
            throw new IOException("Collection read error", e);
        }
    }

    @SuppressWarnings("unchecked")
    private void readMap(ZInput in, Object message, SchemaRegistry.FieldDescriptor fd,
                         int wireType) throws IOException {
        Field f = fd.getField();
        try {
            Map<Object, Object> map = (Map<Object, Object>) f.get(message);
            if (map == null) {
                map = new LinkedHashMap<>();
                f.set(message, map);
            }
            byte[] entryBytes = in.readLengthDelimited();
            ZInput nested = new ZInput(entryBytes);
            Object key = null, value = null;
            while (nested.hasMore()) {
                int entryTag = nested.readTag();
                int entryFieldId = ZInput.fieldId(entryTag);
                int entryWireType = ZInput.wireTypeOf(entryTag);
                if (entryFieldId == 1) {
                    key = readMapComponent(nested, entryWireType, fd.getKeyType());
                } else if (entryFieldId == 2) {
                    value = readMapComponent(nested, entryWireType, fd.getElementType());
                } else {
                    skipUnknown(nested, entryWireType);
                }
            }
            map.put(key, value);
        } catch (IllegalAccessException e) {
            throw new IOException("Map read error", e);
        }
    }

    /** 按声明的 Java 类型 + wireType 解码 Map 的 key/value 或非 packed 集合元素。 */
    private Object readMapComponent(ZInput in, int wireType, Class<?> declaredType)
            throws IOException {
        Class<?> type = declaredType;
        switch (wireType) {
            case WireType.VARINT:
                if (type == null || type == Object.class) {
                    long raw = in.readSignedVarLong();
                    return raw >= Integer.MIN_VALUE && raw <= Integer.MAX_VALUE
                            ? (Object) (int) raw : (Object) raw;
                }
                if (type == boolean.class || type == Boolean.class) {
                    return in.readVarInt() != 0;
                }
                if (type == int.class || type == Integer.class) {
                    return in.readSignedVarInt();
                }
                if (type == long.class || type == Long.class) {
                    return in.readSignedVarLong();
                }
                if (type.isEnum()) {
                    int ord = in.readSignedVarInt();
                    Object[] constants = type.getEnumConstants();
                    if (ord < 0 || ord >= constants.length) {
                        throw new IOException("Invalid enum ordinal: " + ord
                                + " for " + type.getName());
                    }
                    return constants[ord];
                }
                throw new IOException("Unsupported VARINT component type: " + type.getName());

            case WireType.FIXED32:
                if (type == float.class || type == Float.class) {
                    return in.readFloat();
                }
                return in.readFixed32();

            case WireType.FIXED64:
                if (type == double.class || type == Double.class) {
                    return in.readDouble();
                }
                return in.readFixed64();

            case WireType.LENGTH_DELIMITED:
                if (type == String.class) {
                    return new String(in.readLengthDelimited(), StandardCharsets.UTF_8);
                }
                if (type == byte[].class) {
                    return in.readLengthDelimited();
                }
                if (type != null && type.isAnnotationPresent(ZMessage.class)) {
                    byte[] bytes = in.readLengthDelimited();
                    return read(new ZInput(new ByteArrayInputStream(bytes)), type);
                }
                if (type == null || type == Object.class) {
                    return new String(in.readLengthDelimited(), StandardCharsets.UTF_8);
                }
                throw new IOException("Unsupported LENGTH_DELIMITED component type: "
                        + type.getName());

            default:
                throw new IOException("Unsupported wire type: " + wireType);
        }
    }
}
