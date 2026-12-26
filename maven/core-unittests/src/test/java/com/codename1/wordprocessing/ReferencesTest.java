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

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/// Citations and sources, captions, index and authority entries, comment replies, editing
/// restrictions and document comparison: the model, the codecs and undo.
class ReferencesTest extends UITestBase {
    private static final Source KNUTH = new Source("Knu68", Source.BOOK, "Donald Knuth",
            "The Art of Computer Programming", "1968", "Addison-Wesley", null);
    private static final Source WEB = new Source("Cn1", Source.WEB, null, "Codename One", "2026",
            null, "https://www.codenameone.com/");

    static Document roundTrip(Document d, Document.Format f) throws Exception {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        d.write(out, f);
        return Document.read(new ByteArrayInputStream(out.toByteArray()), f);
    }

    /// A document with a citation, a caption, an index entry, an authority, a reply thread and
    /// a restriction.
    static Document sample() {
        List<Block> b = new ArrayList<Block>();
        TextStyle st = TextStyle.DEFAULT;
        b.add(new Paragraph("p1", new RichText.Builder().append("As shown ", st)
                .append(DocumentReferences.citation(KNUTH, "APA", 1), st)
                .append(" sorting", st).append(DocumentReferences.indexEntry("sorting"), st)
                .append(" is old", st).append(DocumentReferences.authority("Brown v. Board", 1), st)
                .append(".", st).build()));
        b.add(DocumentReferences.caption("p2", "Figure", 1, "A tree"));
        List<Comment> comments = new ArrayList<Comment>();
        comments.add(new Comment("c1", "Ada", null, "Why?", false, "p1", 0, "p1", 2));
        comments.add(new Comment("c2", "Bob", null, "Because", true, "p1", 0, "p1", 2, "c1"));
        List<Source> sources = new ArrayList<Source>();
        sources.add(KNUTH);
        sources.add(WEB);
        return new Document(b, null, "Refs", 10, comments, false).withSources(sources)
                .withProtection(Document.READ_ONLY);
    }

    private static Field field(Document d, String id, String type) {
        Paragraph p = null;
        for (Paragraph x : DocumentReferences.paragraphs(d)) {
            if (x.id.equals(id) || id == null && p == null) {
                p = x;
            }
        }
        assertNotNull(p, id);
        for (int i = 0; i < p.text.length(); i++) {
            Inline o = p.text.objectAt(i);
            if (o instanceof Field && type.equals(((Field) o).type())) {
                return (Field) o;
            }
        }
        return null;
    }

    @Test
    void nativeKeepsEverything() throws Exception {
        Document d = sample();
        assertEquals(d, roundTrip(d, Document.Format.NATIVE));
    }

    @Test
    void docxKeepsSourcesRepliesRestrictionAndFields() throws Exception {
        Document d = roundTrip(sample(), Document.Format.DOCX);
        assertEquals(Document.READ_ONLY, d.protection);
        assertEquals(2, d.sources.size());
        Source k = d.source("Knu68");
        assertEquals(KNUTH.title, k.title);
        assertEquals(KNUTH.author, k.author);
        assertEquals("1968", k.year);
        assertEquals(Source.WEB, d.source("Cn1").type);
        assertEquals("https://www.codenameone.com/", d.source("Cn1").url);
        assertEquals(2, d.comments.size());
        Comment reply = d.comments.get(1);
        assertEquals(d.comments.get(0).id, reply.parentId);
        assertTrue(reply.resolved);
        assertFalse(d.comments.get(0).resolved);
        Paragraph p1 = (Paragraph) d.blocks.get(0);
        Field cite = field(d, p1.id, "CITATION");
        assertEquals("(Knuth, 1968)", cite.result);
        assertEquals("sorting", DocumentReferences.argument(field(d, p1.id, "XE")));
        assertEquals("Brown v. Board", DocumentReferences.switchValue(field(d, p1.id, "TA"), 'l'));
        Paragraph cap = (Paragraph) d.blocks.get(1);
        assertEquals(DocumentReferences.CAPTION, cap.style);
        assertEquals("Figure 1: A tree", cap.text.displayText());
    }

    @Test
    void odtKeepsCitedSourcesRepliesAndFields() throws Exception {
        Document d = roundTrip(sample(), Document.Format.ODT);
        // ODF keeps a source on the marks that cite it, so only the cited one comes back
        assertEquals(1, d.sources.size());
        assertEquals(KNUTH.title, d.source("Knu68").title);
        assertEquals(KNUTH.publisher, d.source("Knu68").publisher);
        Paragraph p1 = (Paragraph) d.blocks.get(0);
        assertEquals("CITATION Knu68", field(d, p1.id, "CITATION").instruction);
        assertEquals("sorting", DocumentReferences.argument(field(d, p1.id, "XE")));
        assertNotNull(field(d, p1.id, "TA"));
        Paragraph cap = (Paragraph) d.blocks.get(1);
        assertEquals("Figure", DocumentReferences.argument(field(d, cap.id, "SEQ")));
        assertEquals(2, d.comments.size());
        assertEquals(d.comments.get(0).id, d.comments.get(1).parentId);
        assertTrue(d.comments.get(1).resolved);
    }

