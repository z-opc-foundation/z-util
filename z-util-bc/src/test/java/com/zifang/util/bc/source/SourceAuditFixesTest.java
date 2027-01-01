package com.zifang.util.bc.source;

import com.zifang.util.bc.source.generator.JavaSourceGenerator;
import com.zifang.util.bc.source.generator.diff.ClassInfoDiffer;
import com.zifang.util.bc.source.generator.diff.FieldDiffer;
import com.zifang.util.bc.source.generator.diff.MethodDiffer;
import com.zifang.util.bc.source.generator.info.ClassInfo;
import com.zifang.util.bc.source.generator.info.FieldInfo;
import com.zifang.util.bc.source.generator.info.MethodInfo;
import com.zifang.util.bc.source.parser.JavaLexer;
import com.zifang.util.bc.source.parser.SourceCodeParser;
import org.junit.jupiter.api.Test;

import java.util.Arrays;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * P2-11 / P2-12 / P2-13 源码面回归：record、文本块、十六进制浮点、注解类型、接口继承、import 输出与 diff。
 */
public class SourceAuditFixesTest {

    private final SourceCodeParser parser = new SourceCodeParser();
    private final JavaSourceGenerator generator = new JavaSourceGenerator();

    @Test
    public void lexerReadsTextBlocksAndHexFloats() {
        String block = "\"\"\"\nline \"inside\"\n\"\"\"";
        JavaLexer.JavaToken token = JavaLexer.tokenize("String s = " + block + ";").get(3);
        assertEquals(JavaLexer.STRING, token.getType());
        assertEquals(block, token.getText());

        assertEquals("0x1.8p1", JavaLexer.tokenize("0x1.8p1").get(0).getText());
        assertEquals("0x1P-2f", JavaLexer.tokenize("0x1P-2f").get(0).getText());
    }

    @Test
    public void recordParsedAndGeneratedWithComponents() {
        ClassInfo info = parser.parseSource(
                "package p;\npublic record Point(int x, String name) implements Comparable<Point> {\n"
                        + "    public int compareTo(Point other) { return 0; }\n"
                        + "}\n");
        assertTrue(info.isRecordType());
        assertFalse(info.isAnnotationType());
        assertEquals(2, info.getRecordComponents().size());
        assertEquals("x", info.getRecordComponents().get(0).getValue());
        assertEquals(2, info.getFields().size());

        String src = generator.generate(info);
        assertTrue(src.contains("public record Point(int x, String name) implements Comparable"),
                "record 头与 implements 应正确生成: " + src);
        assertFalse(src.contains("private final int x;"), "record 组件不应重复生成字段: " + src);
    }

    @Test
    public void annotationTypeGeneratedAsAtIndex() {
        ClassInfo info = parser.parseSource(
                "package p;\npublic @interface Marker {\n"
                        + "    String value() default \"x\";\n"
                        + "    int count();\n"
                        + "}\n");
        assertTrue(info.isAnnotationType());
        assertFalse(info.getInterfaceType());

        String src = generator.generate(info);
        assertTrue(src.contains("public @interface Marker {"), "注解应生成 @interface: " + src);
        assertFalse(src.contains("public interface Marker"), "不应退化成普通 interface: " + src);
        assertTrue(src.contains("String value() default \"x\";"), "注解默认值应保留: " + src);
        assertTrue(src.contains("int count();"), "无默认值成员应以分号结束: " + src);
    }

    @Test
    public void interfaceExtendsAndImportsAreGenerated() {
        ClassInfo info = parser.parseSource(
                "package p;\nimport java.util.List;\n"
                        + "public interface Shape extends Drawable, Sized {\n"
                        + "    double area();\n"
                        + "}\n");
        assertEquals(Arrays.asList("java.util.List"), info.getImports());

        String src = generator.generate(info);
        assertTrue(src.contains("import java.util.List;"), "import 应输出: " + src);
        assertTrue(src.contains("public interface Shape extends Drawable, Sized {"),
                "接口父接口应使用 extends 而不是 implements: " + src);
        assertFalse(src.contains("implements Drawable"), "接口不应生成 implements: " + src);
    }

    @Test
    public void differClassesReportRealDifferences() {
        FieldInfo leftField = new FieldInfo("int", "a");
        FieldInfo rightField = new FieldInfo("long", "a");
        assertTrue(FieldDiffer.hasDiff(leftField, rightField));
        assertFalse(FieldDiffer.diff(leftField, rightField).isEmpty());

        MethodInfo leftMethod = new MethodInfo();
        leftMethod.setMethodName("run");
        leftMethod.setReturnType("void");
        MethodInfo rightMethod = new MethodInfo();
        rightMethod.setMethodName("run");
        rightMethod.setReturnType("int");
        assertTrue(MethodDiffer.hasDiff(leftMethod, rightMethod));

        ClassInfo leftClass = new ClassInfo();
        leftClass.setSimpleClassName("A");
        leftClass.setPackageName("p");
        ClassInfo rightClass = new ClassInfo();
        rightClass.setSimpleClassName("B");
        rightClass.setPackageName("p");
        assertTrue(ClassInfoDiffer.hasDiff(leftClass, rightClass));
        assertFalse(ClassInfoDiffer.diff(leftClass, rightClass).isEmpty());
    }
}
