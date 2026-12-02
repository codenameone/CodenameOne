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
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/// A custom style with an outline level keeps its name (tdf148057), a stated "no page break"
/// over a breaking style survives, rtlGutter stays with its section and a field's code runs
/// keep their own formatting.
class DocxOutlineStyleAndFieldCodeTest extends UITestBase {
    private static final String STYLES = "<w:style w:type=\"paragraph\" w:customStyle=\"1\" "
            + "w:styleId=\"Schedule-1Title\"><w:name w:val=\"Schedule-1 Title\"/><w:pPr><w:pageBreakBefore/>"
            + "<w:outlineLvl w:val=\"0\"/></w:pPr></w:style>";

    private static Document doc() throws IOException {
        return DocxFormatTest.read(DocxWidowControlTest.source("<w:p><w:pPr><w:pStyle w:val=\"Schedule-1Title\"/>"
                + "<w:pageBreakBefore w:val=\"0\"/></w:pPr><w:r><w:t>Schedule</w:t></w:r></w:p>"
                + "<w:p><w:r><w:t>Body</w:t></w:r></w:p>", STYLES));
    }

    @Test
    void customOutlineStyleKeepsItsNameAndLevel() throws IOException {
        Document d = doc();
        Paragraph p = (Paragraph) d.blocks.get(0);
        assertEquals("Schedule-1 Title", p.style);
        assertEquals(1, p.outline());
        assertEquals(false, p.pageBreak);
        String xml = DocxWidowControlTest.part(DocxWidowControlTest.save(d, Document.Format.DOCX), "word/document.xml");
        assertTrue(xml.indexOf("<w:pStyle w:val=\"Schedule-1Title\"/>") >= 0, xml);
        assertTrue(xml.indexOf("Heading1") < 0, xml);
        assertTrue(xml.indexOf("<w:pageBreakBefore w:val=\"0\"/>") >= 0, xml);

        List<Block> l = new ArrayList<Block>(d.blocks);
        l.set(0, p.withText(RichText.of("Edited")));
        Document e = d.withBlocks(l);
        byte[] out = DocxWidowControlTest.save(e, Document.Format.DOCX);
        Paragraph back = (Paragraph) DocxFormatTest.read(out).blocks.get(0);
        assertEquals("Schedule-1 Title", back.style);
        assertEquals(1, back.outline());
        assertEquals("Edited", back.text.toString());

        // ODF: a text:h with its custom style keeps it, at its level
        byte[] odt = DocxWidowControlTest.save(e, Document.Format.ODT);
        String content = DocxWidowControlTest.part(odt, "content.xml");
        assertTrue(content.indexOf("<text:h ") >= 0, content);
        Paragraph fromOdt = (Paragraph) Document.read(new ByteArrayInputStream(odt), Document.Format.ODT)
                .blocks.get(0);
        assertEquals("Schedule-1 Title", fromOdt.style);
        assertEquals(1, fromOdt.outline());
    }

    @Test
    void anAddedPageBreakDropsTheStatedOff() throws IOException {
        Document d = doc();
        List<Block> l = new ArrayList<Block>(d.blocks);
        l.set(0, ((Paragraph) l.get(0)).withPageBreak(true));
        String xml = DocxWidowControlTest.part(DocxWidowControlTest.save(d.withBlocks(l), Document.Format.DOCX),
                "word/document.xml");
        assertTrue(xml.indexOf("w:pageBreakBefore w:val=\"0\"") < 0, xml);
        assertTrue(xml.indexOf("<w:pageBreakBefore/>") >= 0, xml);
    }

    @Test
    void rtlGutterStaysWithItsSection() throws IOException {
        Document d = DocxFormatTest.read(DocxWidowControlTest.source("<w:p><w:pPr><w:sectPr><w:pgSz w:w=\"11906\" "
                + "w:h=\"16838\"/><w:pgMar w:top=\"1440\" w:right=\"1440\" w:bottom=\"1440\" w:left=\"1440\"/>"
                + "<w:rtlGutter/></w:sectPr></w:pPr><w:r><w:t>One</w:t></w:r></w:p>"
                + "<w:p><w:r><w:t>Two</w:t></w:r></w:p><w:sectPr><w:pgSz w:w=\"11906\" w:h=\"16838\"/>"
                + "<w:pgMar w:top=\"720\" w:right=\"720\" w:bottom=\"720\" w:left=\"720\"/></w:sectPr>", ""));
        String xml = DocxWidowControlTest.part(DocxWidowControlTest.save(d, Document.Format.DOCX), "word/document.xml");
        int first = xml.indexOf("<w:sectPr");
        int gutter = xml.indexOf("<w:rtlGutter/>");
        assertTrue(gutter > first && gutter < xml.indexOf("</w:sectPr>"), xml);
        assertEquals(gutter, xml.lastIndexOf("<w:rtlGutter/>"), xml);
    }

    @Test
    void fieldCodeRunsKeepTheirOwnLanguage() throws IOException {
        String code = "<w:rPr><w:lang w:val=\"hu-HU\"/></w:rPr>";
        Document d = DocxFormatTest.read(DocxWidowControlTest.source("<w:p><w:r>" + code
                + "<w:fldChar w:fldCharType=\"begin\"/></w:r><w:r>" + code
                + "<w:instrText xml:space=\"preserve\"> PAGE </w:instrText></w:r><w:r>" + code
                + "<w:fldChar w:fldCharType=\"separate\"/></w:r><w:r><w:t>1</w:t></w:r>"
                + "<w:r><w:fldChar w:fldCharType=\"end\"/></w:r></w:p>", ""));
        String xml = DocxWidowControlTest.part(DocxWidowControlTest.save(d, Document.Format.DOCX), "word/document.xml");
        int sep = xml.indexOf("fldCharType=\"separate\"");
        int lang = xml.indexOf("w:lang w:val=\"hu-HU\"");
        assertTrue(lang >= 0 && lang < sep, xml);
        assertTrue(xml.indexOf("w:lang w:val=\"hu-HU\"", sep) < 0, "the result keeps its own formatting: " + xml);
    }
}
