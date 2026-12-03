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
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/// Tracked changes on paragraph marks and whole table rows, deleted insertions, and the
/// non-breaking hyphen, read, written back and accepted or rejected.
class DocxMarkAndRowRevisionTest extends UITestBase {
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
        return null;
    }

    private static final String MARK = "<w:p><w:pPr><w:rPr><w:ins w:id=\"2\" w:author=\"A\""
            + " w:date=\"2015-06-19T17:00:00Z\"/></w:rPr></w:pPr><w:r><w:t>One</w:t></w:r></w:p>"
            + "<w:p><w:r><w:t>Two</w:t></w:r></w:p>";

    @Test
    void aParagraphMarkInsertionIsKeptWithItsDate() throws IOException {
        Document d = docx(MARK);
        Revision r = DocumentModel.markRevision((Paragraph) d.blocks.get(0));
        assertNotNull(r);
        assertEquals(Revision.INSERT, r.kind);
        assertEquals("2015-06-19T17:00:00Z", r.date);
        String xml = documentXml(d);
        assertTrue(xml.indexOf("<w:ins w:id=\"2\" w:author=\"A\" w:date=\"2015-06-19T17:00:00Z\"/>") > 0, xml);
    }

    @Test
    void acceptingAMarkInsertionKeepsTheParagraphs() throws IOException {
        DocumentModel m = new DocumentModel(docx(MARK));
        assertEquals(1, m.acceptRevisions(null));
        Document d = m.getDocument();
        assertEquals(2, d.blocks.size());
        assertNull(DocumentModel.markRevision((Paragraph) d.blocks.get(0)));
        assertEquals(-1, documentXml(d).indexOf("<w:ins "));
    }

    @Test
    void rejectingAMarkInsertionJoinsTheNextParagraph() throws IOException {
        DocumentModel m = new DocumentModel(docx(MARK));
        m.rejectRevisions(null);
        Document d = m.getDocument();
        assertEquals(1, d.blocks.size());
        assertEquals("OneTwo", ((Paragraph) d.blocks.get(0)).text.toString());
    }

    private static final String ROWS = "<w:tbl><w:tblGrid><w:gridCol w:w=\"2000\"/></w:tblGrid>"
            + "<w:tr><w:tc><w:p><w:r><w:t>A</w:t></w:r></w:p></w:tc></w:tr>"
            + "<w:tr><w:trPr><w:ins w:id=\"7\" w:author=\"B\" w:date=\"2020-01-01T00:00:00Z\"/></w:trPr>"
            + "<w:tc><w:p><w:r><w:t>B</w:t></w:r></w:p></w:tc></w:tr>"
            + "<w:tr><w:trPr><w:del w:id=\"8\" w:author=\"B\"/></w:trPr>"
            + "<w:tc><w:p><w:r><w:t>C</w:t></w:r></w:p></w:tc></w:tr></w:tbl><w:p/>";

    @Test
    void rowRevisionsAreReadAndWrittenBack() throws IOException {
        Document d = docx(ROWS);
        Table t = (Table) d.blocks.get(0);
        assertNull(t.getRowRevision(0));
        assertEquals(Revision.INSERT, t.getRowRevision(1).kind);
        assertEquals(Revision.DELETE, t.getRowRevision(2).kind);
        String xml = documentXml(d);
        assertTrue(xml.indexOf("<w:ins w:id=\"7\" w:author=\"B\" w:date=\"2020-01-01T00:00:00Z\"/></w:trPr>") > 0, xml);
        assertTrue(xml.indexOf("<w:del w:id=\"8\" w:author=\"B\"/></w:trPr>") > 0, xml);
    }

    @Test
    void acceptingRowRevisionsDropsTheDeletedRow() throws IOException {
        DocumentModel m = new DocumentModel(docx(ROWS));
        m.acceptRevisions(null);
        Table t = (Table) m.getDocument().blocks.get(0);
        assertEquals(2, t.rows());
        assertNull(t.getRowRevision(1));
        assertEquals(-1, documentXml(m.getDocument()).indexOf("<w:ins "));
    }

    @Test
    void rejectingOneRowInsertionDropsThatRowOnly() throws IOException {
        DocumentModel m = new DocumentModel(docx(ROWS));
        m.rejectRevisions("7");
        Table t = (Table) m.getDocument().blocks.get(0);
        assertEquals(2, t.rows());
        assertEquals(Revision.DELETE, t.getRowRevision(1).kind);
    }

    private static final String CELLS = "<w:tbl><w:tblGrid><w:gridCol w:w=\"1000\"/>"
            + "<w:gridCol w:w=\"1000\"/><w:gridCol w:w=\"1000\"/>"
            + "<w:tblGridChange w:id=\"20\"><w:tblGrid><w:gridCol w:w=\"1500\"/>"
            + "<w:gridCol w:w=\"1500\"/><w:gridCol w:w=\"1500\"/></w:tblGrid></w:tblGridChange></w:tblGrid>"
            + "<w:tr><w:tc><w:p><w:r><w:t>A</w:t></w:r></w:p></w:tc>"
            + "<w:tc><w:tcPr><w:cellIns w:id=\"21\" w:author=\"B\" w:date=\"2020-01-01T00:00:00Z\"/></w:tcPr>"
            + "<w:p><w:r><w:t>B</w:t></w:r></w:p></w:tc>"
            + "<w:tc><w:tcPr><w:vAlign w:val=\"center\"/><w:cellDel w:id=\"22\" w:author=\"B\"/></w:tcPr>"
            + "<w:p><w:r><w:t>C</w:t></w:r></w:p></w:tc></w:tr></w:tbl><w:p/>";

    @Test
    void cellRevisionsAndGridChangeAreWrittenBackInSchemaOrder() throws IOException {
        Document d = docx(CELLS);
        Table t = (Table) d.blocks.get(0);
        assertNull(t.cellFormat(0, 0).getRevision());
        assertEquals(Revision.INSERT, t.cellFormat(0, 1).getRevision().kind);
        assertEquals(Revision.DELETE, t.cellFormat(0, 2).getRevision().kind);
        String xml = documentXml(d);
        assertTrue(xml.indexOf("<w:cellIns w:id=\"21\" w:author=\"B\" w:date=\"2020-01-01T00:00:00Z\"/></w:tcPr>") > 0, xml);
        assertTrue(xml.indexOf("<w:vAlign w:val=\"center\"/><w:cellDel w:id=\"22\" w:author=\"B\"/></w:tcPr>") > 0, xml);
        assertTrue(xml.indexOf("</w:tblGridChange></w:tblGrid>") > 0, xml);
    }

    @Test
    void aCellRevisionFollowsAnInsertedColumn() throws IOException {
        Table t = ((Table) docx(CELLS).blocks.get(0)).insertColumn(0);
        assertNull(t.cellFormat(0, 0).getRevision());
        assertEquals(Revision.INSERT, t.cellFormat(0, 2).getRevision().kind);
        assertEquals(Revision.DELETE, t.cellFormat(0, 3).getRevision().kind);
    }

    @Test
    void changedWidthsDropTheGridChange() throws IOException {
        Table read = (Table) docx(CELLS).blocks.get(0);
        assertTrue(read.gridChange().length() > 0);
        assertEquals("", read.withColumnWidths(10, 20, 30).gridChange());
        assertTrue(read.insertRow(0).gridChange().length() > 0);
    }

    @Test
    void acceptingCellRevisionsDropsTheDeletedCell() throws IOException {
        DocumentModel m = new DocumentModel(docx(CELLS));
        m.acceptRevisions(null);
        Table t = (Table) m.getDocument().blocks.get(0);
        assertEquals("A", t.cellText(0, 0));
        assertEquals("B", t.cellText(0, 1));
        assertEquals("", t.cellText(0, 2));
        assertNull(t.cellFormat(0, 1).getRevision());
        String xml = documentXml(m.getDocument());
        assertEquals(-1, xml.indexOf("w:cellIns"), xml);
        assertEquals(-1, xml.indexOf("tblGridChange"), xml);
    }

    @Test
    void rejectingCellRevisionsDropsTheInsertedCellAndRestoresTheGrid() throws IOException {
        DocumentModel m = new DocumentModel(docx(CELLS));
        m.rejectRevisions(null);
        Table t = (Table) m.getDocument().blocks.get(0);
        assertEquals("A", t.cellText(0, 0));
        assertEquals("C", t.cellText(0, 1));
        assertNull(t.cellFormat(0, 1).getRevision());
        assertEquals(75f, t.columnWidths().get(0).floatValue(), 0.01f);
    }

    @Test
    void aDeletedInsertionKeepsBothChanges() throws IOException {
        String body = "<w:p><w:ins w:id=\"0\" w:author=\"A\"><w:del w:id=\"1\" w:author=\"A\">"
                + "<w:r><w:delText>must</w:delText></w:r></w:del></w:ins><w:r><w:t> go</w:t></w:r></w:p>";
        String xml = documentXml(docx(body));
        assertTrue(xml.indexOf("<w:ins w:id=\"0\" w:author=\"A\"><w:del w:id=\"1\" w:author=\"A\">") > 0, xml);
        DocumentModel m = new DocumentModel(docx(body));
        m.rejectRevisions("1");
        Paragraph p = (Paragraph) m.getDocument().blocks.get(0);
        assertEquals("must go", p.text.toString());
        assertEquals(Revision.INSERT, p.text.styleAt(0).revision.kind);
        m = new DocumentModel(docx(body));
        m.rejectRevisions(null);
        assertEquals(" go", ((Paragraph) m.getDocument().blocks.get(0)).text.toString());
    }

    @Test
    void aNonBreakingHyphenRoundTrips() throws IOException {
        Document d = docx("<w:p><w:r><w:t>a</w:t><w:noBreakHyphen/><w:t>b</w:t></w:r></w:p>");
        assertEquals("a" + (char) 0x2011 + "b", ((Paragraph) d.blocks.get(0)).text.toString());
        assertTrue(documentXml(d).indexOf("<w:noBreakHyphen/>") > 0);
    }
}
