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

import com.codename1.junit.FormTest;
import com.codename1.junit.UITestBase;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/// Footnote and endnote numbering rules: the marks the layout draws, and the round trip of
/// Word's `w:footnotePr`/`w:endnotePr` and ODF's `text:notes-configuration`.
class NoteNumberingTest extends UITestBase {
    private static final NoteNumbering ROMAN = NoteNumbering.FOOTNOTES
            .withFormat(NoteNumbering.FORMAT_LOWER_ROMAN).withStart(3).withRestart(NoteNumbering.RESTART_SECTION);
    private static final NoteNumbering LETTERS = NoteNumbering.ENDNOTES
            .withFormat(NoteNumbering.FORMAT_UPPER_LETTER).withPosition(NoteNumbering.POSITION_SECTION_END);

    private static Paragraph withNote(String id, String kind) {
        Note n = new Note(id + "n", kind, null, DocumentLayoutTest.list(DocumentLayoutTest.para(id + "q", "x")));
        return new Paragraph(id, new RichText.Builder().append("t", TextStyle.DEFAULT)
                .append(n, TextStyle.DEFAULT).build());
    }

    private static List<String> marks(DocumentLayout l) {
        List<String> out = new ArrayList<String>();
        for (int p = 0; p < l.getPageCount(); p++) {
            for (LayoutItem i : DocumentLayoutTest.texts(l.getPage(p))) {
                if (i.paragraphId != null && i.paragraphId.length() == 2
                        && TextStyle.SUPERSCRIPT.equals(i.style.script)) {
                    out.add(i.text);
                }
            }
        }
        return out;
    }

    private static Document doc() {
        PageSpec big = new PageSpec(400, 400, 10, 10, 10, 10);
        List<Block> b = new ArrayList<Block>();
        b.add(withNote("a1", Note.FOOTNOTE));
        b.add(withNote("a2", Note.ENDNOTE));
        b.add(withNote("a3", Note.FOOTNOTE));
        b.add(new SectionBreak("s1", big, false));
        b.add(withNote("a4", Note.FOOTNOTE));
        return new Document(b, big.withNoteNumbering(ROMAN, LETTERS), null, 1000);
    }

    // the reference marks and the note bodies' own leading marks, in page order
    private static List<String> bodyMarks(DocumentLayout l) {
        List<String> out = new ArrayList<String>();
        for (int p = 0; p < l.getPageCount(); p++) {
            for (LayoutItem i : DocumentLayoutTest.texts(l.getPage(p))) {
                if (i.paragraphId != null && i.paragraphId.endsWith("q")
                        && TextStyle.SUPERSCRIPT.equals(i.style.script)) {
                    out.add(i.text);
                }
            }
        }
        return out;
    }

    private static float yOf(DocumentLayout l, String paragraph) {
        for (LayoutItem i : DocumentLayoutTest.texts(l.getPage(0))) {
            if (paragraph.equals(i.paragraphId)) {
                return i.y;
            }
        }
        return -1;
    }

    @FormTest
    void footnotesRestartOnEveryPage() {
        PageSpec big = new PageSpec(400, 400, 10, 10, 10, 10)
                .withNoteNumbering(NoteNumbering.FOOTNOTES.withRestart(NoteNumbering.RESTART_PAGE), null);
        List<Block> b = new ArrayList<Block>();
        b.add(withNote("a1", Note.FOOTNOTE));
        b.add(withNote("a2", Note.FOOTNOTE));
        b.add(new SectionBreak("s1", big, true));
        b.add(withNote("a3", Note.FOOTNOTE));
        DocumentLayout l = new DocumentLayout(new Document(b, big, null, 1000), DocumentLayoutTest.FIXED);
        assertEquals(2, l.getPageCount());
        assertEquals("[1, 2, 1]", marks(l).toString());
        assertEquals("[1, 2, 1]", bodyMarks(l).toString());
    }

    @FormTest
    void footnotesBeneathTextFollowTheLastLine() {
        PageSpec big = new PageSpec(400, 400, 10, 10, 10, 10);
        List<Block> b = new ArrayList<Block>();
        b.add(withNote("a1", Note.FOOTNOTE));
        DocumentLayout bottom = new DocumentLayout(new Document(b, big, null, 1000), DocumentLayoutTest.FIXED);
        DocumentLayout beneath = new DocumentLayout(new Document(b, big.withNoteNumbering(
                NoteNumbering.FOOTNOTES.withPosition(NoteNumbering.POSITION_BENEATH_TEXT), null), null, 1000),
                DocumentLayoutTest.FIXED);
        assertTrue(yOf(bottom, "a1q") > 300, "bottom " + yOf(bottom, "a1q"));
        assertTrue(yOf(beneath, "a1q") < 100, "beneath " + yOf(beneath, "a1q"));
    }

    @FormTest
    void sectionEndEndnotesCloseTheirSection() {
        PageSpec big = new PageSpec(400, 400, 10, 10, 10, 10);
        List<Block> b = new ArrayList<Block>();
        b.add(withNote("a1", Note.ENDNOTE));
        b.add(new SectionBreak("s1", big, false));
        b.add(DocumentLayoutTest.para("a2", "after"));
        DocumentLayout atEnd = new DocumentLayout(new Document(b, big, null, 1000), DocumentLayoutTest.FIXED);
        DocumentLayout atSection = new DocumentLayout(new Document(b, big.withNoteNumbering(null, LETTERS),
                null, 1000), DocumentLayoutTest.FIXED);
        assertTrue(yOf(atEnd, "a1q") > yOf(atEnd, "a2"));
        assertTrue(yOf(atSection, "a1q") < yOf(atSection, "a2"));
    }

    @FormTest
    void marksFollowFormatStartAndSectionRestart() {
        DocumentLayout l = new DocumentLayout(doc(), DocumentLayoutTest.FIXED);
        assertEquals("[iii, A, iv, iii]", marks(l).toString());
        assertEquals("**", NoteNumbering.FOOTNOTES.withFormat(NoteNumbering.FORMAT_SYMBOLS).mark(4));
    }

    @FormTest
    void docxKeepsTheRules() throws Exception {
        Document back = roundTrip(doc(), Document.Format.DOCX);
        assertEquals(ROMAN, back.page.footnoteNumbering());
        assertEquals(LETTERS, back.page.endnoteNumbering());
    }

    @FormTest
    void odtKeepsTheRules() throws Exception {
        Document back = roundTrip(doc(), Document.Format.ODT);
        assertEquals(ROMAN.withRestart(NoteNumbering.RESTART_SECTION), back.page.footnoteNumbering());
        assertEquals(LETTERS.withPosition(NoteNumbering.POSITION_DOCUMENT_END), back.page.endnoteNumbering());
        assertNull(roundTrip(new Document(), Document.Format.ODT).page.footnoteNumbering());
    }

    private static Document roundTrip(Document d, Document.Format f) throws Exception {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        d.write(out, f);
        return Document.read(new ByteArrayInputStream(out.toByteArray()), f);
    }
}
