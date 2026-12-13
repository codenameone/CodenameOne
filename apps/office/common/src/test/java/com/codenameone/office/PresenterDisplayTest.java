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
import com.codename1.ui.Button;
import com.codename1.ui.Component;
import com.codename1.ui.Container;
import com.codename1.ui.Desktop;
import com.codename1.ui.Dialog;
import com.codename1.ui.Display;
import com.codename1.ui.Window;
import com.codenameone.office.edit.Presenting;
import com.codenameone.office.model.OfficeFile;
import com.codenameone.office.model.PartKind;
import com.codenameone.office.edit.PresenterSettings;
import com.codenameone.office.edit.PresenterView;
import com.codenameone.office.edit.PresentingClock;
import com.codenameone.office.ui.AppMenus;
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
import static org.junit.jupiter.api.Assumptions.assumeTrue;

/// Playing a deck the way Keynote plays one: Play from the slide being edited and Play from
/// Start from the first, the show covering the whole display, and the presenter display with
/// its elements, its Customize panel remembered between shows, and the show's keys.
///
/// Before this Play went back to slide 1 on any deck with a recorded narration, the show was
/// a window at the monitor's bounds that left the Mac menu bar showing, and the presenter's
/// view was a painted side panel with nothing to customize and no keys beyond moving.
@CodenameOneTest
public class PresenterDisplayTest {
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
            PresenterSettings.reset();
        });
        UserInput.settle();
    }

    private static SlideView openDeck(String name) throws Exception {
        final String path = KeyFixture.write(name, "Presenter");
        final String[] problem = new String[1];
        UserInput.onEdt(() -> problem[0] = app.openPath(path));
        UserInput.settle();
        assertNull(problem[0], "the deck opens");
        SlideView v = UserInput.byType(SlideView.class);
        assertNotNull(v, "the slide editor is shown");
        return v;
    }

    // a new deck of plain slides: the fixture deck's second slide holds a video clip, and a
    // show on it needs a media player the headless container does not have
    private static SlideView newDeck(String title, int slides) {
        UserInput.onEdt(() -> app.open(null, new OfficeFile(PartKind.DECK, title)));
        UserInput.settle();
        for (int i = 1; i < slides; i++) {
            assertTrue(AppMenus.of(Display.getInstance().getCurrent()).invoke("Slide/New Slide"));
            UserInput.settle();
        }
        SlideView v = UserInput.byType(SlideView.class);
        assertNotNull(v, "the slide editor is shown");
        assertEquals(slides, v.getModel().getPresentation().slides.size());
        return v;
    }

    // an offscreen picture of a component, beside the journey's, for judging against Keynote
    private static void shot(Component c, String name) throws Exception {
        String dir = System.getProperty("journey.out");
        if (dir == null) {
            return;
        }
        java.io.File out = new java.io.File(new java.io.File(dir).getParentFile(), "present2");
        out.mkdirs();
        final int[][] px = new int[1][];
        final int w = Math.max(1, c.getWidth());
        final int h = Math.max(1, c.getHeight());
        UserInput.onEdt(() -> {
            com.codename1.ui.Image img = com.codename1.ui.Image.createImage(w, h, 0xff000000);
            c.paintComponent(img.getGraphics(), true);
            px[0] = img.getRGB();
        });
        java.awt.image.BufferedImage b = new java.awt.image.BufferedImage(w, h,
                java.awt.image.BufferedImage.TYPE_INT_ARGB);
        b.setRGB(0, 0, w, h, px[0], 0, w);
        javax.imageio.ImageIO.write(b, "png", new java.io.File(out, name + ".png"));
    }

    private static Component named(Container root, String name) {
        for (int i = 0; i < root.getComponentCount(); i++) {
            Component c = root.getComponentAt(i);
            if (name.equals(c.getName())) {
                return c;
            }
            if (c instanceof Container) {
                Component f = named((Container) c, name);
                if (f != null) {
                    return f;
                }
            }
        }
        return null;
    }

    private static void press(Component c) {
        assertTrue(c instanceof Button, c + " is a button");
        UserInput.onEdt(() -> {
            ((Button) c).pressed();
            ((Button) c).released();
        });
        UserInput.settle();
    }

    private static void key(Presenting p, int code) {
        Window w = p.getAudienceWindow();
        if (w != null) {
            final int id = w.getWindowId();
            UserInput.onEdt(() -> Desktop.getInstance().windowKeyPressed(id, code));
            UserInput.sleep(20);
            UserInput.onEdt(() -> Desktop.getInstance().windowKeyReleased(id, code));
            UserInput.settle();
        } else {
            UserInput.key(code);
        }
    }

    // a real click at the middle of `c`, through the window the presenter display is in, so
    // the hit test picks the component the way a pointer would
    static void tap(Presenting p, Component c) {
        int[] at = UserInput.centre(c);
        pointer(p, at[0], at[1], at[0], at[1]);
    }

    // a real press, drag and release from one point to another on the presenter display
    static void pointer(Presenting p, int x0, int y0, int x1, int y1) {
        Window w = p.getPresenterWindow() != null ? p.getPresenterWindow() : p.getAudienceWindow();
        if (w == null) {
            if (x0 == x1 && y0 == y1) {
                UserInput.click(x0, y0);
            } else {
                UserInput.drag(x0, y0, x1, y1);
            }
            return;
        }
        final int id = w.getWindowId();
        UserInput.onEdt(() -> Desktop.getInstance().windowPointerPressed(id, new int[] {x0}, new int[] {y0}));
        UserInput.sleep(30);
        for (int i = 1; i <= 8 && (x0 != x1 || y0 != y1); i++) {
            final int x = x0 + (x1 - x0) * i / 8;
            final int y = y0 + (y1 - y0) * i / 8;
            UserInput.onEdt(() -> Desktop.getInstance().windowPointerDragged(id, new int[] {x}, new int[] {y}));
            UserInput.sleep(16);
        }
        UserInput.onEdt(() -> Desktop.getInstance().windowPointerReleased(id, new int[] {x1}, new int[] {y1}));
        UserInput.settle();
    }

    private static Presenting rehearse(SlideView v) {
        UserInput.onEdt(() -> Presenting.start(v.getModel(), 0, true));
        UserInput.settle();
        Presenting p = Presenting.active();
        assertNotNull(p, "the rehearsal runs");
        return p;
    }

    // Keynote's "Record Slideshow": the show runs with a Recording mark, every slide change
    // is timed, and leaving stores the recording in the deck, where Play Recording finds it
    // and Clear Recording (an undoable edit) removes it.
    @Test
    public void recordSlideshowStoresTheNarrationInTheDeck() throws Exception {
        SlideView v = newDeck("Narrated", 3);
        assertFalse(v.getModel().getPresentation().hasRecording());
        UserInput.onEdt(() -> Presenting.record(v.getModel(), 0));
        UserInput.settle();
        Presenting p = Presenting.active();
        assertNotNull(p);
        assertTrue(p.isRecordingNarration(), "the show records");
        Container top = p.getShow().getParent();
        while (top.getParent() != null) {
            top = top.getParent();
        }
        assertNotNull(named(top, "presentRecording"), "and says so");
        UserInput.onEdt(() -> p.getShow().next());
        UserInput.settle();
        UserInput.onEdt(() -> p.getShow().next());
        UserInput.settle();
        UserInput.onEdt(() -> p.exit());
        UserInput.settle();
        com.codename1.presentation.Presentation deck = v.getModel().getPresentation();
        assertTrue(deck.hasRecording(), "leaving the show keeps the recording in the deck");
        // and saving the deck keeps it: the editor's own save, opened again
        com.codenameone.office.edit.PartEditor saved = com.codenameone.office.edit.PartEditors.open(
                com.codenameone.office.model.PartKind.DECK,
                deck.toBytes(com.codename1.presentation.Presentation.Format.NATIVE));
        com.codename1.presentation.Presentation reopened =
                com.codename1.presentation.Presentation.read(saved.save());
        assertTrue(reopened.hasRecording(), "the saved deck has its recording");
        com.codename1.presentation.SlideShow again = new com.codename1.presentation.SlideShow(reopened);
        assertTrue(again.playRecordingFromCurrentSlide(), "and it plays");
        again.stopRecording();

        UserInput.onEdt(() -> Presenting.start(v.getModel(), 0));
        UserInput.settle();
        Presenting replay = Presenting.active();
        assertTrue(replay.getShow().isPlayingRecording(), "Play plays it");
        UserInput.onEdt(() -> replay.exit());
        UserInput.settle();

        UserInput.onEdt(() -> v.getModel().setPresentation(v.getModel().getPresentation().withoutRecording()));
        assertFalse(v.getModel().getPresentation().hasRecording(), "Clear Recording removes it");
        UserInput.onEdt(() -> v.getModel().undo());
        assertTrue(v.getModel().getPresentation().hasRecording(), "as an edit that can be undone");
    }

    @Test
    public void playStartsAtTheSlideBeingEditedAndPlayFromStartAtTheFirst() throws Exception {
        // the fixture deck has a recorded narration: that is what sent Play back to slide 1
        SlideView v = openDeck("play-current.key");
        UserInput.onEdt(() -> {
            v.setSlideIndex(1);
            // without its movie, which the headless container has no player for
            v.selectAll();
            v.deleteSelection();
        });
        UserInput.settle();
        assertTrue(v.getModel().getPresentation().hasRecording(), "the narration is still there");
        Component play = null;
        for (Component c : UserInput.shown()) {
            if ("slide.present".equals(c.getName())) {
                play = c;
            }
        }
        assertNotNull(play, "the toolbar has Play");
        int[] at = UserInput.centre(play);
        UserInput.click(at[0], at[1]);
        UserInput.settle();
        Presenting p = Presenting.active();
        assertNotNull(p, "Play started the show");
        assertEquals(1, p.getShow().getSlideIndex(), "Play starts on the slide being edited");
        // Keynote joins the recording where it reached this slide, rather than going back
        assertTrue(p.getShow().isPlayingRecording(), "the narration plays from the slide's moment");
        assertEquals(1, p.getShow().getSlideIndex(), "and the show stays on the slide played from");
        UserInput.onEdt(() -> p.exit());
        UserInput.settle();

        AppMenus menus = AppMenus.of(Display.getInstance().getCurrent());
        assertTrue(menus.invoke("Slide/Play Slideshow"));
        UserInput.settle();
        assertEquals(1, Presenting.active().getShow().getSlideIndex(), "so does Slide > Play Slideshow");
        UserInput.onEdt(() -> Presenting.active().exit());
        UserInput.settle();

        assertTrue(AppMenus.of(Display.getInstance().getCurrent()).invoke("Slide/Play from Start"));
        UserInput.settle();
        Presenting q = Presenting.active();
        assertEquals(0, q.getShow().getSlideIndex(), "Play from Start starts on the first slide");
        assertTrue(q.getShow().isPlayingRecording(), "and plays the narration recorded from there");
    }

    @Test
    public void theShowCoversTheWholeDisplay() throws Exception {
        SlideView v = newDeck("Full screen", 2);
        UserInput.onEdt(() -> Presenting.start(v.getModel(), 1));
        UserInput.settle();
        Presenting p = Presenting.active();
        Window w = p.getAudienceWindow();
        assumeTrue(w != null, "a port with desktop windows");
        assertTrue(w.isFullScreen(), "the show asks to cover the display, menu bar and Dock included");
        UserInput.sleep(300);
        UserInput.settle();
        java.awt.Rectangle screen = java.awt.GraphicsEnvironment.getLocalGraphicsEnvironment()
                .getDefaultScreenDevice().getDefaultConfiguration().getBounds();
        boolean covered = false;
        for (java.awt.Window aw : java.awt.Window.getWindows()) {
            if (aw.isShowing() && aw.getBounds().equals(screen)) {
                covered = true;
            }
        }
        assertTrue(covered, "a window covers the screen's whole bounds " + screen);
        UserInput.onEdt(() -> p.exit());
        UserInput.settle();
        assertFalse(w.isFullScreen(), "leaving the show gives the display back");
    }

    @Test
    public void theRehearsalShowsEveryPresenterElement() throws Exception {
        SlideView v = openDeck("presenter-elements.key");
        Presenting p = rehearse(v);
        PresenterView pv = p.getPresenterView();
        assertNotNull(pv, "a rehearsal shows the presenter display on the one screen");
        assertTrue(p.isPresenterViewShown());
        for (String n : new String[] {"presenterClock", "presenterTimer", "presenterCounter",
            "presenterNext", "presenterNotes", "presenterReady", "presenterCustomize",
            "presenterDivider", "presenterNotesBigger", "presenterNotesSmaller"}) {
            Component c = named(pv, n);
            assertNotNull(c, n + " is on the presenter display");
            assertTrue(c.isVisible() && c.getWidth() > 0 && c.getHeight() > 0, n + " shows");
        }
        String[] h = pv.getHeaderTexts();
        assertEquals("1 of 2", h[2], "the slide counter");
        assertTrue(h[0].endsWith("AM") || h[0].endsWith("PM"), "the time of day: " + h[0]);
        assertTrue(h[1].indexOf(':') > 0, "the elapsed timer: " + h[1]);
        assertTrue(pv.isReady(), "ready to advance with no build playing");
        shot(pv, "presenter-rehearse");
        assertTrue(p.getShow().getParent() != null, "the current slide is the show itself");

        long t0 = 1000000000000L;
        UserInput.onEdt(() -> PresentingClock.set(pv, t0));
        UserInput.onEdt(() -> pv.resetTimer());
        UserInput.onEdt(() -> PresentingClock.set(pv, t0 + 65000));
        assertEquals("1:05", pv.getHeaderTexts()[1], "elapsed time");
    }

    // The Customize panel lies over the slides. Its controls are not focusable, so the
    // keys stay with the show, and the hit test used to pass them by for the show under them:
    // a click on "Next slide larger than current" advanced the slide and left the box as it was.
    @Test
    public void customizeOptionsTakeTheirOwnClicks() throws Exception {
        SlideView v = newDeck("Customize clicks", 3);
        Presenting p = rehearse(v);
        final PresenterView pv = p.getPresenterView();
        // the current slide wide, so the centred panel lies over it as on a laptop's display
        final Component body = named(pv, "presenterDivider").getParent();
        UserInput.onEdt(() -> PresentingClock.dragDivider(pv, body.getAbsoluteX() + body.getWidth()));
        UserInput.settle();
        press((Button) named(pv, "presenterCustomize"));
        assertTrue(pv.isOptionsShown());
        UserInput.settle();
        Component front = named(pv, "presenterOption.nextProminent");
        int[] at = UserInput.centre(front);
        Component cur = named(pv, "presenterCurrentPane");
        Component nxt = named(pv, "presenterNextPane");
        Component notes = named(pv, "presenterNotesBox");
        assertTrue(cur.contains(at[0], at[1]) || nxt.contains(at[0], at[1]) || notes.contains(at[0], at[1]),
                "the option lies over the slides and notes");
        int slide = p.getShow().getSlideIndex();
        int step = p.getShow().getBuildStep();
        tap(p, front);
        assertTrue(PresenterSettings.isNextProminent(), "the click turned the option on");
        assertTrue(((com.codename1.ui.CheckBox) front).isSelected(), "and the box shows it");
        assertEquals(slide, p.getShow().getSlideIndex(), "the click did not advance the slide");
        assertEquals(step, p.getShow().getBuildStep(), "nor play a build");
        // a click on the panel between its options is the panel's too
        Component panel = named(pv, "presenterOptions");
        pointer(p, panel.getAbsoluteX() + 4, panel.getAbsoluteY() + 4,
                panel.getAbsoluteX() + 4, panel.getAbsoluteY() + 4);
        assertEquals(slide, p.getShow().getSlideIndex(), "nor does a click on the panel itself");
        tap(p, named(pv, "presenterOptionsDone"));
        assertFalse(pv.isOptionsShown(), "Done closes the panel by a click too");
        assertEquals(slide, p.getShow().getSlideIndex());
    }

    // Keynote's "Customize Presenter Display": with the panel open every element shown has a
    // frame, dragged by its middle to move it and by a corner to resize it, and the next show
    // has each where it was left. Reset Layout goes back to the standard layout.
    @Test
    public void arrangingThePresenterDisplayByDragIsRemembered() throws Exception {
        SlideView v = newDeck("Arrange", 2);
        Presenting p = rehearse(v);
        final PresenterView pv = p.getPresenterView();
        press((Button) named(pv, "presenterCustomize"));
        UserInput.settle();
        Component arranger = named(pv, "presenterArranger");
        assertNotNull(arranger, "Customize lets the elements be arranged");
        assertTrue(arranger.isVisible() && arranger.getWidth() > 0, "and frames them");
        shot(pv, "presenter-arrange");
        int slide = p.getShow().getSlideIndex();

        // the clock, from the header band, moved down and right by its middle
        Component clock = named(pv, "presenterClock");
        int[] c0 = {clock.getAbsoluteX(), clock.getAbsoluteY(), clock.getWidth(), clock.getHeight()};
        int[] mid = UserInput.centre(clock);
        pointer(p, mid[0], mid[1], mid[0] + 200, mid[1] + 150);
        assertEquals(slide, p.getShow().getSlideIndex(), "arranging never moves the show");
        assertTrue(Math.abs(clock.getAbsoluteX() - (c0[0] + 200)) <= 12, "the clock moved right: "
                + clock.getAbsoluteX() + " from " + c0[0]);
        assertTrue(clock.getAbsoluteY() > c0[1] + 100, "and down: " + clock.getAbsoluteY() + " from " + c0[1]);

        // the notes, smaller by their bottom right corner
        Component notes = named(pv, "presenterNotesBox");
        int nw = notes.getWidth();
        int nh = notes.getHeight();
        int nx = notes.getAbsoluteX();
        int ny = notes.getAbsoluteY();
        pointer(p, nx + nw, ny + nh, nx + nw - 120, ny + nh - 90);
        assertTrue(Math.abs(notes.getWidth() - (nw - 120)) <= 12, "the notes narrowed: " + notes.getWidth()
                + " from " + nw);
        assertTrue(Math.abs(notes.getHeight() - (nh - 90)) <= 12, "and got shorter: " + notes.getHeight()
                + " from " + nh);
        assertEquals(nx, notes.getAbsoluteX(), 3, "their top left corner stayed");

        // the timer made larger by its corner, and its figures with it
        Component timer = named(pv, "presenterTimer");
        int th = timer.getHeight();
        int tx = timer.getAbsoluteX() + timer.getWidth();
        int ty = timer.getAbsoluteY() + timer.getHeight();
        pointer(p, tx, ty, tx + 150, ty + 120);
        assertTrue(timer.getHeight() > th + 80, "the timer grew: " + timer.getHeight() + " from " + th);
        assertTrue(timer.getPreferredH() > th, "its figures with it");
        shot(pv, "presenter-arranged");
        int[] clockAt = {clock.getAbsoluteX(), clock.getAbsoluteY()};
        int[] notesAt = {notes.getAbsoluteX(), notes.getAbsoluteY(), notes.getWidth(), notes.getHeight()};
        tap(p, named(pv, "presenterOptionsDone"));
        assertFalse(pv.isOptionsShown());
        assertFalse(named(pv, "presenterArranger").isVisible(), "Done leaves the arrangement as it is");
        assertEquals(clockAt[0], clock.getAbsoluteX(), 2);
        UserInput.onEdt(() -> p.exit());
        UserInput.settle();

        Presenting again = rehearse(v);
        PresenterView pv2 = again.getPresenterView();
        UserInput.settle();
        Component clock2 = named(pv2, "presenterClock");
        Component notes2 = named(pv2, "presenterNotesBox");
        assertEquals(clockAt[0], clock2.getAbsoluteX(), 3, "the next show has the clock where it was left");
        assertEquals(clockAt[1], clock2.getAbsoluteY(), 3);
        assertEquals(notesAt[2], notes2.getWidth(), 3, "and the notes at their size");
        assertEquals(notesAt[3], notes2.getHeight(), 3);

        press((Button) named(pv2, "presenterCustomize"));
        press((Button) named(pv2, "presenterOptionsResetLayout"));
        UserInput.settle();
        assertTrue(named(pv2, "presenterDivider").getWidth() > 0, "Reset Layout brings back the standard layout");
        assertTrue(clock2.getAbsoluteY() < named(pv2, "presenterCurrentPane").getAbsoluteY(),
                "with the clock back in the header");
    }

    @Test
    public void customizingThePresenterDisplayIsRemembered() throws Exception {
        SlideView v = openDeck("presenter-custom.key");
        Presenting p = rehearse(v);
        final PresenterView pv = p.getPresenterView();
        press((Button) named(pv, "presenterCustomize"));
        assertTrue(pv.isOptionsShown(), "Customize opens the options");
        shot(pv, "presenter-customize");
        press((Button) named(pv, "presenterOption.clock"));
        assertFalse(PresenterSettings.isShown(PresenterSettings.CLOCK), "the clock is turned off");
        assertFalse(named(pv, "presenterClock").isVisible(), "and leaves the display");
        press((Button) named(pv, "presenterOption.nextProminent"));
        assertTrue(PresenterSettings.isNextProminent(), "the next slide is the large one");
        press((Button) named(pv, "presenterOption.countdown"));
        assertTrue(PresenterSettings.isCountdown());
        press((Button) named(pv, "presenterNotesBigger"));
        int notes = PresenterSettings.getNotesSize();
        assertEquals(6, notes, "the notes grow a step");
        press((Button) named(pv, "presenterOptionsDone"));
        assertFalse(pv.isOptionsShown());
        UserInput.settle();
        Component next = named(pv, "presenterNextPane");
        Component divider = named(pv, "presenterDivider");
        assertTrue(next.getX() < divider.getX(), "the next slide is in the large pane");
        final Component body = divider.getParent();
        UserInput.onEdt(() -> PresentingClock.dragDivider(pv, body.getAbsoluteX() + body.getWidth() / 2));
        UserInput.settle();
        assertEquals(500, PresenterSettings.getDivider(), "the divider moved to the middle");
        UserInput.onEdt(() -> p.exit());
        UserInput.settle();

        Presenting again = rehearse(v);
        PresenterView pv2 = again.getPresenterView();
        UserInput.settle();
        assertFalse(named(pv2, "presenterClock").isVisible(), "the next show remembers the clock is off");
        assertTrue(pv2.getHeaderTexts()[1].endsWith("left"), "and that the timer counts down");
        shot(pv2, "presenter-customized");
        Component d2 = named(pv2, "presenterDivider");
        Component b2 = d2.getParent();
        int expected = b2.getWidth() / 2;
        assertTrue(Math.abs(d2.getX() - expected) <= 2, "and where the divider was: " + d2.getX()
                + " vs " + expected);
        Button clockOption = (Button) named(pv2, "presenterOption.clock");
        assertFalse(((com.codename1.ui.CheckBox) clockOption).isSelected(), "the options say so too");
    }

    @Test
    public void thePresenterDisplayIsLaidOutLikeKeynotes() throws Exception {
        SlideView v = newDeck("Layout", 2);
        Presenting p = rehearse(v);
        final PresenterView pv = p.getPresenterView();
        UserInput.settle();
        com.codename1.presentation.Presentation deck = v.getModel().getPresentation();
        float aspect = deck.width / deck.height;
        for (String pane : new String[] {"presenterCurrentPane", "presenterNextPane"}) {
            Component cap = named(pv, pane + "Caption");
            assertNotNull(cap, pane + " has a caption");
            assertTrue(cap.isVisible() && cap.getHeight() > 0, pane + "'s caption shows");
            Component slide = pane.indexOf("Current") > 0 ? p.getShow() : named(pv, "presenterNext");
            assertTrue(slide.getY() >= cap.getY() + cap.getHeight(), "the caption is above the slide");
            float a = slide.getWidth() / (float) slide.getHeight();
            assertTrue(Math.abs(a - aspect) < 0.03f, pane + " keeps the slide's aspect, no letterbox: " + a
                    + " vs " + aspect);
        }
        assertEquals("Current Slide", ((com.codename1.ui.Label) named(pv, "presenterCurrentPaneCaption")).getText());
        assertEquals("Next Slide", ((com.codename1.ui.Label) named(pv, "presenterNextPaneCaption")).getText());
        assertFalse(pv.isEndOfShow(), "slide 1 of 2 has a next slide");
        Component ready = named(pv, "presenterReady");
        assertEquals(0, ready.getAbsoluteY() - pv.getAbsoluteY(), "the ready strip runs along the top edge");
        Component timer = named(pv, "presenterTimer");
        Component counter = named(pv, "presenterCounter");
        assertTrue(timer.getHeight() > counter.getHeight(), "the timer is the large figure in the header");
        shot(pv, "presenter-layout");

        Component header = named(pv, "presenterHeader");
        int h0 = header.getHeight();
        UserInput.onEdt(() -> {
            PresenterSettings.setShown(PresenterSettings.CLOCK, false);
            PresenterSettings.setShown(PresenterSettings.TIMER, false);
            PresenterSettings.setShown(PresenterSettings.READY, false);
            pv.applySettings();
        });
        UserInput.settle();
        assertEquals(0, ready.getHeight(), "a hidden ready strip leaves no band");
        assertTrue(header.getHeight() < h0, "the header shrinks without the timer: " + header.getHeight()
                + " vs " + h0);
        assertTrue(named(pv, "presenterClock").getWidth() == 0, "a hidden clock leaves no gap");
        assertEquals(0, header.getAbsoluteY() - pv.getAbsoluteY(), "the header moves up to the top");
        shot(pv, "presenter-hidden");

        key(p, ' ');
        UserInput.settle();
        assertEquals(1, p.getShow().getSlideIndex());
        assertTrue(pv.isEndOfShow(), "the last slide's next pane says the show ends");
        shot(pv, "presenter-end");
    }

    // a real deck, when the machine has one mounted where the screenshot run puts it
    @Test
    public void aRealDeckOnThePresenterDisplay() throws Exception {
        final String path = System.getProperty("presenter.deck",
                "/deck/Hacking the Codename One Source Code - Part V.key");
        assumeTrue(new java.io.File(path).exists(), "no real deck mounted");
        final String[] problem = new String[1];
        UserInput.onEdt(() -> problem[0] = app.openPath(path));
        UserInput.settle();
        assertNull(problem[0], "the deck opens");
        SlideView v = UserInput.byType(SlideView.class);
        Presenting p = rehearse(v);
        PresenterView pv = p.getPresenterView();
        UserInput.onEdt(() -> p.getShow().goTo(2));
        UserInput.settle();
        UserInput.sleep(1500);
        UserInput.settle();
        shot(pv, "presenter-real");
    }

    @Test
    public void theShowsKeysJumpBlankAndHelp() throws Exception {
        SlideView v = newDeck("Keys", 3);
        UserInput.onEdt(() -> Presenting.start(v.getModel(), 1));
        UserInput.settle();
        Presenting p = Presenting.active();
        assertEquals(1, p.getShow().getSlideIndex());
        key(p, '1');
        key(p, 10);
        assertEquals(0, p.getShow().getSlideIndex(), "1 and Return go to slide 1");
        key(p, '2');
        key(p, 10);
        assertEquals(1, p.getShow().getSlideIndex(), "2 and Return go to slide 2");
        key(p, 'b');
        assertEquals(0x000000, p.getBlank(), "B blacks the screen");
        key(p, ' ');
        assertEquals(-1, p.getBlank(), "any key brings it back");
        assertEquals(1, p.getShow().getSlideIndex(), "without also moving the show");
        key(p, 'w');
        assertEquals(0xffffff, p.getBlank(), "W whites it");
        key(p, 'w');
        assertEquals(-1, p.getBlank(), "and W again brings it back");
        key(p, '?');
        assertTrue(p.isKeyHelpShown(), "? shows the keyboard shortcuts");
        key(p, 27);
        assertFalse(p.isKeyHelpShown(), "Escape closes them");
        assertFalse(p.isEnded(), "without ending the show");
        key(p, 'x');
        assertEquals(1, p.getShow().getSlideIndex(), "a key the show does not know does nothing");
        key(p, 27);
        assertTrue(p.isEnded(), "Escape then ends it");

        Presenting r = rehearse(v);
        PresenterView pv = r.getPresenterView();
        int size = PresenterSettings.getNotesSize();
        key(r, '+');
        assertEquals(size + 1, PresenterSettings.getNotesSize(), "+ enlarges the notes");
        key(r, 's');
        assertFalse(PresenterSettings.isShown(PresenterSettings.COUNTER), "S hides the slide number");
        assertFalse(named(pv, "presenterCounter").isVisible());
        key(r, '?');
        assertTrue(pv.isHelpShown(), "the presenter display has the key sheet too");
        shot(pv, "presenter-keys");
    }
}
