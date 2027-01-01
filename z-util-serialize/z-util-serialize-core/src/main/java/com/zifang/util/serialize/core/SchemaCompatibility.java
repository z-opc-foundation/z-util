package com.zifang.util.serialize.core;

import com.zifang.util.serialize.annotation.FieldType;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;

/**
 * Schema 演进兼容性检查：给定写出方与读取方的 {@code @ZMessage} 类，静态比对字段编号、
 * 物理类型与集合/Map 形态，在发布前发现会破坏线格式兼容的改动。
 *
 * <p>判据（基于 {@link SchemaRegistry} 元数据，不依赖真实编解码）：</p>
 * <ul>
 *   <li>message id 必须一致（header 里的 schemaId 用于路由）；</li>
 *   <li>同 id 字段的物理类型 {@link FieldType} 必须一致；</li>
 *   <li>集合/Map 形态与元素类型（已知时）必须一致；</li>
 *   <li>写出方多出的字段被读取方跳过，读取方多出的字段取默认值 —— 记为 INFO，不阻断；</li>
 *   <li>读取方标记 {@code removed} 的字段若仍被写出方发送，记为 WARNING。</li>
 * </ul>
 */
public final class SchemaCompatibility {

    public enum Severity { INFO, WARNING, ERROR }

    /** 单条兼容性结论。 */
    public static final class Issue {
        private final Severity severity;
        private final String code;
        private final int fieldId;
        private final String message;

        public Issue(Severity severity, String code, int fieldId, String message) {
            this.severity = severity;
            this.code = code;
            this.fieldId = fieldId;
            this.message = message;
        }

        public Severity getSeverity() { return severity; }
        public String getCode() { return code; }
        public int getFieldId() { return fieldId; }
        public String getMessage() { return message; }

        @Override
        public String toString() {
            return "[" + severity + "] " + code + (fieldId > 0 ? " (id=" + fieldId + ")" : "")
                    + ": " + message;
        }
    }

    /** 检查报告：{@code compatible=false} 表示存在 ERROR 级不兼容。 */
    public static final class Report {
        private final Class<?> writerClass;
        private final Class<?> readerClass;
        private final List<Issue> issues;

        Report(Class<?> writerClass, Class<?> readerClass, List<Issue> issues) {
            this.writerClass = writerClass;
            this.readerClass = readerClass;
            this.issues = Collections.unmodifiableList(new ArrayList<>(issues));
        }

        public Class<?> getWriterClass() { return writerClass; }
        public Class<?> getReaderClass() { return readerClass; }
        public List<Issue> getIssues() { return issues; }

        public boolean isCompatible() {
            for (Issue issue : issues) {
                if (issue.getSeverity() == Severity.ERROR) {
                    return false;
                }
            }
            return true;
        }

        public boolean hasWarnings() {
            for (Issue issue : issues) {
                if (issue.getSeverity() == Severity.WARNING) {
                    return true;
                }
            }
            return false;
        }

        public List<Issue> errors() {
            return filter(Severity.ERROR);
        }

        public List<Issue> warnings() {
            return filter(Severity.WARNING);
        }

        private List<Issue> filter(Severity severity) {
            List<Issue> out = new ArrayList<>();
            for (Issue issue : issues) {
                if (issue.getSeverity() == severity) {
                    out.add(issue);
                }
            }
            return out;
        }

        @Override
        public String toString() {
            StringBuilder sb = new StringBuilder();
            sb.append(writerClass.getSimpleName()).append(" -> ").append(readerClass.getSimpleName())
                    .append(isCompatible() ? " compatible" : " INCOMPATIBLE");
            for (Issue issue : issues) {
                sb.append("\n  ").append(issue);
            }
            return sb.toString();
        }
    }

    private SchemaCompatibility() {
    }

    /** 检查读取方能否兼容写出方的字节。 */
    public static Report check(Class<?> writerClass, Class<?> readerClass) {
        return check(SchemaRegistry.get(writerClass), SchemaRegistry.get(readerClass));
    }

