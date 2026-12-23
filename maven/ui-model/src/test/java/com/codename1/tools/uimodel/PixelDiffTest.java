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
package com.codename1.tools.uimodel;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.awt.image.BufferedImage;
import java.util.Collections;
import java.util.List;
import org.junit.jupiter.api.Test;

/// Where two pictures differ, and what is remembered of one.
class PixelDiffTest {
    private static final int RED = 0xff0000;
    private static final int BLUE = 0x0000ff;

    private static BufferedImage picture(int w, int h) {
        return new BufferedImage(w, h, BufferedImage.TYPE_INT_RGB);
    }

    private static void fill(BufferedImage img, int x, int y, int w, int h, int rgb) {
        for (int py = y; py < y + h; py++) {
            for (int px = x; px < x + w; px++) {
                img.setRGB(px, py, rgb);
            }
        }
    }

    /// A capture of a taller screen shows something where the other has nothing.
    @Test
    void whatOnlyTheTallerPictureHasIsDifferent() {
        BufferedImage low = picture(40, 40);
        BufferedImage high = picture(40, 90);
        fill(high, 10, 70, 10, 1, RED);
        for (PixelDiff d : new PixelDiff[]{PixelDiff.compare(low, high), PixelDiff.compare(high, low)}) {
            assertTrue(d.touches(new int[]{10, 65, 10, 10}));
            assertFalse(d.touches(new int[]{10, 0, 10, 40}));
        }
    }

    /// The letters of a word are one place to look at, and two buttons are two.
    @Test
    void whatIsCloseTogetherIsOneArea() {
        BufferedImage a = picture(200, 40);
        BufferedImage b = picture(200, 40);
        fill(b, 0, 10, 4, 4, RED);
        fill(b, 20, 10, 4, 4, RED);
        fill(b, 100, 10, 4, 4, RED);
        List<int[]> boxes = PixelDiff.compare(a, b).boxes();
        assertEquals(2, boxes.size());
        assertArrayEquals(new int[]{0, 10, 24, 4}, boxes.get(0));
        assertArrayEquals(new int[]{100, 10, 4, 4}, boxes.get(1));
    }

    /// What is random is so a little further than two captures happen to show, on every side.
    @Test
    void noiseIsTakenWithWhatIsAroundIt() {
        BufferedImage a = picture(80, 80);
        BufferedImage b = picture(80, 80);
        fill(b, 40, 40, 1, 1, RED);
        PixelDiff noise = PixelDiff.compare(a, b).spread();
        assertTrue(noise.has(33, 33) && noise.has(54, 33) && noise.has(33, 54) && noise.has(54, 54));
        assertFalse(noise.has(30, 40) || noise.has(57, 40) || noise.has(40, 30) || noise.has(40, 57));
    }

    @Test
    void aChecksumLeavesOutWhatIsToBeSkipped() {
        int[] all = {0, 0, 40, 40};
        List<int[]> clock = Collections.singletonList(new int[]{10, 10, 10, 10});
        BufferedImage a = picture(40, 40);
        BufferedImage b = picture(40, 40);
        fill(b, 12, 12, 5, 5, RED);
        assertNotEquals(PixelDiff.checksum(a, all), PixelDiff.checksum(b, all));
        assertEquals(PixelDiff.checksum(a, all, clock), PixelDiff.checksum(b, all, clock));
        fill(b, 30, 30, 1, 1, RED);
        assertNotEquals(PixelDiff.checksum(a, all, clock), PixelDiff.checksum(b, all, clock));
    }

    /// A component that is another width every time is still known by it.
    @Test
    void theMainColourIsThatOfTheMostPixels() {
        List<int[]> none = Collections.emptyList();
        BufferedImage red = picture(40, 40);
        BufferedImage blue = picture(40, 40);
        fill(red, 0, 0, 40, 40, RED);
        fill(red, 0, 0, 5, 5, BLUE);
        fill(blue, 0, 0, 40, 40, BLUE);
        String is = PixelDiff.mainColour(red, new int[]{0, 0, 40, 40}, none);
        assertEquals(is, PixelDiff.mainColour(red, new int[]{0, 0, 37, 40}, none));
        assertNotEquals(is, PixelDiff.mainColour(blue, new int[]{0, 0, 40, 40}, none));
        assertNotEquals(is, PixelDiff.mainColour(red, new int[]{0, 0, 5, 5}, none));
    }
}
