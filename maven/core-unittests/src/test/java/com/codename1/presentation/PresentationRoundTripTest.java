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
import org.junit.jupiter.api.Test;

import java.io.IOException;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/// Every writable format read back by its own reader keeps what the deck says.
class PresentationRoundTripTest extends UITestBase {
    static void assertSurvives(Presentation p, Presentation.Format f) throws IOException {
        byte[] bytes = p.toBytes(f);
        assertEquals(f, Presentation.detect(bytes), "detected as " + f);
        Presentation back = Presentation.read(bytes);
        assertEquals(p.width, back.width, 0.5f, f + " width");
        assertEquals(p.height, back.height, 0.5f, f + " height");
        assertEquals(p.slides.size(), back.slides.size(), f + " slide count");
        for (int i = 0; i < p.slides.size(); i++) {
            Slide a = p.slides.get(i);
            Slide b = back.slides.get(i);
            String where = f + " slide " + (i + 1);
            assertEquals(a.hidden, b.hidden, where + " hidden");
            assertEquals(a.transition.type, b.transition.type, where + " transition");
            if (!Transition.NONE.equals(a.transition.type)) {
                assertEquals(a.transition.direction, b.transition.direction, where + " direction");
            }
            assertEquals(notes(a), notes(b), where + " notes");
            assertEquals(a.builds.size(), b.builds.size(), where + " builds");
            for (SlideElement e : a.elements) {
                SlideElement m = match(b, e);
                assertNotNull(m, where + " lost " + e.getClass().getSimpleName() + " "
                        + e.plainText());
                if (e instanceof DiagramElement && m instanceof GroupElement) {
                    // a diagram is written as the shapes it draws; their group hugs them,
                    // inside the diagram's box
                    assertTrue(m.x >= e.x - 0.5f && m.y >= e.y - 0.5f
                            && m.x + m.width <= e.x + e.width + 0.5f
                            && m.y + m.height <= e.y + e.height + 0.5f, where + " diagram box");
                    continue;
                }
                assertEquals(e.x, m.x, 0.5f, where + " x of " + e.id);
                assertEquals(e.y, m.y, 0.5f, where + " y of " + e.id);
                assertEquals(e.width, m.width, 0.5f, where + " width of " + e.id);
                assertEquals(e.plainText().trim(), m.plainText().trim(), where + " text");
                if (e instanceof ChartElement) {
                    ChartElement c = (ChartElement) e;
                    ChartElement d = (ChartElement) m;
                    assertEquals(c.kind, d.kind, where + " chart kind");
                    assertEquals(c.seriesCount(), d.seriesCount(), where + " series");
                    assertEquals(c.values(0)[2], d.values(0)[2], 0.0001, where + " value");
                }
            }
        }
    }

    private static String notes(Slide s) {
        StringBuilder sb = new StringBuilder();
        for (com.codename1.wordprocessing.Block b : s.notes) {
            if (b instanceof com.codename1.wordprocessing.Paragraph) {
                sb.append(((com.codename1.wordprocessing.Paragraph) b).text.plainText()).append('\n');
            }
        }
        return sb.toString().trim();
    }

    /// The element of the same kind at the same place; ids need not survive a format.
    private static SlideElement match(Slide s, SlideElement e) {
        for (SlideElement c : s.elements) {
            if (c.getClass() == e.getClass() && Math.abs(c.x - e.x) < 0.5f
                    && Math.abs(c.y - e.y) < 0.5f) {
                return c;
            }
        }
        // a diagram may come back as the group of shapes it draws
        if (e instanceof DiagramElement) {
            for (SlideElement c : s.elements) {
                if (c instanceof GroupElement && c.x >= e.x - 0.5f && c.y >= e.y - 0.5f
                        && c.x < e.x + e.width && c.y < e.y + e.height) {
                    return c;
                }
            }
        }
        return null;
    }

    @Test
    void shapeShadowSurvivesEveryFormat() throws IOException {
        java.util.List<SlideElement> els = new java.util.ArrayList<SlideElement>();
        els.add(new ShapeElement("sh1", "roundRect", 100, 100, 200, 120, Fill.solid(0x3366cc),
                new LineStyle(0x000000, 1), null).withShadow(true));
        els.add(new ShapeElement("sh2", "rect", 400, 100, 100, 100, Fill.solid(0xcc3333),
                new LineStyle(0x000000, 1), null));
        Slide s = new Slide("s1").withElements(els);
        Presentation p = new Presentation().withSlides(java.util.Collections.singletonList(s));
        for (Presentation.Format f : new Presentation.Format[]{Presentation.Format.PPTX,
                Presentation.Format.ODP, Presentation.Format.NATIVE}) {
            Presentation back = Presentation.read(p.toBytes(f));
            int shadowed = 0;
            int plain = 0;
            for (SlideElement e : back.slides.get(0).elements) {
                if (e instanceof ShapeElement) {
                    if (((ShapeElement) e).isShadow()) {
                        shadowed++;
                    } else {
                        plain++;
                    }
                }
            }
            assertEquals(1, shadowed, f + " shadowed shapes");
            assertTrue(plain >= 1, f + " plain shapes");
        }
        ShapeElement moved = (ShapeElement) ((ShapeElement) s.elements.get(0)).withBounds(10, 10, 50, 50);
        assertTrue(moved.isShadow(), "a moved shape keeps its shadow");
    }