    /** 检查读取方能否兼容写出方的字节。 */
    public static Report check(SchemaRegistry.SchemaDescriptor writer,
                               SchemaRegistry.SchemaDescriptor reader) {
        List<Issue> issues = new ArrayList<>();
        if (writer.getId() != reader.getId()) {
            issues.add(new Issue(Severity.ERROR, "SCHEMA_ID_CHANGED", 0,
                    "message id 变化: writer=" + writer.getId() + ", reader=" + reader.getId()));
        }
        Map<Integer, SchemaRegistry.FieldDescriptor> readerFields = reader.getFieldsById();
        Map<Integer, SchemaRegistry.FieldDescriptor> writerFields = writer.getFieldsById();

        for (SchemaRegistry.FieldDescriptor wf : writer.getFields()) {
            if (!wf.getRemoved().isEmpty()) {
                continue;
            }
            SchemaRegistry.FieldDescriptor rf = readerFields.get(wf.getId());
            if (rf == null) {
                issues.add(new Issue(Severity.INFO, "FIELD_DROPPED", wf.getId(),
                        "reader 无字段 " + wf.getName() + "，解码时按未知 tag 跳过"));
                continue;
            }
            if (wf.getType() != rf.getType()) {
                issues.add(new Issue(Severity.ERROR, "FIELD_TYPE_CHANGED", wf.getId(),
                        "字段 " + wf.getName() + " 物理类型变化: "
                                + wf.getType() + " -> " + rf.getType()));
            }
            if (wf.isCollection() != rf.isCollection() || wf.isMap() != rf.isMap()) {
                issues.add(new Issue(Severity.ERROR, "FIELD_SHAPE_CHANGED", wf.getId(),
                        "字段 " + wf.getName() + " 集合/Map 形态变化"));
            } else {
                checkElementType(issues, wf.getId(), wf.getName(), "element",
                        wf.getElementType(), rf.getElementType());
                if (wf.isMap()) {
                    checkElementType(issues, wf.getId(), wf.getName(), "key",
                            wf.getKeyType(), rf.getKeyType());
                }
            }
            if (!rf.getRemoved().isEmpty()) {
                issues.add(new Issue(Severity.WARNING, "READER_FIELD_REMOVED", wf.getId(),
                        "reader 标记字段 " + rf.getName() + " removed=" + rf.getRemoved()
                                + "，但 writer 仍会写出该字段"));
            }
            if (!wf.getName().equals(rf.getName())) {
                issues.add(new Issue(Severity.INFO, "FIELD_RENAMED", wf.getId(),
                        "同 id 字段改名: " + wf.getName() + " -> " + rf.getName()));
            }
        }

        for (SchemaRegistry.FieldDescriptor rf : reader.getFields()) {
            if (!rf.getRemoved().isEmpty()) {
                continue;
            }
            if (!writerFields.containsKey(rf.getId())) {
                String fallback = rf.getDefaultValue().isEmpty()
                        ? "Java 字段默认值" : "defaultValue=" + rf.getDefaultValue();
                issues.add(new Issue(Severity.INFO, "FIELD_ADDED", rf.getId(),
                        "writer 无字段 " + rf.getName() + "，reader 将取 " + fallback));
            }
        }
        return new Report(writer.getMessageClass(), reader.getMessageClass(), issues);
    }

    /** 兼容则返回，否则抛出带全部 ERROR 的 IllegalStateException。 */
    public static void checkOrThrow(Class<?> writerClass, Class<?> readerClass) {
        Report report = check(writerClass, readerClass);
        if (!report.isCompatible()) {
            throw new IllegalStateException(report.toString());
        }
    }

    private static void checkElementType(List<Issue> issues, int fieldId, String fieldName,
                                         String role, Class<?> writerType, Class<?> readerType) {
        if (writerType == null || readerType == null) {
            return;
        }
        if (normalize(writerType) != normalize(readerType)) {
            issues.add(new Issue(Severity.ERROR, "ELEMENT_TYPE_CHANGED", fieldId,
                    "字段 " + fieldName + " 的 " + role + " 类型变化: "
                            + writerType.getSimpleName() + " -> " + readerType.getSimpleName()));
        }
    }

    private static Class<?> normalize(Class<?> type) {
        if (type == int.class) return Integer.class;
        if (type == long.class) return Long.class;
        if (type == boolean.class) return Boolean.class;
        if (type == double.class) return Double.class;
        if (type == float.class) return Float.class;
        if (type == short.class) return Short.class;
        if (type == byte.class) return Byte.class;
        if (type == char.class) return Character.class;
        return type;
    }

    /** 预留：列出字段物理类型对应的 wire type，便于跨语言实现自检。 */
    static int wireTypeOf(FieldType type) {
        return type.wireValue();
    }
}
