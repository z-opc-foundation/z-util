package com.zifang.util.xml.parser;

import com.zifang.util.xml.XmlUtil;
import com.zifang.util.xml.model.XDocument;
import com.zifang.util.xml.model.XElement;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;

/**
 * DebugTest类。
 */
public class DebugTest {
    @Test
    /**
     * testDebug方法。
     */
    public void testDebug() throws Exception {
        String xml = "<root id=\"123\" name=\"test\"/>";
        System.out.println("Input: " + xml);
        XDocument doc = XmlUtil.parse(xml);
        assertNotNull(doc);
        XElement root = doc.getRoot();
        assertNotNull(root);
        assertEquals("root", root.getName());
        assertEquals("123", root.getAttribute("id"));
        assertEquals("test", root.getAttribute("name"));
        assertEquals(2, root.getAttributes().size());
        System.out.println("Root: " + root.getName());
        System.out.println("Attrs: " + root.getAttributes());
    }
}
