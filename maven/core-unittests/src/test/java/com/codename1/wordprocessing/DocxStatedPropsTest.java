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

/// Paragraph properties a DOCX states directly that equal what the model assumes, kept so a
/// save does not let the paragraph's style take them back.
class DocxStatedPropsTest extends UITestBase {
    @Test
    void rowsAndCellsInsideContentControlsAreRead() throws IOException {
        Document d = TextBreakTest.body("<w:tbl><w:tblGrid><w:gridCol w:w=\"2000\"/></w:tblGrid>"
                + "<w:tr><w:sdt><w:sdtPr><w:alias w:val=\"Title\"/></w:sdtPr><w:sdtContent><w:tc>"
                + "<w:p><w:r><w:t>title</w:t></w:r></w:p></w:tc></w:sdtContent></w:sdt></w:tr>"
                + "<w:sdt><w:sdtPr/><w:sdtContent><w:tr><w:tc><w:p><w:r><w:t>row</w:t></w:r></w:p>"
                + "</w:tc></w:tr></w:sdtContent></w:sdt><w:tr><w:tc><w:p/></w:tc></w:tr></w:tbl>"
                + "<w:p><w:r><w:t>after</w:t></w:r></w:p>");
        assertTrue(d.get(0) instanceof Table);
        Table t = (Table) d.get(0);
        assertTrue(t.rows() == 3, String.valueOf(t.rows()));
        assertTrue(((Paragraph) t.cell(0, 0).get(0)).text.plainText().equals("title"));
        assertTrue(((Paragraph) t.cell(1, 0).get(0)).text.plainText().equals("row"));
        assertTrue(((Paragraph) d.get(1)).text.plainText().equals("after"));
    }

    @Test
    void textFrameIsKeptButADropCapFrameStillJoins() throws IOException {
        Document d = TextBreakTest.body("<w:p><w:pPr><w:framePr w:w=\"2000\" w:hSpace=\"180\""
                + " w:wrap=\"around\" w:hAnchor=\"page\" w:x=\"1500\"/></w:pPr>"
                + "<w:r><w:t>framed text</w:t></w:r></w:p>"
                + "<w:p><w:pPr><w:framePr w:dropCap=\"drop\" w:lines=\"2\"/></w:pPr>"
                + "<w:r><w:t>W</w:t></w:r></w:p><w:p><w:r><w:t>ord</w:t></w:r></w:p>");
        String xml = TextBreakTest.documentXml(d);
        assertTrue(xml.indexOf("<w:framePr w:w=\"2000\" w:hSpace=\"180\" w:wrap=\"around\""
                + " w:hAnchor=\"page\" w:x=\"1500\"/>") > 0, xml);
        // the drop cap is the writer's own frame again, written once
        assertTrue(TextBreakTest.count(xml, "w:dropCap=\"drop\"") == 1, xml);
        assertTrue(TextBreakTest.count(xml, "<w:framePr ") == 2, xml);
    }

    @Test
    void formFieldDataIsKept() throws IOException {
        String ff = "<w:ffData><w:name w:val=\"Pick\"/><w:enabled/><w:ddList>"
                + "<w:listEntry w:val=\"one\"/><w:listEntry w:val=\"two\"/></w:ddList></w:ffData>";
        Document d = TextBreakTest.body("<w:p><w:r><w:fldChar w:fldCharType=\"begin\">" + ff
                + "</w:fldChar></w:r><w:r><w:instrText> FORMDROPDOWN </w:instrText></w:r>"
                + "<w:r><w:fldChar w:fldCharType=\"separate\"/></w:r><w:r><w:t>one</w:t></w:r>"
                + "<w:r><w:fldChar w:fldCharType=\"end\"/></w:r></w:p>");
        String xml = TextBreakTest.documentXml(d);
        assertTrue(xml.indexOf("<w:fldChar w:fldCharType=\"begin\">" + ff + "</w:fldChar>") > 0, xml);
    }

    @Test
    void contentControlInsideACellKeepsItsProperties() throws IOException {
        Document d = TextBreakTest.body("<w:tbl><w:tblGrid><w:gridCol w:w=\"2000\"/></w:tblGrid>"
                + "<w:tr><w:tc><w:sdt><w:sdtPr><w:alias w:val=\"Cell\"/><w:id w:val=\"7\"/></w:sdtPr>"
                + "<w:sdtContent><w:p><w:r><w:t>in</w:t></w:r></w:p></w:sdtContent></w:sdt></w:tc>"
                + "</w:tr></w:tbl><w:p/>");
        String xml = TextBreakTest.documentXml(d);
        assertTrue(xml.indexOf("<w:alias w:val=\"Cell\"/>") > 0, xml);
        assertTrue(xml.indexOf("<w:sdtContent>") > xml.indexOf("<w:tc>"), xml);
    }

    @Test
    void zeroIndentsAndNumberingZeroAreStatedAgain() throws IOException {
        Document d = TextBreakTest.body("<w:p><w:pPr><w:numPr><w:ilvl w:val=\"0\"/>"
                + "<w:numId w:val=\"0\"/></w:numPr><w:ind w:left=\"0\" w:firstLine=\"0\"/></w:pPr>"
                + "<w:r><w:t>a</w:t></w:r></w:p><w:p><w:r><w:t>b</w:t></w:r></w:p>");
        String xml = TextBreakTest.documentXml(d);
        assertTrue(xml.indexOf("<w:numId w:val=\"0\"/>") > 0, xml);
        assertTrue(xml.indexOf("<w:ind w:left=\"0\" w:firstLine=\"0\"/>") > 0, xml);
        // the plain paragraph gains neither
        assertTrue(TextBreakTest.count(xml, "<w:ind ") == 1, xml);
        assertTrue(TextBreakTest.count(xml, "<w:numPr>") == 1, xml);
    }
}
