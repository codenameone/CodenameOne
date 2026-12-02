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
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/// A comment anchored in a section's empty closing paragraph keeps its place; tracked
/// formatting changes are accepted and rejected (and undone); the native format carries the
/// fields DOCX and ODT reading put on the model.
class DocxFormatRevisionAndNativeCarryTest extends UITestBase {
    private static final String NS = " xmlns:w=\"http://schemas.openxmlformats.org/wordprocessingml/2006/main\"";
    private static final String COMMENTS = "<w:comments" + NS + "><w:comment w:id=\"0\" w:author=\"A\">"
            + "<w:p><w:r><w:t>Note</w:t></w:r></w:p></w:comment></w:comments>";

    private static Document docx(String body) throws IOException {
        return DocxFormatTest.read(DocxFormatTest.zip(new String[] {"word/document.xml", "word/comments.xml"},
                new String[] {"<w:document" + NS + "><w:body>" + body + "</w:body></w:document>", COMMENTS}));
    }

    private static Paragraph first(Document d) {
        for (Block b : d.blocks) {
            if (b instanceof Paragraph) {
                return (Paragraph) b;
            }
        }
        throw new AssertionError("no paragraph");
    }

    @Test
    void aCommentInASectionsEmptyParagraphKeepsItsPlace() throws IOException {
        Document d = docx("<w:p><w:pPr><w:sectPr><w:type w:val=\"continuous\"/></w:sectPr></w:pPr>"
                + "<w:r><w:commentReference w:id=\"0\"/></w:r></w:p><w:p><w:r><w:t>Next</w:t></w:r></w:p>"
                + "<w:sectPr/>");
        assertEquals(1, d.comments.size());
        String at = d.comments.get(0).startId;
        boolean found = false;
        for (Block b : d.blocks) {
            found |= b instanceof Paragraph && at.equals(b.id());
        }
        assertTrue(found, "the comment's paragraph is in the document");
        ByteArrayOutputStream o = new ByteArrayOutputStream();
        d.write(o, Document.Format.DOCX);
        assertEquals(1, DocxFormatTest.read(o.toByteArray()).comments.size());
    }

    private static final String RUN_CHANGE = "<w:p><w:r><w:rPr><w:b/><w:rPrChange w:id=\"5\" w:author=\"A\">"
            + "<w:rPr><w:i/></w:rPr></w:rPrChange></w:rPr><w:t>Hi</w:t></w:r></w:p>";

    @Test
    void rejectingARunFormatChangeRestoresTheOldPropertiesAndUndoes() throws IOException {
        DocumentModel m = new DocumentModel(docx(RUN_CHANGE));
        TextStyle s = first(m.getDocument()).text.styleAt(0);
        assertTrue(s.bold);
        assertTrue(s.formatChange.length() > 0);
        assertTrue(m.rejectRevisions(null) > 0);
        TextStyle r = first(m.getDocument()).text.styleAt(0);
        assertFalse(r.bold);
        assertTrue(r.italic);
        assertEquals("", r.formatChange);
        assertTrue(m.undo());
        TextStyle u = first(m.getDocument()).text.styleAt(0);
        assertTrue(u.bold);
        assertTrue(u.formatChange.length() > 0);
        assertEquals(0, m.rejectRevisions("other"));
    }

    @Test
    void acceptingARunFormatChangeDropsTheRecord() throws IOException {
        DocumentModel m = new DocumentModel(docx(RUN_CHANGE));
        assertTrue(m.acceptRevisions("5") > 0);
        TextStyle s = first(m.getDocument()).text.styleAt(0);
        assertTrue(s.bold);
        assertFalse(s.italic);
        assertEquals("", s.formatChange);
        assertTrue(m.undo());
        assertTrue(first(m.getDocument()).text.styleAt(0).formatChange.length() > 0);
    }

    private static final String PARA_CHANGE = "<w:p><w:pPr><w:jc w:val=\"center\"/><w:pPrChange w:id=\"6\""
            + " w:author=\"A\"><w:pPr><w:jc w:val=\"right\"/></w:pPr></w:pPrChange></w:pPr>"
            + "<w:r><w:t>Hi</w:t></w:r></w:p>";

