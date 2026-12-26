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
import com.codename1.presentation.KeynoteReaderTest.Archive;
import com.codename1.presentation.KeynoteReaderTest.Pb;
import com.codename1.ui.Image;
import java.io.IOException;
import java.util.Collections;
import java.util.List;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ShadowAndGradientTest extends UITestBase {

    private static Presentation deck(SlideElement e) {
        return new Presentation().withSlides(Collections.singletonList(
                new Slide("s1").withElements(Collections.singletonList(e))));
    }

    private static Fill threeStopRadial() {
        return Fill.gradient(new float[] {0, 0.3f, 1}, new int[] {0xff0000, 0x00ff00, 0x0000ff},
                0, true);
    }

    @Test
    void gradientStopsInterpolate() {
        Fill f = threeStopRadial();
        assertTrue(f.isRadial());
        assertTrue(f.hasStops());
        assertEquals(0xff0000, f.colorAt(0));
        assertEquals(0x00ff00, f.colorAt(0.3f));
        assertEquals(0x0000ff, f.colorAt(1));
        assertEquals(f, f.withAlpha(0.5f).withAlpha(1));
        assertFalse(f.equals(Fill.gradient(0xff0000, 0x0000ff, 0)));
        assertFalse(Fill.gradient(0xff0000, 0x0000ff, 0).hasStops());
    }

    @Test
    void shadowAndStopsSurviveEveryFormat() throws IOException {
        Shadow sh = new Shadow(6, 30, 8, 0x336699, 0.5f);
        Presentation p = deck(new ShapeElement("e1", "rect", 10, 10, 200, 100,
                threeStopRadial(), null, null).withShadow(sh));
        for (Presentation.Format f : new Presentation.Format[] {Presentation.Format.PPTX,
                Presentation.Format.ODP, Presentation.Format.NATIVE}) {
            ShapeElement s = (ShapeElement) Presentation.read(p.toBytes(f)).slides.get(0)
                    .elements.get(0);
            Shadow b = s.getShadow();
            assertNotNull(b, f.toString());
            assertEquals(6, b.distance, 0.05f, f.toString());
            assertEquals(30, b.angle, 0.5f, f.toString());
            assertEquals(0x336699, b.color, f.toString());
            assertEquals(0.5f, b.opacity, 0.01f, f.toString());
            if (f != Presentation.Format.ODP) {
                assertEquals(8, b.blur, 0.05f, f.toString());
                assertTrue(s.fill.isRadial(), f.toString());
                assertArrayEquals(new int[] {0xff0000, 0x00ff00, 0x0000ff},
                        s.fill.getStopColors(), f.toString());
                assertEquals(0.3f, s.fill.getStopPositions()[1], 0.001f, f.toString());
            }
        }
    }

    @Test
    void shadowIsPaintedAtItsOffset() {
        ShapeElement box = new ShapeElement("e1", "rect", 100, 100, 200, 100,
                Fill.solid(0xffffff), null, null);
        Presentation plain = deck(box);
        Presentation shadowed = deck(box.withShadow(new Shadow(40, 90, 0, 0x000000, 1)));
        Image a = new SlideRenderer().toImage(plain, plain.slides.get(0), 72);
        Image b = new SlideRenderer().toImage(shadowed, shadowed.slides.get(0), 72);
        float k = a.getWidth() / Presentation.WIDE_WIDTH;
        // straight below the box, inside the shadow's 40pt drop
        int at = Math.round(220 * k) * a.getWidth() + Math.round(200 * k);
        assertFalse(a.getRGB()[at] == b.getRGB()[at]);
        // to the right of the box, where a shadow falling straight down never reaches
        int beside = Math.round(150 * k) * a.getWidth() + Math.round(320 * k);
        assertEquals(a.getRGB()[beside], b.getRGB()[beside]);
    }

    @Test
    void keynoteShadowAndGradientFillsAreRead() throws IOException {
        Archive a = KeynoteReaderTest.oneSlide(new Pb().ref(7, 32).ref(7, 33));
        // shape 32: a three-stop linear gradient a quarter turn counterclockwise, and a
        // shadow at Keynote's 315 degrees, 5pt away, blur 4, 60%
        a.add(32, 3004, new Pb().m(1, KeynoteReaderTest.drawable(0, 0, 100, 100)).ref(2, 71));
        a.add(71, 3016, new Pb().m(11, new Pb()
                .m(1, new Pb().m(2, new Pb().v(1, 0)
                        .m(2, new Pb().m(1, KeynoteReaderTest.color(1, 0, 0)).f(2, 0))
                        .m(2, new Pb().m(1, KeynoteReaderTest.color(0, 1, 0)).f(2, 0.5f))
                        .m(2, new Pb().m(1, KeynoteReaderTest.color(0, 0, 1)).f(2, 1))
                        .m(5, new Pb().f(1, (float) (Math.PI / 2)))))
                .m(4, new Pb().m(1, KeynoteReaderTest.color(0, 0, 0)).f(2, 315).f(3, 5)
                        .v(4, 4).f(5, 0.6f).v(6, 1))));
        // shape 33: a radial gradient; its own shadow is off, which hides the parent's
        a.add(33, 3004, new Pb().m(1, KeynoteReaderTest.drawable(0, 0, 100, 100)).ref(2, 72));
        a.add(72, 3016, new Pb().m(1, new Pb().ref(3, 71)).m(11, new Pb()
                .m(1, new Pb().m(2, new Pb().v(1, 1)
                        .m(2, new Pb().m(1, KeynoteReaderTest.color(1, 1, 1)))
                        .m(2, new Pb().m(1, KeynoteReaderTest.color(0, 0, 0)))))
                .m(4, new Pb().f(2, 315).v(6, 0))));
        List<SlideElement> els = KeynoteReaderTest.read(KeynoteReaderTest.pack(a, false))
                .getSlides().get(0).elements;
        ShapeElement lin = (ShapeElement) els.get(0);
        assertEquals(Fill.GRADIENT, lin.fill.kind);
        assertFalse(lin.fill.isRadial());
        assertEquals(270, lin.fill.angle, 0.01f);
        assertArrayEquals(new int[] {0xff0000, 0x00ff00, 0x0000ff}, lin.fill.getStopColors());
        Shadow s = lin.getShadow();
        assertNotNull(s);
        assertEquals(5, s.distance, 0.001f);
        assertEquals(45, s.angle, 0.001f);
        assertEquals(4, s.blur, 0.001f);
        assertEquals(0.6f, s.opacity, 0.001f);
        ShapeElement rad = (ShapeElement) els.get(1);
        assertTrue(rad.fill.isRadial());
        assertEquals(0xffffff, rad.fill.colorAt(0));
        assertEquals(0x000000, rad.fill.colorAt(1));
        assertNull(rad.getShadow());
    }
}
