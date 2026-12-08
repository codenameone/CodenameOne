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

import com.codename1.ui.geom.GeneralPath;
import com.codename1.wordprocessing.LayoutItem;
import com.codename1.wordprocessing.Measurer;
import com.codename1.wordprocessing.Picture;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/// A tiled picture fill repeats the picture at its own size instead of stretching it.
class PictureTileFillTest {
    @Test
    void tilesRepeatCroppedAndMirrored() {
        // a 40x40 pixel PNG is 30x30 points at 96 dpi
        Fill f = Fill.picture(new Picture("t", png(40, 40), "image/png", 75, 30, null))
                .withTile(new float[] {1, 1, 0, 0, 1, 0}, "tl");
        Recorder r = new Recorder();
        SlideRenderer.pictureFill(r, f, 0, 0, 75, 30);
        assertEquals(3, r.calls.size());
        float[] last = r.calls.get(2);
        assertEquals(60, last[0], 0.01f);
        assertEquals(15, last[2], 0.01f);
        assertEquals(0.5f, last[6], 0.01f, "the last tile is cropped on its right");
        assertEquals(1f, r.calls.get(1)[8], "every other tile is mirrored");
        assertEquals(0f, r.calls.get(0)[8] + last[8]);
    }

    @Test
    void scaledCenteredTilesCoverTheBox() {
        Fill f = Fill.picture(new Picture("t", png(40, 40), "image/png", 30, 30, null))
                .withTile(new float[] {0.5f, 0.5f, 0, 0, 0, 0}, "ctr");
        Recorder r = new Recorder();
        SlideRenderer.pictureFill(r, f, 0, 0, 30, 30);
        // 15 point tiles centered on a 30 point box start at 7.5: a 3x3 grid, edges cropped
        assertEquals(9, r.calls.size());
        float area = 0;
        for (float[] c : r.calls) {
            area += c[2] * c[3];
        }
        assertEquals(900, area, 0.1f);
    }

    @Test
    void anUnreadablePictureStretches() {
        Fill f = Fill.picture(new Picture("t", new byte[] {1, 2, 3}, "image/png", 30, 30, null))
                .withTile(new float[] {1, 1, 0, 0, 0, 0}, null);
        Recorder r = new Recorder();
        SlideRenderer.pictureFill(r, f, 0, 0, 90, 30);
        assertEquals(1, r.calls.size());
        assertTrue(r.calls.get(0)[2] >= 90);
    }

    static byte[] png(int w, int h) {
        byte[] b = new byte[33];
        byte[] sig = {(byte) 0x89, 'P', 'N', 'G', 13, 10, 26, 10, 0, 0, 0, 13, 'I', 'H', 'D', 'R'};
        System.arraycopy(sig, 0, b, 0, sig.length);
        b[18] = (byte) (w >> 8);
        b[19] = (byte) w;
        b[22] = (byte) (h >> 8);
        b[23] = (byte) h;
        b[24] = 8;
        b[25] = 2;
        return b;
    }

    static final class Recorder implements SlidePainter {
        final List<float[]> calls = new ArrayList<float[]>();

        @Override
        public Measurer measurer() {
            return null;
        }

        @Override
        public void push(float cx, float cy, float rotation, float dx, float dy, float scale,
                float alpha, float[] clip) {
        }

        @Override
        public void pop() {
        }

        @Override
        public void fill(GeneralPath path, int color, float alpha) {
        }

        @Override
        public void gradient(GeneralPath path, int from, int to, float angle, float alpha,
                float x, float y, float w, float h) {
        }

        @Override
        public void gradient(GeneralPath path, float[] positions, int[] colors, float angle,
                float alpha, float x, float y, float w, float h) {
        }

        @Override
        public void stroke(GeneralPath path, LineStyle line) {
        }

        @Override
        public void picture(Picture p, float x, float y, float w, float h, float cl, float ct,
                float cr, float cb, boolean flipH, boolean flipV, float a) {
            calls.add(new float[] {x, y, w, h, cl, ct, cr, cb, flipH ? 1 : 0, flipV ? 1 : 0});
        }

        @Override
        public void text(List<LayoutItem> items, Measurer m, float x, float y, float s) {
        }

        @Override
        public void chart(ChartElement chart, float x, float y, float w, float h) {
        }
    }
}
