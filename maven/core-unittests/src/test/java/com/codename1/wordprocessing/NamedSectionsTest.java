/*
 * Copyright (c) 2012, Codename One and/or its affiliates. All rights reserved.
 * DO NOT ALTER OR REMOVE COPYRIGHT NOTICES OR THIS FILE HEADER.
 * This code is free software; you can redistribute it and/or modify it
 * under the terms of the GNU General Public License version 2 only, as
 * published by the Free Software Foundation.  Codename One designates this
 * particular file as subject to the "Classpath" exception as provided
 * by Oracle in the LICENSE file that accompanied this code.
 *
 * This code is distributed in the hope that it will be useful, but WITHOUT
 * ANY WARRANTY; without even the implied warranty of MERCHANTABILITY or
 * FITNESS FOR A PARTICULAR PURPOSE.  See the GNU General Public License
 * version 2 for more details (a copy is included in the LICENSE file that
 * accompanied this code).
 *
 * You should have received a copy of the GNU General Public License version
 * 2 along with this work; if not, write to the Free Software Foundation,
 * Inc., 51 Franklin St, Fifth Floor, Boston, MA 02110-1301 USA.
 *
 * Please contact Codename One through http://www.codenameone.com/ if you
 * need additional information or have any questions.
 */
package com.codename1.wordprocessing;

import com.codename1.junit.UITestBase;
import org.junit.jupiter.api.Test;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/// Named sections: a name, protection with its password hash, and hiding, read and written
/// as OpenDocument's text:section carries them and as Word's w:formProt; a protected section
/// refuses edits and a hidden one is not laid out.
class NamedSectionsTest extends UITestBase {
    private static Document doc(SectionBreak br) {
        List<Block> b = new ArrayList<Block>();
        b.add(new Paragraph("a", RichText.of("Before")));
        b.add(br);
        b.add(new Paragraph("b", RichText.of("Inside")));
        b.add(new SectionBreak("s2", PageSpec.A4, false));
        b.add(new Paragraph("c", RichText.of("After")));
        return new Document(b, PageSpec.A4, "Sections", 10);
    }

    private static SectionBreak first(Document d) {
        for (Block b : d.blocks) {
            if (b instanceof SectionBreak) {
                return (SectionBreak) b;
            }
        }
        return null;
    }

    private static byte[] save(Document d, Document.Format f) throws IOException {
        ByteArrayOutputStream o = new ByteArrayOutputStream();
        d.write(o, f);
        return o.toByteArray();
    }

    @Test
    void odtWritesAndReadsTheSectionsOwnName() throws IOException {
        SectionBreak br = new SectionBreak("s1", PageSpec.A4, false).withSection("Terms", true,
                false, "a2V5", "http://www.w3.org/2000/09/xmldsig#sha256");
        byte[] b = save(doc(br), Document.Format.ODT);
        String xml = TableOfContentsTest.part(b, "content.xml");
        assertTrue(xml.indexOf("text:name=\"Terms\" text:protected=\"true\" text:protection-key=\"a2V5\"") >= 0, xml);
        assertTrue(xml.indexOf("text:name=\"Sect1\"") < 0, xml);
        SectionBreak r = first(Document.read(new ByteArrayInputStream(b), Document.Format.ODT));
        assertEquals("Terms", r.getName());
        assertTrue(r.isProtected());
        assertFalse(r.isHidden());
        assertEquals("a2V5", r.getProtectionKey());
        assertEquals("http://www.w3.org/2000/09/xmldsig#sha256", r.getProtectionAlgorithm());
    }

    @Test
    void odtHiddenSectionRoundTripsAndIsNotLaidOut() throws IOException {
        SectionBreak br = new SectionBreak("s1", PageSpec.A4, false).withSection("Secret", false,
                true, null, null);
        Document d = doc(br);
        byte[] b = save(d, Document.Format.ODT);
        assertTrue(TableOfContentsTest.part(b, "content.xml").indexOf("text:display=\"none\"") >= 0);
        assertTrue(first(Document.read(new ByteArrayInputStream(b), Document.Format.ODT)).isHidden());
        DocumentLayout l = new DocumentLayout(d, DocumentLayoutTest.FIXED);
        boolean inside = false;
        boolean after = false;
        for (int p = 0; p < l.getPageCount(); p++) {
            for (LayoutItem it : l.getPage(p).getItems()) {
                inside |= "b".equals(it.paragraphId);
                after |= "c".equals(it.paragraphId);
            }
        }
        assertFalse(inside, "the hidden section is not laid out");
        assertTrue(after);
    }

    @Test
    void docxFirstSectionFormProtReadsOnThePage() throws IOException {
        String xml = "<w:document xmlns:w=\"w\"><w:body>"
                + "<w:p><w:pPr><w:sectPr><w:formProt/><w:type w:val=\"continuous\"/></w:sectPr></w:pPr>"
                + "<w:r><w:t>First</w:t></w:r></w:p><w:p><w:r><w:t>Second</w:t></w:r></w:p>"
                + "<w:sectPr><w:formProt w:val=\"false\"/></w:sectPr></w:body></w:document>";
        Document d = DocxFormatTest.read(DocxFormatTest.zip(new String[] {"word/document.xml"}, new String[] {xml}));
        assertTrue(d.page.isFormProtected(), "the first section has no break: its protection is the page's");
        assertFalse(first(d).isProtected(), "w:val=false turns the last section's off");
        assertFalse(PageSpec.A4.isFormProtected());
    }

    @Test
    void docxProtectionIsFormProt() throws IOException {
        SectionBreak br = new SectionBreak("s1", PageSpec.A4, false).withSection("Gone", true,
                false, null, null);
        byte[] b = save(doc(br), Document.Format.DOCX);
        String xml = TableOfContentsTest.part(b, "word/document.xml");
        assertEquals(1, count(xml, "<w:formProt/>"), xml);
        SectionBreak r = first(Document.read(new ByteArrayInputStream(b), Document.Format.DOCX));
        assertTrue(r.isProtected());
        assertNull(r.getName(), "Word has no section names");
    }

    @Test
    void protectedSectionRefusesEdits() {
        SectionBreak br = new SectionBreak("s1", PageSpec.A4, false).withSection(null, true,
                false, null, null);
        DocumentModel m = new DocumentModel(doc(br));
        assertTrue(m.isProtected("b"));
        assertFalse(m.isProtected("a"));
        m.insertText(new TextPosition("b", 0), "X", null);
        m.delete(new TextPosition("b", 0), new TextPosition("b", 3));
        assertEquals("Inside", m.findParagraph("b").text.toString());
        m.insertText(new TextPosition("c", 0), "X", null);
        assertEquals("XAfter", m.findParagraph("c").text.toString());
    }

    private static int count(String s, String what) {
        int n = 0;
        for (int i = s.indexOf(what); i >= 0; i = s.indexOf(what, i + 1)) {
            n++;
        }
        return n;
    }
}
