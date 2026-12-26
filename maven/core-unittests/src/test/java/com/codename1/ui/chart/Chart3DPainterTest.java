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
package com.codename1.ui.chart;

import com.codename1.junit.UITestBase;
import com.codename1.ui.Image;
import com.codename1.ui.chart.series.BarSeries;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/// The 3D painter's axis labels, title, legend, bar shapes, doughnut and 100% stacking.
class Chart3DPainterTest extends UITestBase {
    private static final double[][] DATA = {{3, 5, 4}, {2, 1, 6}};
    private static final int[] COLORS = {0x2266cc, 0xcc4422};
    private static final String[] CATS = {"North", "South", "East"};

    private static Image paint(Chart frame, String kind, View3D v, double[][] data,
            String[] cats) {
        return Chart3DPainter.toImage(400, 300, frame, kind, v, data, COLORS, false, false,
                cats);
    }

    // the strings painting the chart draws, each as {text, x, y}
    private java.util.List<Object[]> strings(Chart frame, String kind, double[][] data,
            String[] cats) {
        implementation.setRecordDrawnStrings(true);
        try {
            paint(frame, kind, new View3D(), data, cats);
            return new java.util.ArrayList<Object[]>(implementation.getDrawnStrings());
        } finally {
            implementation.setRecordDrawnStrings(false);
        }
    }

    private static Object[] find(java.util.List<Object[]> l, String text) {
        for (Object[] d : l) {
            if (text.equals(d[0])) {
                return d;
            }
        }
        return null;
    }

    private static int y(Object[] d) {
        return ((Integer) d[2]).intValue();
    }

    private static int x(Object[] d) {
        return ((Integer) d[1]).intValue();
    }

    private static boolean blueish(int c) {
        int r = (c >> 16) & 0xff;
        int b = c & 0xff;
        return b - r > 40;
    }

    @Test
    void ticksAreRound() {
        assertArrayEquals(new double[] {0, 5, 10, 15, 20, 25}, Chart3DPainter.ticks(0, 23),
                1e-9);
        assertArrayEquals(new double[] {-1, -0.5, 0, 0.5, 1}, Chart3DPainter.ticks(-0.8, 0.9),
                1e-9);
        assertEquals("20", Chart3DPainter.format(20));
        assertEquals("2.5", Chart3DPainter.format(2.5));
        assertEquals("-0.25", Chart3DPainter.format(-0.25));
    }

    @Test
    void axisLabelsAreDrawn() {
        java.util.List<Object[]> bare = strings(null, Chart3DPainter.COLUMN, DATA, null);
        // values reach 6: ticks 0, 1, ... 6 beside the wall
        Object[] zero = find(bare, "0");
        Object[] six = find(bare, "6");
        assertTrue(zero != null && six != null, "tick values");
        assertTrue(y(six) < y(zero), "higher ticks are drawn higher");
        assertTrue(find(bare, "North") == null);
        java.util.List<Object[]> named = strings(null, Chart3DPainter.COLUMN, DATA, CATS);
        Object[] north = find(named, "North");
        Object[] east = find(named, "East");
        assertTrue(north != null && east != null, "category names");
        assertTrue(x(north) < x(east), "categories run left to right");
        assertTrue(y(north) > y(find(named, "0")), "categories are under the floor");
        java.util.List<Object[]> bars = strings(null, Chart3DPainter.BAR, DATA, CATS);
        assertTrue(y(find(bars, "North")) < y(find(bars, "East")),
                "a bar chart lists its categories top to bottom");
        assertTrue(x(find(bars, "0")) < x(find(bars, "6")), "and its values left to right");
    }

    @Test
    void titleAndLegendFrameThePlot() {
        Chart frame = new Chart();
        frame.setTitle("Revenue");
        frame.setLegendPosition(Chart.LEGEND_BOTTOM);
        frame.setAnimationDuration(0);
        for (int i = 0; i < 2; i++) {
            BarSeries b = new BarSeries("Series " + i);
            b.setData(null, DATA[i]);
            b.setColor(COLORS[i]);
            frame.addSeries(b);
        }
        java.util.List<Object[]> l = strings(frame, Chart3DPainter.COLUMN, DATA, CATS);
        Object[] title = find(l, "Revenue");
        Object[] legend = find(l, "Series 1");
        Object[] top = find(l, "6");
        Object[] cat = find(l, "North");
        assertTrue(title != null && legend != null, "title and legend");
        assertTrue(y(title) < y(top), "the title is above the plot");
        assertTrue(y(legend) > y(cat), "the legend is below the plot");
    }

    // the widest run of the first series' colour on a row
    private static int run(Image img, int y) {
        int[] rgb = img.getRGB();
        int w = img.getWidth();
        int best = 0;
        int cur = 0;
        for (int x = 0; x < w; x++) {
            if (blueish(rgb[y * w + x] & 0xffffff)) {
                cur++;
                best = Math.max(best, cur);
            } else {
                cur = 0;
            }
        }
        return best;
    }

