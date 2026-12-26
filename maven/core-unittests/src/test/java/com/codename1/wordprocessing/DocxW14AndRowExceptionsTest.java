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

/// Word 2010 run text effects and a row's table property exceptions survive a save, and a
/// highlight is its own style property.
class DocxW14AndRowExceptionsTest extends UITestBase {
    private static final String GLOW = "<w14:glow w14:rad=\"63500\"><w14:srgbClr w14:val=\"FF0000\"/></w14:glow>";

    private static String doc(Document d) throws IOException {
        return DocxWidowControlTest.part(DocxWidowControlTest.save(d, Document.Format.DOCX), "word/document.xml");
    }

    @Test
    void w14EffectsAreCarriedAndDeclared() throws IOException {
        Document d = DocxFormatTest.read(DocxWidowControlTest.source("<w:p><w:pPr><w:rPr>"
                + "<w14:ligatures w14:val=\"standardContextual\"/></w:rPr></w:pPr><w:r><w:rPr>"
                + "<w:shadow/>" + GLOW + "<w14:shadow w14:blurRad=\"38100\"/><w:sz w:val=\"28\"/>"
                + "</w:rPr><w:t>Hi</w:t></w:r></w:p>", ""));
        TextStyle s = ((Paragraph) d.blocks.get(0)).text.runStyle(0);
        assertTrue(s.has(TextStyle.SHADOW), "w:shadow is the shadow effect");
        String out = doc(d);
        int glow = out.indexOf(GLOW);
        assertTrue(glow >= 0, out);
        assertTrue(out.indexOf("<w14:shadow w14:blurRad=\"38100\"/>") > glow, "extension elements last, in order");
        assertTrue(out.indexOf("<w:sz ") < glow, "after every main namespace property");
        assertTrue(out.indexOf("<w14:ligatures") >= 0, "the paragraph mark's w14 property too");
        int root = out.indexOf("<w:document");
        String tag = out.substring(root, out.indexOf('>', root));
        assertTrue(tag.indexOf("xmlns:w14=") >= 0 && tag.indexOf("mc:Ignorable=\"w14\"") >= 0, tag);
        Document again = DocxFormatTest.read(DocxWidowControlTest.save(d, Document.Format.DOCX));
        assertTrue(doc(again).indexOf(GLOW) >= 0, "a second save keeps it");
    }

    @Test
    void onlyW14ShadowIsNotTheShadowEffect() throws IOException {
        Document d = DocxFormatTest.read(DocxWidowControlTest.source("<w:p><w:r><w:rPr>"
                + "<w14:shadow w14:blurRad=\"38100\"/></w:rPr><w:t>Hi</w:t></w:r></w:p>", ""));
        TextStyle s = ((Paragraph) d.blocks.get(0)).text.runStyle(0);
        assertTrue(!s.has(TextStyle.SHADOW), "w14:shadow is not w:shadow");
        String plain = DocxWidowControlTest.part(DocxWidowControlTest.save(
                DocxFormatTest.read(DocxWidowControlTest.source("<w:p><w:r><w:t>x</w:t></w:r></w:p>", "")),
                Document.Format.DOCX), "word/document.xml");
        assertTrue(plain.indexOf("xmlns:w14") < 0, "nothing declared when nothing uses it");
    }

    @Test
    void rowExceptionsPrecedeTrPr() throws IOException {
        String ex = "<w:tblPrEx><w:tblCellMar><w:left w:w=\"0\" w:type=\"dxa\"/></w:tblCellMar></w:tblPrEx>";
        Document d = DocxFormatTest.read(DocxWidowControlTest.source("<w:tbl><w:tblGrid><w:gridCol w:w=\"2000\"/>"
                + "</w:tblGrid><w:tr>" + ex + "<w:trPr><w:cantSplit/></w:trPr><w:tc><w:p/></w:tc></w:tr>"
                + "<w:tr><w:tc><w:p/></w:tc></w:tr></w:tbl><w:p/>", ""));
        String out = doc(d);
        int at = out.indexOf("<w:tr>" + ex + "<w:trPr><w:cantSplit/>");
        assertTrue(at >= 0, out);
        assertTrue(out.indexOf("tblPrEx", at + 6 + ex.length()) < 0, "only on its own row");
    }

    @Test
    void highlightIsWrittenToOdtAsBackground() throws IOException {
        Document d = DocxFormatTest.read(DocxWidowControlTest.source("<w:p><w:r><w:rPr>"
                + "<w:highlight w:val=\"yellow\"/></w:rPr><w:t>Hi</w:t></w:r></w:p>", ""));
        String content = DocxWidowControlTest.part(DocxWidowControlTest.save(d, Document.Format.ODT), "content.xml");
        assertTrue(content.indexOf("fo:background-color=\"#ffff00\"") >= 0
                || content.indexOf("fo:background-color=\"#FFFF00\"") >= 0, content);
        TextStyle s = ((Paragraph) d.blocks.get(0)).text.runStyle(0);
        assertTrue(s.withHighlight("green", 0x00ff00).highlight.equals("green"), "withHighlight");
        assertTrue(!s.equals(s.withBackground(s.background)), "the name is part of equality");
    }
}