    @Test
    void paragraphFormatChangesAreRejectedAndAccepted() throws IOException {
        DocumentModel m = new DocumentModel(docx(PARA_CHANGE));
        assertEquals(Paragraph.CENTER, first(m.getDocument()).align);
        assertTrue(m.rejectRevisions(null) > 0);
        Paragraph r = first(m.getDocument());
        assertEquals(Paragraph.RIGHT, r.align);
        assertEquals("", r.formatChange());
        assertEquals("Hi", r.text.toString());
        assertTrue(m.undo());
        assertEquals(Paragraph.CENTER, first(m.getDocument()).align);
        assertTrue(m.acceptRevisions(null) > 0);
        Paragraph a = first(m.getDocument());
        assertEquals(Paragraph.CENTER, a.align);
        assertEquals("", a.formatChange());
    }

    @Test
    void acceptingAParagraphOnlyFormatChangeIsOneUndoStep() throws IOException {
        DocumentModel m = new DocumentModel(docx(PARA_CHANGE));
        assertTrue(m.acceptRevisions("6") > 0);
        assertEquals("", first(m.getDocument()).formatChange());
        assertTrue(m.undo());
        assertTrue(first(m.getDocument()).formatChange().length() > 0);
        assertTrue(m.redo());
        assertEquals("", first(m.getDocument()).formatChange());
    }

    @Test
    void rejectAfterANativeReloadRestoresTheOldFormat() throws IOException {
        String both = "<w:p><w:pPr><w:jc w:val=\"center\"/><w:pPrChange w:id=\"6\" w:author=\"A\">"
                + "<w:pPr><w:jc w:val=\"right\"/></w:pPr></w:pPrChange></w:pPr><w:r><w:rPr><w:b/>"
                + "<w:rPrChange w:id=\"5\" w:author=\"A\"><w:rPr><w:i/></w:rPr></w:rPrChange></w:rPr>"
                + "<w:t>Hi</w:t></w:r></w:p>";
        Document d = nativeRoundTrip(docx(both));
        Paragraph p = first(d);
        assertNotNull(p.formatBefore());
        assertNotNull(p.text.styleAt(0).formatBefore());
        DocumentModel m = new DocumentModel(d);
        assertTrue(m.rejectRevisions(null) > 0);
        Paragraph r = first(m.getDocument());
        assertEquals(Paragraph.RIGHT, r.align);
        assertEquals("Hi", r.text.toString());
        assertFalse(r.text.styleAt(0).bold);
        assertTrue(r.text.styleAt(0).italic);
    }

    @Test
    void rejectingAParagraphChangeRestoresTheOldList() throws IOException {
        String numbering = "<w:numbering" + NS + "><w:abstractNum w:abstractNumId=\"0\"><w:lvl w:ilvl=\"0\">"
                + "<w:numFmt w:val=\"bullet\"/><w:lvlText w:val=\"o\"/></w:lvl></w:abstractNum>"
                + "<w:num w:numId=\"1\"><w:abstractNumId w:val=\"0\"/></w:num></w:numbering>";
        String body = "<w:p><w:pPr><w:pPrChange w:id=\"6\" w:author=\"A\"><w:pPr><w:numPr>"
                + "<w:ilvl w:val=\"0\"/><w:numId w:val=\"1\"/></w:numPr></w:pPr></w:pPrChange></w:pPr>"
                + "<w:r><w:t>Hi</w:t></w:r></w:p>";
        Document d = DocxFormatTest.read(DocxFormatTest.zip(new String[] {"word/document.xml",
                "word/numbering.xml"}, new String[] {"<w:document" + NS + "><w:body>" + body
                + "</w:body></w:document>", numbering}));
        DocumentModel m = new DocumentModel(d);
        assertEquals(Paragraph.NO_LIST, first(m.getDocument()).list);
        assertTrue(m.rejectRevisions(null) > 0);
        assertEquals(Paragraph.BULLET, first(m.getDocument()).list);
    }

    private static Document nativeRoundTrip(Document d) throws IOException {
        ByteArrayOutputStream o = new ByteArrayOutputStream();
        d.write(o, Document.Format.NATIVE);
        return Document.read(new ByteArrayInputStream(o.toByteArray()), Document.Format.NATIVE);
    }

