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

import java.io.IOException;

import static org.junit.jupiter.api.Assertions.assertTrue;

/// Positional tabs, tabs inside a field's code, merged cells in their older spellings and
/// section properties the model does not hold, each given back by a save.
class DocxPositionalTabAndSectionCarryTest extends UITestBase {

    private static String saved(String body) throws IOException {
        Document d = DocxFormatTest.read(DocxWidowControlTest.source(body, ""));
        return DocxWidowControlTest.part(DocxWidowControlTest.save(d, Document.Format.DOCX),
                "word/document.xml");
    }

    @Test
    void positionalTabKeepsItsAttributes() throws IOException {
        String out = saved("<w:p><w:r><w:t>A</w:t></w:r><w:r><w:ptab w:relativeTo=\"indent\""
                + " w:alignment=\"right\" w:leader=\"dot\"/></w:r><w:r><w:t>B</w:t></w:r></w:p>");
        assertTrue(out.indexOf("<w:ptab w:relativeTo=\"indent\" w:alignment=\"right\" w:leader=\"dot\"/>")
                > 0, out);
    }

    @Test
    void tabInFieldCodeStaysInTheInstruction() throws IOException {
        String out = saved("<w:p><w:r><w:fldChar w:fldCharType=\"begin\"/></w:r>"
                + "<w:r><w:instrText>INDEX \\e \"</w:instrText></w:r><w:r><w:tab/>"
                + "<w:instrText>\" \\c 2</w:instrText></w:r><w:r><w:fldChar w:fldCharType=\"separate\"/></w:r>"
                + "<w:r><w:t>x</w:t></w:r><w:r><w:fldChar w:fldCharType=\"end\"/></w:r></w:p>");
        int at = out.indexOf("INDEX \\e &quot;</w:instrText><w:tab/><w:instrText");
        assertTrue(at > 0, out);
    }

    @Test
    void sectionPaperSourceNoEndnoteAndChangeAreKept() throws IOException {
        String out = saved("<w:p><w:r><w:t>A</w:t></w:r></w:p><w:sectPr><w:pgSz w:w=\"11906\" w:h=\"16838\"/>"
                + "<w:paperSrc w:first=\"1\" w:other=\"1\"/><w:noEndnote/>"
                + "<w:sectPrChange w:id=\"5\" w:author=\"A\"><w:sectPr><w:pgSz w:w=\"12240\" w:h=\"15840\"/>"
                + "</w:sectPr></w:sectPrChange></w:sectPr>");
        assertTrue(out.indexOf("<w:paperSrc w:first=\"1\" w:other=\"1\"/>") > 0, out);
        assertTrue(out.indexOf("<w:noEndnote/>") > 0, out);
        assertTrue(out.indexOf("<w:sectPrChange w:id=\"5\" w:author=\"A\">") > 0, out);
        assertTrue(out.indexOf("</w:sectPrChange></w:sectPr>") > 0, out);
    }

    @Test
    void verticalMergeContinuationKeepsItsParagraphs() throws IOException {
        String out = saved("<w:tbl><w:tblGrid><w:gridCol w:w=\"2000\"/><w:gridCol w:w=\"2000\"/></w:tblGrid>"
                + "<w:tr><w:tc><w:tcPr><w:vMerge w:val=\"restart\"/></w:tcPr><w:p><w:r><w:t>top</w:t></w:r></w:p></w:tc>"
                + "<w:tc><w:p><w:r><w:t>r1</w:t></w:r></w:p></w:tc></w:tr>"
                + "<w:tr><w:tc><w:tcPr><w:vMerge/></w:tcPr><w:p><w:pPr><w:outlineLvl w:val=\"2\"/></w:pPr>"
                + "<w:r><w:t>under</w:t></w:r></w:p></w:tc>"
                + "<w:tc><w:p><w:r><w:t>r2</w:t></w:r></w:p></w:tc></w:tr></w:tbl><w:p/>");
        assertTrue(out.indexOf("<w:vMerge/>") > 0, out);
        assertTrue(out.indexOf(">under<") > out.indexOf("<w:vMerge/>"), out);
        assertTrue(out.indexOf("<w:outlineLvl w:val=\"2\"/>") > 0, out);
    }

