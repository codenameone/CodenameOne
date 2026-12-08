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
import java.io.IOException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/// An element's own opacity: kept by every format and painted.
class ElementOpacityTest extends UITestBase {

    private static Presentation deck(SlideElement... els) {
        List<SlideElement> l = new ArrayList<SlideElement>();
        Collections.addAll(l, els);
        return new Presentation().withSlides(Collections.singletonList(new Slide("s1").withElements(l)));
    }

    @Test
    void opacityIsPartOfEqualityAndSurvivesEdits() {
        PictureElement p = new PictureElement("e1", Decks.picture("p1"), 10, 10, 100, 100);
        SlideElement faded = p.withOpacity(0.27f);
        assertEquals(1f, p.getOpacity());
        assertEquals(0.27f, faded.getOpacity());
        assertFalse(p.equals(faded));
        assertEquals(0.27f, faded.withBounds(0, 0, 50, 50).getOpacity());
        assertEquals(0.27f, faded.withLocked(true).getOpacity());
        assertEquals(0f, p.withOpacity(-3).getOpacity());
        assertEquals(1f, p.withOpacity(Float.NaN).getOpacity());
    }

    @Test
    void pictureOpacitySurvivesEveryFormat() throws IOException {
        Presentation p = deck(new PictureElement("e1", Decks.picture("p1"), 10, 10, 100, 100)
                .withOpacity(0.25f));
        for (Presentation.Format f : new Presentation.Format[] {Presentation.Format.PPTX,
                Presentation.Format.ODP, Presentation.Format.NATIVE}) {
            Presentation back = Presentation.read(p.toBytes(f));
            SlideElement e = back.slides.get(0).elements.get(0);
            assertTrue(e instanceof PictureElement, f.toString());
            assertEquals(0.25f, e.getOpacity(), 0.01f, f.toString());
        }
    }

    @Test
    void shapeOpacitySurvivesTheNativeFormatAndFadesThePptxFill() throws IOException {
        Presentation p = deck(new ShapeElement("e1", "rect", 0, 0, 100, 100, Fill.solid(0xff0000),
                null, null).withOpacity(0.5f));
        assertEquals(0.5f, Presentation.read(p.toBytes(Presentation.Format.NATIVE)).slides.get(0)
                .elements.get(0).getOpacity(), 0.001f);
        ShapeElement s = (ShapeElement) Presentation.read(p.toBytes(Presentation.Format.PPTX))
                .slides.get(0).elements.get(0);
        assertEquals(0.5f, s.fill.alpha * s.getOpacity(), 0.01f);
    }

    @Test
    void opacityIsPainted() {
        Presentation p = deck(new ShapeElement("e1", "rect", 0, 0, Presentation.WIDE_WIDTH,
                Presentation.WIDE_HEIGHT, Fill.solid(0xff0000), null, null).withOpacity(0.5f));
        Image img = new SlideRenderer().toImage(p, p.slides.get(0), 96);
        int px = img.getRGB()[20 * img.getWidth() + 48];
        // the headless graphics records the alpha it painted with rather than blending
        int a = (px >>> 24) & 0xff;
        int g = (px >> 8) & 0xff;
        assertTrue(a > 100 && a < 160 || g > 100 && g < 160,
                "painted at half opacity: " + Integer.toHexString(px));
        assertEquals(0xff, (px >> 16) & 0xff);
    }

    @Test
    void elementsPastTheSlideAreClippedToIt() {
        Presentation p = deck(new ShapeElement("e1", "rect", -500, -500, 2000, 2000,
                Fill.solid(0xff0000), null, null).withRotation(10));
        Image img = Image.createImage(200, 200, 0xffffffff);
        new SlideRenderer().paint(img.getGraphics(), p, p.slides.get(0), 50, 50, 0.1f);
        int[] rgb = img.getRGB();
        assertEquals(0xff0000, rgb[60 * 200 + 60] & 0xffffff, "inside the slide");
        assertEquals(0xffffff, rgb[10 * 200 + 10] & 0xffffff, "above and left of it");
        assertEquals(0xffffff, rgb[150 * 200 + 180] & 0xffffff, "below and right of it");
    }
}
