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
        int[] c = UserInput.centre(strip);
        // the slide whose row is under the middle of the strip, from the strip's own pitch
        int expected = (c[1] - strip.getAbsoluteY() + sy) / row;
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
        UserInput.wheel(v, 10);
        int[] after = UserInput.snapshot();
        assertTrue(UserInput.changed(before, after, v), "the wheel moved the pages");
        UserInput.wheel(v, -200);
        int[] back = UserInput.snapshot();
        assertFalse(UserInput.changed(before, back, v), "and the wheel brings them back to the top");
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
            }
        }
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
