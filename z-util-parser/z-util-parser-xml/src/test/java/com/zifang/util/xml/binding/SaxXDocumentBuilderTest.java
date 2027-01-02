package com.zifang.util.xml.binding;

import com.zifang.util.xml.model.XCData;
import com.zifang.util.xml.model.XComment;
import com.zifang.util.xml.model.XDeclaration;
import com.zifang.util.xml.model.XDocument;
import com.zifang.util.xml.model.XElement;
import com.zifang.util.xml.model.XNode;
import com.zifang.util.xml.model.XProcessingInstruction;
import com.zifang.util.xml.model.XText;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class SaxXDocumentBuilderTest {

    @Test
    void handlesDeclarationProcessingInstructionsCommentsAndCDATA() {
        String xml = "<?xml version=\"1.0\" encoding=\"UTF-8\" standalone=\"yes\"?>\n"
                + "<!-- top-comment --><?before data-before?>"
                + "<root attr=\"v\">a<!--mid-comment-->b"
                + "<![CDATA[<raw & >]]>c<?inside pi-data?><child>x</child></root>"
                + "<!--after-comment--><?after end-data?>";
        XDocument doc = SaxXDocumentBuilder.parse(xml);

        XDeclaration decl = doc.getDeclaration();
        assertNotNull(decl);
        assertEquals("1.0", decl.getVersion());
        assertEquals("UTF-8", decl.getEncoding());
        assertEquals("yes", decl.getStandalone());

        List<XNode> prepend = doc.getPrependNodes();
        assertEquals(4, prepend.size(), "根前后注释/PI 应保留在 prependNodes: " + prepend);
        assertEquals(" top-comment ", ((XComment) prepend.get(0)).getContent());
        XProcessingInstruction before = (XProcessingInstruction) prepend.get(1);
        assertEquals("before", before.getTarget());
        assertEquals("data-before", before.getData());
        assertEquals("after-comment", ((XComment) prepend.get(2)).getContent());
        XProcessingInstruction after = (XProcessingInstruction) prepend.get(3);
        assertEquals("after", after.getTarget());
        assertEquals("end-data", after.getData());

        XElement root = doc.getRoot();
        assertEquals("root", root.getName());
        assertEquals("v", root.getAttribute("attr"));
        assertEquals(1, root.getCDataNodes().size());
        assertEquals("<raw & >", root.getCDataNodes().get(0).getData());

        List<String> kinds = new ArrayList<>();
        for (XNode child : root.getChildren()) {
            kinds.add(child.getClass().getSimpleName());
        }
        assertTrue(kinds.contains("XComment"), kinds.toString());
        assertTrue(kinds.contains("XCData"), kinds.toString());
        assertTrue(kinds.contains("XProcessingInstruction"), kinds.toString());
        assertTrue(kinds.contains("XElement"), kinds.toString());

        // CDATA 必须作为文本可读，注释/PI 内容不应污染文本
        assertEquals("ab<raw & >cx", root.getText());
        assertFalse(root.getText().contains("mid-comment"));
        assertFalse(root.getText().contains("pi-data"));
        XElement child = root.getChildElement("child");
        assertNotNull(child);
        assertEquals("x", child.getText());
    }

    @Test
    void cdataOnlyElementAndBindingReadsCdataText() {
        XDocument doc = SaxXDocumentBuilder.parse(
                "<root><![CDATA[line1 <x> & line2]]></root>");
        XElement root = doc.getRoot();
        assertEquals(1, root.getCDataNodes().size());
        XCData cdata = root.getCDataNodes().get(0);
        assertEquals("line1 <x> & line2", cdata.getData());
        assertEquals("line1 <x> & line2", root.getText());

        String beanXml = "<?xml version=\"1.0\"?><!-- header -->"
                + "<Person attr=\"ignored\"><NAME>Ali<![CDATA[ce]]></NAME>"
                + "<AGE>30</AGE><EMAIL>alice@example.com</EMAIL></Person>";
        XmlBindingTest.Person person = XmlBinding.fromXml(beanXml, XmlBindingTest.Person.class);
        assertEquals("Alice", person.getName());
        assertEquals(30, person.getAge());
        assertEquals("alice@example.com", person.getEmail());
    }

    @Test
    void textNodesStillPreserveWhitespaceAndIgnoreComments() {
        XDocument doc = SaxXDocumentBuilder.parse(
                "<root>  a<!-- ignore --> b <child> y </child> c</root>");
        XElement root = doc.getRoot();
        assertEquals("  a b  y  c", root.getText());
        boolean hasText = root.getChildren().stream().anyMatch(n -> n instanceof XText);
        assertTrue(hasText);
    }
}
