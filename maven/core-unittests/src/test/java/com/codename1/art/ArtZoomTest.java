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
package com.codename1.art;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertTrue;

/// A drawing stays visible however far it is zoomed in.
class ArtZoomTest {

    private static final String BLURRED = "<svg xmlns='http://www.w3.org/2000/svg' width='800' height='600'>"
            + "<defs><filter id='b'><feGaussianBlur stdDeviation='40'/></filter></defs>"
            + "<circle cx='400' cy='300' r='200' fill='#cc3333' filter='url(#b)'/></svg>";

    /// A blur is padded by several blur widths per stage, measured in device pixels, so at a
    /// high zoom the layer outgrew any raster and the render threw: the view drew nothing.
    @Test
    void aBlurredShapeRendersAtAHighZoom() throws Exception {
        ArtDocument d = ArtFormats.read(BLURRED.getBytes("UTF-8"));
        double z = 64;
        int w = 400;
        int h = 300;
        Matrix view = new Matrix(z, 0, 0, z, w / 2.0 - 400 * z, h / 2.0 - 300 * z);
        Raster r = new ArtRenderer().render(d, view, new int[]{0, 0, w, h});
        int p = r.getPixels()[(h / 2) * w + w / 2];
        assertTrue((p >>> 24) > 200, "the middle of the circle is opaque");
        assertTrue(((p >> 16) & 0xff) > 150 && (p & 0xff) < 100, "and red");
    }

    /// The reduced copy a wide blur runs on comes back the same colour and position.
    @Test
    void reducedEffectsKeepColourAndPlace() {
        int[] px = new int[16 * 16];
        for (int i = 0; i < px.length; i++) {
            px[i] = 0xff2050a0;
        }
        Raster small = ArtRenderer.upsample(ArtRenderer.downsample(new Raster(-8, 4, 16, 16, px), 4), 4,
                new int[]{-100, -100, 200, 200});
        assertTrue(small.getX() == -8 && small.getY() == 4, "position kept");
        int c = small.getPixels()[small.getWidth() * 8 + 8];
        assertTrue(c == 0xff2050a0, "colour kept: " + Integer.toHexString(c));
    }

    /// The wheel pans a document wider than the view, stops at its edge, and leaves one
    /// that fits alone so the wheel reaches whatever scrolls around it. A drawing larger
    /// than its window could not be moved by the wheel at all.
    @Test
    void theWheelPansADocumentLargerThanTheView() {
        double p = ArtView.wheelPan(0, -40, 700, 1000);
        assertTrue(p == -40, "a notch moves it: " + p);
        assertTrue(ArtView.wheelPan(-290, -40, 700, 1000) == -300, "it stops at the far edge");
        assertTrue(ArtView.wheelPan(0, 40, 700, 1000) == 0, "and at the near one");
        assertTrue(ArtView.wheelPan(50, -40, 700, 600) == 50, "a document that fits is left alone");
    }
}
