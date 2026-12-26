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
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/// Paragraph and row properties stated off, and tracked property changes of tables, rows and
/// cells, read, written back and accepted or rejected.
class DocxPropertyChangeTest extends UITestBase {
    private static final String NS = " xmlns:w=\"http://schemas.openxmlformats.org/wordprocessingml/2006/main\"";

    private static Document docx(String body) throws IOException {
        return DocxFormatTest.read(DocxFormatTest.zip(new String[] {"word/document.xml"},
                new String[] {"<w:document" + NS + "><w:body>" + body + "</w:body></w:document>"}));
    }

    private static String documentXml(Document d) throws IOException {
        ByteArrayOutputStream o = new ByteArrayOutputStream();
        d.write(o, Document.Format.DOCX);
        ZipInputStream z = new ZipInputStream(new ByteArrayInputStream(o.toByteArray()));
        for (ZipEntry e = z.getNextEntry(); e != null; e = z.getNextEntry()) {
            if ("word/document.xml".equals(e.getName())) {
                ByteArrayOutputStream b = new ByteArrayOutputStream();
                byte[] buf = new byte[4096];
                for (int n = z.read(buf); n > 0; n = z.read(buf)) {
                    b.write(buf, 0, n);
                }
                return new String(b.toByteArray(), "UTF-8");
            }
        }
        return "";
    }

    private static int count(String s, String part) {
        int n = 0;
        for (int i = s.indexOf(part); i >= 0; i = s.indexOf(part, i + 1)) {
            n++;
        }
        return n;
    }

    private static final String OFF = "<w:p><w:pPr><w:keepNext w:val=\"0\"/><w:keepLines w:val=\"0\"/>"
            + "<w:pageBreakBefore w:val=\"0\"/><w:pBdr><w:top w:val=\"nil\"/><w:between w:val=\"nil\"/></w:pBdr>"
            + "</w:pPr><w:r><w:t>x</w:t></w:r></w:p>"
            + "<w:tbl><w:tblGrid><w:gridCol w:w=\"1000\"/></w:tblGrid><w:tr><w:trPr><w:tblHeader w:val=\"0\"/></w:trPr>"
            + "<w:tc><w:p/></w:tc></w:tr></w:tbl><w:p/>";

    @Test
    void togglesAndBordersStatedOffAreWrittenBackOnce() throws IOException {
        String xml = documentXml(docx(OFF));
        assertEquals(1, count(xml, "<w:keepNext w:val=\"0\"/>"), xml);
        assertEquals(1, count(xml, "<w:keepLines w:val=\"0\"/>"), xml);
        assertEquals(1, count(xml, "<w:pageBreakBefore w:val=\"0\"/>"), xml);
        assertEquals(1, count(xml, "<w:between w:val=\"nil\"/>"), xml);
        assertEquals(1, count(xml, "<w:tblHeader w:val=\"0\"/>"), xml);
    }

    @Test
    void anEditedParagraphOrRowStatesTheModelInstead() throws IOException {
        Document d = docx(OFF);
        Paragraph p = (Paragraph) d.blocks.get(0);
        d = d.withBlock(0, p.withKeepNext(true).withKeepLines(true).withBorders(Paragraph.BORDER_TOP, 0, 1));
        d = d.withBlock(1, ((Table) d.blocks.get(1)).withHeaderRows(1));
        String xml = documentXml(d);
        assertEquals(-1, xml.indexOf("<w:keepNext w:val=\"0\"/>"), xml);
        assertEquals(-1, xml.indexOf("<w:keepLines w:val=\"0\"/>"), xml);
        assertEquals(-1, xml.indexOf("w:val=\"nil\""), xml);
        assertEquals(-1, xml.indexOf("<w:tblHeader w:val=\"0\"/>"), xml);
        assertTrue(xml.indexOf("<w:tblHeader/>") > 0, xml);
    }

    private static final String CHANGES = "<w:tbl><w:tblPr><w:tblStyle w:val=\"Grid\"/><w:tblLook w:val=\"04A0\"/>"
            + "<w:tblPrChange w:id=\"1\" w:author=\"A\"><w:tblPr><w:tblStyle w:val=\"Plain\"/>"
            + "<w:tblLook w:val=\"0000\"/></w:tblPr></w:tblPrChange></w:tblPr>"
            + "<w:tblGrid><w:gridCol w:w=\"1000\"/></w:tblGrid>"
            + "<w:tr><w:trPr><w:trPrChange w:id=\"2\" w:author=\"A\"><w:trPr><w:gridAfter w:val=\"0\"/>"
            + "</w:trPr></w:trPrChange></w:trPr>"
            + "<w:tc><w:tcPr><w:tcPrChange w:id=\"3\" w:author=\"A\"><w:tcPr><w:vAlign w:val=\"bottom\"/>"
            + "</w:tcPr></w:tcPrChange></w:tcPr><w:p/></w:tc></w:tr></w:tbl><w:p/>";

    @Test
    void propertyChangesAreWrittenLastInTheirProperties() throws IOException {
        String xml = documentXml(docx(CHANGES));
        assertTrue(xml.indexOf("</w:tblPrChange></w:tblPr>") > 0, xml);
        assertTrue(xml.indexOf("</w:trPrChange></w:trPr>") > 0, xml);
        assertTrue(xml.indexOf("</w:tcPrChange></w:tcPr>") > 0, xml);
    }

