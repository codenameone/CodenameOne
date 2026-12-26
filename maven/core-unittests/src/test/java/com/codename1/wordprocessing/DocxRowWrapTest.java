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
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/// Row-level content controls, field data and clearing tab stops a DOCX states, carried
/// through a save.
class DocxRowWrapTest extends UITestBase {
    private static final String ROWS = "<w:tbl><w:tblGrid><w:gridCol w:w=\"2000\"/></w:tblGrid>"
            + "<w:sdt><w:sdtPr><w:id w:val=\"1001\"/></w:sdtPr><w:sdtContent>"
            + "<w:tr><w:tc><w:p><w:r><w:t>one</w:t></w:r></w:p></w:tc></w:tr>"
            + "<w:tr><w:tc><w:p><w:r><w:t>two</w:t></w:r></w:p></w:tc></w:tr>"
            + "</w:sdtContent></w:sdt>"
            + "<w:tr><w:tc><w:p><w:r><w:t>out</w:t></w:r></w:p></w:tc></w:tr></w:tbl><w:p/>";

    @Test
    void rowContentControlIsWrittenAroundItsRows() throws IOException {
        String xml = TextBreakTest.documentXml(TextBreakTest.body(ROWS));
        assertEquals(1, TextBreakTest.count(xml, "<w:id w:val=\"1001\"/>"), xml);
        int open = xml.indexOf("<w:sdtContent><w:tr>");
        int close = xml.indexOf("</w:tr></w:sdtContent></w:sdt>");
        assertTrue(open > 0 && close > open, xml);
        assertTrue(xml.indexOf(">two<") < close && xml.indexOf(">out<") > close, xml);
    }

    @Test
    void rowContentControlGoesWithItsRows() throws IOException {
        Document d = TextBreakTest.body(ROWS);
        int at = -1;
        for (int i = 0; i < d.blocks.size(); i++) {
            if (d.blocks.get(i) instanceof Table) {
                at = i;
            }
        }
        Table t = (Table) d.blocks.get(at);
        assertTrue(t.rowWrap(0).length() > 0 && t.rowWrap(0).equals(t.rowWrap(1)));
        assertEquals("", t.rowWrap(2));
        Table grown = t.insertRow(0);
        assertEquals("", grown.rowWrap(0));
        assertEquals(t.rowWrap(0), grown.rowWrap(1));
        Table gone = t.deleteRow(0).deleteRow(0);
        assertEquals("", gone.rowWrap(0));
        List<Block> blocks = new ArrayList<Block>(d.blocks);
        blocks.set(at, gone);
        String xml = TextBreakTest.documentXml(d.withBlocks(blocks));
        assertTrue(xml.indexOf("1001") < 0 && xml.indexOf("<w:sdt>") < 0, xml);
    }

    @Test
    void nestedRowContentControlsAreWrittenLevelByLevel() throws IOException {
        String w15 = "http://schemas.microsoft.com/office/word/2012/wordml";
        String hidden = "<w15:appearance w15:val=\"hidden\"/>";
        String body = "<w:tbl><w:tblGrid><w:gridCol w:w=\"2000\"/></w:tblGrid>"
                + "<w:sdt><w:sdtPr><w:id w:val=\"7001\"/></w:sdtPr><w:sdtContent>"
                + "<w:sdt><w:sdtPr><w:id w:val=\"7002\"/>" + hidden + "</w:sdtPr><w:sdtContent>"
                + "<w:sdt><w:sdtPr><w:id w:val=\"7003\"/>" + hidden + "</w:sdtPr><w:sdtContent>"
                + "<w:tr><w:tc><w:p><w:r><w:t>one</w:t></w:r></w:p></w:tc></w:tr>"
                + "</w:sdtContent></w:sdt>"
                + "<w:tr><w:tc><w:p><w:r><w:t>two</w:t></w:r></w:p></w:tc></w:tr>"
                + "</w:sdtContent></w:sdt></w:sdtContent></w:sdt>"
                + "<w:tr><w:tc><w:p><w:r><w:t>out</w:t></w:r></w:p></w:tc></w:tr></w:tbl><w:p/>";
        String doc = "<w:document xmlns:w=\"http://schemas.openxmlformats.org/wordprocessingml/2006/main\""
                + " xmlns:w15=\"" + w15 + "\"><w:body>" + body + "</w:body></w:document>";
        String xml = TextBreakTest.documentXml(DocxFormatTest.read(DocxFormatTest.zip(
                new String[] {"word/document.xml"}, new String[] {doc})));
        for (String id : new String[] {"7001", "7002", "7003"}) {
            assertEquals(1, TextBreakTest.count(xml, "<w:id w:val=\"" + id + "\"/>"), xml);
        }
        assertEquals(2, TextBreakTest.count(xml, "w15:val=\"hidden\""), xml);
        assertTrue(xml.indexOf(w15) > 0, xml);
        int a = xml.indexOf("7001");
        int b = xml.indexOf("7002");
        int c = xml.indexOf("7003");
        int one = xml.indexOf(">one<");
        int two = xml.indexOf(">two<");
        int out = xml.indexOf(">out<");
        assertTrue(a < b && b < c && c < one && one < two && two < out, xml);
        // the innermost closes after the first row, the other two after the second
        String between = xml.substring(one, two);
        assertEquals(1, TextBreakTest.count(between, "</w:sdt>"), xml);
        assertEquals(2, TextBreakTest.count(xml.substring(two, out), "</w:sdt>"), xml);
    }

    @Test
    void fieldDataIsKept() throws IOException {
        String fd = "<w:fldData xml:space=\"preserve\">PEVuZE5vdGU+</w:fldData>";
        String xml = TextBreakTest.documentXml(TextBreakTest.body("<w:p><w:r>"
                + "<w:fldChar w:fldCharType=\"begin\">" + fd + "</w:fldChar></w:r>"
                + "<w:r><w:instrText> ADDIN EN.CITE </w:instrText></w:r>"
                + "<w:r><w:fldChar w:fldCharType=\"separate\"/></w:r><w:r><w:t>(Gow)</w:t></w:r>"
                + "<w:r><w:fldChar w:fldCharType=\"end\"/></w:r></w:p>"));
        assertTrue(xml.indexOf(fd) > 0, xml);
    }

    @Test
    void stopsThatOnlyClearAreKept() throws IOException {
        String tabs = "<w:tabs><w:tab w:val=\"clear\" w:pos=\"3402\"/></w:tabs>";
        String xml = TextBreakTest.documentXml(TextBreakTest.body("<w:p><w:pPr>" + tabs
                + "</w:pPr><w:r><w:t>a</w:t></w:r></w:p>"));
        assertTrue(xml.indexOf(tabs) > 0, xml);
    }
}
