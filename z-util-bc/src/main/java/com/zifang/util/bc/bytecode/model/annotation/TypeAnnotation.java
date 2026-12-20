package com.zifang.util.bc.bytecode.model.annotation;

import com.zifang.util.bc.bytecode.model.readtype.ByteReader;
import com.zifang.util.bc.bytecode.model.readtype.U1;

import java.io.DataOutput;
import java.io.IOException;

/**
 * 类型注解 type_annotation（4.7.20）
 * <p>
 * 前半段 target_type + target_info 的长度完全由 target_type 决定（见 JVMS 4.7.20），
 * 写错一处就会让后续注解整体错位，这里逐 target_type 精确消费。
 */
public class TypeAnnotation {

    private static final int CLASS_TYPE_PARAMETER = 0x00;
    private static final int METHOD_TYPE_PARAMETER = 0x01;
    private static final int CLASS_EXTENDS = 0x10;
    private static final int CLASS_TYPE_PARAMETER_BOUND = 0x11;
    private static final int METHOD_TYPE_PARAMETER_BOUND = 0x12;
    private static final int FIELD_TARGET = 0x13;
    private static final int METHOD_RETURN = 0x14;
    private static final int METHOD_RECEIVER = 0x15;
    private static final int METHOD_FORMAL_PARAMETER = 0x16;
    private static final int THROWS_TARGET = 0x17;
    private static final int LOCAL_VARIABLE = 0x40;
    private static final int RESOURCE_VARIABLE = 0x41;
    private static final int EXCEPTION_PARAMETER = 0x42;
    private static final int INSTANCEOF_TARGET = 0x43;
    private static final int NEW_TARGET = 0x44;
    private static final int CONSTRUCTOR_REFERENCE = 0x45;
    private static final int METHOD_REFERENCE = 0x46;
    private static final int CAST_TARGET = 0x47;
    private static final int CONSTRUCTOR_INVOCATION_TYPE_ARGUMENT = 0x48;
    private static final int METHOD_INVOCATION_TYPE_ARGUMENT = 0x49;
    private static final int CONSTRUCTOR_REFERENCE_TYPE_ARGUMENT = 0x4A;
    private static final int METHOD_REFERENCE_TYPE_ARGUMENT = 0x4B;

    private final U1 targetType;
    private final U1 typePathLength;
    private final Annotation annotation;
    /** target_info 的原始字节，长度由 target_type 决定；type_path 按长度原样保留 */
    private final byte[] targetInfo;
    private final byte[] typePath;

    public TypeAnnotation(U1 targetType, U1 typePathLength, Annotation annotation,
                          byte[] targetInfo, byte[] typePath) {
        this.targetType = targetType;
        this.typePathLength = typePathLength;
        this.annotation = annotation;
        this.targetInfo = targetInfo;
        this.typePath = typePath;
    }

    public static TypeAnnotation read(ByteReader reader) {
        U1 targetType = reader.readU1();
        byte[] targetInfo = readTargetInfo(reader, targetType.getValue() & 0xFF);
        U1 typePathLength = reader.readU1();
        byte[] typePath = reader.readFully((typePathLength.getValue() & 0xFF) * 2);
        Annotation annotation = Annotation.read(reader);
        return new TypeAnnotation(targetType, typePathLength, annotation, targetInfo, typePath);
    }

    /**
     * 按 target_type 消费 target_info，返回其原始字节
     */
    private static byte[] readTargetInfo(ByteReader reader, int targetType) {
        switch (targetType) {
            case FIELD_TARGET:
            case METHOD_RETURN:
            case METHOD_RECEIVER:
                // 这三个 target_type 的 target_info 为空
                return new byte[0];
            case CLASS_TYPE_PARAMETER:
            case METHOD_TYPE_PARAMETER:
            case METHOD_FORMAL_PARAMETER:
                // type_parameter_index / formal_parameter_index: u1
                return reader.readFully(1);
            case CLASS_TYPE_PARAMETER_BOUND:
            case METHOD_TYPE_PARAMETER_BOUND:
                // type_parameter_index u1, bound_index u1
                return reader.readFully(2);
            case CLASS_EXTENDS:
            case THROWS_TARGET:
            case EXCEPTION_PARAMETER:
            case INSTANCEOF_TARGET:
            case NEW_TARGET:
            case CONSTRUCTOR_REFERENCE:
            case METHOD_REFERENCE:
            case CAST_TARGET:
                // supertype_index / throws_type_index / exception_table_index / offset: u2
                return reader.readFully(2);
            case LOCAL_VARIABLE:
            case RESOURCE_VARIABLE: {
                // localvar_target: u2 table_length + table_length 组 (start_pc, length, index)
                int tableLength = reader.readU2().intValue();
                return reader.readFully(tableLength * 6);
            }
            case CONSTRUCTOR_INVOCATION_TYPE_ARGUMENT:
            case METHOD_INVOCATION_TYPE_ARGUMENT:
            case CONSTRUCTOR_REFERENCE_TYPE_ARGUMENT:
            case METHOD_REFERENCE_TYPE_ARGUMENT:
                // type_argument_target: u2 offset, u1 type_argument_index
                return reader.readFully(3);
            default:
                throw new IllegalStateException(
                        "未知的 type_annotation target_type: 0x" + Integer.toHexString(targetType));
        }
    }

    public void write(DataOutput out) throws IOException {
        targetType.write(out);
        out.write(targetInfo);
        typePathLength.write(out);
        out.write(typePath);
        annotation.write(out);
    }

    public int contentSize() {
        return 1 + targetInfo.length + 1 + typePath.length + annotation.contentSize();
    }

    public U1 getTargetType() {
        return targetType;
    }

    public Annotation getAnnotation() {
        return annotation;
    }
}