    @Test
    void acceptingDropsTheRecords() throws IOException {
        DocumentModel m = new DocumentModel(docx(CHANGES));
        m.acceptRevisions(null);
        String xml = documentXml(m.getDocument());
        assertEquals(-1, xml.indexOf("PrChange"), xml);
        assertEquals("Grid", ((Table) m.getDocument().blocks.get(0)).style());
    }

    @Test
    void rejectingRestoresWhatTheModelHolds() throws IOException {
        DocumentModel m = new DocumentModel(docx(CHANGES));
        m.rejectRevisions("3");
        Table t = (Table) m.getDocument().blocks.get(0);
        assertEquals(Table.CellFormat.BOTTOM, t.cellFormat(0, 0).verticalAlign);
        assertTrue(documentXml(m.getDocument()).indexOf("tblPrChange") > 0);
        m.rejectRevisions(null);
        t = (Table) m.getDocument().blocks.get(0);
        assertEquals("Plain", t.style());
        assertEquals(0, t.look());
        assertEquals(-1, documentXml(m.getDocument()).indexOf("PrChange"));
    }

    private static final String FULL = "<w:tbl><w:tblPr><w:tblStyle w:val=\"Grid\"/>"
            + "<w:tblPrChange w:id=\"7\" w:author=\"B\" w:date=\"2020-01-01T00:00:00Z\"><w:tblPr>"
            + "<w:jc w:val=\"center\"/><w:tblInd w:w=\"720\" w:type=\"dxa\"/>"
            + "<w:tblCellMar><w:left w:w=\"200\" w:type=\"dxa\"/></w:tblCellMar>"
            + "</w:tblPr></w:tblPrChange></w:tblPr>"
            + "<w:tblGrid><w:gridCol w:w=\"1000\"/></w:tblGrid>"
            + "<w:tr><w:trPr><w:trHeight w:val=\"400\"/><w:trPrChange w:id=\"8\" w:author=\"B\"><w:trPr>"
            + "<w:cantSplit/><w:trHeight w:val=\"600\"/><w:tblHeader/></w:trPr></w:trPrChange></w:trPr>"
            + "<w:tc><w:tcPr><w:shd w:val=\"clear\" w:color=\"auto\" w:fill=\"FF0000\"/>"
            + "<w:tcPrChange w:id=\"9\" w:author=\"B\"><w:tcPr><w:shd w:val=\"clear\" w:color=\"auto\""
            + " w:fill=\"00FF00\"/><w:textDirection w:val=\"btLr\"/></w:tcPr></w:tcPrChange></w:tcPr>"
            + "<w:p/></w:tc></w:tr>"
            + "<w:tr><w:tc><w:p/></w:tc></w:tr></w:tbl><w:p/>";

    @Test
    void rejectingRestoresTheWholeEarlierPropertySet() throws IOException {
        DocumentModel m = new DocumentModel(docx(FULL));
        m.rejectRevisions(null);
        Table t = (Table) m.getDocument().blocks.get(0);
        assertEquals("", t.style());
        assertEquals(0x00FF00, t.cellFormat(0, 0).shading);
        assertTrue(t.cellFormat(0, 0).isVertical());
        assertEquals(30f, t.rowHeight(0), 0.01f);
        assertEquals(1, t.headerRows);
        String xml = documentXml(m.getDocument());
        assertEquals(-1, xml.indexOf("PrChange"), xml);
        assertTrue(xml.indexOf("<w:jc w:val=\"center\"/>") > 0, xml);
        assertTrue(xml.indexOf("<w:tblInd w:w=\"720\"") > 0, xml);
        assertTrue(xml.indexOf("<w:tblCellMar>") > 0, xml);
        assertTrue(xml.indexOf("<w:cantSplit/>") > 0, xml);
        assertEquals(-1, xml.indexOf("FF0000"), xml);
    }

    @Test
    void acceptingKeepsTheCurrentPropertySet() throws IOException {
        DocumentModel m = new DocumentModel(docx(FULL));
        m.acceptRevisions(null);
        Table t = (Table) m.getDocument().blocks.get(0);
        assertEquals("Grid", t.style());
        assertEquals(0xFF0000, t.cellFormat(0, 0).shading);
        assertEquals(20f, t.rowHeight(0), 0.01f);
        assertEquals(0, t.headerRows);
        assertEquals(-1, documentXml(m.getDocument()).indexOf("PrChange"));
    }

    @Test
    void propertyChangesAreListedAsRevisions() throws IOException {
        DocumentModel m = new DocumentModel(docx(FULL));
        java.util.List<Revision> list = m.getRevisions();
        assertEquals(3, list.size(), list.toString());
        for (Revision r : list) {
            assertEquals(Revision.PROPERTY_CHANGE, r.kind);
            assertEquals("B", r.author);
        }
        m.rejectRevisions("8");
        assertEquals(2, m.getRevisions().size());
        m.acceptRevisions(null);
        assertEquals(0, m.getRevisions().size());
    }

    @Test
    void aRestyledTableDropsItsPropertyChange() throws IOException {
        Table t = (Table) docx(CHANGES).blocks.get(0);
        assertTrue(t.propChange().length() > 0);
        assertEquals("", t.withStyle("Other").propChange());
    }
}
