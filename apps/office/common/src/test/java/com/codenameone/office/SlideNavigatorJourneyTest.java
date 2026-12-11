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
package com.codenameone.office;

import com.codename1.presentation.SlideView;
import com.codename1.testing.junit.CodenameOneTest;
import com.codename1.ui.Component;
import com.codename1.ui.Dialog;
import com.codename1.ui.Display;
import com.codename1.ui.Image;
import com.codenameone.office.ui.OfficeScreensTest;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/// The slide navigator of a long deck, clicked the way a person does it: the wheel to the end
/// of the list, then a press and release on the last thumbnails. Clicks stopped working once
/// the list reached its end.
///
/// The deck is a forty slide one built here, or any deck named by `office.navigator.deck`.
@CodenameOneTest
public class SlideNavigatorJourneyTest {
    private static OfficeApp app;

    @BeforeAll
    public static void start() throws Exception {
        OfficeScreensTest.installTheme();
        UserInput.onEdt(() -> {
            app = new OfficeApp();
            app.init(null);
            app.start();
        });
        UserInput.settle();
    }

    @AfterAll
    public static void restore() throws Exception {
        UserInput.onEdt(() -> com.codename1.ui.Toolbar.setGlobalToolbar(false));
        OfficeScreensTest.restoreMode();
    }

    private static SlideView open() throws Exception {
        String named = System.getProperty("office.navigator.deck");
        final String path = named != null ? named : KeyFixture.write("navigator.key", "Slide one");
        final String[] problem = new String[1];
        UserInput.onEdt(() -> problem[0] = app.openPath(path));
        UserInput.settle();
        assertNull(problem[0], "the deck opens");
        assertFalse(Display.getInstance().getCurrent() instanceof Dialog, "no dialog on open");
        final SlideView v = UserInput.byType(SlideView.class);
        assertNotNull(v, "the slide editor is shown");
        if (named == null) {
            UserInput.onEdt(() -> {
                while (v.getModel().getPresentation().getSlides().size() < 40) {
                    v.getModel().addSlide(v.getModel().getPresentation().getSlides().size());
                }
            });
            UserInput.settle();
        }
        return v;
    }

    @Test
    public void theLastThumbnailsTakeAClickOnceTheListIsAtItsEnd() throws Exception {
        final SlideView v = open();
        final Component strip = UserInput.byUiid("SlideViewThumbnails");
        assertNotNull(strip);
        int n = v.getModel().getPresentation().getSlides().size();
        assertTrue(strip.getScrollDimension().getHeight() > strip.getHeight(), "the thumbnails do not fit");
        UserInput.wheel(strip, n * 10);
        int max = strip.getScrollDimension().getHeight() - strip.getHeight();
        assertTrue(strip.getScrollY() >= max - 2, "the list is at its end: " + strip.getScrollY() + " of " + max);
        int x = strip.getAbsoluteX() + strip.getWidth() / 2;
        // getAbsoluteY() takes off the strip's own scroll; the strip's bottom on screen is
        int bottom = strip.getAbsoluteY() + strip.getScrollY() + strip.getHeight();
        int pitch = strip.getScrollDimension().getHeight() / n;
        for (int k = 0; k < 3; k++) {
            // the middle of the k-th thumbnail from the end, going up the list
            int y = bottom - pitch * k - pitch / 2 - Display.getInstance().convertToPixels(3);
            UserInput.click(x, y);
            assertEquals(n - 1 - k, v.getSlideIndex(), "a click at " + y + " on thumbnail " + (n - 1 - k)
                    + " of " + n + " scrolled " + strip.getScrollY());
        }
        shot(strip, "navigator-end");
    }

    private static void shot(Component c, String name) throws Exception {
        String dir = System.getProperty("journey.out");
        if (dir == null) {
            return;
        }
        final int[][] px = new int[1][];
        final int w = Math.max(1, c.getWidth());
        final int h = Math.max(1, c.getHeight());
        UserInput.onEdt(() -> {
            Image img = Image.createImage(w, h, 0xff000000);
            c.paintComponent(img.getGraphics(), true);
            px[0] = img.getRGB();
        });
        java.awt.image.BufferedImage b = new java.awt.image.BufferedImage(w, h,
                java.awt.image.BufferedImage.TYPE_INT_ARGB);
        b.setRGB(0, 0, w, h, px[0], 0, w);
        javax.imageio.ImageIO.write(b, "png", new java.io.File(dir, name + ".png"));
    }
}
