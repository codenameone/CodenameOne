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
package com.codename1.codevisualizer;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/// What is measured, without a window.
class LayoutToolsTest {
    private static ScreenCompare.Part part(String what, int x, int y, int w, int h, ScreenCompare.Part in) {
        return new ScreenCompare.Part(what, new int[]{x, y, w, h}, what, new int[4], new int[4], in);
    }

    private static List<String> spans(int[] a, int[] b) {
        List<String> out = new ArrayList<String>();
        for (LayoutTools.Span s : LayoutTools.between(a, b)) {
            out.add(s.name + " " + s.size());
        }
        return out;
    }

    @Test
    void distancesAreFromEdgeToEdge() {
        int[] card = {20, 100, 350, 200};
        int[] title = {36, 112, 200, 40};
        assertEquals(Arrays.asList("To the left 16", "To the right 134", "To the top 12",
                "To the bottom 148"), spans(card, title));
        assertEquals(spans(card, title), spans(title, card), "from either of them");
        assertEquals(Arrays.asList("Vertical gap 24"), spans(card, new int[]{20, 324, 350, 50}));
        assertEquals(Arrays.asList("Horizontal gap 8"), spans(new int[]{0, 0, 40, 40}, new int[]{48, 0, 40, 40}));
        assertEquals(Arrays.asList("Horizontal gap 8", "Vertical gap 5"),
                spans(new int[]{0, 0, 40, 40}, new int[]{48, 45, 40, 40}));
        assertEquals(Arrays.asList("Between the left edges 10", "Between the top edges 20"),
                spans(new int[]{0, 0, 40, 40}, new int[]{10, 20, 60, 60}));
        // The number stands between the two, where both are.
        LayoutTools.Span gap = LayoutTools.between(new int[]{0, 0, 40, 100}, new int[]{60, 80, 40, 100}).get(0);
        assertEquals(90, gap.y1);
        assertEquals(40, gap.x1);
        assertEquals(60, gap.x2);
    }

    private static List<String> edges(ScreenCompare.Part of, List<ScreenCompare.Part> all) {
        List<String> out = new ArrayList<String>();
        for (LayoutTools.Edge e : LayoutTools.inLine(of, all, 390, 844)) {
            out.add(e.name + (e.off == 0 ? " with " + e.others : " off " + e.off + " from " + e.with.what));
        }
        return out;
    }

    @Test
    void edgesAreInLineOrNearlyAre() {
        ScreenCompare.Part form = part("form", 0, 0, 390, 844, null);
        ScreenCompare.Part title = part("title", 20, 40, 200, 30, form);
        ScreenCompare.Part card = part("card", 20, 100, 350, 60, form);
        ScreenCompare.Part inside = part("inside", 20, 100, 100, 60, card);
        ScreenCompare.Part odd = part("odd", 22, 200, 90, 30, form);
        ScreenCompare.Part beside = part("beside", 300, 200, 60, 30, form);
        List<ScreenCompare.Part> all = Arrays.asList(form, title, card, inside, odd, beside);
        assertEquals(Arrays.asList("Left edge with 1"), edges(title, all),
                "the card, and not again what fills it; the one that is 2 px off is not what it was lined up with");
        assertEquals(Arrays.asList("Left edge off -2 from title", "Top edge with 1", "Bottom edge with 1"),
                edges(odd, all));
        assertEquals("[Left edge: 2 px off from title and 1 more, Top edge: in line with 1 other, "
                + "Bottom edge: in line with 1 other]",
                LayoutTools.says(LayoutTools.inLine(odd, all, 390, 844)).toString());
        // Only where neither side is in line is it worth saying that the middle is.
        ScreenCompare.Part wide = part("wide", 100, 300, 190, 30, form);
        ScreenCompare.Part narrow = part("narrow", 150, 400, 90, 30, form);
        assertEquals(Arrays.asList("Center with 1"), edges(wide, Arrays.asList(form, wide, narrow)));
    }