    // the rows the first series covers
    private static int[] rows(Image img) {
        int[] rgb = img.getRGB();
        int w = img.getWidth();
        int top = -1;
        int bottom = -1;
        for (int y = 0; y < img.getHeight(); y++) {
            for (int x = 0; x < w; x++) {
                if (blueish(rgb[y * w + x] & 0xffffff)) {
                    if (top < 0) {
                        top = y;
                    }
                    bottom = y;
                    break;
                }
            }
        }
        return new int[] {top, bottom};
    }

    @Test
    void conesAndPyramidsNarrowToAPoint() {
        double[][] one = {{10}};
        for (String shape : new String[] {"cone", "pyramid"}) {
            View3D v = new View3D(15, 20, 100, true, 30, 150, shape);
            Image img = paint(null, Chart3DPainter.COLUMN, v, one, null);
            int[] r = rows(img);
            int span = r[1] - r[0];
            assertTrue(span > 50, shape);
            int nearTop = run(img, r[0] + span / 8);
            int nearBottom = run(img, r[1] - span / 8);
            assertTrue(nearTop * 2 < nearBottom, shape + " " + nearTop + " vs " + nearBottom);
        }
        View3D box = new View3D(15, 20, 100, true, 30, 150, "box");
        Image img = paint(null, Chart3DPainter.COLUMN, box, one, null);
        int[] r = rows(img);
        int span = r[1] - r[0];
        assertTrue(run(img, r[0] + span / 4) * 4 > run(img, r[1] - span / 8) * 3,
                "a box keeps its width");
    }

    @Test
    void cylinderIsShadedRoundItsSide() {
        double[][] one = {{10}};
        Image cyl = paint(null, Chart3DPainter.COLUMN,
                new View3D(15, 20, 100, true, 30, 150, "cylinder"), one, null);
        Image box = paint(null, Chart3DPainter.COLUMN, new View3D(), one, null);
        int[] r = rows(cyl);
        int y = (r[0] + r[1]) / 2;
        assertTrue(shadesOnRow(cyl, y) > shadesOnRow(box, y) + 2,
                "a cylinder's side turns gradually from the light");
    }

    private static int shadesOnRow(Image img, int y) {
        int[] rgb = img.getRGB();
        int w = img.getWidth();
        java.util.Set<Integer> s = new java.util.HashSet<Integer>();
        for (int x = 0; x < w; x++) {
            int c = rgb[y * w + x] & 0xffffff;
            if (blueish(c)) {
                s.add(Integer.valueOf(c));
            }
        }
        return s.size();
    }

    @Test
    void doughnutHasAHole() {
        double[][] slices = {{3, 5, 4}};
        View3D v = new View3D(30, 0, 100, true, 30, 150, "box");
        Image pie = paint(null, Chart3DPainter.PIE, v, slices, null);
        Image ring = paint(null, Chart3DPainter.DOUGHNUT, v, slices, null);
        assertEquals(0, gaps(pie), "a pie is solid down its centre");
        assertTrue(gaps(ring) > 5, "the centre of a doughnut shows the background");
    }

    // white pixels down the centre column between the first and last painted ones
    private static int gaps(Image img) {
        int[] rgb = img.getRGB();
        int w = img.getWidth();
        int x = w / 2;
        int first = -1;
        int last = -1;
        for (int y = 0; y < img.getHeight(); y++) {
            if ((rgb[y * w + x] & 0xffffff) != 0xffffff) {
                if (first < 0) {
                    first = y;
                }
                last = y;
            }
        }
        int n = 0;
        for (int y = first; y >= 0 && y < last; y++) {
            if ((rgb[y * w + x] & 0xffffff) == 0xffffff) {
                n++;
            }
        }
        return n;
    }

    @Test
    void percentStackingFillsEveryColumn() {
        double[][] s = Chart3DPainter.shares(new double[][] {{1, 3}, {3, 1}});
        assertArrayEquals(new double[] {25, 75}, s[0], 1e-9);
        assertArrayEquals(new double[] {75, 25}, s[1], 1e-9);
        // with a small and a large column, both reach the top of the plot as shares
        double[][] d = {{1, 30}, {1, 30}};
        Image plain = Chart3DPainter.toImage(400, 300, null, Chart3DPainter.COLUMN,
                new View3D(), d, COLORS, true, false, null);
        Image pct = Chart3DPainter.toImage(400, 300, null, Chart3DPainter.COLUMN,
                new View3D(), d, COLORS, true, true, null);
        assertTrue(redColumns(pct) > redColumns(plain),
                "the small column's top series shows once drawn as a share");
    }

    // how many separate runs of the second series' colour the middle third of rows holds
    private static int redColumns(Image img) {
        int[] rgb = img.getRGB();
        int w = img.getWidth();
        int best = 0;
        for (int y = 60; y < 120; y++) {
            int runs = 0;
            boolean in = false;
            for (int x = 0; x < w; x++) {
                int c = rgb[y * w + x] & 0xffffff;
                boolean red = ((c >> 16) & 0xff) - (c & 0xff) > 40;
                if (red && !in) {
                    runs++;
                }
                in = red;
            }
            best = Math.max(best, runs);
        }
        return best;
    }
}
