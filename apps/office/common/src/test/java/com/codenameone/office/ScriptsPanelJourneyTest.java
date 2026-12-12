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

import com.codename1.components.SpanLabel;
import com.codename1.presentation.SlideView;
import com.codename1.testing.junit.CodenameOneTest;
import com.codename1.ui.Button;
import com.codename1.ui.Component;
import com.codename1.ui.Display;
import com.codename1.ui.Form;
import com.codename1.ui.Image;
import com.codenameone.office.commands.CommandSet;
import com.codenameone.office.ui.DockedPanel;
import com.codenameone.office.ui.OfficeScreensTest;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

/// Tools > Scripts... opens beside the document, never in place of it. It replaced the whole
/// window with a form of code and a small back arrow; now it is a docked panel with a title,
/// a paragraph on what scripts are, examples with Try it, and Close and Escape.
@CodenameOneTest
public class ScriptsPanelJourneyTest {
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
    public void scriptsOpenBesideTheDocumentAndTheExamplesRun() throws Exception {
        final String path = KeyFixture.write("scripts.key", "Slide one");
        final String[] problem = new String[1];
        UserInput.onEdt(() -> problem[0] = app.openPath(path));
        UserInput.settle();
        assertNull(problem[0], "the deck opens");
        final SlideView v = UserInput.byType(SlideView.class);
        assertNotNull(v);
        final Form docForm = Display.getInstance().getCurrent();
        final CommandSet[] c = new CommandSet[1];
        UserInput.onEdt(() -> c[0] = app.journeyCommands());
        assertTrue(c[0].get("tools.macros").getLabel().endsWith("..."),
                "a command that opens a workspace ends with an ellipsis: " + c[0].get("tools.macros").getLabel());
        UserInput.onEdt(() -> assertNull(c[0].run("tools.macros", null)));
        UserInput.settle();

        assertSame(docForm, Display.getInstance().getCurrent(), "the document's window stays; Scripts is not a new form");
        assertTrue(v.getWidth() > 0 && v.isVisible(), "the slides are still in view");
        final DockedPanel[] p = new DockedPanel[1];
        UserInput.onEdt(() -> p[0] = DockedPanel.current(docForm));
        assertNotNull(p[0], "Scripts is docked beside the document");
        assertEquals("Scripts", p[0].getTitle());
        assertTrue(p[0].getComponent().getWidth() > 0, "the panel has room");
        assertTrue(p[0].getComponent().getWidth() < docForm.getWidth() / 2, "the panel leaves the document most of the window");
        Component about = UserInput.byName(DockedPanel.NAME + ".about");
        assertTrue(about instanceof SpanLabel && ((SpanLabel) about).getText().indexOf("Scripts automate") >= 0,
                "a paragraph says what scripts do");
        assertNotNull(UserInput.byName(DockedPanel.NAME + ".close"), "a Close button");
        Component tryIt = UserInput.byName("scripts.try.add-a-slide.js");
        assertTrue(tryIt instanceof Button, "a deck offers the Add a slide example");
        assertNotNull(UserInput.byName("scripts.try.what-can-a-script-do.js"), "and the one for any file");
        shot(docForm, "scripts-panel");

        final int before = v.getModel().getSlideCount();
        UserInput.onEdt(() -> ((Button) tryIt).pressed());
        UserInput.onEdt(() -> ((Button) tryIt).released());
        UserInput.settle();
        assertEquals(before + 1, v.getModel().getSlideCount(), "Try it ran the example on the open deck");
        Component out = UserInput.byName("scripts.output");
        assertTrue(out instanceof SpanLabel && ((SpanLabel) out).getText().indexOf("Added a slide") >= 0,
                "the example's output is shown: " + (out instanceof SpanLabel ? ((SpanLabel) out).getText() : out));
        shot(docForm, "scripts-panel-tried");

        UserInput.key(27);
        UserInput.settle();
        UserInput.onEdt(() -> p[0] = DockedPanel.current(docForm));
        assertNull(p[0], "Escape closes the panel");
        assertSame(docForm, Display.getInstance().getCurrent());
        assertNull(UserInput.byName(DockedPanel.NAME), "the panel is gone");

        // and the Close button closes it too
        UserInput.onEdt(() -> assertNull(c[0].run("tools.macros", null)));
        UserInput.settle();
        Component close = UserInput.byName(DockedPanel.NAME + ".close");
        assertTrue(close instanceof Button);
        UserInput.onEdt(() -> ((Button) close).pressed());
        UserInput.onEdt(() -> ((Button) close).released());
        UserInput.settle();
        assertNull(UserInput.byName(DockedPanel.NAME), "Close closes the panel");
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
