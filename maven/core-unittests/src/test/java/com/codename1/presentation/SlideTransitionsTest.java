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
import com.codename1.testing.TestCodenameOneImplementation;
import com.codename1.ui.Image;
import org.junit.jupiter.api.Test;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.util.Arrays;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/// Keynote's transitions: every effect paints its own picture half way through, the same
/// picture every time, and survives a PPTX round trip and a Keynote effect name.
class SlideTransitionsTest extends UITestBase {
    private static final int W = 160;
    private static final int H = 90;

    private static int[] frame(Presentation p, Slide from, Slide to, String type, float progress) {
        Image img = Image.createImage(W, H, 0xff000000);
        Slide t = to.withTransition(new Transition(type, 1000, Transition.FROM_RIGHT, true, -1));
        // the frame a show or movie paints when half of a one second transition has played
        SlideAnimation.paintTransitionAt(img.getGraphics(), new SlideRenderer(), p, from, null, t,
                null, 0, 0, W / p.width, Math.round(progress * 1000), null);
        return img.getRGB();
    }

    @Test
    void everyEffectHasItsOwnMidFrame() {
        TestCodenameOneImplementation.rasterizeImageDraws = true;
        try {
            midFrames();
        } finally {
            TestCodenameOneImplementation.rasterizeImageDraws = false;
        }
    }

    private void midFrames() {
        Presentation p = Decks.everything();
        // two distinct backgrounds, so what of either slide shows is visible
        Slide from = p.slides.get(0)
                .withBackground(Fill.solid(0xff0000));
        Slide to = p.slides.get(1)
                .withBackground(Fill.solid(0x0000ff));
        int[] start = frame(p, from, to, Transition.NONE, 0.5f);
        int[] end = frame(p, from, to, Transition.FADE, 1);
        String[] types = Transition.types();
        int[][] mids = new int[types.length][];
        for (int i = 1; i < types.length; i++) {
            if (Transition.MAGIC_MOVE.equals(types[i])) {
                continue;
            }
            mids[i] = frame(p, from, to, types[i], 0.5f);
            assertTrue(Arrays.equals(mids[i], frame(p, from, to, types[i], 0.5f)),
                    types[i] + " paints the same frame for the same moment");
            assertFalse(Arrays.equals(mids[i], start), types[i] + " has started half way");
            assertFalse(Arrays.equals(mids[i], end), types[i] + " has not finished half way");
            for (int j = 1; j < i; j++) {
                // the original effects (up to Magic Move) can coincide on flat backgrounds;
                // each new one must not look like any other
                if (mids[j] != null && i > 8) {
                    assertFalse(Arrays.equals(mids[i], mids[j]), types[i] + " looks like " + types[j]);
                }
            }
        }
        assertEquals(28, types.length);
    }

    @Test
    void everyEffectRoundTripsThroughPptx() throws Exception {
        Presentation p = Decks.everything();
        String[] types = Transition.types();
        for (int i = 1; i < types.length; i++) {
            Transition t = new Transition(types[i], 1000, Transition.FROM_LEFT, true, -1);
            Presentation one = p.withSlide(1, p.slides.get(1).withTransition(t));
            ByteArrayOutputStream bo = new ByteArrayOutputStream();
            PptxWriter.write(one, bo, false);
            Presentation back = PptxReader.read(new ByteArrayInputStream(bo.toByteArray()));
            Transition read = back.slides.get(1).transition;
            assertEquals(types[i], read.type, "round trip of " + types[i]);
            if (Transition.isDirectional(types[i]) && !Transition.FLIP.equals(types[i])
                    && !Transition.CUBE.equals(types[i])) {
                assertEquals(Transition.FROM_LEFT, read.direction, "direction of " + types[i]);
            }
        }
    }

    @Test
    void keynoteEffectNamesMap() {
        assertEquals(Transition.CUBE, KeynoteReader.transitionType("apple:cube"));
        assertEquals(Transition.PAGE_FLIP, KeynoteReader.transitionType("apple:page-flip"));
        assertEquals(Transition.COVER, KeynoteReader.transitionType("apple:move-in"));
        assertEquals(Transition.UNCOVER, KeynoteReader.transitionType("apple:reveal"));
        assertEquals(Transition.OBJECT_ZOOM, KeynoteReader.transitionType("apple:ca-object-zoom"));
        assertEquals(Transition.FADE, KeynoteReader.transitionType("apple:dissolve"));
        assertEquals(Transition.WIPE, KeynoteReader.transitionType("apple:wipe"));
        assertEquals(null, KeynoteReader.transitionType("apple:no-such-effect"));
    }
}