    @Test
    void videoClipSurvivesEveryFormat() throws IOException {
        // a tiny PNG poster and some bytes standing in for an mp4
        byte[] png = {(byte) 0x89, 'P', 'N', 'G', 13, 10, 26, 10, 0, 0, 0, 13, 'I', 'H', 'D', 'R', 0, 0, 0, 1, 0, 0, 0, 1,
            8, 6, 0, 0, 0, 31, 21, (byte) 0xc4, (byte) 0x89, 0, 0, 0, 10, 'I', 'D', 'A', 'T', 120, (byte) 0x9c, 99, 0,
            1, 0, 0, 5, 0, 1, 13, 10, 45, (byte) 0xb4, 0, 0, 0, 0, 'I', 'E', 'N', 'D', (byte) 0xae, 'B', 96, (byte) 0x82};
        byte[] clip = {0, 0, 0, 24, 'f', 't', 'y', 'p', 'm', 'p', '4', '2', 1, 2, 3, 4, 5, 6, 7, 8, 9, 10, 11, 12};
        com.codename1.wordprocessing.Picture poster =
                new com.codename1.wordprocessing.Picture("i1", png, "image/png", 160, 90, null);
        com.codename1.wordprocessing.Picture media =
                new com.codename1.wordprocessing.Picture("v1", clip, "video/mp4", 160, 90, null);
        java.util.List<SlideElement> els = new java.util.ArrayList<SlideElement>();
        els.add(new PictureElement("p1", poster, 100, 100, 320, 180).withMedia(media));
        Slide s = new Slide("s1").withElements(els);
        Presentation p = new Presentation().withSlides(java.util.Collections.singletonList(s));
        for (Presentation.Format f : new Presentation.Format[]{Presentation.Format.PPTX,
                Presentation.Format.ODP, Presentation.Format.NATIVE}) {
            Presentation back = Presentation.read(p.toBytes(f));
            PictureElement pe = null;
            for (SlideElement e : back.slides.get(0).elements) {
                if (e instanceof PictureElement) {
                    pe = (PictureElement) e;
                }
            }
            assertTrue(pe != null && pe.isMedia(), f + " keeps the clip");
            assertEquals("video/mp4", pe.media.mimeType, f + " clip type");
            assertTrue(java.util.Arrays.equals(clip, pe.media.data()), f + " clip bytes");
        }
        // PowerPoint's click-to-play action rides on the clip's frame
        java.util.zip.ZipInputStream z = new java.util.zip.ZipInputStream(
                new java.io.ByteArrayInputStream(p.toBytes(Presentation.Format.PPTX)));
        String slideXml = null;
        for (java.util.zip.ZipEntry e = z.getNextEntry(); e != null; e = z.getNextEntry()) {
            if ("ppt/slides/slide1.xml".equals(e.getName())) {
                java.io.ByteArrayOutputStream o = new java.io.ByteArrayOutputStream();
                byte[] buf = new byte[4096];
                for (int n = z.read(buf); n > 0; n = z.read(buf)) {
                    o.write(buf, 0, n);
                }
                slideXml = new String(o.toByteArray(), "UTF-8");
            }
        }
        assertTrue(slideXml != null && slideXml.indexOf("action=\"ppaction://media\"") > 0,
                String.valueOf(slideXml));
        PictureElement moved = (PictureElement) els.get(0).withTransform(0, 0, 10, 10, 0, false, false);
        assertTrue(moved.isMedia(), "a moved clip still plays");
    }

    @Test
    void pptx() throws IOException {
        assertSurvives(Decks.everything(), Presentation.Format.PPTX);
    }

    @Test
    void odp() throws IOException {
        assertSurvives(Decks.everything(), Presentation.Format.ODP);
    }

    @Test
    void nativeFormatIsExact() throws IOException {
        Presentation p = Decks.everything();
        assertTrue(p.equals(Presentation.read(p.toBytes(Presentation.Format.NATIVE))));
    }
}