    @Test
    void foreignOdtMarksBecomeFields() throws Exception {
        Document d = roundTrip(sample(), Document.Format.ODT);
        String xml = d.toString(Document.Format.HTML);
        assertTrue(xml.indexOf("(Knuth, 1968)") >= 0, xml);
    }

    @Test
    void repliesGoWithTheirThreadAndUndo() {
        DocumentModel m = new DocumentModel(sample());
        Comment r = m.replyToComment("c2", "And then?");
        assertNotNull(r);
        assertEquals("c2", r.parentId);
        assertEquals(3, m.getDocument().comments.size());
        assertTrue(m.removeComment("c1"));
        assertTrue(m.getDocument().comments.isEmpty());
        m.undo();
        assertEquals(3, m.getDocument().comments.size());
        assertNull(m.replyToComment("nope", "x"));
    }

    @Test
    void anchorsMoveWithoutLosingTheParent() {
        DocumentModel m = new DocumentModel(sample());
        m.insertText(new TextPosition("p1", 0), "Well, ", TextStyle.DEFAULT);
        Comment reply = m.getDocument().comment("c2");
        assertEquals("c1", reply.parentId);
        assertEquals(6, reply.start);
    }

    @Test
    void restrictionAndSourcesAreUndoable() {
        DocumentModel m = new DocumentModel(new Document());
        m.setDocument(m.getDocument().withProtection(Document.COMMENTS_ONLY));
        List<Source> s = new ArrayList<Source>();
        s.add(WEB);
        m.setDocument(m.getDocument().withSources(s));
        assertEquals(WEB, m.getDocument().source("Cn1"));
        m.undo();
        assertTrue(m.getDocument().sources.isEmpty());
        assertEquals(Document.COMMENTS_ONLY, m.getDocument().protection);
        m.undo();
        assertEquals(Document.NO_PROTECTION, m.getDocument().protection);
    }

    @Test
    void generatedTablesListTheirMarks() {
        DocumentModel m = new DocumentModel(sample());
        m.insertBlock(2, DocumentReferences.caption(m.newId('p'), "Figure",
                DocumentReferences.nextNumber(m.getDocument(), "Figure"), "A graph"));
        assertEquals(3, DocumentReferences.nextNumber(m.getDocument(), "Figure"));
        List<Paragraph> tof = DocumentReferences.tableOfFigures(m, "Figure", null);
        assertEquals(2, tof.size());
        assertEquals("Figure 2: A graph\t1", tof.get(1).text.plainText());
        DocumentReferences.replace(m, DocumentReferences.TABLE_OF_FIGURES, tof, 0);
        assertTrue(DocumentReferences.has(m.getDocument(), DocumentReferences.TABLE_OF_FIGURES));
        // replacing again keeps one table, where the old one was
        DocumentReferences.replace(m, DocumentReferences.TABLE_OF_FIGURES,
                DocumentReferences.tableOfFigures(m, "Figure", null), 5);
        assertEquals(DocumentReferences.TABLE_OF_FIGURES, ((Paragraph) m.getBlock(0)).style);
        assertEquals(DocumentReferences.TABLE_OF_FIGURES, ((Paragraph) m.getBlock(1)).style);
        assertFalse(((Paragraph) m.getBlock(2)).style.startsWith(DocumentReferences.TABLE_OF_FIGURES));

        List<Paragraph> index = DocumentReferences.index(m, null);
        assertEquals(1, index.size());
        assertEquals("sorting, 1", index.get(0).text.plainText());
        List<Paragraph> toa = DocumentReferences.tableOfAuthorities(m, null);
        assertEquals("Cases", toa.get(0).text.plainText());
        assertEquals("Brown v. Board\t1", toa.get(1).text.plainText());
        List<Paragraph> bib = DocumentReferences.bibliography(m, "APA");
        assertEquals("References", bib.get(0).text.plainText());
        assertEquals("Donald Knuth (1968). The Art of Computer Programming. Addison-Wesley.",
                bib.get(1).text.plainText());
    }

