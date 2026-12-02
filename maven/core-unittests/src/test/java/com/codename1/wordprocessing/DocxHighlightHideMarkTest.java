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

import java.io.IOException;

import static org.junit.jupiter.api.Assertions.assertTrue;

/// A run highlight saves as a highlight (not shading) until its colour is edited, and a
/// cell's hideMark survives a save.
class DocxHighlightHideMarkTest extends UITestBase {
    private static String doc(Document d) throws IOException {
        return DocxWidowControlTest.part(DocxWidowControlTest.save(d, Document.Format.DOCX), "word/document.xml");
    }

    @Test
    void highlightStaysAHighlightUntilEdited() throws IOException {
        Document d = DocxFormatTest.read(DocxWidowControlTest.source("<w:p><w:r><w:rPr>"
                + "<w:highlight w:val=\"lightGray\"/></w:rPr><w:t>Hi</w:t></w:r></w:p>", ""));
        String out = doc(d);
        assertTrue(out.indexOf("<w:highlight w:val=\"lightGray\"/>") >= 0, out);
        assertTrue(out.indexOf("w:fill=\"C0C0C0\"") < 0 && out.indexOf("w:fill=\"c0c0c0\"") < 0, out);
        Document again = DocxFormatTest.read(DocxWidowControlTest.save(d, Document.Format.DOCX));
        assertTrue(doc(again).indexOf("<w:highlight w:val=\"lightGray\"/>") >= 0, "a second save keeps it");
        Paragraph p = (Paragraph) d.blocks.get(0);
        TextStyle edited = p.text.runStyle(0).withBackground(0x123456);
        assertTrue(edited.highlight.length() == 0, "an edited background drops the highlight name");
        assertTrue("lightGray".equals(p.text.runStyle(0).highlight), "the name is the highlight property");
        assertTrue(p.text.runStyle(0).themeFill.length() == 0, "not in the theme fill slot");
    }

    @Test
    void hideMarkSurvives() throws IOException {
        Document d = DocxFormatTest.read(DocxWidowControlTest.source("<w:tbl><w:tblGrid><w:gridCol w:w=\"2000\"/>"
                + "</w:tblGrid><w:tr><w:tc><w:tcPr><w:tcW w:w=\"2000\" w:type=\"dxa\"/><w:hideMark/></w:tcPr>"
                + "<w:p/></w:tc></w:tr></w:tbl><w:p/>", ""));
        String out = doc(d);
        assertTrue(out.indexOf("<w:hideMark/>") >= 0, out);
    }

    @Test
    void noWrapSurvivesInSchemaOrder() throws IOException {
        Document d = DocxFormatTest.read(DocxWidowControlTest.source("<w:tbl><w:tblGrid><w:gridCol w:w=\"2000\"/>"
                + "</w:tblGrid><w:tr><w:tc><w:tcPr><w:tcW w:w=\"2000\" w:type=\"dxa\"/><w:noWrap/>"
                + "<w:vAlign w:val=\"center\"/></w:tcPr><w:p><w:r><w:t>x</w:t></w:r></w:p></w:tc></w:tr>"
                + "</w:tbl><w:p/>", ""));
        String out = doc(d);
        int nw = out.indexOf("<w:noWrap/>");
        assertTrue(nw >= 0 && nw < out.indexOf("<w:vAlign"), out);
        Document again = DocxFormatTest.read(DocxWidowControlTest.save(d, Document.Format.DOCX));
        assertTrue(doc(again).indexOf("<w:noWrap/>") >= 0, "a second save keeps it");
    }
}
