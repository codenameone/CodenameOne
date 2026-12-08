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
package com.codename1.presentation;

import com.codename1.junit.UITestBase;
import com.codename1.ui.Image;
import com.codename1.ui.chart.View3D;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/// Three dimensional charts: the view is kept by PowerPoint and native files, and the
/// renderer paints lit depth faces.
class Chart3DTest extends UITestBase {
    private static final View3D VIEW = new View3D(25, 40, 150, false, 45, 220, "cylinder");
    private static final String[] KINDS = {ChartElement.COLUMN, ChartElement.BAR,
        ChartElement.LINE, ChartElement.AREA, ChartElement.PIE};

    private static Presentation deck(SlideElement e) {
        List<SlideElement> l = new ArrayList<SlideElement>();
        l.add(e);
        List<Slide> slides = new ArrayList<Slide>();
        slides.add(new Slide("s", null, Fill.NO_FILL, l, null, Transition.DEFAULT, null, false));
        return new Presentation(Presentation.WIDE_WIDTH, Presentation.WIDE_HEIGHT, slides,
                Theme.DEFAULT, "t", 10, null);
    }

    private static ChartElement first(Presentation p) {
        for (SlideElement e : p.slides.get(0).elements) {
            if (e instanceof ChartElement) {
                return (ChartElement) e;
            }
        }
        return null;
    }

    @Test
    void viewIsPartOfEquality() {
        ChartElement flat = Decks.chart("c", ChartElement.COLUMN);
        ChartElement deep = flat.withView3D(VIEW);
        assertNull(flat.view3D);
        assertFalse(flat.is3D());
        assertTrue(deep.is3D());
        assertFalse(flat.equals(deep));
        assertFalse(deep.equals(flat.withView3D(VIEW.withRotation(10, 40))));
        assertEquals(deep, flat.withView3D(new View3D(25, 40, 150, false, 45, 220, "cylinder")));
        assertEquals(deep.hashCode(), flat.withView3D(VIEW).hashCode());
        assertEquals(VIEW, deep.withTitle("x").withStacked(true).view3D);
        assertFalse(Decks.chart("c", ChartElement.RADAR).withView3D(VIEW).is3D());
    }

    @Test
    void pptxKeepsTheKindAndTheView() throws Exception {
        String[] plots = {"bar3DChart", "bar3DChart", "line3DChart", "area3DChart",
            "pie3DChart"};
        for (int i = 0; i < KINDS.length; i++) {
            ChartElement c = Decks.chart("c", KINDS[i]).withView3D(VIEW);
            byte[] b = deck(c).toBytes(Presentation.Format.PPTX);
            String xml = new String(part(b, "ppt/charts/chart1.xml"), "UTF-8");
            assertTrue(xml.indexOf("<c:" + plots[i] + ">") >= 0, KINDS[i]);
            assertTrue(xml.indexOf("<c:rotX val=\"25\"/>") >= 0, KINDS[i]);
            ChartElement back = first(Presentation.read(b));
            assertNotNull(back, KINDS[i]);
            assertEquals(KINDS[i], back.kind);
            View3D v = back.view3D;
            assertNotNull(v, KINDS[i]);
            assertEquals(25, v.rotX);
            assertEquals(40, v.rotY);
            assertEquals(150, v.depthPercent);
            assertFalse(v.rightAngleAxes);
            assertEquals(45, v.perspective);
            if (!ChartElement.PIE.equals(KINDS[i])) {
                assertEquals(220, v.gapDepth, KINDS[i]);
            }
        }
        ChartElement bar = first(Presentation.read(deck(Decks.chart("c", ChartElement.COLUMN)
                .withView3D(VIEW)).toBytes(Presentation.Format.PPTX)));
        assertEquals(VIEW, bar.view3D);
        assertNull(first(Presentation.read(deck(Decks.chart("c", ChartElement.COLUMN))
                .toBytes(Presentation.Format.PPTX))).view3D);
    }

    @Test
    void nativeFormatKeepsTheView() throws Exception {
        for (String k : KINDS) {
            ChartElement c = Decks.chart("c", k).withView3D(VIEW);
            ChartElement back = first(Presentation.read(deck(c)
                    .toBytes(Presentation.Format.NATIVE)));
            assertEquals(VIEW, back.view3D, k);
            assertEquals(c, back, k);
        }
        assertNull(first(Presentation.read(deck(Decks.chart("c", ChartElement.LINE))
                .toBytes(Presentation.Format.NATIVE))).view3D);
    }

    private static byte[] part(byte[] zip, String name) throws Exception {
        ZipInputStream z = new ZipInputStream(new ByteArrayInputStream(zip));
        for (ZipEntry e = z.getNextEntry(); e != null; e = z.getNextEntry()) {
            if (name.equals(e.getName())) {
                ByteArrayOutputStream o = new ByteArrayOutputStream();
                byte[] buf = new byte[4096];
                for (int n = z.read(buf); n > 0; n = z.read(buf)) {
                    o.write(buf, 0, n);
                }
                return o.toByteArray();
            }
        }
        throw new AssertionError(name);
    }

