package com.zifang.util.xml.binding;

import com.zifang.util.xml.model.*;

import java.io.StringReader;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import javax.xml.parsers.SAXParser;
import javax.xml.parsers.SAXParserFactory;

import org.xml.sax.Attributes;
import org.xml.sax.InputSource;
import org.xml.sax.SAXNotRecognizedException;
import org.xml.sax.SAXNotSupportedException;
import org.xml.sax.XMLReader;
import org.xml.sax.ext.LexicalHandler;
import org.xml.sax.helpers.DefaultHandler;

/**
 * 使用 JDK 内置 SAX 解析器直接构建 XDocument，绕过 G4 词法分析。
 * <p>
 * 用于 {@link XmlBinding#fromXml} 的快速路径，比 G4 路径快 ~25x（大 XML 场景）。
 * 生成的 XDocument 与 {@link com.zifang.util.xml.XmlUtil#parse} 产出完全兼容，
 * 可直接传给 {@link XmlBinder#unmarshal} 做 Bean 填充。
 * <p>
 * 支持 XML 声明、处理指令（PI）、CDATA（产出 {@link XCData} 文本节点）与注释；
 * 根元素前后的注释/PI 进入 {@link XDocument#getPrependNodes()}，元素内的进入元素子节点，
 * 不参与文本内容拼接。
 *
 * @author zifang
 */
final class SaxXDocumentBuilder {

    private static final Pattern DECL_VERSION =
            Pattern.compile("version\\s*=\\s*[\"']([^\"']+)[\"']");
    private static final Pattern DECL_ENCODING =
            Pattern.compile("encoding\\s*=\\s*[\"']([^\"']+)[\"']");
    private static final Pattern DECL_STANDALONE =
            Pattern.compile("standalone\\s*=\\s*[\"']([^\"']+)[\"']");

    private SaxXDocumentBuilder() {
    }

    /**
     * 将 XML 字符串解析为 XDocument。
     *
     * @param xml XML 字符串
     * @return XDocument
     * @throws XmlBindingException 解析失败
     */
    static XDocument parse(String xml) {
        try {
            SAXParserFactory factory = SAXParserFactory.newInstance();
            factory.setNamespaceAware(false);
            // 禁用外部实体（安全）
            factory.setFeature("http://apache.org/xml/features/disallow-doctype-decl", true);
            factory.setFeature("http://xml.org/sax/features/external-general-entities", false);
            factory.setFeature("http://xml.org/sax/features/external-parameter-entities", false);
            SAXParser parser = factory.newSAXParser();

            XDocument doc = new XDocument();
            XDeclaration declaration = parseDeclaration(xml);
            if (declaration != null) {
                doc.setDeclaration(declaration);
            }
            Handler handler = new Handler(doc);
            XMLReader reader = parser.getXMLReader();
            reader.setContentHandler(handler);
            reader.setErrorHandler(handler);
            reader.setEntityResolver(handler);
            try {
                reader.setProperty("http://xml.org/sax/properties/lexical-handler", handler);
            } catch (SAXNotRecognizedException | SAXNotSupportedException ignored) {
                // 某些 SAX 实现不支持 LexicalHandler；CDATA 文本仍会经 characters 送达
            }
            reader.parse(new InputSource(new StringReader(xml)));
            return doc;
        } catch (XmlBindingException e) {
            throw e;
        } catch (Exception e) {
            throw new XmlBindingException("SAX 解析失败: " + e.getMessage(), e);
        }
    }

    /** 从 XML 前缀解析声明（SAX 不把 XML 声明作为 PI 事件上报）。 */
    private static XDeclaration parseDeclaration(String xml) {
        if (xml == null) {
            return null;
        }
        String head = xml;
        if (!head.isEmpty() && head.charAt(0) == '\uFEFF') {
            head = head.substring(1);
        }
        head = head.stripLeading();
        if (!head.startsWith("<?xml") || head.length() <= 5
                || !Character.isWhitespace(head.charAt(5))) {
            return null;
        }
        int end = head.indexOf("?>");
        if (end < 0) {
            return null;
        }
        String raw = head.substring(0, end + 2);
        XDeclaration decl = new XDeclaration();
        Matcher m = DECL_VERSION.matcher(raw);
        if (m.find()) {
            decl.setVersion(m.group(1));
        }
        m = DECL_ENCODING.matcher(raw);
        if (m.find()) {
            decl.setEncoding(m.group(1));
        }
        m = DECL_STANDALONE.matcher(raw);
        if (m.find()) {
            decl.setStandalone(m.group(1));
        }
        return decl;
    }

    /**
     * SAX 事件处理器：将 SAX 事件流转换为 XDocument 树。
     * <p>
     * 使用栈式设计，每个 XML 元素层级对应栈中的一个 XElement。
     */
    private static class Handler extends DefaultHandler implements LexicalHandler {
        private final XDocument doc;
        private final Deque<XElement> elementStack = new ArrayDeque<>();
        private final StringBuilder textBuffer = new StringBuilder();
        private final StringBuilder cdataBuffer = new StringBuilder();
        private boolean inCdata;

        Handler(XDocument doc) {
            this.doc = doc;
        }

        @Override
        public void startElement(String uri, String localName, String qName, Attributes attrs) {
            flushText();
            XElement element = new XElement(qName);
            // 复制属性
            for (int i = 0; i < attrs.getLength(); i++) {
                element.setAttribute(attrs.getQName(i), attrs.getValue(i));
            }
            if (elementStack.isEmpty()) {
                doc.setRoot(element);
            } else {
                elementStack.peek().addChild(element);
            }
            elementStack.push(element);
        }

        @Override
        public void endElement(String uri, String localName, String qName) {
            flushText();
            if (!elementStack.isEmpty()) {
                elementStack.pop();
            }
        }

        @Override
        public void characters(char[] ch, int start, int length) {
            if (inCdata) {
                cdataBuffer.append(ch, start, length);
            } else {
                textBuffer.append(ch, start, length);
            }
        }

        @Override
        public void processingInstruction(String target, String data) {
            XProcessingInstruction pi = new XProcessingInstruction(target,
                    data == null ? "" : data.trim());
            if (elementStack.isEmpty()) {
                doc.addPrependNode(pi);
            } else {
                flushText();
                elementStack.peek().addChild(pi);
            }
        }

        @Override
        public void comment(char[] ch, int start, int length) {
            XComment comment = new XComment(new String(ch, start, length));
            if (elementStack.isEmpty()) {
                doc.addPrependNode(comment);
            } else {
                flushText();
                elementStack.peek().addChild(comment);
            }
        }

        @Override
        public void startCDATA() {
            flushText();
            inCdata = true;
            cdataBuffer.setLength(0);
        }

        @Override
        public void endCDATA() {
            inCdata = false;
            if (!elementStack.isEmpty()) {
                elementStack.peek().addChild(new XCData(cdataBuffer.toString()));
            }
            cdataBuffer.setLength(0);
        }

        @Override
        public void startDTD(String name, String publicId, String systemId) {
            // DTD 被禁用，不会到达
        }

        @Override
        public void endDTD() {
        }

        @Override
        public void startEntity(String name) {
        }

        @Override
        public void endEntity(String name) {
        }

        @Override
        public void endDocument() {
            flushText();
        }

        private void flushText() {
            if (textBuffer.length() == 0) return;
            String text = textBuffer.toString();
            textBuffer.setLength(0);
            if (!elementStack.isEmpty()) {
                // 保留空白文本（与 G4 preserveWhitespace 行为一致）
                elementStack.peek().addChild(new XText(text));
            }
        }
    }
}