    @Test
    void guidesKeepToEdges() {
        List<ScreenCompare.Part> all = Arrays.asList(part("a", 20, 40, 100, 30, null),
                part("b", 126, 40, 10, 30, null));
        assertEquals(20, LayoutTools.snap(22, 0, all, 4));
        assertEquals(120, LayoutTools.snap(122, 0, all, 4), "the nearer of 120 and 126");
        assertEquals(126, LayoutTools.snap(124, 0, all, 4));
        assertEquals(30, LayoutTools.snap(30, 0, all, 4));
        assertEquals(70, LayoutTools.snap(71, 1, all, 4));
    }

    @Test
    void aGridIsASizeOrColumns() {
        assertEquals("12 px", LayoutTools.gridOf("12"));
        assertEquals("12 px", LayoutTools.gridOf(" 12px "));
        assertEquals("1.5 mm", LayoutTools.gridOf("1.5 mm"));
        for (String wrong : new String[]{"", "px", "wide", "0", "-4 px", "NaN", "Infinity"}) {
            assertNull(LayoutTools.gridOf(wrong), wrong);
        }
        LayoutTools t = new LayoutTools();
        assertEquals(0, t.step(), 0);
        t.setGrid("8 px");
        assertEquals(8, t.step(), 0);
        t.setGrid("1.5 mm");
        assertEquals(0, t.step(), 0, "nobody said how many pixels a millimeter has");
        t.setDensity(6);
        assertEquals(9, t.step(), 0);
        t.setGrid(LayoutTools.COLUMNS);
        assertEquals(0, t.step(), 0);
        // On a picture made small not every line is drawn, and those that are stay where they were.
        assertEquals(8, LayoutTools.drawn(8, 1), 0);
        assertEquals(16, LayoutTools.drawn(8, 0.3f), 0);
        assertEquals(0, LayoutTools.drawn(0, 1), 0);
    }

    @Test
    void columnsFillTheWidth() {
        int[][] phone = LayoutTools.columns(390);
        assertEquals(4, phone.length);
        assertArrayEquals(new int[]{16, 78}, phone[0]);
        assertEquals(390 - 16, phone[3][0] + phone[3][1]);
        assertEquals(8, LayoutTools.columns(768).length);
        int[][] desktop = LayoutTools.columns(1280);
        assertEquals(12, desktop.length);
        assertEquals(24, desktop[0][0]);
        assertEquals(1280 - 24, desktop[11][0] + desktop[11][1]);
        for (int i = 1; i < 12; i++) {
            assertEquals(24, desktop[i][0] - desktop[i - 1][0] - desktop[i - 1][1], 1);
        }
    }

    @Test
    void lengthsAreInPixelsAndMillimeters() {
        LayoutTools t = new LayoutTools();
        assertEquals("24 px", t.length(24));
        t.setDensity(6);
        assertEquals("24 px (4 mm)", t.length(24));
        assertEquals("25 px (4.2 mm)", t.length(25));
        assertEquals("0.3", LayoutTools.number(0.26f));
        assertEquals("-1.5", LayoutTools.number(-1.5f));
        assertEquals("0", LayoutTools.number(-0.01f));
        assertEquals("8", LayoutTools.sides(new int[]{8, 8, 8, 8}));
        assertEquals("8 4", LayoutTools.sides(new int[]{8, 4, 8, 4}));
        assertEquals("8 4 0 4", LayoutTools.sides(new int[]{8, 4, 0, 4}));
    }

    @Test
    void theNumbersOfARulerHaveRoom() {
        assertEquals(50, LayoutTools.major(1, 40));
        assertEquals(100, LayoutTools.major(0.5f, 40));
        assertEquals(5, LayoutTools.major(16, 40));
        assertEquals(1000, LayoutTools.major(0.01f, 40));
    }

    /// A guide put on the phone is not on the desktop, and still on the phone after that.
    @Test
    void guidesAreOfOneSizeAndMode() {
        LayoutTools t = new LayoutTools();
        t.setVariant("phone-light");
        t.getGuides().add(new LayoutTools.Guide(true, 120));
        t.setVariant("desktop-light");
        assertTrue(t.getGuides().isEmpty());
        t.setVariant("phone-light");
        assertEquals(120, t.getGuides().get(0).at);
    }
}