    @Test
    void horizontalMergeIsAGridSpan() throws IOException {
        String out = saved("<w:tbl><w:tblGrid><w:gridCol w:w=\"2000\"/><w:gridCol w:w=\"2000\"/></w:tblGrid>"
                + "<w:tr><w:tc><w:tcPr><w:hMerge w:val=\"restart\"/></w:tcPr><w:p><w:r><w:t>a</w:t></w:r></w:p></w:tc>"
                + "<w:tc><w:tcPr><w:hMerge/></w:tcPr><w:p/></w:tc></w:tr>"
                + "<w:tr><w:tc><w:p><w:r><w:t>b</w:t></w:r></w:p></w:tc>"
                + "<w:tc><w:p><w:r><w:t>c</w:t></w:r></w:p></w:tc></w:tr></w:tbl><w:p/>");
        assertTrue(out.indexOf("<w:gridSpan w:val=\"2\"/>") > 0, out);
    }

    @Test
    void horizontalMergeContinuationKeepsItsContent() throws IOException {
        String out = saved("<w:tbl><w:tblGrid><w:gridCol w:w=\"2000\"/><w:gridCol w:w=\"2000\"/></w:tblGrid>"
                + "<w:tr><w:tc><w:tcPr><w:hMerge w:val=\"restart\"/></w:tcPr><w:p><w:r><w:t>a</w:t></w:r></w:p></w:tc>"
                + "<w:tc><w:tcPr><w:hMerge/></w:tcPr><w:p><w:r><w:t>kept</w:t></w:r></w:p></w:tc></w:tr>"
                + "<w:tr><w:tc><w:p><w:r><w:t>b</w:t></w:r></w:p></w:tc>"
                + "<w:tc><w:p><w:r><w:t>c</w:t></w:r></w:p></w:tc></w:tr></w:tbl><w:p/>");
        int a = out.indexOf(">a</w:t>");
        int kept = out.indexOf(">kept</w:t>");
        assertTrue(a > 0 && kept > a, out);
        // both in the one spanning cell
        assertTrue(out.indexOf("</w:tc>", a) > kept, out);
    }

    @Test
    void extensionMarkupIsDeclaredIgnorableOnTheRoot() throws IOException {
        String out = saved("<w:p><w:r><w:t>A</w:t></w:r></w:p><w:sectPr><w:pgSz w:w=\"11906\" w:h=\"16838\"/>"
                + "<w15:footnoteColumns w15:val=\"2\"/></w:sectPr>");
        assertTrue(out.indexOf("<w15:footnoteColumns w15:val=\"2\"/>") > 0, out);
        int rootEnd = out.indexOf('>', out.indexOf("<w:document"));
        String root = out.substring(0, rootEnd);
        assertTrue(root.indexOf(" xmlns:w15=\"http://schemas.microsoft.com/office/word/2012/wordml\"") > 0, root);
        assertTrue(root.indexOf(" mc:Ignorable=\"") > 0 && root.lastIndexOf("w15") > root.indexOf("mc:Ignorable"), root);
        assertTrue(out.indexOf("xmlns:w15", rootEnd) < 0, out);
    }

    @Test
    void declaringExtendsAnExistingIgnorable() {
        String part = "<?xml version=\"1.0\"?><w:settings xmlns:w=\"x\" xmlns:mc=\"m\" mc:Ignorable=\"w14\""
                + " xmlns:w14=\"y\"><w15:chartTrackingRefBased/><w14:a/></w:settings>";
        String out = DocxWriter.declareExtensions(part);
        assertTrue(out.indexOf(" mc:Ignorable=\"w14 w15\"") > 0, out);
        assertTrue(out.indexOf(" xmlns:w15=") > 0 && out.indexOf("xmlns:w14=\"http") < 0, out);
        assertTrue(DocxWriter.declareExtensions("<a><b/></a>").equals("<a><b/></a>"));
    }
}
