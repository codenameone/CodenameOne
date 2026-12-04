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
import static org.junit.jupiter.api.Assertions.assertTrue;

/// Phonetic guides, enclosed characters, East Asian line breaking, the document grid and
/// hyphenation, through layout and every format that stores them.
class AsianTypographyTest extends UITestBase {
    private static final String IDEO = "\u6f22";
    private static final String STOP = "\u3002";

    private static Document doc(PageSpec page, RichText text) {
        List<Block> blocks = new ArrayList<Block>();
        blocks.add(new Paragraph("p1", text));
        return new Document(blocks, page, "t", 1, new ArrayList<Comment>(), false);
    }

    private static Document back(Document d, Document.Format f) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        d.write(out, f);
        return Document.read(new ByteArrayInputStream(out.toByteArray()), f);
    }

    private static List<LayoutItem> items(PageSpec page, RichText t) {
        List<Block> blocks = new ArrayList<Block>();
        blocks.add(new Paragraph("p1", t));
        return new DocumentLayout(new Document(blocks, page, null, 1000), DocumentLayoutTest.FIXED)
                .getPage(0).getItems();
    }

    private static int count(List<LayoutItem> items, int kind, String text, boolean ownerless) {
        int n = 0;
        for (LayoutItem it : items) {
            if (it.kind == kind && (text == null || text.equals(it.text))
                    && (it.paragraphId == null) == ownerless) {
                n++;
            }
        }
        return n;
    }

    private static String repeat(String s, int n) {
        StringBuilder b = new StringBuilder();
        for (int i = 0; i < n; i++) {
            b.append(s);
        }
        return b.toString();
    }

    @Test
    void rubyAndEncloseRoundTripEveryFormat() throws IOException {
        TextStyle ruby = TextStyle.DEFAULT.withSize(10).withRuby("kan");
        TextStyle ring = TextStyle.DEFAULT.withSize(10).withEnclose(TextStyle.ENCLOSE_CIRCLE);
        TextStyle box = TextStyle.DEFAULT.withSize(10).withEnclose(TextStyle.ENCLOSE_SQUARE);
        RichText t = new RichText.Builder().append("a ", TextStyle.DEFAULT.withSize(10))
                .append("kanji", ruby).append(" ", TextStyle.DEFAULT.withSize(10))
                .append("1", ring).append("2", box).build();
        Document.Format[] formats = {Document.Format.DOCX, Document.Format.ODT,
            Document.Format.NATIVE};
        for (Document.Format f : formats) {
            Paragraph p = (Paragraph) back(doc(PageSpec.LETTER, t), f).get(0);
            assertEquals("a kanji 12", p.plainText(), f + " text");
            assertEquals("kan", p.text.styleAt(3).ruby, f + " ruby");
            assertEquals("", p.text.styleAt(0).ruby, f + " plain run has no ruby");
            assertEquals(TextStyle.ENCLOSE_CIRCLE, p.text.styleAt(8).enclose, f + " circle");
            assertEquals(TextStyle.ENCLOSE_SQUARE, p.text.styleAt(9).enclose, f + " square");
        }
    }

    @Test
    void rubyIsDrawnAboveTheBaseAndEnclosuresAroundIt() {
        RichText t = new RichText.Builder().append("kanji", TextStyle.DEFAULT.withRuby("kan"))
                .append("1", TextStyle.DEFAULT.withEnclose(TextStyle.ENCLOSE_CIRCLE))
                .append("2", TextStyle.DEFAULT.withEnclose(TextStyle.ENCLOSE_SQUARE)).build();
        List<LayoutItem> items = items(DocumentLayoutTest.SMALL, t);
        LayoutItem base = null;
        LayoutItem guide = null;
        for (LayoutItem it : items) {
            if (it.kind == LayoutItem.TEXT && "kanji".equals(it.text)) {
                base = it;
            } else if (it.kind == LayoutItem.TEXT && "kan".equals(it.text)) {
                guide = it;
            }
        }
        assertTrue(base != null && guide != null, "base and guide laid out");
        assertTrue(guide.baseline < base.baseline - 6, "the guide sits above the base");
        assertTrue(guide.style.size < base.style.size, "the guide is smaller");
        assertTrue(guide.paragraphId == null, "the caret never lands in the guide");
        assertEquals(24 + 4, count(items, LayoutItem.LINE, null, true),
                "a circle of segments and a four-sided square");
    }

    @Test
    void lineMayNotStartWithClosingPunctuation() {
        assertTrue(LineBreaking.isNoStart(STOP.charAt(0)));
        assertTrue(LineBreaking.isNoEnd("\u300c".charAt(0)));
        assertFalse(LineBreaking.canBreakBetween(IDEO.charAt(0), STOP.charAt(0)));
        assertTrue(LineBreaking.canBreakBetween(IDEO.charAt(0), IDEO.charAt(0)));
        // 16 characters fit a line; the full stop after the 16th must not open the next one
        RichText t = RichText.of(repeat(IDEO, 16) + STOP + repeat(IDEO, 3));
        List<LayoutItem> items = items(DocumentLayoutTest.SMALL, t);
        float firstY = -1;
        int lines = 0;
        float lastY = -1;
        for (LayoutItem it : items) {
            if (it.kind != LayoutItem.TEXT || it.text == null || it.text.length() == 0) {
                continue;
            }
            if (it.y != lastY) {
                lines++;
                lastY = it.y;
                assertFalse(LineBreaking.isNoStart(it.text.charAt(0)), "line starts " + it.text);
                if (firstY < 0) {
                    firstY = it.y;
                }
            }
        }
        assertEquals(2, lines, "the text broke between characters");
    }

    @Test
    void punctuationCompressesAndCharacterGridSetsThePitch() {
        RichText t = RichText.of(IDEO + STOP + IDEO);
        float plain = width(items(DocumentLayoutTest.SMALL, t), IDEO + STOP);
        float pressed = width(items(DocumentLayoutTest.SMALL
                .withTextFlags(PageSpec.COMPRESS_PUNCTUATION), t), IDEO + STOP);
        assertEquals(plain - 3, pressed, 0.01f, "half the full stop is taken back");
        float grid = width(items(DocumentLayoutTest.SMALL.withGrid(0, 5), RichText.of(IDEO + IDEO)),
                IDEO);
        assertEquals(20, grid, 0.01f, "five characters to a 100 point line");
    }

    private static float width(List<LayoutItem> items, String text) {
        for (LayoutItem it : items) {
            if (it.kind == LayoutItem.TEXT && text.equals(it.text)) {
                return it.width;
            }
        }
        throw new AssertionError("no item " + text);
    }

    @Test
    void lineGridSnapsEveryLine() {
        RichText t = RichText.of("one two three four five six seven eight nine ten eleven");
        List<LayoutItem> items = items(DocumentLayoutTest.SMALL.withGrid(5, 0), t);
        float first = -1;
        for (LayoutItem it : items) {
            if (it.kind == LayoutItem.TEXT && it.text != null && it.text.length() > 0) {
                if (first < 0) {
                    first = it.y;
                } else if (it.y > first) {
                    assertEquals(20, it.y - first, 0.01f, "one 20 point pitch per line");
                    return;
                }
            }
        }
        throw new AssertionError("one line only");
    }

    @Test
    void gridAndFlagsRoundTripEveryFormat() throws IOException {
        PageSpec page = PageSpec.LETTER.withGrid(36, 40)
                .withTextFlags(PageSpec.HYPHENATE | PageSpec.COMPRESS_PUNCTUATION);
        Document.Format[] formats = {Document.Format.DOCX, Document.Format.ODT,
            Document.Format.NATIVE};
        for (Document.Format f : formats) {
            PageSpec got = back(doc(page, RichText.of("x")), f).page;
            assertEquals(36, got.linesPerPage, f + " lines");
            assertEquals(40, got.charsPerLine, f + " chars");
            assertEquals(page.textFlags, got.textFlags, f + " flags");
        }
    }

    @Test
    void hyphenationHeuristicAndSoftHyphens() {
        int[] p = LineBreaking.hyphenPoints("paperwork", true);
        assertEquals(2, p.length);
        assertEquals(2, p[0]);
        assertEquals(5, p[1]);
        assertEquals(3, LineBreaking.hyphenPoints("better", true)[0]);
        assertEquals(0, LineBreaking.hyphenPoints("paperwork", false).length);
        assertEquals(0, LineBreaking.hyphenPoints("teaching", true).length > 0
                && contains(LineBreaking.hyphenPoints("teaching", true), 4) ? 1 : 0,
                "never inside ch");
        int[] soft = LineBreaking.hyphenPoints("pa\u00adperwork", false);
        assertEquals(1, soft.length);
        assertEquals(3, soft[0]);
    }

    private static boolean contains(int[] a, int v) {
        for (int i = 0; i < a.length; i++) {
            if (a[i] == v) {
                return true;
            }
        }
        return false;
    }

    @Test
    void layoutHyphenatesOnlyWhenAskedOrSoft() {
        RichText t = RichText.of("abcdefghij paperwork");
        assertEquals(0, count(items(DocumentLayoutTest.SMALL, t), LayoutItem.TEXT, "-", true));
        List<LayoutItem> auto = items(DocumentLayoutTest.SMALL.withTextFlags(PageSpec.HYPHENATE), t);
        assertEquals(1, count(auto, LayoutItem.TEXT, "-", true), "auto hyphen drawn");
        assertEquals(1, count(auto, LayoutItem.TEXT, "pa", false), "the word broke at pa-");
        List<LayoutItem> soft = items(DocumentLayoutTest.SMALL,
                RichText.of("abcdefghij pa\u00adperwork"));
        assertEquals(1, count(soft, LayoutItem.TEXT, "-", true), "soft hyphen drawn");
    }
}
