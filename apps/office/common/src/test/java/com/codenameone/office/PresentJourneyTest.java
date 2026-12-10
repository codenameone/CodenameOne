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

import com.codename1.presentation.PictureElement;
import com.codename1.presentation.ShapeElement;
import com.codename1.presentation.Slide;
import com.codename1.presentation.SlideElement;
import com.codename1.presentation.SlideShow;
import com.codename1.presentation.SlideView;
import com.codename1.testing.junit.CodenameOneTest;
import com.codename1.ui.CN;
import com.codename1.ui.Component;
import com.codename1.ui.Desktop;
import com.codename1.ui.Dialog;
import com.codename1.ui.Display;
import com.codename1.ui.Form;
import com.codename1.ui.Image;
import com.codename1.ui.Window;
import com.codename1.ui.geom.Rectangle;
import com.codenameone.office.edit.Presenting;
import com.codenameone.office.ui.OfficeScreensTest;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/// A Keynote deck opened and presented the way a person does it: through the app's own open
/// path, its toolbar's Play button and the keyboard, judged by what is on screen.
///
/// Every step here once failed with a real deck: opening it ended in an "internal application
/// error" dialog, its titles were missing, Play showed the slides inside the document's
/// window, its narration never started, only the arrows moved the show and nothing on
/// screen led back out.
@CodenameOneTest
public class PresentJourneyTest {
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

    @AfterEach
    public void leave() {
        UserInput.onEdt(() -> {
            if (Presenting.active() != null) {
                Presenting.active().exit();
            }
            if (Display.getInstance().getCurrent() instanceof Dialog) {
                ((Dialog) Display.getInstance().getCurrent()).dispose();
            }
        });
        UserInput.settle();
    }

