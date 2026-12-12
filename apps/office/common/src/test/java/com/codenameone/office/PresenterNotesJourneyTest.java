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
import com.codename1.ui.Image;
import com.codenameone.office.commands.CommandSet;
import com.codenameone.office.ui.OfficeScreensTest;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/// View > Presenter Notes on a deck whose slides have notes: the pane must show the
/// current slide's notes as soon as it opens. It opened as an empty white sheet, and the
/// notes appeared only after a click into it.
@CodenameOneTest
public class PresenterNotesJourneyTest {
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

    @Test
    public void openingTheNotesPaneShowsTheNotesWithoutAClick() throws Exception {
        final String path = KeyFixture.write("notes.key", "Slide one");
        final String[] problem = new String[1];
        UserInput.onEdt(() -> problem[0] = app.openPath(path));
        UserInput.settle();
        assertNull(problem[0], "the deck opens");
        final SlideView v = UserInput.byType(SlideView.class);
        assertNotNull(v, "the slide editor is shown");
        final CommandSet[] c = new CommandSet[1];
        UserInput.onEdt(() -> c[0] = app.journeyCommands());
        assertNotNull(c[0]);
        assertFalse(c[0].get("view.notes").isOn(), "a deck opens with the notes closed, as in Keynote");
        UserInput.onEdt(() -> assertNull(c[0].run("slide.notes", "Remember the live demo")));
        UserInput.settle();
        UserInput.onEdt(() -> assertNull(c[0].run("view.notes", null)));
        UserInput.settle();
        final Component notes = v.getNotesView();
        assertTrue(notes.isVisible() && notes.getHeight() > 0 && notes.getWidth() > 0,
                "the notes pane is open: " + UserInput.describe(notes));
        int ink = ink(notes, "presenter-notes-open");
        assertTrue(ink > 40, "the notes text is drawn at the top of the pane without a click, dark pixels: " + ink);
    }

    // dark pixels inside the component's bounds on the form as painted now, with no event
    // in between
    private static int ink(final Component c, String name) throws Exception {
        final int[][] px = new int[1][];
        final int w = Math.max(1, c.getWidth());
        final int h = Math.max(1, c.getHeight());
        UserInput.onEdt(() -> {
            com.codename1.ui.Form f = c.getComponentForm();
            Image img = Image.createImage(f.getWidth(), f.getHeight(), 0xffffffff);
            f.paintComponent(img.getGraphics(), true);
            px[0] = img.subImage(c.getAbsoluteX(), c.getAbsoluteY(), w, h, true).getRGB();
        });
        int dark = 0;
        // the upper two thirds: before the fix the first line sat just past the bottom edge,
        // under a page's inch of top margin, with only its tops of letters in the pane
        for (int i = 0; i < w * (h * 2 / 3); i++) {
            int p = px[0][i];
            int lum = ((p >> 16) & 0xff) + ((p >> 8) & 0xff) + (p & 0xff);
            if (lum < 300) {
                dark++;
            }
        }
        String dir = System.getProperty("journey.out");
        if (dir != null) {
            java.awt.image.BufferedImage b = new java.awt.image.BufferedImage(w, h,
                    java.awt.image.BufferedImage.TYPE_INT_ARGB);
            b.setRGB(0, 0, w, h, px[0], 0, w);
            javax.imageio.ImageIO.write(b, "png", new java.io.File(dir, name + ".png"));
        }
        return dark;
    }
}
