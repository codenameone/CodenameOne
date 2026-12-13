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
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.util.ArrayList;
import java.util.List;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/// A histogram in a deck is written as Office writes one, a chartex part behind an
/// `mc:AlternateContent` whose fallback is a plain c:chart, and is read back from the chartex.
class PptxHistogramTest extends UITestBase {

    @Test
    void histogramIsAChartexPartAndReadsBack() throws Exception {
        ChartElement h = new ChartElement("h", "Ages", ChartElement.HISTOGRAM, 80, 140, 400, 300, 0,
                "Ages", false, true, new String[0], new String[] {"Age"},
                new double[][] {{21, 34, 35, 47, 52, 58, 61}}, null, null, false);
        List<SlideElement> l = new ArrayList<SlideElement>();
        l.add(h);
        List<Slide> slides = new ArrayList<Slide>();
        slides.add(new Slide("s", null, Fill.NO_FILL, l, null, Transition.DEFAULT, null, false));
        byte[] b = new Presentation(Presentation.WIDE_WIDTH, Presentation.WIDE_HEIGHT, slides,
                Theme.DEFAULT, "t", 10, null).toBytes(Presentation.Format.PPTX);
        String ex = new String(part(b, "ppt/charts/chartEx1.xml"), "UTF-8");
        assertTrue(ex.indexOf("xmlns:cx=\"http://schemas.microsoft.com/office/drawing/2014/chartex\"") > 0, ex);
        assertTrue(ex.indexOf("<cx:series layoutId=\"clusteredColumn\"") > 0, ex);
        assertTrue(ex.indexOf("<cx:binning intervalClosed=\"r\"/>") > 0, ex);
        assertTrue(ex.indexOf("<cx:pt idx=\"3\">47.0</cx:pt>") > 0, ex);
        String ct = new String(part(b, "[Content_Types].xml"), "UTF-8");
        assertTrue(ct.indexOf("/ppt/charts/chartEx1.xml\" ContentType=\"application/vnd.ms-office.chartex+xml\"") > 0, ct);
        String rels = new String(part(b, "ppt/slides/_rels/slide1.xml.rels"), "UTF-8");
        assertTrue(rels.indexOf("http://schemas.microsoft.com/office/2014/relationships/chartEx") > 0, rels);
        String slide = new String(part(b, "ppt/slides/slide1.xml"), "UTF-8");
        assertTrue(slide.indexOf("Requires=\"cx1\"") > 0, slide);
        assertTrue(slide.indexOf("<mc:Fallback>") > 0, slide);
        ChartElement back = null;
        for (SlideElement e : Presentation.read(b).slides.get(0).elements) {
            if (e instanceof ChartElement) {
                back = (ChartElement) e;
            }
        }
        assertNotNull(back);
        assertEquals(ChartElement.HISTOGRAM, back.kind);
        assertEquals("Ages", back.title);
        assertEquals("Age", back.seriesName(0));
        assertEquals(7, back.values(0).length);
        assertEquals(58, back.values(0)[5], 0.0001);
    }

    @Test
    void comboWithASecondaryAxisRoundTrips() throws Exception {
        ChartElement c = new ChartSpec(ChartSpec.COMBO).setData(new String[] {"Q1", "Q2", "Q3"},
                new String[] {"Sales", "Share"}, new double[][] {{100, 200, 300}, {0.1, 0.2, 0.3}})
                .setSecondaryAxis(true).toElement("c", 80, 140, 400, 300);
        List<SlideElement> l = new ArrayList<SlideElement>();
        l.add(c);
        List<Slide> slides = new ArrayList<Slide>();
        slides.add(new Slide("s", null, Fill.NO_FILL, l, null, Transition.DEFAULT, null, false));
        byte[] b = new Presentation(Presentation.WIDE_WIDTH, Presentation.WIDE_HEIGHT, slides,
                Theme.DEFAULT, "t", 10, null).toBytes(Presentation.Format.PPTX);
        String xml = new String(part(b, "ppt/charts/chart1.xml"), "UTF-8");
        assertTrue(xml.indexOf("</c:barChart><c:lineChart>") > 0, xml);
        assertTrue(xml.indexOf("<c:axId val=\"3\"/><c:axId val=\"4\"/></c:lineChart>") > 0, xml);
        assertTrue(xml.indexOf("<c:axPos val=\"r\"/><c:crossAx val=\"3\"/><c:crosses val=\"max\"/>") > 0, xml);
        ChartElement back = null;
        for (SlideElement e : Presentation.read(b).slides.get(0).elements) {
            if (e instanceof ChartElement) {
                back = (ChartElement) e;
            }
        }
        assertNotNull(back);
        assertEquals(ChartElement.LINE, back.getStyle().seriesKinds[1]);
        assertTrue(back.getStyle().secondary[1]);
        assertTrue(!back.getStyle().secondary[0]);
        // drawn: the line has a value axis of its own on the right
        assertNotNull(back.toChart().getSecondaryYAxis());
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
}