    private static SlideView openDeck(String name) throws Exception {
        final String path = KeyFixture.write(name, "Who is this for?");
        final String[] problem = new String[1];
        UserInput.onEdt(() -> problem[0] = app.openPath(path));
        UserInput.settle();
        assertNull(problem[0], "the deck opens");
        assertFalse(Display.getInstance().getCurrent() instanceof Dialog, "no dialog on open");
        SlideView v = UserInput.byType(SlideView.class);
        assertNotNull(v, "the slide editor is shown");
        return v;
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

    @Test
    public void openingTheDeckShowsItsTitleAndNoError() throws Exception {
        SlideView v = openDeck("title.key");
        Slide first = v.getModel().getPresentation().slides.get(0);
        ShapeElement title = null;
        for (SlideElement e : first.elements) {
            if (e instanceof ShapeElement && ((ShapeElement) e).text != null) {
                title = (ShapeElement) e;
            }
        }
        assertNotNull(title, "the title is on the slide");
        assertTrue(title.height > 100 && title.width > 1000,
                "a box grown to its text keeps its grown size: " + title.width + "x" + title.height);
        assertEquals(360, Math.round(title.x), "it grows out from its middle");
        assertEquals(50, Math.round(title.y), "and up from its bottom");
        shot(Display.getInstance().getCurrent(), "e2e-01-open");
    }

    @Test
    public void anExceptionOnTheEdtIsLoggedNotShownAsADialog() {
        CN.callSerially(() -> {
            throw new NullPointerException("thrown on purpose by the test");
        });
        UserInput.settle();
        assertFalse(Display.getInstance().getCurrent() instanceof Dialog,
                "an exception the EDT did not handle is logged, never an error dialog");
    }

    private static Presenting play() {
        Component button = null;
        for (Component c : UserInput.shown()) {
            if ("slide.present".equals(c.getName())) {
                button = c;
            }
        }
        assertNotNull(button, "the toolbar has Play");
        int[] p = UserInput.centre(button);
        UserInput.click(p[0], p[1]);
        UserInput.sleep(300);
        UserInput.settle();
        Presenting show = Presenting.active();
        assertNotNull(show, "Play started a presentation");
        return show;
    }

    private static void key(Presenting p, int code) {
        Window w = p.getAudienceWindow();
        if (w != null) {
            final int id = w.getWindowId();
            UserInput.onEdt(() -> Desktop.getInstance().windowKeyPressed(id, code));
            UserInput.sleep(20);
            UserInput.onEdt(() -> Desktop.getInstance().windowKeyReleased(id, code));
        } else {
            UserInput.key(code);
            return;
        }
        UserInput.settle();
    }

    @Test
    public void playPresentsFullScreenWithTheNarrationAndAWayOut() throws Exception {
        openDeck("present.key");
        Form editor = Display.getInstance().getCurrent();
        Presenting p = play();
        SlideShow s = p.getShow();
        assertTrue(s.isPlayingRecording(), "the recorded narration starts by itself");
        Window w = p.getAudienceWindow();
        if (Desktop.isSupported()) {
            assertNotNull(w, "the show is a window of its own, not the editor's");
            Rectangle main = Desktop.getInstance().getPrimaryMonitor().getBounds();
            Rectangle at = w.getWindowBounds();
            assertEquals(main.getWidth(), at.getWidth(), "it covers the main display");
            assertEquals(main.getHeight(), at.getHeight(), "it covers the main display");
            assertFalse(w.isDecorated(), "with no title bar");
            assertTrue(Display.getInstance().getCurrent() == editor, "the editor stays behind it");
            shot(w, "e2e-02-present");
        }
        Component exit = null;
        for (Component c : collect(w != null ? w : Display.getInstance().getCurrent())) {
            if ("presentExit".equals(c.getName()) && c.isVisible()) {
                exit = c;
            }
        }
        assertNotNull(exit, "there is a visible Exit on the show");
        Component narration = null;
        for (Component c : collect(w != null ? w : Display.getInstance().getCurrent())) {
            if ("presentNarration".equals(c.getName())) {
                narration = c;
            }
        }
        assertNotNull(narration, "the narration has a control");
        assertEquals("Stop narration", ((com.codename1.ui.Button) narration).getText(),
                "which says what it will do");
        p.exit();
        UserInput.settle();
        assertNull(Presenting.active());
        if (w != null) {
            assertTrue(w.isWindowDisposed(), "Exit closes the show");
        }
    }

    private static java.util.List<Component> collect(com.codename1.ui.Container c) {
        java.util.List<Component> out = new java.util.ArrayList<Component>();
        java.util.ArrayList<com.codename1.ui.Container> todo = new java.util.ArrayList<com.codename1.ui.Container>();
        todo.add(c);
        while (!todo.isEmpty()) {
            com.codename1.ui.Container k = todo.remove(todo.size() - 1);
            for (int i = 0; i < k.getComponentCount(); i++) {
                Component x = k.getComponentAt(i);
                out.add(x);
                if (x instanceof com.codename1.ui.Container) {
                    todo.add((com.codename1.ui.Container) x);
                }
            }
        }
        return out;
    }

    @Test
    public void theKeyboardMovesThroughTheShowAndEscapeLeavesIt() throws Exception {
        openDeck("keys.key");
        Presenting p = play();
        SlideShow s = p.getShow();
        // the arrows and the paging keys of either port: AWT's (34 Page Down, 35 End, 36
        // Home, 33 Page Up) and AppKit's function-key characters
        key(p, 34);
        assertEquals(1, s.getSlideIndex(), "Page Down goes forward");
        assertFalse(s.isPlayingRecording(), "moving by hand stops the narration");
        key(p, 8);
        assertEquals(0, s.getSlideIndex(), "Backspace goes back");
        key(p, ' ');
        assertEquals(1, s.getSlideIndex(), "Space goes forward");
        key(p, 0xF729);
        assertEquals(0, s.getSlideIndex(), "Home goes to the first slide");
        key(p, 35);
        assertEquals(1, s.getSlideIndex(), "End goes to the last slide");
        key(p, 0xF72C);
        assertEquals(0, s.getSlideIndex(), "Page Up goes back");
        key(p, -94);
        assertEquals(1, s.getSlideIndex(), "Right goes forward");
        Slide second = s.getPresentation().slides.get(1);
        PictureElement clip = null;
        for (SlideElement e : second.elements) {
            if (e instanceof PictureElement && ((PictureElement) e).isMedia()) {
                clip = (PictureElement) e;
            }
        }
        assertNotNull(clip, "the movie is on the slide");
        assertEquals(1f, clip.getMediaStart(), 0.01f, "with its trim");
        if (p.getAudienceWindow() != null) {
            shot(p.getAudienceWindow(), "e2e-03-movie-slide");
        }
        key(p, 27);
        assertTrue(p.isEnded(), "Escape leaves the show");
        assertNull(Presenting.active());
    }
}
