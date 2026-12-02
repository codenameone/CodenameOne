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

import java.util.Collections;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;

/// A slide's color map override and a picture fill's opacity survive a PPTX round trip.
class PptxColorMapAndBlipTest extends UITestBase {
    private static final String[] INVERSE = {"dk1", "lt1", "dk2", "lt2", "accent1", "accent2",
        "accent3", "accent4", "accent5", "accent6", "hlink", "folHlink"};

    @Test
    void colorMapOverrideRoundTrips() throws Exception {
        Slide s = new Slide("s1").withColorMapOverride(INVERSE);
        Presentation p = new Presentation().withSlides(Collections.singletonList(s));
        Slide back = Presentation.read(p.toBytes(Presentation.Format.PPTX)).getSlides().get(0);
        assertArrayEquals(INVERSE, back.getColorMapOverride());
        assertNull(new Slide("s2").getColorMapOverride());
        assertFalse(s.equals(new Slide("s1")), "the override is part of the slide");
        assertArrayEquals(INVERSE, s.withHidden(true).getColorMapOverride());
        assertThrows(IllegalArgumentException.class, () -> s.withColorMapOverride(new String[] {"lt1"}));
    }

    @Test
    void pictureFillOpacityRoundTrips() throws Exception {
        Slide s = new Slide("s1").withBackground(Fill.picture(Decks.picture("p1")).withAlpha(0.7f));
        Presentation p = new Presentation().withSlides(Collections.singletonList(s));
        Slide back = Presentation.read(p.toBytes(Presentation.Format.PPTX)).getSlides().get(0);
        assertEquals(Fill.PICTURE, back.background.kind);
        assertEquals(0.7f, back.background.alpha, 0.001f);
        assertNull(back.background.getTile());
    }

    @Test
    void tiledPictureFillRoundTrips() throws Exception {
        float[] tile = {0.6f, 0.7f, 35, 40.5f, 1, 0};
        Slide s = new Slide("s1").withBackground(Fill.picture(Decks.picture("p1")).withTile(tile, "ctr"));
        Presentation p = new Presentation().withSlides(Collections.singletonList(s));
        Fill back = Presentation.read(p.toBytes(Presentation.Format.PPTX)).getSlides().get(0).background;
        assertArrayEquals(tile, back.getTile(), 0.01f);
        assertEquals("ctr", back.tileAlign);
        assertFalse(back.equals(Fill.picture(Decks.picture("p1"))), "tiling is part of the fill");
    }
}
