package com.zifang.util.doc.txt;

import com.zifang.util.doc.DocBlock;
import com.zifang.util.doc.DocDocument;
import com.zifang.util.doc.DocFormat;
import com.zifang.util.doc.DocFormatDetector;
import com.zifang.util.doc.DocReader;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.charset.Charset;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.CharsetDecoder;
import java.nio.charset.CodingErrorAction;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

/** 纯文本读取器：按空行分段，单换行视为软换行保留，charset 自动判别（UTF-8 严格解码失败回退 GBK）。 */
public class TxtDocReader implements DocReader {

    @Override
    public DocFormat format() {
        return DocFormat.TXT;
    }

    private static final Charset GBK = Charset.forName("GBK");

    @Override
    public boolean supports(byte[] data) {
        if (data == null || data.length == 0) {
            return false;
        }
        if (DocFormatDetector.isPdf(data) || DocFormatDetector.isOle2(data)
                || DocFormatDetector.isZip(data) || DocFormatDetector.isRtf(data)
                || DocFormatDetector.isHtml(data)) {
            return false;
        }
        return detectCharset(data) != null;
    }

    @Override
    public DocDocument read(byte[] data) throws IOException {
        String text = decode(data == null ? new byte[0] : data);
        DocDocument doc = new DocDocument();
        for (String para : splitParagraphs(text)) {
            doc.add(new DocBlock.Paragraph(para));
        }
        return doc;
    }

    /**
     * 编码判别：优先 BOM（UTF-8 / UTF-16LE / UTF-16BE），无 BOM 时先排除二进制，
     * 再按 UTF-8 严格解码，失败才回退 GBK。
     */
    private Charset detectCharset(byte[] data) {
        if (startsWith(data, 0xEF, 0xBB, 0xBF)) {
            return StandardCharsets.UTF_8;
        }
        if (startsWith(data, 0xFF, 0xFE)) {
            return StandardCharsets.UTF_16LE;
        }
        if (startsWith(data, 0xFE, 0xFF)) {
            return StandardCharsets.UTF_16BE;
        }
        // 含 NUL 或控制字符的二进制 / 无 BOM UTF-16 不应被当作 GBK 文本
        if (!looksLikeText(data)) {
            return null;
        }
        if (strictDecode(data, StandardCharsets.UTF_8)) {
            return StandardCharsets.UTF_8;
        }
        if (strictDecode(data, GBK)) {
            return GBK;
        }
        return null;
    }

    private boolean looksLikeText(byte[] data) {
        for (byte b : data) {
            int v = b & 0xFF;
            if (v == 0) {
                return false;
            }
            if (v < 0x09 || (v > 0x0D && v < 0x20) || v == 0x7F) {
                return false;
            }
        }
        return true;
    }

    private boolean startsWith(byte[] data, int... prefix) {
        if (data.length < prefix.length) {
            return false;
        }
        for (int i = 0; i < prefix.length; i++) {
            if ((data[i] & 0xFF) != prefix[i]) {
                return false;
            }
        }
        return true;
    }

    /** 按 BOM / UTF-8 / GBK 解码，并剥离 UTF-8 BOM。 */
    private String decode(byte[] data) {
        int offset = 0;
        Charset charset;
        if (startsWith(data, 0xEF, 0xBB, 0xBF)) {
            offset = 3;
            charset = StandardCharsets.UTF_8;
        } else if (startsWith(data, 0xFF, 0xFE)) {
            offset = 2;
            charset = StandardCharsets.UTF_16LE;
        } else if (startsWith(data, 0xFE, 0xFF)) {
            offset = 2;
            charset = StandardCharsets.UTF_16BE;
        } else {
            charset = detectCharset(data);
            if (charset == null) {
                charset = StandardCharsets.UTF_8;
            }
        }
        CharsetDecoder decoder = charset.newDecoder()
                .onMalformedInput(CodingErrorAction.REPLACE)
                .onUnmappableCharacter(CodingErrorAction.REPLACE);
        String text;
        try {
            text = decoder.decode(ByteBuffer.wrap(data, offset, data.length - offset)).toString();
        } catch (CharacterCodingException e) {
            text = new String(data, offset, data.length - offset, charset);
        }
        if (!text.isEmpty() && text.charAt(0) == '\uFEFF') {
            return text.substring(1);
        }
        return text;
    }

    /** 按空行（连续换行且中间行只有空白）切分段落；段内单换行视为软换行保留。 */
    private List<String> splitParagraphs(String text) {
        List<String> paragraphs = new ArrayList<>();
        for (String para : text.replace("\r\n", "\n").replace('\r', '\n')
                .split("\n[ \\t]*\\n+")) {
            if (!para.isBlank()) {
                paragraphs.add(para.strip());
            }
        }
        return paragraphs;
    }

    private boolean strictDecode(byte[] data, java.nio.charset.Charset charset) {
        try {
            CharsetDecoder decoder = charset.newDecoder()
                    .onMalformedInput(CodingErrorAction.REPORT)
                    .onUnmappableCharacter(CodingErrorAction.REPORT);
            decoder.decode(ByteBuffer.wrap(data));
            return true;
        } catch (CharacterCodingException e) {
            return false;
        }
    }
}
