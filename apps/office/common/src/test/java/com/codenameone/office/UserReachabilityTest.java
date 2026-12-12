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
import com.codename1.ui.Container;
import com.codename1.ui.Display;
import com.codename1.ui.Form;
import com.codename1.wordprocessing.DocumentView;
import com.codename1.wordprocessing.TextPosition;
import com.codenameone.office.model.OfficeFile;
import com.codenameone.office.model.PartKind;
import com.codenameone.office.ui.OfficeScreensTest;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/// Fundamental reachability, driven as a person drives the app: the real app opens a real
/// file into its real window, and every check goes in through `Display` as the port's
/// input does (see `UserInput`) and is judged by what the window then shows.
///
/// The slide thumbnails once could not be scrolled at all: every test drove the slide view
/// by calling its methods, so none noticed the strip ignored the wheel and the drag. The
/// sweep here holds every editor to one rule instead of one component at a time -- whatever
/// shows less than its content can be scrolled by the wheel and by a drag, and scrolls back.
@CodenameOneTest
public class UserReachabilityTest {
    private static OfficeApp app;

    @BeforeAll
    public static void start() throws Exception {
        OfficeScreensTest.installTheme();
        UserInput.onEdt(() -> {
            // the whole lifecycle, as the port starts it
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

    private static Form open(PartKind kind, String title) {
        Form was = Display.getInstance().getCurrent();
        UserInput.onEdt(() -> app.open(null, new OfficeFile(kind, title)));
        UserInput.settle();
        Form f = Display.getInstance().getCurrent();
        assertTrue(f != was, "the document's window is shown");
        return f;
    }

    private static SlideView deck(int slides) {
        open(PartKind.DECK, "Deck of " + slides);
        final SlideView v = UserInput.byType(SlideView.class);
        assertNotNull(v, "the slide editor is shown");
        UserInput.onEdt(() -> {
            while (v.getModel().getPresentation().slides.size() < slides) {
                v.getModel().addSlide(v.getModel().getPresentation().slides.size());
            }
            v.setSlideIndex(0);
            v.getComponentForm().revalidate();
        });
        UserInput.settle();
        return v;
    }

    // ------------------------------------------------------------------ slides

    @Test
    public void theWheelScrollsTheSlideThumbnails() {
        SlideView v = deck(40);
        Component strip = UserInput.byUiid("SlideViewThumbnails");
        assertNotNull(strip, "the thumbnails are shown");
        assertTrue(strip.getScrollDimension().getHeight() > strip.getHeight(),
                "forty thumbnails do not fit: " + UserInput.describe(strip));
        Component canvas = editorCanvas(v, strip);
        int[] before = UserInput.snapshot();
        UserInput.wheel(strip, 6);
        int[] after = UserInput.snapshot();
        assertTrue(strip.getScrollY() > 0, "the strip scrolled: " + UserInput.describe(strip));
        assertTrue(UserInput.changed(before, after, strip), "the strip shows other thumbnails");
        assertEquals(0, v.getSlideIndex(), "scrolling selects nothing");
        if (canvas != null) {
            assertFalse(UserInput.changed(before, after, canvas), "the slide being edited stays put");
        }
        UserInput.wheel(strip, -60);
        assertEquals(0, strip.getScrollY(), "and it scrolls back to the top");
    }

    @Test
    public void aDragScrollsTheThumbnailsAndSelectsNothing() {
        SlideView v = deck(40);
        Component strip = UserInput.byUiid("SlideViewThumbnails");
        int[] c = UserInput.centre(strip);
        int span = strip.getHeight() / 3;
        UserInput.drag(c[0], c[1] + span, c[0], c[1] - span);
        assertTrue(strip.getScrollY() > 0, "the drag scrolled the strip: " + UserInput.describe(strip));
        assertEquals(0, v.getSlideIndex(), "the end of a drag is not a tap");
    }

    @Test
    public void aClickAfterScrollingSelectsTheThumbnailUnderThePointer() {
        SlideView v = deck(40);
        Component strip = UserInput.byUiid("SlideViewThumbnails");
        UserInput.wheel(strip, 12);
        int sy = strip.getScrollY();
        assertTrue(sy > 0, "scrolled first");
        int row = strip.getScrollDimension().getHeight() / 40;
        // getAbsoluteY() takes the strip's own scroll off, so the strip's middle on screen
        // adds it back: UserInput.centre() would click above the strip, onto nothing
        int[] c = {strip.getAbsoluteX() + strip.getWidth() / 2, strip.getAbsoluteY() + sy + strip.getHeight() / 2};
        // the slide whose row is under the pointer, from the strip's own pitch
        int expected = (c[1] - strip.getAbsoluteY()) / row;
        UserInput.click(c[0], c[1]);
        assertTrue(Math.abs(v.getSlideIndex() - expected) <= 1,
                "clicked near slide " + (expected + 1) + ", selected " + (v.getSlideIndex() + 1));
        assertTrue(v.getSlideIndex() > 0, "a slide below the first screenful was reachable");
        assertEquals(sy, strip.getScrollY(), "selecting a visible thumbnail does not jump the strip");
    }

    @Test
    public void movingToAFarSlideBringsItsThumbnailIntoView() {
        final SlideView v = deck(40);
        Component strip = UserInput.byUiid("SlideViewThumbnails");
        UserInput.onEdt(() -> v.setSlideIndex(35));
        UserInput.settle();
        int row = strip.getScrollDimension().getHeight() / 40;
        int top = 35 * row;
        assertTrue(top + row / 2 >= strip.getScrollY() && top + row / 2 <= strip.getScrollY() + strip.getHeight(),
                "slide 36's thumbnail is in view: scroll " + strip.getScrollY() + ", row at " + top);
        UserInput.onEdt(() -> v.setSlideIndex(0));
        UserInput.settle();
        assertEquals(0, strip.getScrollY(), "and the first slide's brings the strip back");
    }

    @Test
    public void theWheelScrollsTheSlideSorter() {
        final SlideView v = deck(60);
        UserInput.onEdt(() -> v.setSorterShown(true));
        UserInput.settle();
        Component sorter = UserInput.byUiid("SlideSorter");
        assertNotNull(sorter, "the sorter is shown");
        assertTrue(sorter.getScrollDimension().getHeight() > sorter.getHeight(),
                "sixty slides do not fit: " + UserInput.describe(sorter));
        UserInput.wheel(sorter, 8);
        assertTrue(sorter.getScrollY() > 0, "the sorter scrolled: " + UserInput.describe(sorter));
        UserInput.onEdt(() -> v.setSorterShown(false));
        UserInput.settle();
    }

    @Test
    public void afterAClickOnAThumbnailTheArrowKeysMoveThroughTheSlides() {
        SlideView v = deck(40);
        Component strip = UserInput.byUiid("SlideViewThumbnails");
        int row = strip.getScrollDimension().getHeight() / 40;
        UserInput.click(strip.getAbsoluteX() + strip.getWidth() / 2, strip.getAbsoluteY() + row + row / 2);
        assertEquals(1, v.getSlideIndex(), "the click selected the second slide");
        int down = Display.getInstance().getKeyCode(Display.GAME_DOWN);
        for (int i = 0; i < 30; i++) {
            UserInput.key(down);
        }
        assertEquals(31, v.getSlideIndex(), "thirty presses of the down arrow");
        int top = 31 * row;
        assertTrue(top >= strip.getScrollY() && top + row <= strip.getScrollY() + strip.getHeight() + row,
                "the strip followed: scroll " + strip.getScrollY() + ", row at " + top);
        UserInput.key(Display.getInstance().getKeyCode(Display.GAME_UP));
        assertEquals(30, v.getSlideIndex(), "and up goes back one");
    }

    private static Component editorCanvas(SlideView v, Component strip) {
        Component best = null;
        for (Component c : UserInput.shown()) {
            if (c.getParent() == v && c != strip && (best == null
                    || c.getWidth() * c.getHeight() > best.getWidth() * best.getHeight())) {
                best = c;
            }
        }
        return best;
    }

    // ------------------------------------------------------------------ documents

    // the scroll offsets of a component and every container above it
    private static String offsets(Component c) {
        StringBuilder sb = new StringBuilder();
        if (c instanceof com.codename1.ui.ScrollSurface) {
            // a scroll surface keeps an offset of its own
            com.codename1.ui.ScrollSurface s = (com.codename1.ui.ScrollSurface) c;
            sb.append(s.getOffsetX()).append(',').append(s.getOffsetY()).append(" | ");
        }
        for (Component k = c; k != null; k = k.getParent()) {
            sb.append(k.getScrollX()).append(',').append(k.getScrollY()).append(' ');
        }
        return sb.toString();
    }

    @Test
    public void theWheelAndADragScrollALongDocument() {
        open(PartKind.DOCUMENT, "Long document");
        final DocumentView v = UserInput.byType(DocumentView.class);
        assertNotNull(v, "the document editor is shown");
        UserInput.onEdt(() -> {
            TextPosition at = v.getCaret();
            for (int i = 0; i < 400; i++) {
                at = v.getModel().insertText(at, "Paragraph " + i + " of a document long enough to scroll.", null);
                at = v.getModel().splitParagraph(at);
            }
        });
        UserInput.settle();
        int[] before = UserInput.snapshot();
        String top = offsets(v);
        UserInput.wheel(v, 10);
        int[] after = UserInput.snapshot();
        assertTrue(UserInput.changed(before, after, v), "the wheel moved the pages");
        assertNotEquals(top, offsets(v), "by scrolling");
        UserInput.wheel(v, -200);
        // by scroll position, not pixels: the caret blinks and the scroll bar fades
        assertEquals(top, offsets(v), "and the wheel brings them back to the top");
        int[] back = UserInput.snapshot();
        int[] c = UserInput.centre(v);
        UserInput.drag(c[0], c[1] + v.getHeight() / 3, c[0], c[1] - v.getHeight() / 3);
        // a drag in a document selects text with the mouse; with a finger it scrolls, so on
        // either the view shows something other than the top it started at
        int[] dragged = UserInput.snapshot();
        assertTrue(UserInput.changed(back, dragged, v), "a drag acted on the document");
    }

    // ------------------------------------------------------------------ the sweep

    /// Every editor, filled past a screenful: whatever component shows less than its own
    /// content must answer the wheel by showing something else, and come back when turned
    /// the other way. One rule for every component, so a new panel is held to it unasked.
    @Test
    public void everythingThatOverflowsCanBeScrolledByTheWheel() {
        List<String> wrong = new ArrayList<String>();
        sweep(deckWindow(), "presentation", wrong);
        sweep(filled(PartKind.DOCUMENT), "document", wrong);
        sweep(filled(PartKind.SHEET), "spreadsheet", wrong);
        sweep(filled(PartKind.DRAWING), "drawing", wrong);
        assertTrue(wrong.isEmpty(), "cannot be scrolled:\n" + String.join("\n", wrong));
    }

    private static String deckWindow() {
        deck(40);
        return "presentation";
    }

    private static String filled(PartKind kind) {
        open(kind, "Sweep " + kind);
        return kind.name();
    }

    private static void sweep(String ignored, String what, List<String> wrong) {
        for (Component c : UserInput.shown()) {
            if (!overflows(c)) {
                continue;
            }
            int[] before = UserInput.snapshot();
            UserInput.wheel(c, 4);
            int[] after = UserInput.snapshot();
            if (!UserInput.changed(before, after, c)) {
                wrong.add(what + ": " + UserInput.describe(c) + " ignores the wheel");
                continue;
            }
            UserInput.wheel(c, -100);
            if (UserInput.changed(before, UserInput.snapshot(), c)) {
                wrong.add(what + ": " + UserInput.describe(c) + " does not scroll back");
                continue;
            }
            // an editing canvas takes a mouse drag as a selection; anything else is a list
            // or a panel, and a drag scrolls it as a finger does on a touch screen
            if (!(c instanceof com.codename1.ui.ScrollSurface) && !(c instanceof DocumentView)
                    && !(c instanceof SlideView)) {
                int[] p = UserInput.centre(c);
                int span = c.getHeight() / 3;
                UserInput.drag(p[0], p[1] + span, p[0], p[1] - span);
                if (!UserInput.changed(before, UserInput.snapshot(), c)) {
                    wrong.add(what + ": " + UserInput.describe(c) + " ignores a drag");
                }
                UserInput.wheel(c, -100);
            }
        }
        for (Component c : UserInput.shown()) {
            if (!overflowsAcross(c)) {
                continue;
            }
            int[] before = UserInput.snapshot();
            int[] p = UserInput.centre(c);
            UserInput.onEdt(() -> Display.getInstance().fireMouseWheelEvent(p[0], p[1], -200, 0, true, 0));
            UserInput.settle();
            if (!UserInput.changed(before, UserInput.snapshot(), c)) {
                wrong.add(what + ": " + UserInput.describe(c) + " ignores a sideways wheel");
            }
            UserInput.onEdt(() -> Display.getInstance().fireMouseWheelEvent(p[0], p[1], 100000, 0, true, 0));
            UserInput.settle();
        }
    }

    // as overflows, across: a child past the right edge, or a leaf wider than its box
    private static boolean overflowsAcross(Component c) {
        if (c.getWidth() < 60 || c.getHeight() < 20 || c.getComponentForm() == null) {
            return false;
        }
        int slack = Display.getInstance().convertToPixels(5);
        if (c instanceof Container) {
            Container k = (Container) c;
            if (!k.isScrollableX()) {
                // a row that is not declared scrollable is laid out to fit; a child past the
                // edge of one is clipped only when the row really cannot hold it
                for (int i = 0; i < k.getComponentCount(); i++) {
                    Component ch = k.getComponentAt(i);
                    if (ch.isVisible() && ch.getX() + ch.getWidth() > k.getWidth() + slack) {
                        return true;
                    }
                }
                return false;
            }
            return k.getScrollDimension().getWidth() > k.getWidth() + slack;
        }
        return c.isScrollableX() && c.getScrollDimension().getWidth() > c.getWidth() + slack;
    }

    // content taller than the box by more than a line, inside a box tall enough to show some.
    // A container clips only when a child really extends past it: a BorderLayout reports its
    // children's preferred height and then stretches them to fit, which clips nothing.
    private static boolean overflows(Component c) {
        if (c.getHeight() < 60 || c.getComponentForm() == null) {
            return false;
        }
        int slack = Display.getInstance().convertToPixels(5);
        if (c instanceof Container) {
            Container k = (Container) c;
            int inner = k.getHeight() - k.getStyle().getPaddingBottom();
            for (int i = 0; i < k.getComponentCount(); i++) {
                Component ch = k.getComponentAt(i);
                if (ch.isVisible() && ch.getY() + ch.getHeight() > inner + slack) {
                    return true;
                }
            }
            return false;
        }
        return c.getScrollDimension().getHeight() > c.getHeight() + slack;
    }
}