    @Test
    void captionsRenumberAndCitationsRestyle() {
        DocumentModel m = new DocumentModel(sample());
        m.insertBlock(1, DocumentReferences.caption(m.newId('p'), "Figure", 1, "First"));
        assertEquals(1, DocumentReferences.renumber(m));
        assertEquals("Figure 2: A tree", ((Paragraph) m.getBlock(2)).text.displayText());
        assertEquals("APA", DocumentReferences.citationStyle(m.getDocument()));
        DocumentReferences.replace(m, DocumentReferences.BIBLIOGRAPHY,
                DocumentReferences.bibliography(m, "APA"), m.size());
        DocumentReferences.restyleCitations(m, "IEEE");
        assertEquals("IEEE", DocumentReferences.citationStyle(m.getDocument()));
        assertEquals("[1]", field(m.getDocument(), "p1", "CITATION").result);
        Paragraph last = (Paragraph) m.getBlock(m.size() - 1);
        assertTrue(last.text.plainText().startsWith("[1] Donald Knuth"), last.text.plainText());
        m.undo();
        assertEquals("APA", DocumentReferences.citationStyle(m.getDocument()));
    }

    @Test
    void sourceStyles() {
        assertEquals("(Knuth)", KNUTH.citation("MLA", 1));
        assertEquals("[2]", KNUTH.citation("IEEE", 2));
        assertEquals("(Codename One, 2026)", WEB.citation());
        assertTrue(WEB.entry("APA", 1).endsWith("https://www.codenameone.com/"));
    }

    @Test
    void compareMarksWordChangesAsRevisions() {
        List<Block> a = new ArrayList<Block>();
        a.add(new Paragraph("p1", RichText.of("The quick brown fox")));
        a.add(new Paragraph("p2", RichText.of("Unchanged line")));
        a.add(new Paragraph("p3", RichText.of("Gone soon")));
        List<Block> b = new ArrayList<Block>();
        b.add(new Paragraph("p1", RichText.of("The slow brown fox")));
        b.add(new Paragraph("p2", RichText.of("Unchanged line")));
        b.add(new Paragraph("p4", RichText.of("Brand new")));
        Document original = new Document(a, null, null, 10);
        Document revised = new Document(b, null, null, 10);
        Document diff = DocumentCompare.compare(original, revised, "Eve", null);
        DocumentModel m = new DocumentModel(diff);
        assertFalse(m.getRevisions().isEmpty());
        Paragraph first = (Paragraph) diff.blocks.get(0);
        assertEquals("The quick slow brown fox", first.text.plainText());
        assertTrue(first.text.styleAt(4).revision.isDeletion());
        assertFalse(first.text.styleAt(10).revision.isDeletion());
        assertNull(first.text.styleAt(0).revision);
        assertEquals("Eve", first.text.styleAt(10).revision.author);

        m.acceptRevisions(null);
        assertEquals(revised.plainText(), m.getDocument().plainText());
        DocumentModel r = new DocumentModel(diff);
        r.rejectRevisions(null);
        assertEquals(original.plainText(), r.getDocument().plainText());
    }

    @Test
    void combineKeepsBothReviewersComments() {
        Document mine = sample();
        List<Block> b = new ArrayList<Block>(mine.blocks);
        b.add(new Paragraph("p9", RichText.of("Their addition")));
        List<Comment> theirs = new ArrayList<Comment>();
        theirs.add(new Comment("c7", "Cy", null, "Mine too", false, "p9", 0, "p9", 3));
        Document other = new Document(b, null, null, 20, theirs, false);
        Document c = DocumentCompare.combine(mine, other, "Cy");
        assertEquals(3, c.comments.size());
        assertEquals(Document.READ_ONLY, c.protection);
        assertEquals(2, c.sources.size());
        assertNotNull(new DocumentModel(c).getRevisions());
        assertFalse(new DocumentModel(c).getRevisions().isEmpty());
    }

    @Test
    void layoutAndPdfShowCaptionsAndCitations() throws Exception {
        Document d = sample();
        DocumentLayout layout = new DocumentLayout(d, new PdfMeasurer(), d.page);
        assertTrue(layout.getPageCount() > 0);
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        PdfExport.write(d, out);
        assertTrue(out.size() > 0);
    }

    @Test
    void markupModesShowFinalOrOriginalReadOnly() {
        List<Block> b = new ArrayList<Block>();
        b.add(new Paragraph("p1", RichText.of("Hello")));
        DocumentModel m = new DocumentModel(new Document(b, null, null, 10));
        m.setTrackChanges(true);
        m.insertText(new TextPosition("p1", 5), " world", TextStyle.DEFAULT);
        DocumentView v = new DocumentView(m);
        assertEquals(DocumentView.MARKUP_ALL, v.getMarkup());
        assertTrue(v.isEditable());
        v.setMarkup(DocumentView.MARKUP_ORIGINAL);
        assertFalse(v.isEditable());
        assertNotNull(v.getLayout());
        v.setMarkup(DocumentView.MARKUP_NONE);
        assertFalse(v.isEditable());
        v.setMarkup(DocumentView.MARKUP_SIMPLE);
        assertTrue(v.isEditable());
        v.setMarkup("bogus");
        assertEquals(DocumentView.MARKUP_ALL, v.getMarkup());
        v.setShowComments(false);
        assertFalse(v.isShowComments());
    }
}
