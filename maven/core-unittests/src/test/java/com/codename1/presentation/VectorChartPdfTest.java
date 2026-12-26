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
import com.codename1.pdf.PdfReader;
import com.codename1.ui.Font;
import com.codename1.ui.Image;
import com.codename1.ui.Stroke;
import com.codename1.ui.VectorGraphicsTarget;
import com.codename1.ui.chart.Chart;
import com.codename1.ui.geom.Rectangle;
import com.codename1.ui.geom.Shape;
import com.codename1.wordprocessing.Block;
import com.codename1.wordprocessing.Comment;
import com.codename1.wordprocessing.Document;
import com.codename1.wordprocessing.DrawingGraphic;
import com.codename1.wordprocessing.DrawingShape;
import com.codename1.wordprocessing.PageSpec;
import com.codename1.wordprocessing.Paragraph;
import com.codename1.wordprocessing.PdfExport;
import com.codename1.wordprocessing.Picture;
import com.codename1.wordprocessing.RichText;
import com.codename1.wordprocessing.TextStyle;
import org.junit.jupiter.api.Test;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/// Charts exported to PDF, from Slides and from Docs, are vectors: the title and the
/// axis labels are text, no image stands in for the chart, and the shapes sit where the
/// screen render puts them.
class VectorChartPdfTest extends UITestBase {
    private static String latin1(byte[] b) throws IOException {
        return new String(b, "ISO-8859-1");
    }

    private static void assertVector(byte[] pdf, String what, String... words) throws IOException {
        String text = PdfReader.open(pdf).extractText();
        for (String w : words) {
            assertTrue(text.indexOf(w) >= 0, what + ": '" + w + "' is text in " + text);
        }
        assertFalse(latin1(pdf).indexOf("/Image") >= 0, what + ": no image XObject draws the chart");
    }

    @Test
    void slideChartIsVector() throws IOException {
        List<SlideElement> e = new ArrayList<SlideElement>();
        e.add(Decks.chart("c1", ChartElement.COLUMN));
        List<Slide> slides = new ArrayList<Slide>();
        slides.add(new Slide("s1", null, Fill.NO_FILL, e, null, Transition.DEFAULT, null, false));
        Presentation p = new Presentation(Presentation.WIDE_WIDTH, Presentation.WIDE_HEIGHT, slides,
                Theme.DEFAULT, "Deck", 100, null);
        assertVector(SlidePdfExport.toPdf(p).toByteArray(), "slides", "Revenue", "Q1", "Q3", "North");
    }

    @Test
    void docChartIsVector() throws IOException {
        DrawingGraphic g = DrawingGraphic.chart("column", "Sales",
                "\tNorth\tSouth\nQ1\t4\t2.5\nQ2\t6\t3\nQ3\t5\t7", DrawingGraphic.LEGEND);
        Picture chart = Picture.shape("i1", DrawingShape.of(g), 460, 340);
        List<Block> blocks = new ArrayList<Block>();
        blocks.add(new Paragraph("p1", RichText.of(chart, TextStyle.DEFAULT)));
        Document d = new Document(blocks, PageSpec.LETTER, "t", 1, new ArrayList<Comment>(), false);
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        PdfExport.write(d, out);
        assertVector(out.toByteArray(), "docs", "Sales", "Q1", "Q3", "South", "0");
    }

    @Test
    void slideChartTextIsSizedInSlidePoints() {
        float k = SlideRenderer.chartPixelsPerPoint();
        Chart chart = SlideRenderer.slideChart(Decks.chart("c1", ChartElement.COLUMN), k);
        Font f = chart.getStyle().getFont();
        assertTrue(f.isTTFNativeFont(), "a font that can be sized");
        assertTrue(Math.abs(f.getPixelSize() - SlideRenderer.CHART_TEXT_POINTS * k) < 1,
                "the labels are " + SlideRenderer.CHART_TEXT_POINTS + "pt on the slide: "
                + f.getPixelSize() + " at " + k + " px/pt");
    }

    /// Records the opaque fills a painter makes.
    private static final class Fills extends VectorGraphicsTarget {
        final List<int[]> fills = new ArrayList<int[]>();
        final List<String> text = new ArrayList<String>();

        @Override
        public void fillShape(Shape shape, int argb) {
            Rectangle b = shape.getBounds();
            if ((argb >>> 24) == 255 && b.getWidth() >= 4 && b.getHeight() >= 4) {
                fills.add(new int[] {b.getX(), b.getY(), b.getWidth(), b.getHeight(), argb});
            }
        }

        @Override
        public void strokeShape(Shape shape, Stroke stroke, int argb) {
        }

        @Override
        public void drawString(String s, Font font, int x, int y, int argb) {
            text.add(s);
        }

        @Override
        public void setClip(int x, int y, int width, int height) {
        }
    }

    private static boolean near(int a, int b) {
        for (int shift = 0; shift < 24; shift += 8) {
            if (Math.abs(((a >> shift) & 0xff) - ((b >> shift) & 0xff)) > 12) {
                return false;
            }
        }
        return true;
    }

    @Test
    void vectorGeometryMatchesTheScreenRender() {
        int w = 600;
        int h = 400;
        Chart chart = Decks.chart("c1", ChartElement.COLUMN).toChart();
        chart.setAnimationDuration(0);
        Image img = chart.toImage(w, h);
        int[] px = img.getRGB();
        Fills rec = new Fills();
        chart.toVector(rec, w, h);
        assertTrue(rec.text.contains("Revenue"), "the title is drawn as a string: " + rec.text);
        int bars = 0;
        int matched = 0;
        int bg = px[0] & 0xffffff;
        for (int[] f : rec.fills) {
            int color = f[4] & 0xffffff;
            // the bars; the raster of the test port draws no legend swatches
            if (color == bg || f[2] < 20 || f[3] < 20) {
                continue;
            }
            bars++;
            int cx = f[0] + f[2] / 2;
            int cy = f[1] + f[3] / 2;
            if (cx >= 0 && cy >= 0 && cx < w && cy < h && near(px[cy * w + cx], color)) {
                matched++;
            }
        }
        // two series over four categories
        assertTrue(bars >= 8, "the bars are recorded as fills: " + bars);
        assertTrue(matched == bars, matched + " of " + bars
                + " fills cover pixels of their own color in the screen render");
    }
}
