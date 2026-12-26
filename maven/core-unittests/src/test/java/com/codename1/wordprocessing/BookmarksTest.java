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

import org.junit.jupiter.api.Test;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/// Bookmarks, cross-references, numbered equations and drop caps lay out, export and survive
/// every format.
class BookmarksTest {
    private static final Document.Format[] FORMATS = {Document.Format.NATIVE, Document.Format.DOCX,
            Document.Format.ODT};

    private static Document sample() {
        List<Block> b = new ArrayList<Block>();
        b.add(new Paragraph("h", RichText.of("Introduction")).withStyle("Heading1"));
        b.add(new Paragraph("d", RichText.of("Once upon a time there was a long paragraph that "
                + "wraps over several lines so that the drop cap has lines beside it to indent, "
                + "and then it keeps going for a while longer still.")).withDropCap(3, false));
        for (int i = 0; i < 60; i++) {
            b.add(new Paragraph("p" + i, RichText.of("Filler " + i)));
        }
        b.add(new Paragraph("t", RichText.of("Target text")));
        b.add(new Paragraph("r", RichText.of("See ")));
        return new Document(b, PageSpec.A4, "Marks", 100);
    }

    private static Document roundTrip(Document d, Document.Format f) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        d.write(out, f);
        return Document.read(new ByteArrayInputStream(out.toByteArray()), f);
    }

    private static Paragraph byText(Document d, String start) {
        for (Paragraph p : DocumentReferences.paragraphs(d)) {
            if (p.text.plainText().startsWith(start)) {
                return p;
            }
        }
        return null;
    }

    @Test
    void bookmarksAddFindDeleteAndRoundTrip() throws IOException {
        DocumentModel m = new DocumentModel(sample());
        assertEquals("Intro_part", Bookmarks.add(m, "t", "Intro part!"));
        assertNull(Bookmarks.add(m, "t", "9"));
        assertEquals("t", Bookmarks.find(m.getDocument(), "Intro_part").id);
        Bookmarks.add(m, "h", "Intro_part");
        assertEquals("h", Bookmarks.find(m.getDocument(), "Intro_part").id, "moved");
        assertEquals(1, Bookmarks.names(m.getDocument()).size());
        Bookmarks.add(m, "t", "Target");
        for (Document.Format f : FORMATS) {
            Document back = roundTrip(m.getDocument(), f);
            Paragraph t = Bookmarks.find(back, "Target");
            assertNotNull(t, f + " bookmark");
            assertEquals("Target text", t.text.plainText(), f.toString());
            assertNotNull(Bookmarks.find(back, "Intro_part"), f.toString());
        }
        assertTrue(Bookmarks.remove(m, "Target"));
        assertNull(Bookmarks.find(m.getDocument(), "Target"));
    }

    @Test
    void crossReferencesUpdate() throws IOException {
        DocumentModel m = new DocumentModel(sample());
        Bookmarks.add(m, "t", "Target");
        String head = Bookmarks.target(m, "h");
        assertTrue(head.startsWith("_Ref"));
        TextPosition at = new TextPosition("r", 4);
        at = m.insertObject(at, Bookmarks.reference("Target", Bookmarks.TEXT));
        at = m.insertObject(at, Bookmarks.reference("Target", Bookmarks.PAGE));
        m.insertObject(at, Bookmarks.reference(head, Bookmarks.TEXT));
        DocumentLayout layout = new DocumentLayout(m.getDocument(), DocumentLayoutTest.FIXED);
        assertEquals(3, Bookmarks.update(m, layout));
        Paragraph r = m.findParagraph("r");
        assertEquals("Target text", ((Field) r.text.objectAt(4)).result);
        assertTrue(Integer.parseInt(((Field) r.text.objectAt(5)).result) > 1, "on a later page");
        assertEquals("Introduction", ((Field) r.text.objectAt(6)).result);
        for (Document.Format f : FORMATS) {
            Document back = roundTrip(m.getDocument(), f);
            Paragraph rb = byText(back, "See");
            assertTrue(rb.text.objectAt(4) instanceof Field, f.toString());
            assertEquals("REF", ((Field) rb.text.objectAt(4)).type(), f.toString());
            assertNotNull(Bookmarks.find(back, head), f + " hidden bookmark");
        }
        Bookmarks.remove(m, "Target");
        Bookmarks.update(m, layout);
        assertEquals(Bookmarks.MISSING, ((Field) m.findParagraph("r").text.objectAt(4)).result);
    }

    @Test
    void numberedEquationIsReferencedByNumber() throws IOException {
        Paragraph eq = Bookmarks.numberedEquation("e", new Equation("x^2", true, true), 4, 450);
        List<Block> b = new ArrayList<Block>();
        b.add(eq);
        b.add(new Paragraph("r", RichText.of("By ")));
        DocumentModel m = new DocumentModel(new Document(b, PageSpec.A4, "Eq", 10));
        m.insertObject(new TextPosition("r", 3), Bookmarks.reference(eq.bookmarks.get(0),
                Bookmarks.NUMBER));
        Bookmarks.update(m, null);
        assertEquals("(4)", ((Field) m.findParagraph("r").text.objectAt(3)).result);
        DocumentLayout l = new DocumentLayout(m.getDocument(), DocumentLayoutTest.FIXED);
        float numberX = -1;
        for (LayoutItem it : l.getPage(0).getItems()) {
            if ("e".equals(it.paragraphId) && it.text != null && it.text.indexOf('4') >= 0) {
                numberX = it.x;
            }
        }
        assertTrue(numberX > PageSpec.A4.left + 350, "number at the right margin: " + numberX);
        for (Document.Format f : FORMATS) {
            Document back = roundTrip(m.getDocument(), f);
            assertNotNull(Bookmarks.find(back, eq.bookmarks.get(0)), f.toString());
        }
        ByteArrayOutputStream pdf = new ByteArrayOutputStream();
        PdfExport.write(m.getDocument(), pdf);
        assertTrue(pdf.size() > 100);
    }

    @Test
    void dropCapLaysOutAndRoundTrips() throws IOException {
        Document d = sample();
        DocumentLayout l = new DocumentLayout(d, DocumentLayoutTest.FIXED);
        LayoutItem cap = null;
        float minLineX = Float.MAX_VALUE;
        int lines = 0;
        for (LayoutItem it : l.getPage(0).getItems()) {
            if ("d".equals(it.paragraphId) && it.kind == LayoutItem.TEXT && it.text != null) {
                if ("O".equals(it.text)) {
                    cap = it;
                } else {
                    minLineX = Math.min(minLineX, it.x);
                    lines++;
                }
            }
        }
        assertNotNull(cap, "the letter is its own item");
        assertTrue(cap.style.size > 24, "big: " + cap.style.size);
        assertTrue(minLineX > cap.x, "text beside the letter is indented");
        assertTrue(lines > 3);
        for (Document.Format f : FORMATS) {
            Paragraph back = byText(roundTrip(d, f), "Once");
            assertNotNull(back, f + " letter rejoined its paragraph");
            assertEquals(3, back.dropCapLines, f.toString());
        }
        Document margin = d.withBlocks(replace(d, 1, ((Paragraph) d.blocks.get(1)).withDropCap(2, true)));
        assertTrue(byText(roundTrip(margin, Document.Format.DOCX), "Once").dropCapMargin);
        assertTrue(byText(roundTrip(margin, Document.Format.NATIVE), "Once").dropCapMargin);
        ByteArrayOutputStream pdf = new ByteArrayOutputStream();
        PdfExport.write(d, pdf);
        assertTrue(pdf.size() > 100);
    }

    private static List<Block> replace(Document d, int i, Block b) {
        List<Block> out = new ArrayList<Block>(d.blocks);
        out.set(i, b);
        return out;
    }
}
