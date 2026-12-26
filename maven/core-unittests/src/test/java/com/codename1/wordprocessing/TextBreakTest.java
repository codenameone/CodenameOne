/*
 * Copyright (c) 2026, Codename One and/or its affiliates. All rights reserved.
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
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

/// Page and column breaks inside a paragraph's text.
class TextBreakTest extends UITestBase {
    private static final String NS =
            "xmlns:w=\"http://schemas.openxmlformats.org/wordprocessingml/2006/main\"";

    static Document body(String paragraphs) throws IOException {
        String xml = "<w:document " + NS + "><w:body>" + paragraphs + "</w:body></w:document>";
        return DocxFormatTest.read(DocxFormatTest.zip(new String[] {"word/document.xml"},
                new String[] {xml}));
    }

    static String documentXml(Document d) throws IOException {
        ZipInputStream in = new ZipInputStream(new ByteArrayInputStream(DocxFormatTest.docx(d)));
        ZipEntry e;
        while ((e = in.getNextEntry()) != null) {
            if ("word/document.xml".equals(e.getName())) {
                ByteArrayOutputStream out = new ByteArrayOutputStream();
                byte[] buf = new byte[4096];
                int n;
                while ((n = in.read(buf)) > 0) {
                    out.write(buf, 0, n);
                }
                return new String(out.toByteArray(), "UTF-8");
            }
        }
        return "";
    }

    static int count(String s, String what) {
        int n = 0;
        for (int i = s.indexOf(what); i >= 0; i = s.indexOf(what, i + 1)) {
            n++;
        }
        return n;
    }

    @Test
    void aPageBreakInTheTextStaysAPageBreak() throws IOException {
        Document d = body("<w:p><w:r><w:t>one</w:t><w:br w:type=\"page\"/><w:t>two</w:t></w:r>"
                + "<w:r><w:t>x</w:t><w:br w:type=\"column\"/><w:t>y</w:t><w:br/></w:r></w:p>");
        Paragraph p = (Paragraph) d.get(0);
        assertSame(TextBreak.PAGE_BREAK, p.text.objectAt(3));
        assertSame(TextBreak.COLUMN_BREAK, p.text.objectAt(8));
        assertFalse(p.pageBreak);
        String xml = documentXml(d);
        assertEquals(1, count(xml, "<w:br w:type=\"page\"/>"));
        assertEquals(1, count(xml, "<w:br w:type=\"column\"/>"));
        assertEquals(1, count(xml, "<w:br/>"));
        Paragraph back = (Paragraph) DocxFormatTest.roundTrip(d).get(0);
        assertSame(TextBreak.PAGE_BREAK, back.text.objectAt(3));
        assertEquals(p.text.plainText(), back.text.plainText());
    }

    @Test
    void aBreakAtTheStartIsNotAPageBreakBefore() throws IOException {
        Document d = body("<w:p><w:r><w:br w:type=\"page\"/></w:r></w:p>"
                + "<w:p><w:pPr><w:pageBreakBefore/></w:pPr><w:r><w:t>b</w:t></w:r></w:p>");
        Paragraph empty = (Paragraph) d.get(0);
        assertFalse(empty.pageBreak);
        assertSame(TextBreak.PAGE_BREAK, empty.text.objectAt(0));
        assertTrue(((Paragraph) d.get(1)).pageBreak);
        String xml = documentXml(d);
        assertEquals(1, count(xml, "<w:br w:type=\"page\"/>"));
        assertEquals(1, count(xml, "<w:pageBreakBefore/>"));
    }

    @Test
    void aCenteredPictureParagraphStaysCentered() throws IOException {
        Picture pic = new Picture("i1", DocumentInlineTest.PNG, "image/png", 30, 20, "alt");
        Paragraph p = new Paragraph("p", null, Paragraph.CENTER, Paragraph.NO_LIST, 0, 0, 0, 0,
                0, 1, false, false, RichText.of(pic, TextStyle.DEFAULT));
        Document back = DocxFormatTest.roundTrip(new Document(DocxFormatTest.list(p),
                DocumentLayoutTest.SMALL, null, 1000));
        // a picture block would drop the alignment
        assertTrue(back.get(0) instanceof Paragraph);
        assertEquals(Paragraph.CENTER, ((Paragraph) back.get(0)).align);
    }

    @Test
    void theNativeFormatKeepsTheBreak() throws IOException {
        RichText t = new RichText.Builder().append("a", TextStyle.DEFAULT)
                .append(TextBreak.COLUMN_BREAK, TextStyle.DEFAULT.withBold(true))
                .append("b", TextStyle.DEFAULT).build();
        Document d = new Document(DocxFormatTest.list(new Paragraph("p", t)),
                DocumentLayoutTest.SMALL, null, 1000);
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        d.write(out, Document.Format.NATIVE);
        Document back = Document.read(new ByteArrayInputStream(out.toByteArray()),
                Document.Format.NATIVE);
        RichText r = ((Paragraph) back.get(0)).text;
        assertSame(TextBreak.COLUMN_BREAK, r.objectAt(1));
        assertTrue(r.styleAt(1).bold);
        assertEquals("b", r.plainText().substring(2));
    }

    @Test
    void anOdtRoundTripSplitsTheParagraphAtTheBreak() throws IOException {
        RichText t = new RichText.Builder().append("aa", TextStyle.DEFAULT)
                .append(TextBreak.PAGE_BREAK, TextStyle.DEFAULT).append("bb", TextStyle.DEFAULT)
                .append(TextBreak.COLUMN_BREAK, TextStyle.DEFAULT).append("cc", TextStyle.DEFAULT)
                .build();
        Paragraph p = new Paragraph("p", null, Paragraph.CENTER, Paragraph.NO_LIST, 0, 0, 0, 0,
                0, 1, false, false, t);
        Document d = new Document(DocxFormatTest.list(p), DocumentLayoutTest.SMALL, null, 1000);
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        d.write(out, Document.Format.ODT);
        Document back = Document.read(new ByteArrayInputStream(out.toByteArray()),
                Document.Format.ODT);
        assertEquals(3, back.size());
        Paragraph a = (Paragraph) back.get(0);
        Paragraph b = (Paragraph) back.get(1);
        Paragraph c = (Paragraph) back.get(2);
        assertEquals("aa", a.text.plainText());
        assertFalse(a.pageBreak);
        assertEquals("bb", b.text.plainText());
        assertTrue(b.pageBreak);
        assertEquals(Paragraph.CENTER, b.align);
        assertEquals("cc", c.text.plainText());
        assertTrue(c.columnBreak);
        assertFalse(c.pageBreak);
    }

    @Test
    void theTextAfterAPageBreakStartsTheNextPage() {
        RichText t = new RichText.Builder().append("aa", TextStyle.DEFAULT)
                .append(TextBreak.PAGE_BREAK, TextStyle.DEFAULT).append("bb", TextStyle.DEFAULT)
                .build();
        DocumentLayout l = DocumentLayoutTest.layout(new Paragraph("p", t));
        assertEquals(2, l.getPageCount());
        assertEquals("aa", DocumentLayoutTest.pageText(l.getPage(0)));
        assertEquals("bb", DocumentLayoutTest.pageText(l.getPage(1)));
        // one that ends its paragraph moves what follows, after an empty mark line
        RichText end = new RichText.Builder().append("aa", TextStyle.DEFAULT)
                .append(TextBreak.PAGE_BREAK, TextStyle.DEFAULT).build();
        DocumentLayout m = DocumentLayoutTest.layout(new Paragraph("p", end),
                DocumentLayoutTest.para("q", "cc"));
        assertEquals(2, m.getPageCount());
        assertEquals("cc", DocumentLayoutTest.pageText(m.getPage(1)));
        // lines kept together do not drag the first line across the break
        DocumentLayout k = DocumentLayoutTest.layout(new Paragraph("k", t).withKeepLines(true));
        assertEquals("aa", DocumentLayoutTest.pageText(k.getPage(0)));
    }
}
