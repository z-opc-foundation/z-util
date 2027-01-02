package com.zifang.util.math.io;

import com.zifang.util.math.dataframe.DataFrame;

import java.io.*;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * CSV 读取器 - 支持从 CSV 文件读取数据
 * <p>
 * 支持带引号字段、字段内转义引号（{@code ""}）、引号内跨行内容、空字段（NaN）、
 * 无表头模式（保留首行数据）以及自定义分隔符/引号字符。
 */
public class CSVReader {

    private char delimiter = ',';
    private char quoteChar = '"';
    private boolean hasHeader = true;
    private boolean skipEmptyLines = true;
    private String encoding = "UTF-8";
    private int skipRows = 0;
    private int maxRows = -1; // -1 表示不限制

    public CSVReader() {
    }

    public static CSVReader builder() {
        return new CSVReader();
    }

    public CSVReader delimiter(char delimiter) {
        this.delimiter = delimiter;
        return this;
    }

    public CSVReader quoteChar(char quoteChar) {
        this.quoteChar = quoteChar;
        return this;
    }

    public CSVReader hasHeader(boolean hasHeader) {
        this.hasHeader = hasHeader;
        return this;
    }

    public CSVReader skipEmptyLines(boolean skipEmptyLines) {
        this.skipEmptyLines = skipEmptyLines;
        return this;
    }

    public CSVReader encoding(String encoding) {
        this.encoding = encoding;
        return this;
    }

    public CSVReader skipRows(int skipRows) {
        this.skipRows = skipRows;
        return this;
    }

    public CSVReader maxRows(int maxRows) {
        this.maxRows = maxRows;
        return this;
    }

    public DataFrame read(String filePath) throws IOException {
        return read(new File(filePath));
    }

    public DataFrame read(File file) throws IOException {
        try (BufferedReader reader = new BufferedReader(
                new InputStreamReader(new FileInputStream(file), encoding))) {
            return read(reader);
        }
    }

    public DataFrame read(InputStream inputStream) throws IOException {
        try (BufferedReader reader = new BufferedReader(
                new InputStreamReader(inputStream, encoding))) {
            return read(reader);
        }
    }

    public DataFrame readFromString(String csvContent) throws IOException {
        if (csvContent == null) {
            throw new IllegalArgumentException("csvContent 不能为空");
        }
        try (BufferedReader reader = new BufferedReader(new StringReader(csvContent))) {
            return read(reader);
        }
    }

    private DataFrame read(BufferedReader bufferedReader) throws IOException {
        PushbackReader reader = new PushbackReader(bufferedReader, 1);
        int skipped = 0;
        while (skipped < skipRows) {
            List<String> skippedRecord = readRecord(reader);
            if (skippedRecord == null) {
                return new DataFrame();
            }
            skipped++;
        }

        List<String> headers = null;
        if (hasHeader) {
            List<String> headerRecord = nextNonEmptyRecord(reader);
            if (headerRecord == null) {
                return new DataFrame();
            }
            headers = new ArrayList<>(headerRecord);
        }

        List<String> pendingFirstRow = null;
        if (headers == null) {
            List<String> firstDataRecord = nextNonEmptyRecord(reader);
            if (firstDataRecord == null) {
                return new DataFrame();
            }
            pendingFirstRow = firstDataRecord;
            headers = new ArrayList<>();
            for (int i = 0; i < firstDataRecord.size(); i++) {
                headers.add("column_" + i);
            }
        }
        if (headers.isEmpty()) {
            return new DataFrame();
        }

        Map<String, List<Double>> dataMap = new LinkedHashMap<>();
        for (String header : headers) {
            dataMap.put(header, new ArrayList<>());
        }
        List<String> rowLabels = new ArrayList<>();
        int rowCount = 0;

        if (pendingFirstRow != null) {
            appendRow(pendingFirstRow, headers, dataMap, rowLabels, rowCount++);
        }

        while (maxRows <= 0 || rowCount < maxRows) {
            List<String> record = readRecord(reader);
            if (record == null) {
                break;
            }
            if (skipEmptyLines && isEmptyRecord(record)) {
                continue;
            }
            appendRow(record, headers, dataMap, rowLabels, rowCount++);
        }

        Map<String, double[]> finalData = new LinkedHashMap<>();
        for (String header : headers) {
            List<Double> list = dataMap.get(header);
            double[] arr = new double[list.size()];
            for (int i = 0; i < list.size(); i++) {
                arr[i] = list.get(i);
            }
            finalData.put(header, arr);
        }
        return new DataFrame(finalData, rowLabels.toArray(new String[0]));
    }

    private List<String> nextNonEmptyRecord(PushbackReader reader) throws IOException {
        while (true) {
            List<String> record = readRecord(reader);
            if (record == null) {
                return null;
            }
            if (skipEmptyLines && isEmptyRecord(record)) {
                continue;
            }
            return record;
        }
    }

    private static boolean isEmptyRecord(List<String> record) {
        return record.size() == 1 && record.get(0).trim().isEmpty();
    }

    private void appendRow(List<String> record, List<String> headers,
                           Map<String, List<Double>> dataMap, List<String> rowLabels, int rowCount) {
        for (int i = 0; i < headers.size(); i++) {
            double val = Double.NaN;
            if (i < record.size()) {
                String raw = record.get(i);
                if (raw != null) {
                    String trimmed = raw.trim();
                    if (!trimmed.isEmpty()) {
                        try {
                            val = Double.parseDouble(trimmed);
                        } catch (NumberFormatException e) {
                            val = Double.NaN;
                        }
                    }
                }
            }
            dataMap.get(headers.get(i)).add(val);
        }
        rowLabels.add("row_" + rowCount);
    }

    /**
     * 读取一条逻辑 CSV 记录（处理引号内换行、转义引号、CRLF/LF/CR）。
     *
     * @return null 表示流结束且没有更多记录
     */
    private List<String> readRecord(PushbackReader reader) throws IOException {
        List<String> fields = new ArrayList<>();
        StringBuilder currentField = new StringBuilder();
        boolean inQuotes = false;
        boolean any = false;

        while (true) {
            int raw = reader.read();
            if (raw == -1) {
                if (!any && fields.isEmpty() && currentField.length() == 0) {
                    return null;
                }
                fields.add(currentField.toString().trim());
                return fields;
            }
            any = true;
            char c = (char) raw;
            if (inQuotes) {
                if (c == quoteChar) {
                    int next = reader.read();
                    if (next == quoteChar) {
                        currentField.append(quoteChar);
                    } else {
                        inQuotes = false;
                        if (next != -1) {
                            reader.unread(next);
                        }
                    }
                } else {
                    currentField.append(c);
                }
            } else {
                if (c == quoteChar) {
                    inQuotes = true;
                } else if (c == delimiter) {
                    fields.add(currentField.toString().trim());
                    currentField.setLength(0);
                } else if (c == '\n') {
                    fields.add(currentField.toString().trim());
                    return fields;
                } else if (c == '\r') {
                    int next = reader.read();
                    if (next != -1 && next != '\n') {
                        reader.unread(next);
                    }
                    fields.add(currentField.toString().trim());
                    return fields;
                } else {
                    currentField.append(c);
                }
            }
        }
    }
}
