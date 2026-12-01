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
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/// Paragraph attributes past the basics -- keep lines, widow control, outline level, direction,
/// shading, borders, distributed alignment and list formats -- through every codec that keeps
/// them, the layout, the PDF, undo and the outline view.
class ParagraphFormattingTest extends UITestBase {
    private static Paragraph rich(String id) {
        return new Paragraph(id, RichText.of("Some text " + id, TextStyle.DEFAULT)).withKeepLines(true)
                .withWidowControl(false).withOutlineLevel(3).withRtl(true).withShading(0xdeeaf6)
                .withBorders(Paragraph.BORDER_TOP | Paragraph.BORDER_BOTTOM, 0xff0000, 1.5f)
                .withAlign(Paragraph.DISTRIBUTE)
                .withTabs(Arrays.asList(new TabStop(72, TabStop.RIGHT, '.'), new TabStop(144, TabStop.CENTER, (char) 0)));
    }

    private static Document doc(Block... blocks) {
        return new Document(new ArrayList<Block>(Arrays.asList(blocks)), null, null, 100);
    }

    private static Document roundTrip(Document d, Document.Format f) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        d.write(out, f);
        return Document.read(new ByteArrayInputStream(out.toByteArray()), f);
    }

    private static Document nativeRoundTrip(Document d) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        NativeFormat.write(d, out);
        return NativeFormat.read(new ByteArrayInputStream(out.toByteArray()));
    }

    private static List<Paragraph> paragraphs(Document d) {
        List<Paragraph> out = new ArrayList<Paragraph>();
        for (int i = 0; i < d.size(); i++) {
            if (d.get(i) instanceof Paragraph) {
                out.add((Paragraph) d.get(i));
            }
        }
        return out;
    }

    private static void assertSameFormat(Paragraph a, Paragraph b, String where) {
        assertEquals(a.keepLines, b.keepLines, where + " keepLines");
        assertEquals(a.widowControl, b.widowControl, where + " widowControl");
        assertEquals(a.outlineLevel, b.outlineLevel, where + " outlineLevel");
        assertEquals(a.rtl, b.rtl, where + " rtl");
        assertEquals(a.shading, b.shading, where + " shading");
        assertEquals(a.borders, b.borders, where + " borders");
        assertEquals(a.borderColor, b.borderColor, where + " borderColor");
        assertEquals(a.borderWidth, b.borderWidth, 0.2f, where + " borderWidth");
        assertEquals(a.align, b.align, where + " align");
        assertEquals(a.tabs, b.tabs, where + " tabs");
        assertEquals(a.listFormat, b.listFormat, where + " listFormat");
    }

    private static Document lists() {
        return doc(rich("p1"),
                new Paragraph("p2", RichText.of("star", TextStyle.DEFAULT)).withList(Paragraph.BULLET, 0)
                        .withListFormat("\u2605"),
                new Paragraph("p3", RichText.of("one", TextStyle.DEFAULT)).withList(Paragraph.NUMBERED, 0)
                        .withListFormat(Paragraph.FORMAT_MULTILEVEL),
                new Paragraph("p4", RichText.of("one.one", TextStyle.DEFAULT)).withList(Paragraph.NUMBERED, 1)
                        .withListFormat(Paragraph.FORMAT_MULTILEVEL),
                new Paragraph("p5", RichText.of("roman", TextStyle.DEFAULT)).withList(Paragraph.NUMBERED, 0)
                        .withListFormat(Paragraph.FORMAT_UPPER_ROMAN),
                new Paragraph("p6", RichText.of("plain", TextStyle.DEFAULT)));
    }

    @Test
    void docxOdtAndNativeKeepEveryAttribute() throws IOException {
        Document d = lists();
        Document[] backs = {roundTrip(d, Document.Format.DOCX), roundTrip(d, Document.Format.ODT), nativeRoundTrip(d)};
        String[] names = {"docx", "odt", "native"};
        for (int k = 0; k < backs.length; k++) {
            List<Paragraph> a = paragraphs(d);
            List<Paragraph> b = paragraphs(backs[k]);
            assertEquals(a.size(), b.size(), names[k]);
            for (int i = 0; i < a.size(); i++) {
                assertSameFormat(a.get(i), b.get(i), names[k] + " " + a.get(i).id);
                assertEquals(a.get(i).list, b.get(i).list, names[k] + " list");
            }
        }
        assertEquals(nativeRoundTrip(d), nativeRoundTrip(nativeRoundTrip(d)));
    }

    @Test
    void rtfKeepsDirectionPaginationAndDistribution() throws IOException {
        Paragraph p = new Paragraph("p", RichText.of("x y", TextStyle.DEFAULT)).withKeepLines(true)
                .withWidowControl(false).withRtl(true).withAlign(Paragraph.DISTRIBUTE);
        Paragraph back = paragraphs(roundTrip(doc(p), Document.Format.RTF)).get(0);
        assertTrue(back.keepLines);
        assertFalse(back.widowControl);
        assertTrue(back.rtl);
        assertEquals(Paragraph.DISTRIBUTE, back.align);
    }

    @Test
    void defaultsAreUnchangedAndCopiesKeepTheNewAttributes() {
        Paragraph p = new Paragraph("p", RichText.EMPTY);
        assertTrue(p.widowControl);
        assertEquals(-1, p.shading);
        assertEquals(0, p.borders);
        assertEquals("", p.listFormat);
        Paragraph r = rich("r");
        assertSameFormat(r, r.withText(RichText.of("other", TextStyle.DEFAULT)).withStyle("Quote").withId("x")
                .withSpacing(1, 2, 1.5f).withList(Paragraph.NO_LIST, 0), "copies");
        assertEquals(3, r.outline());
        assertEquals(2, r.withStyle("Heading2").outline());
    }

    @Test
    void layoutPaintsShadingBordersAndMarkers() throws IOException {
        Document d = lists();
        DocumentLayout l = new DocumentLayout(d, DocumentLayoutTest.FIXED);
        boolean shade = false;
        boolean red = false;
        List<String> texts = new ArrayList<String>();
        for (LayoutItem i : l.getPage(0).getItems()) {
            if (i.kind == LayoutItem.FILL && i.color == 0xdeeaf6) {
                shade = true;
            }
            if (i.kind == LayoutItem.FILL && i.color == 0xff0000) {
                red = true;
            }
            if (i.kind == LayoutItem.TEXT && i.paragraphId == null) {
                texts.add(i.text);
            }
        }
        assertTrue(shade, "shading");
        assertTrue(red, "border");
        assertTrue(texts.contains("\u2605"), "bullet " + texts);
        assertTrue(texts.contains("1."), "multilevel " + texts);
        assertTrue(texts.contains("1.1."), "multilevel child " + texts);
        assertTrue(texts.contains("I."), "roman " + texts);
        ByteArrayOutputStream pdf = new ByteArrayOutputStream();
        PdfExport.write(d, pdf);
        assertTrue(pdf.size() > 100);
    }

    @Test
    void rightToLeftLinesStartAtTheRightMargin() {
        PageSpec page = new PageSpec(300, 400, 20, 20, 20, 20);
        Paragraph ltr = new Paragraph("a", RichText.of("ab", TextStyle.DEFAULT));
        Paragraph rtl = ltr.withId("b").withRtl(true);
        float lx = firstWord(new DocumentLayout(new Document(new ArrayList<Block>(Arrays.asList((Block) ltr)), page,
                null, 10), DocumentLayoutTest.FIXED));
        LayoutItem r = firstWordItem(new DocumentLayout(new Document(new ArrayList<Block>(Arrays.asList((Block) rtl)),
                page, null, 10), DocumentLayoutTest.FIXED));
        assertEquals(20, lx, 0.5);
        assertEquals(280, r.x + r.width, 0.5);
    }

    private static float firstWord(DocumentLayout l) {
        return firstWordItem(l).x;
    }

    private static LayoutItem firstWordItem(DocumentLayout l) {
        for (LayoutItem i : l.getPage(0).getItems()) {
            if (i.kind == LayoutItem.TEXT && i.text.trim().length() > 0) {
                return i;
            }
        }
        throw new AssertionError("no word");
    }

    @Test
    void keepLinesMovesTheWholeParagraphAndWidowControlKeepsTwoLines() {
        PageSpec page = new PageSpec(200, 200, 10, 10, 10, 10);
        StringBuilder text = new StringBuilder();
        for (int i = 0; i < 60; i++) {
            text.append("word ");
        }
        List<Block> blocks = new ArrayList<Block>();
        // fill most of the first page, so the long paragraph starts near its foot
        for (int i = 0; i < 9; i++) {
            blocks.add(new Paragraph("f" + i, RichText.of("filler", TextStyle.DEFAULT)).withSpacing(0, 0, 1));
        }
        Paragraph tail = new Paragraph("t", RichText.of(text.toString(), TextStyle.DEFAULT)).withSpacing(0, 0, 1);
        blocks.add(tail.withWidowControl(false));
        Document loose = new Document(blocks, page, null, 100);
        blocks.set(blocks.size() - 1, tail.withKeepLines(true));
        Document kept = new Document(new ArrayList<Block>(blocks), page, null, 100);
        assertTrue(linesOn(new DocumentLayout(loose, DocumentLayoutTest.FIXED), 0, "t") > 0, "flows onto page one");
        assertEquals(0, linesOn(new DocumentLayout(kept, DocumentLayoutTest.FIXED), 0, "t"), "kept together");
        blocks.set(blocks.size() - 1, tail);
        Document widow = new Document(new ArrayList<Block>(blocks), page, null, 100);
        DocumentLayout wl = new DocumentLayout(widow, DocumentLayoutTest.FIXED);
        int first = linesOn(wl, 0, "t");
        assertTrue(first != 1, "no orphan: " + first);
        for (int pg = 1; pg < wl.getPageCount(); pg++) {
            assertTrue(linesOn(wl, pg, "t") != 1, "no widow on page " + pg);
        }
    }

    private static int linesOn(DocumentLayout l, int page, String id) {
        List<Float> baselines = new ArrayList<Float>();
        for (LayoutItem i : l.getPage(page).getItems()) {
            if (i.kind == LayoutItem.TEXT && id.equals(i.paragraphId)) {
                Float b = Float.valueOf(i.y + i.baseline);
                if (!baselines.contains(b)) {
                    baselines.add(b);
                }
            }
        }
        return baselines.size();
    }

    @Test
    void attributesUndo() {
        DocumentModel m = new DocumentModel(doc(new Paragraph("p", RichText.of("x", TextStyle.DEFAULT))));
        Paragraph p = (Paragraph) m.getBlock(0);
        m.replaceParagraph(p.withShading(0x123456).withRtl(true).withOutlineLevel(2));
        assertEquals(0x123456, ((Paragraph) m.getBlock(0)).shading);
        m.undo();
        Paragraph back = (Paragraph) m.getBlock(0);
        assertEquals(-1, back.shading);
        assertFalse(back.rtl);
        assertEquals(0, back.outlineLevel);
    }

    @Test
    void outlineHidesLevelsCollapsedSectionsAndFormatting() {
        Paragraph h1 = new Paragraph("h1", RichText.of("One", TextStyle.DEFAULT.withBold(true))).withStyle("Heading1");
        Paragraph b1 = new Paragraph("b1", RichText.of("Body of one that is long enough to be cut when only the "
                + "first line of every body paragraph is shown in the outline view", TextStyle.DEFAULT));
        Paragraph h2 = new Paragraph("h2", RichText.of("Two", TextStyle.DEFAULT)).withStyle("Heading2");
        Paragraph b2 = new Paragraph("b2", RichText.of("Body of two", TextStyle.DEFAULT));
        Paragraph h3 = new Paragraph("h3", RichText.of("Three", TextStyle.DEFAULT)).withOutlineLevel(1);
        Document d = doc(h1, b1, h2, b2, h3);
        DocumentOutline o = new DocumentOutline();
        assertEquals(5, o.apply(d).size());
        assertEquals(3, o.withShowLevel(2).apply(d).size());
        assertEquals(2, o.withShowLevel(1).apply(d).size());
        Document collapsed = o.withCollapsed("h1", true).apply(d);
        assertEquals(2, collapsed.size());
        assertEquals("h3", collapsed.get(1).id());
        assertEquals(4, DocumentOutline.sectionEnd(d, 0));
        assertEquals(DocumentOutline.FIRST_LINE, ((Paragraph) o.withFirstLineOnly(true).apply(d).get(1)).text.length());
        Paragraph plain = (Paragraph) o.withShowFormatting(false).apply(d).get(0);
        assertFalse(plain.text.runStyle(0).bold);
        assertEquals(DocumentOutline.LEVEL_INDENT, ((Paragraph) o.apply(d).get(2)).indent, 0.01);
        assertTrue(o.isShown(d, "b2"));
        assertFalse(o.withShowLevel(1).isShown(d, "b2"));
    }
}
