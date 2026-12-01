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

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/// Run colours chosen from the document theme: `w:themeColor` with tint and shade.
class DocxThemeColorTest extends UITestBase {
    static final String THEME = "<a:theme xmlns:a=\"a\" name=\"T\"><a:themeElements>"
            + "<a:clrScheme name=\"T\"><a:dk1><a:srgbClr val=\"000000\"/></a:dk1>"
            + "<a:lt1><a:srgbClr val=\"FFFFFF\"/></a:lt1><a:dk2><a:srgbClr val=\"44546A\"/></a:dk2>"
            + "<a:lt2><a:srgbClr val=\"E7E6E6\"/></a:lt2><a:accent1><a:srgbClr val=\"FF0000\"/></a:accent1>"
            + "<a:accent2><a:srgbClr val=\"00FF00\"/></a:accent2><a:accent3><a:srgbClr val=\"A5A5A5\"/>"
            + "</a:accent3><a:accent4><a:srgbClr val=\"FFC000\"/></a:accent4><a:accent5>"
            + "<a:srgbClr val=\"5B9BD5\"/></a:accent5><a:accent6><a:srgbClr val=\"70AD47\"/></a:accent6>"
            + "<a:hlink><a:srgbClr val=\"0563C1\"/></a:hlink><a:folHlink><a:srgbClr val=\"954F72\"/>"
            + "</a:folHlink></a:clrScheme></a:themeElements></a:theme>";

    static Document themed(String rPr, String pPr) throws IOException {
        String body = "<w:document xmlns:w=\"w\"><w:body><w:p><w:pPr>" + pPr + "</w:pPr><w:r><w:rPr>"
                + rPr + "</w:rPr><w:t>Hi</w:t></w:r></w:p></w:body></w:document>";
        String rels = "<Relationships xmlns=\"r\"><Relationship Id=\"rId1\" "
                + "Type=\"http://schemas.openxmlformats.org/officeDocument/2006/relationships/theme\" "
                + "Target=\"theme/theme1.xml\"/></Relationships>";
        return DocxFormatTest.read(DocxFormatTest.zip(new String[] {"word/document.xml",
                "word/_rels/document.xml.rels", "word/theme/theme1.xml"},
                new String[] {body, rels, THEME}));
    }

    static TextStyle firstStyle(Document d) {
        return ((Paragraph) d.get(0)).text.styleAt(0);
    }

    @Test
    void resolvesPlainTintedAndShadedThemeColors() {
        DocTheme t = DocTheme.OFFICE;
        assertEquals(t.color(DocTheme.ACCENT1), t.resolve("accent1"));
        assertEquals(0xff0000, DocTheme.of("x", new int[] {0, 0xffffff, 0, 0, 0xff0000, 0, 0, 0, 0,
                0, 0, 0}, "A", "B").resolve("accent1"));
        DocTheme red = DocTheme.of("x", new int[] {0, 0xffffff, 0, 0, 0xff0000, 0, 0, 0, 0, 0, 0, 0},
                "A", "B");
        // red is L=0.5; tint 0x80 -> 0.5*0.502+0.498 = 0.749, shade 0x80 -> 0.251
        assertEquals(0xff7f7f, red.resolve("accent1/80/"));
        assertEquals(0x800000, red.resolve("accent1//80"));
        assertEquals(0xffffff, red.resolve("bg1"));
        assertEquals(-1, red.resolve("nonsense"));
        assertEquals("accent1/99/", DocTheme.themeRef("accent1", "99", null));
        assertEquals("99", DocTheme.refPart("accent1/99/", 1));
        assertEquals("", DocTheme.refPart("accent1", 2));
    }

    @Test
    void readsThemeColorsAndWritesTheReferenceBack() throws IOException {
        Document d = themed("<w:color w:val=\"123456\" w:themeColor=\"accent2\" w:themeShade=\"80\"/>"
                + "<w:shd w:val=\"clear\" w:fill=\"FFFFFF\" w:themeFill=\"accent1\"/>",
                "<w:shd w:val=\"clear\" w:fill=\"FFFFFF\" w:themeFill=\"accent2\"/>");
        TextStyle s = firstStyle(d);
        assertEquals("accent2//80", s.themeColor);
        assertEquals(0x008000, s.color);
        assertEquals(0xff0000, s.background);
        assertEquals("accent1", s.themeFill);
        String xml = docXml(DocxFormatTest.docx(d));
        assertTrue(xml.indexOf("w:themeColor=\"accent2\" w:themeShade=\"80\"") > 0, xml);
        assertTrue(xml.indexOf("w:themeFill=\"accent1\"") > 0, xml);
        TextStyle again = firstStyle(DocxFormatTest.read(DocxFormatTest.docx(d)));
        assertEquals(s.themeColor, again.themeColor);
        assertEquals(s.color, again.color);
        // a direct colour drops the reference
        assertEquals("", s.withColor(0x112233).themeColor);
    }

    @Test
    void odtKeepsTheResolvedColorAndTheReference() throws IOException {
        Document d = themed("<w:color w:val=\"000000\" w:themeColor=\"accent1\"/>", "");
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        d.write(out, Document.Format.ODT);
        Document back = Document.read(new ByteArrayInputStream(out.toByteArray()), Document.Format.ODT);
        TextStyle s = firstStyle(back);
        assertEquals(0xff0000, s.color);
        assertEquals("accent1", s.themeColor);
    }

    static String docXml(byte[] docx) throws IOException {
        java.util.zip.ZipInputStream z = new java.util.zip.ZipInputStream(new ByteArrayInputStream(docx));
        for (java.util.zip.ZipEntry e = z.getNextEntry(); e != null; e = z.getNextEntry()) {
            if ("word/document.xml".equals(e.getName())) {
                ByteArrayOutputStream o = new ByteArrayOutputStream();
                byte[] buf = new byte[4096];
                for (int n = z.read(buf); n > 0; n = z.read(buf)) {
                    o.write(buf, 0, n);
                }
                return new String(o.toByteArray(), "UTF-8");
            }
        }
        return "";
    }
}