    @Test
    void theNativeFormatCarriesEveryKeptField() throws IOException {
        TextStyle base = new TextStyle("Serif", 12, 0, false, false, false, false,
                TextStyle.NO_BACKGROUND, null, null, new Revision("r1", Revision.MOVE_FROM, "A", "", "move1"));
        TextStyle s = base.withHighlight("yellow", 0xffff00).withWrap("<w:smartTag w:element=\"x\">")
                .withMarkup("<w:lang w:val=\"fr-FR\"/>").withLinkField("HYPERLINK \"x\"")
                .withFormatChange("<w:rPrChange w:id=\"1\" w:author=\"A\"><w:rPr/></w:rPrChange>");
        Field f = new Field("PAGE", "1", false).withOdfElement("text:page-number", " text:select-page=\"current\"")
                .withDocxSimple(true);
        RichText.Builder t = new RichText.Builder();
        t.append("Hi", s);
        t.append(f, base);
        Paragraph p = new Paragraph("p1", "Normal", Paragraph.LEFT, Paragraph.NO_LIST, 0, 0, 0, 8, 0, 1.15f,
                false, false, t.build()).withOdfMarkText("<style:text-properties fo:color=\"#ff0000\"/>")
                .withFormatChange("<w:pPrChange w:id=\"2\" w:author=\"A\"><w:pPr/></w:pPrChange>");
        List<List<Block>> row = new ArrayList<List<Block>>();
        List<Block> c0 = new ArrayList<Block>();
        c0.add(new Paragraph("p2", "Normal", Paragraph.LEFT, Paragraph.NO_LIST, 0, 0, 0, 8, 0, 1.15f,
                false, false, new RichText.Builder().build()));
        List<Block> c1 = new ArrayList<Block>();
        c1.add(new Paragraph("p3", "Normal", Paragraph.LEFT, Paragraph.NO_LIST, 0, 0, 0, 8, 0, 1.15f,
                false, false, new RichText.Builder().append("x", base).build()));
        row.add(c0);
        row.add(c1);
        List<List<List<Block>>> rows = new ArrayList<List<List<Block>>>();
        rows.add(row);
        List<Integer> skip = new ArrayList<Integer>();
        skip.add(Integer.valueOf(1));
        List<String> skipWidth = new ArrayList<String>();
        skipWidth.add("<w:wBefore w:w=\"500\" w:type=\"dxa\"/>");
        Table tb = new Table("t1", rows, new ArrayList<Table.Merge>(), 0).withRowsBefore(skip, skipWidth);
        tb = tb.withCellFormat(0, 1, tb.cellFormat(0, 1).withWritingMode("tb-rl").withDocxHideMark()
                .withDocxNoWrap());
        List<Block> blocks = new ArrayList<Block>();
        blocks.add(p);
        blocks.add(tb);
        Document d = new Document(blocks, PageSpec.A4, "T", 10);
        List<Comment> comments = new ArrayList<Comment>();
        comments.add(new Comment("c1", "A", null, "x", false, "p1", 0, "p1", 1)
                .withDurableId("0000ABCD", "2021-04-12T20:02:00Z"));
        List<Source> sources = new ArrayList<Source>();
        sources.add(new Source("Doe20", "Book", "Doe", "Things", "2020", null, null)
                .withMarkup("<b:Source><b:Tag>Doe20</b:Tag></b:Source>"));
        d = d.withComments(comments).withSources(sources);

        Document r = nativeRoundTrip(d);
        Paragraph rp = first(r);
        TextStyle rs = rp.text.styleAt(0);
        assertEquals("yellow", rs.highlight);
        assertEquals(0xffff00, rs.background);
        assertEquals(s.wrap, rs.wrap);
        assertEquals(s.markup, rs.markup);
        assertEquals(s.linkField, rs.linkField);
        assertEquals(s.formatChange, rs.formatChange);
        assertEquals(Revision.MOVE_FROM, rs.revision.kind);
        assertEquals("move1", rs.revision.name);
        Field rf = (Field) rp.text.objectAt(2);
        assertEquals("text:page-number", rf.odfElement);
        assertEquals(f.odfAttributes, rf.odfAttributes);
        assertTrue(rf.docxSimple);
        assertEquals(p.odfMarkText, rp.odfMarkText);
        assertEquals(p.formatChange(), rp.formatChange());
        Table rt = (Table) r.blocks.get(1);
        assertEquals(1, rt.gridBefore(0));
        assertEquals("<w:wBefore w:w=\"500\" w:type=\"dxa\"/>", rt.gridBeforeMarkup(0));
        Table.CellFormat cf = rt.cellFormat(0, 1);
        assertEquals("tb-rl", cf.getWritingMode());
        assertTrue(cf.docxHideMark);
        assertTrue(cf.docxNoWrap);
        Comment rc = r.comments.get(0);
        assertEquals("0000ABCD", rc.durableId);
        assertEquals("2021-04-12T20:02:00Z", rc.dateUtc);
        assertNotNull(r.sources.get(0).markup);
        assertEquals("<b:Source><b:Tag>Doe20</b:Tag></b:Source>", r.sources.get(0).markup);
    }
}
