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
import com.codenameone.office.edit.PresentingClock;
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
    public void anAgentStartsTheShowWithItsNarrationAndReadsItBack() throws Exception {
        openDeck("agent-present.key");
        final String[] out = new String[2];
        UserInput.onEdt(() -> {
            try {
                for (com.codename1.ai.Tool t : app.agentTools()) {
                    if (t.getName().equals("deck_present")) {
                        out[0] = t.invoke("{\"from\":0}");
                    }
                }
            } catch (Exception e) {
                out[0] = e.toString();
            }
        });
        UserInput.settle();
        assertNotNull(Presenting.active(), "the tool starts the show");
        assertTrue(out[0] != null && out[0].indexOf("\"presenting\":true") >= 0, out[0]);
        UserInput.onEdt(() -> out[1] = com.codenameone.office.edit.EditorTools.showState());
        assertTrue(out[1].indexOf("\"slide\":0") >= 0, out[1]);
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

    // ink rows of a rendered slide: {top, bottom, leftmost ink x} for each run of rows with ink
    private static java.util.List<int[]> inkBands(int[] px, int w, int h) {
        java.util.List<int[]> bands = new java.util.ArrayList<int[]>();
        int top = -1;
        int left = w;
        for (int y = 0; y <= h; y++) {
            int rowLeft = -1;
            for (int x = 0; y < h && x < w; x++) {
                int c = px[y * w + x];
                if (((c >> 16) & 0xff) + ((c >> 8) & 0xff) + (c & 0xff) < 384) {
                    rowLeft = x;
                    break;
                }
            }
            if (rowLeft >= 0) {
                if (top < 0) {
                    top = y;
                    left = w;
                }
                left = Math.min(left, rowLeft);
            } else if (top >= 0) {
                bands.add(new int[] {top, y, left});
                top = -1;
            }
        }
        return bands;
    }

    @Test
    public void aKeynoteListKeepsOneSizeAndShowsItsBullets() throws Exception {
        final String path = KeyFixture.write("bullets.key", KeyFixture.bulletDeck());
        final String[] problem = new String[1];
        UserInput.onEdt(() -> problem[0] = app.openPath(path));
        UserInput.settle();
        assertNull(problem[0], "the deck opens");
        SlideView v = UserInput.byType(SlideView.class);
        final com.codename1.presentation.Presentation deck = v.getModel().getPresentation();
        ShapeElement box = null;
        for (SlideElement e : deck.slides.get(0).elements) {
            if (e instanceof ShapeElement && ((ShapeElement) e).text != null) {
                box = (ShapeElement) e;
            }
        }
        assertNotNull(box, "the list is on the slide");
        java.util.List<com.codename1.wordprocessing.Block> blocks = box.text.blocks;
        assertEquals(3, blocks.size());
        for (com.codename1.wordprocessing.Block b : blocks) {
            com.codename1.wordprocessing.Paragraph p = (com.codename1.wordprocessing.Paragraph) b;
            assertEquals(71f, p.text.runStyle(0).size, 0.01f,
                    "a paragraph with no style of its own continues the one before it");
            assertEquals(com.codename1.wordprocessing.Paragraph.BULLET, p.list,
                    "the list style says it is bulleted, through its parent");
            assertEquals("\u2726", p.listFormat, "with the slide's own bullet character");
        }
        // drawn: three lines of the same height, each with ink (its bullet) left of its text
        final int w = 960;
        final int h = 540;
        final int[][] px = new int[1][];
        UserInput.onEdt(() -> {
            Image img = Image.createImage(w, h, 0xffffffff);
            new com.codename1.presentation.SlideRenderer().paint(img.getGraphics(), deck,
                    deck.slides.get(0), 0, 0, 0.5f);
            px[0] = img.getRGB();
        });
        java.util.List<int[]> bands = inkBands(px[0], w, h);
        assertEquals(3, bands.size(), "three lines of ink");
        int[] first = bands.get(0);
        int textLeft = Math.round((100 + 4) * 0.5f);
        for (int[] b : bands) {
            int bh = b[1] - b[0];
            assertTrue(Math.abs(bh - (first[1] - first[0])) <= 3,
                    "every line is drawn the same size: " + bh + " vs " + (first[1] - first[0]));
            assertTrue(bh > 71 * 0.5f * 0.5f, "at the paragraph style's 71 pt: " + bh);
            assertTrue(b[2] < textLeft + 10, "each line starts with its bullet: " + b[2]);
        }
        // and the text itself starts past the bullet
        int col = first[2];
        boolean gap = false;
        for (int x = col; x < col + 80 && !gap; x++) {
            boolean ink = false;
            for (int y = first[0]; y < first[1]; y++) {
                int c = px[0][y * w + x];
                if (((c >> 16) & 0xff) + ((c >> 8) & 0xff) + (c & 0xff) < 384) {
                    ink = true;
                    break;
                }
            }
            gap = !ink && x > col + 4;
        }
        assertTrue(gap, "a bullet stands apart from the text it marks");
    }

    @Test
    public void aKeynotePackageFromFinderOpensThroughItsDirectoryUrl() throws Exception {
        // Finder hands a package document to the native Mac app as a directory URL ending in
        // a slash; the app once refused it as "Office cannot open . files"
        java.io.File pkg = new java.io.File("target/journey/package deck.key").getAbsoluteFile();
        pkg.mkdirs();
        java.io.FileOutputStream out = new java.io.FileOutputStream(new java.io.File(pkg, "Index.zip"));
        try {
            out.write(KeyFixture.bulletDeck());
        } finally {
            out.close();
        }
        final String url = "file://" + pkg.toURI().getRawPath();
        assertTrue(url.endsWith(".key/"), url);
        final String path = ExternalOpens.toPath(url);
        final String[] problem = new String[1];
        UserInput.onEdt(() -> problem[0] = app.openPath(path));
        UserInput.settle();
        assertNull(problem[0], "the package opens");
        SlideView v = UserInput.byType(SlideView.class);
        assertNotNull(v, "as a deck");
        assertEquals(1, v.getModel().getPresentation().slides.size());
    }

    @Test
    public void theSlideFillsTheEditorWithTheNotesClosedAsKeynoteOpensIt() throws Exception {
        SlideView v = openDeck("notes.key");
        assertFalse(v.getNotesView().isVisible() && v.getNotesView().getHeight() > 0,
                "no empty notes page sits under the slide");
    }

    @Test
    public void theControlBarAppearsOnPointerMoveAndLeavesWhenItRests() throws Exception {
        openDeck("bar.key");
        final Presenting p = play();
        // a frozen clock: the bar's real timer can only reschedule, and the test decides
        // when the idle wait has passed. The click on Play may itself have moved the
        // pointer, so the first tick sits far past any real move and settles the bar
        final long t0 = Long.MAX_VALUE / 4;
        UserInput.onEdt(() -> {
            PresentingClock.set(p, t0);
            PresentingClock.tick(p);
        });
        assertFalse(p.isControlsShown(), "the show rests as the slide alone");
        final com.codename1.ui.Container top = p.getAudienceWindow() != null
                ? p.getAudienceWindow() : p.getAudienceForm();
        UserInput.onEdt(() -> top.pointerHover(new int[] {top.getWidth() / 2},
                new int[] {top.getHeight() / 2}));
        UserInput.settle();
        assertTrue(p.isControlsShown(), "moving the pointer shows the controls");
        Component exit = null;
        for (Component c : collect(top)) {
            if ("presentExit".equals(c.getName())) {
                exit = c;
            }
        }
        assertNotNull(exit);
        float mm = exit.getStyle().getFont().getHeight()
                / (float) Display.getInstance().convertToPixels(1f);
        assertTrue(mm >= 3.5f, "the controls read from a chair: " + mm + " mm text");
        UserInput.onEdt(() -> {
            PresentingClock.set(p, t0 + Presenting.CONTROLS_IDLE_MS - 1);
            PresentingClock.tick(p);
        });
        assertTrue(p.isControlsShown(), "they stay while the idle wait runs");
        UserInput.onEdt(() -> {
            PresentingClock.set(p, t0 + Presenting.CONTROLS_IDLE_MS);
            PresentingClock.tick(p);
        });
        UserInput.settle();
        assertFalse(p.isControlsShown(), "and leave once the pointer rests");
        UserInput.onEdt(() -> PresentingClock.set(p, -1));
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
