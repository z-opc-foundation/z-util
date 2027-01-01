package com.zifang.util.serialize.core;

import com.zifang.util.serialize.annotation.FieldType;
import com.zifang.util.serialize.annotation.ZField;
import com.zifang.util.serialize.annotation.ZMessage;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class SchemaCompatibilityTest {

    @ZMessage(id = 500)
    public static class V1 {
        @ZField(id = 1, type = FieldType.VARINT)
        public long id;
        @ZField(id = 2, type = FieldType.LENGTH_DELIMITED)
        public String name;
    }

    @ZMessage(id = 500)
    public static class V2 {
        @ZField(id = 1, type = FieldType.VARINT)
        public long id;
        @ZField(id = 2, type = FieldType.LENGTH_DELIMITED)
        public String name;
        @ZField(id = 3, type = FieldType.VARINT, defaultValue = "7")
        public int age;
    }

    @ZMessage(id = 501)
    public static class OtherId {
        @ZField(id = 1, type = FieldType.VARINT)
        public long id;
    }

    @ZMessage(id = 500)
    public static class TypeChanged {
        @ZField(id = 1, type = FieldType.LENGTH_DELIMITED)
        public String id;
    }

    @ZMessage(id = 500)
    public static class RemovedField {
        @ZField(id = 1, type = FieldType.VARINT)
        public long id;
        @ZField(id = 2, type = FieldType.LENGTH_DELIMITED, removed = "2.0")
        public String name;
    }

    @ZMessage(id = 500)
    public static class CollectionShape {
        @ZField(id = 1, type = FieldType.VARINT)
        public long id;
        @ZField(id = 2, type = FieldType.VARINT)
        public List<String> name;
    }

    @ZMessage(id = 500)
    public static class ListOfString {
        @ZField(id = 1, type = FieldType.VARINT)
        public long id;
        @ZField(id = 2, type = FieldType.LENGTH_DELIMITED)
        public List<String> name;
    }

    @ZMessage(id = 500)
    public static class ListOfInt {
        @ZField(id = 1, type = FieldType.VARINT)
        public long id;
        @ZField(id = 2, type = FieldType.LENGTH_DELIMITED)
        public List<Integer> name;
    }

    @ZMessage(id = 500)
    public static class Renamed {
        @ZField(id = 1, type = FieldType.VARINT)
        public long userId;
        @ZField(id = 2, type = FieldType.LENGTH_DELIMITED)
        public String name;
    }

    @Test
    void addingOptionalFieldIsCompatible() {
        SchemaCompatibility.Report report = SchemaCompatibility.check(V1.class, V2.class);
        assertTrue(report.isCompatible(), report.toString());
        assertTrue(report.getIssues().stream().anyMatch(i -> i.getCode().equals("FIELD_ADDED")
                && i.getFieldId() == 3));
        SchemaCompatibility.Report reverse = SchemaCompatibility.check(V2.class, V1.class);
        assertTrue(reverse.isCompatible(), reverse.toString());
        assertTrue(reverse.getIssues().stream().anyMatch(i -> i.getCode().equals("FIELD_DROPPED")
                && i.getFieldId() == 3));
    }

    @Test
    void messageIdAndFieldTypeChangesAreErrors() {
        SchemaCompatibility.Report idReport = SchemaCompatibility.check(V1.class, OtherId.class);
        assertFalse(idReport.isCompatible());
        assertTrue(idReport.errors().stream().anyMatch(i -> i.getCode().equals("SCHEMA_ID_CHANGED")));
        assertThrows(IllegalStateException.class,
                () -> SchemaCompatibility.checkOrThrow(V1.class, OtherId.class));

        SchemaCompatibility.Report typeReport = SchemaCompatibility.check(V1.class, TypeChanged.class);
        assertFalse(typeReport.isCompatible());
        assertTrue(typeReport.errors().stream().anyMatch(i -> i.getCode().equals("FIELD_TYPE_CHANGED")));
    }

    @Test
    void collectionShapeAndElementTypeChangesAreErrors() {
        SchemaCompatibility.Report report = SchemaCompatibility.check(V1.class, CollectionShape.class);
        assertFalse(report.isCompatible());
        assertTrue(report.errors().stream().anyMatch(i -> i.getCode().equals("FIELD_SHAPE_CHANGED")));

        SchemaCompatibility.Report elem = SchemaCompatibility.check(ListOfString.class, ListOfInt.class);
        assertFalse(elem.isCompatible());
        assertTrue(elem.errors().stream().anyMatch(i -> i.getCode().equals("ELEMENT_TYPE_CHANGED")),
                elem.toString());
    }

    @Test
    void removedAndRenamedFieldsAreReported() {
        SchemaCompatibility.Report removed = SchemaCompatibility.check(V1.class, RemovedField.class);
        assertTrue(removed.isCompatible(), removed.toString());
        assertTrue(removed.hasWarnings());
        assertTrue(removed.warnings().stream().anyMatch(i -> i.getCode().equals("READER_FIELD_REMOVED")));

        SchemaCompatibility.Report renamed = SchemaCompatibility.check(V1.class, Renamed.class);
        assertTrue(renamed.isCompatible(), renamed.toString());
        assertTrue(renamed.getIssues().stream().anyMatch(i -> i.getCode().equals("FIELD_RENAMED")));
    }

    @Test
    void descriptorApiAndIssueToString() {
        SchemaCompatibility.Report r = SchemaCompatibility.check(V1.class, V1.class);
        assertTrue(r.isCompatible(), r.toString());
        assertTrue(r.getIssues().isEmpty());
        assertEquals(V1.class, r.getWriterClass());
        assertEquals(V1.class, r.getReaderClass());
        assertTrue(r.toString().contains("compatible"));
        SchemaCompatibility.Issue issue = new SchemaCompatibility.Issue(
                SchemaCompatibility.Severity.WARNING, "X", 2, "msg");
        assertEquals("msg", issue.getMessage());
        assertEquals(2, issue.getFieldId());
        assertEquals("X", issue.getCode());
        assertEquals(SchemaCompatibility.Severity.WARNING, issue.getSeverity());
        assertTrue(issue.toString().contains("[WARNING]"));
    }
}
