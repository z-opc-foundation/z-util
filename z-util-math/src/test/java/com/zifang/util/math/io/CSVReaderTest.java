package com.zifang.util.math.io;

import com.zifang.util.math.dataframe.DataFrame;
import org.junit.jupiter.api.Test;

import java.io.IOException;

import static org.junit.jupiter.api.Assertions.*;

/**
 * CSVReader 测试
 */

/**
 * CSVReaderTest类。
 */
public class CSVReaderTest {

    @Test
    /**
     * testReadFromString方法。
     */
    public void testReadFromString() throws IOException {
        String csv = "name,age,score\nAlice,25,95.5\nBob,30,88.0\nCharlie,22,92.3";
        CSVReader reader = CSVReader.builder().hasHeader(true);
        DataFrame df = reader.readFromString(csv);

        assertEquals(3, df.nRows());
        assertEquals(3, df.nCols());
        assertTrue(df.columns().contains("name"));
        assertTrue(df.columns().contains("age"));
        assertTrue(df.columns().contains("score"));
    }

    @Test
    /**
     * testReadWithoutHeader方法。
     */
    public void testReadWithoutHeader() throws IOException {
        String csv = "Alice,25,95.5\nBob,30,88.0";
        CSVReader reader = CSVReader.builder().hasHeader(false);
        DataFrame df = reader.readFromString(csv);

        assertEquals(2, df.nRows());
        assertEquals(3, df.nCols());
    }

    @Test
    /**
     * testReadWithCustomDelimiter方法。
     */
    public void testReadWithCustomDelimiter() throws IOException {
        String csv = "name;age;score\nAlice;25;95.5\nBob;30;88.0";
        CSVReader reader = CSVReader.builder()
                .hasHeader(true)
                .delimiter(';');
        DataFrame df = reader.readFromString(csv);

        assertEquals(2, df.nRows());
        assertEquals(3, df.nCols());
    }

    @Test
    /**
     * testReadWithSkipRows方法。
     */
    public void testReadWithSkipRows() throws IOException {
        String csv = "header line\nname,age,score\nAlice,25,95.5\nBob,30,88.0";
        CSVReader reader = CSVReader.builder()
                .hasHeader(true)
                .skipRows(1);
        DataFrame df = reader.readFromString(csv);

        assertEquals(2, df.nRows());
        assertEquals(3, df.nCols());
    }

    @Test
    /**
     * testReadWithMaxRows方法。
     */
    public void testReadWithMaxRows() throws IOException {
        String csv = "name,age,score\nAlice,25,95.5\nBob,30,88.0\nCharlie,22,92.3";
        CSVReader reader = CSVReader.builder()
                .hasHeader(true)
                .maxRows(2);
        DataFrame df = reader.readFromString(csv);

        assertEquals(2, df.nRows());
    }

    @Test
    /**
     * testReadWithEmptyLines方法。
     */
    public void testReadWithEmptyLines() throws IOException {
        String csv = "name,age,score\nAlice,25,95.5\n\nBob,30,88.0\n";
        CSVReader reader = CSVReader.builder()
                .hasHeader(true);
        DataFrame df = reader.readFromString(csv);

        assertEquals(2, df.nRows());
    }

    @Test
    /**
     * testReadWithQuotedFields方法。
     */
    public void testReadWithQuotedFields() throws IOException {
        String csv = "name,city,score\n\"Alice\",\"New York\",95.5\n\"Bob\",\"Los Angeles\",88.0";
        CSVReader reader = CSVReader.builder().hasHeader(true);
        DataFrame df = reader.readFromString(csv);

        assertEquals(2, df.nRows());
        assertEquals(3, df.nCols());
    }

    @Test
    /**
     * testReadWithEscapedQuotes方法。
     */
    public void testReadWithEscapedQuotes() throws IOException {
        String csv = "name,city\n\"Alice\",\"\"\"NYC\"\"\" \nBob,Chicago";
        CSVReader reader = CSVReader.builder().hasHeader(true);
        DataFrame df = reader.readFromString(csv);

        assertEquals(2, df.nRows());
    }

    @Test
    /**
     * testReadWithNaNValues方法。
     */
    public void testReadWithNaNValues() throws IOException {
        String csv = "name,age,score\nAlice,25,95.5\nBob,abc,88.0\nCharlie,22,";
        CSVReader reader = CSVReader.builder().hasHeader(true);
        DataFrame df = reader.readFromString(csv);

        assertEquals(3, df.nRows());
        assertTrue(Double.isNaN(df.get("age").get(1)));
        assertTrue(Double.isNaN(df.get("score").get(2)));
    }

    @Test
    public void testReadWithoutHeaderKeepsFirstDataRow() throws IOException {
        String csv = "100,200,300\n400,500,600";
        DataFrame df = CSVReader.builder().hasHeader(false).readFromString(csv);
        assertEquals(2, df.nRows());
        assertEquals(3, df.nCols());
        assertEquals(3, df.columns().size());
        // 列名为自动生成，按数值解析验证首行未被丢弃
        assertEquals(100.0, df.get("column_0").get(0));
        assertEquals(600.0, df.get("column_2").get(1));
    }

    @Test
    public void testMultilineQuotedAndEscapedFields() throws IOException {
        String csv = "name,age\n\"Alice\nSmith\",25\n\"Bob \"\"B\"\"\",30\n";
        DataFrame df = CSVReader.builder().hasHeader(true).readFromString(csv);
        assertEquals(2, df.nRows());
        assertEquals(25.0, df.get("age").get(0));
        assertEquals(30.0, df.get("age").get(1));
        // 引号内文本非数值按 NaN 存储
        assertTrue(Double.isNaN(df.get("name").get(0)));
    }

    @Test
    public void testEmptyFieldsAndQuotedNumbers() throws IOException {
        String csv = "a,b,c\n1,,\"3\"\n4,5,\n";
        DataFrame df = CSVReader.builder().hasHeader(true).readFromString(csv);
        assertEquals(2, df.nRows());
        assertEquals(1.0, df.get("a").get(0));
        assertTrue(Double.isNaN(df.get("b").get(0)));
        assertEquals(3.0, df.get("c").get(0));
        assertTrue(Double.isNaN(df.get("c").get(1)));
    }

    @Test
    public void testSkipEmptyLinesDisabledKeepsBlankRecord() throws IOException {
        String csv = "a,b\n1,2\n\n3,4\n";
        DataFrame withBlankSkipped = CSVReader.builder().hasHeader(true).readFromString(csv);
        assertEquals(2, withBlankSkipped.nRows());
        DataFrame withBlank = CSVReader.builder().hasHeader(true).skipEmptyLines(false).readFromString(csv);
        assertEquals(3, withBlank.nRows());
        assertTrue(Double.isNaN(withBlank.get("a").get(1)));
    }

    @Test
    /**
     * testBuilderFluentInterface方法。
     */
    public void testBuilderFluentInterface() {
        CSVReader reader = CSVReader.builder()
                .delimiter(';')
                .quoteChar('\'')
                .hasHeader(false)
                .encoding("UTF-8")
                .skipRows(2)
                .maxRows(100);

        assertNotNull(reader);
    }
}