    // the distinct shades of one hue covering at least `min` pixels
    private static int shades(Image img, int rgb, int min) {
        Map<Integer, Integer> counts = new HashMap<Integer, Integer>();
        for (int p : img.getRGB()) {
            int c = p & 0xffffff;
            if (sameHue(c, rgb)) {
                Integer n = counts.get(Integer.valueOf(c));
                counts.put(Integer.valueOf(c), Integer.valueOf(n == null ? 1 : n.intValue() + 1));
            }
        }
        int out = 0;
        for (Integer n : counts.values()) {
            if (n.intValue() >= min) {
                out++;
            }
        }
        return out;
    }

    // the same ordering of channels and clearly saturated: a lit or shaded copy of rgb
    private static boolean sameHue(int c, int rgb) {
        int r = (c >> 16) & 0xff;
        int g = (c >> 8) & 0xff;
        int b = c & 0xff;
        int r0 = (rgb >> 16) & 0xff;
        int g0 = (rgb >> 8) & 0xff;
        int b0 = rgb & 0xff;
        int max = Math.max(r, Math.max(g, b));
        int min = Math.min(r, Math.min(g, b));
        return max - min > 30 && (r < g) == (r0 < g0) && (g < b) == (g0 < b0)
                && (r < b) == (r0 < b0);
    }

    private static ChartElement single(String kind) {
        return new ChartElement("c", null, kind, 0, 0, 400, 300, 0, null, false, false,
                new String[] {"a", "b", "c"}, new String[] {"s"},
                new double[][] {{3, 5, 4}}, new int[] {0x2266cc});
    }

    @Test
    void columnsPaintLitFrontTopAndSideFaces() {
        ChartElement c = single(ChartElement.COLUMN).withView3D(new View3D());
        Image img = SlideRenderer.chartImage(c, 400, 300);
        assertTrue(shades(img, 0x2266cc, 40) >= 3, "front, top and side faces");
        Image flat = SlideRenderer.chartImage(single(ChartElement.COLUMN), 400, 300);
        assertTrue(shades(flat, 0x2266cc, 40) < 3, "a flat chart has one face per bar");
    }

    @Test
    void everyKindPaintsDepth() {
        for (String k : KINDS) {
            Image img = single(k).withView3D(new View3D(30, 30, 100, true, 30, 150, "box"))
                    .to3DImage(400, 300);
            assertNotNull(img, k);
            assertTrue(shades(img, 0x2266cc, 40) >= 2, k);
        }
    }

    @Test
    void pieWallIsBelowItsTopAndDarker() {
        Image img = single(ChartElement.PIE).withView3D(new View3D(30, 0, 100, true, 30, 150,
                "box")).to3DImage(400, 300);
        int[] rgb = img.getRGB();
        int w = img.getWidth();
        int top = -1;
        int wall = -1;
        // walk down the centre column: the top face, then the darker rim wall below it
        for (int y = 150; y < img.getHeight(); y++) {
            int c = rgb[y * w + 200] & 0xffffff;
            if (c == 0xffffff) {
                if (top >= 0) {
                    break;
                }
                continue;
            }
            if (top < 0) {
                top = c;
            }
            wall = c;
        }
        assertTrue(top >= 0 && wall >= 0);
        assertTrue((wall & 0xff) < (top & 0xff), "the wall is shaded darker than the top");
    }

    @Test
    void percentStackedIsReadAndWrittenAsItself() throws Exception {
        ChartElement c = Decks.chart("c", ChartElement.COLUMN).withStacked(true)
                .withPercent(true).withView3D(new View3D());
        assertTrue(c.percent);
        assertFalse(c.equals(c.withPercent(false)));
        assertFalse(Decks.chart("c", ChartElement.COLUMN).withPercent(true).percent,
                "only stacked series can be shares");
        byte[] b = deck(c).toBytes(Presentation.Format.PPTX);
        String xml = new String(part(b, "ppt/charts/chart1.xml"), "UTF-8");
        assertTrue(xml.indexOf("<c:grouping val=\"percentStacked\"/>") >= 0);
        Presentation p = Presentation.read(b);
        ChartElement back = first(p);
        assertTrue(back.stacked && back.percent);
        for (String w : p.getWarnings()) {
            assertTrue(w.indexOf("100%") < 0, w);
        }
        ChartElement nat = first(Presentation.read(deck(c).toBytes(Presentation.Format.NATIVE)));
        assertTrue(nat.percent);
        assertFalse(first(Presentation.read(deck(c.withPercent(false))
                .toBytes(Presentation.Format.NATIVE))).percent);
    }

    @Test
    void odpKeepsTheViewAndPercentage() throws Exception {
        View3D v = new View3D(25, 40, 100, false, 30, 150, null);
        ChartElement c = Decks.chart("c", ChartElement.COLUMN).withStacked(true)
                .withPercent(true).withView3D(v);
        byte[] b = deck(c).toBytes(Presentation.Format.ODP);
        ChartElement back = first(Presentation.read(b));
        assertNotNull(back);
        assertNotNull(back.view3D);
        assertEquals(25, back.view3D.rotX);
        assertEquals(40, back.view3D.rotY);
        assertFalse(back.view3D.rightAngleAxes);
        assertTrue(back.percent);
        ChartElement flat = first(Presentation.read(deck(Decks.chart("c", ChartElement.COLUMN))
                .toBytes(Presentation.Format.ODP)));
        assertNull(flat.view3D);
        assertFalse(flat.percent);
    }
}
