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
import static org.junit.jupiter.api.Assertions.assertTrue;

/// Smart tags (w:smartTag) are kept around the runs they span, nested as they were, with their
/// properties; text typed inside keeps them and deleting all their text drops them.
class DocxSmartTagTest extends UITestBase {
    private static final String NS = " xmlns:w=\"http://schemas.openxmlformats.org/wordprocessingml/2006/main\"";
    private static final String PR = "<w:smartTagPr><w:attr w:name=\"Street\" w:val=\"Main\"/></w:smartTagPr>";
    private static final String BODY = "<w:p><w:r><w:t xml:space=\"preserve\">Go to </w:t></w:r>"
            + "<w:smartTag w:uri=\"urn:schemas-microsoft-com:office:smarttags\" w:element=\"address\">" + PR
            + "<w:smartTag w:uri=\"urn:schemas-microsoft-com:office:smarttags\" w:element=\"Street\">"
            + "<w:r><w:t>Main</w:t></w:r></w:smartTag><w:r><w:rPr><w:b/></w:rPr><w:t xml:space=\"preserve\">"
            + " St</w:t></w:r></w:smartTag><w:r><w:t xml:space=\"preserve\"> now</w:t></w:r></w:p>";

    private static Document read() throws IOException {
        return DocxFormatTest.read(DocxFormatTest.zip(new String[] {"word/document.xml"},
                new String[] {"<w:document" + NS + "><w:body>" + BODY + "</w:body></w:document>"}));
    }

    private static String doc(Document d) throws IOException {
        ByteArrayOutputStream o = new ByteArrayOutputStream();
        d.write(o, Document.Format.DOCX);
        ZipInputStream z = new ZipInputStream(new ByteArrayInputStream(o.toByteArray()));
        for (ZipEntry e = z.getNextEntry(); e != null; e = z.getNextEntry()) {
            if (e.getName().equals("word/document.xml")) {
                ByteArrayOutputStream b = new ByteArrayOutputStream();
                byte[] buf = new byte[4096];
                for (int n = z.read(buf); n > 0; n = z.read(buf)) {
                    b.write(buf, 0, n);
                }
                return new String(b.toByteArray(), "UTF-8");
            }
        }
        return null;
    }

    private static int count(String s, String what) {
        int n = 0;
        for (int i = s.indexOf(what); i >= 0; i = s.indexOf(what, i + 1)) {
            n++;
        }
        return n;
    }

    @Test
    void writesNestedTagsBackAroundTheirRuns() throws IOException {
        Document d = read();
        assertEquals("Go to Main St now", ((Paragraph) d.get(0)).text.plainText());
        String s = doc(d);
        assertEquals(2, count(s, "<w:smartTag "), s);
        assertEquals(2, count(s, "</w:smartTag>"), s);
        assertEquals(1, count(s, PR), s);
        int outer = s.indexOf("w:element=\"address\"");
        int inner = s.indexOf("w:element=\"Street\"");
        assertTrue(s.indexOf("Go to") < outer && outer < inner && inner < s.indexOf(">Main<"), s);
        assertTrue(s.indexOf(">Main<") < s.indexOf("</w:smartTag>"), s);
        assertTrue(s.indexOf("</w:smartTag>") < s.indexOf(" St<"), s);
        assertTrue(s.indexOf(" St<") < s.lastIndexOf("</w:smartTag>"), s);
        assertTrue(s.lastIndexOf("</w:smartTag>") < s.indexOf(" now"), s);
    }

    @Test
    void keepsTheSourceTableStyleOnlyWhileItsFillsAreUnedited() {
        String raw = "<w:style w:type=\"table\" w:styleId=\"Grid1\"><w:name w:val=\"Grid1\"/><w:tblPr>"
                + "<w:tblBorders><w:insideV w:val=\"single\"/></w:tblBorders></w:tblPr>"
                + "<w:tblStylePr w:type=\"firstRow\"><w:tcPr><w:shd w:val=\"clear\" w:fill=\"FF0000\"/>"
                + "</w:tcPr></w:tblStylePr></w:style>";
        java.util.Map<String, String[]> src = new java.util.HashMap<String, String[]>();
        src.put("Grid1", new String[] {"Grid1", null, "", raw});
        assertEquals(raw, DocxWriter.sourceTableStyle(src, "Grid1", new int[] {0xff0000, -1, -1}));
        assertEquals(null, DocxWriter.sourceTableStyle(src, "Grid1", new int[] {0x00ff00, -1, -1}));
        assertEquals(2, DocxWriter.sharedWrap("<w:smartTag a>", "<w:smartTag b>") == 0 ? 2 : 0);
    }

    @Test
    void typedTextKeepsTheTagAndDeletingItsTextDropsIt() throws IOException {
        Document d = read();
        Paragraph p = (Paragraph) d.get(0);
        RichText typed = p.text.insert(8, RichText.of("X", p.text.styleAt(7)));
        String s = doc(d.withBlock(0, p.withText(typed)));
        assertEquals(2, count(s, "</w:smartTag>"), s);
        assertTrue(s.indexOf("w:element=\"Street\"") < s.indexOf(">MaXin<"), s);
        assertTrue(s.indexOf(">MaXin<") < s.indexOf("</w:smartTag>"), s);
        RichText cut = p.text.delete(6, 13);
        String gone = doc(d.withBlock(0, p.withText(cut)));
        assertEquals(0, count(gone, "smartTag"), gone);
        assertTrue(gone.indexOf(" now") > 0, gone);
    }
}
