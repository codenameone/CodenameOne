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

import com.codename1.junit.FormTest;
import com.codename1.junit.UITestBase;
import com.codename1.ui.Component;
import com.codename1.ui.Display;
import com.codename1.ui.Form;
import com.codename1.ui.layouts.BorderLayout;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/// The thumbnail strip and the sorter, driven through the input path a port uses: the wheel
/// through `Display.fireMouseWheelEvent` and drags through the form's own dispatch, never
/// the components' handlers. Both declared themselves scrollable with a call that resolved
/// to the enclosing SlideView, so neither scrolled at all, and drag scrolling was off for
/// them besides.
class SlideViewThumbnailScrollTest extends UITestBase {
    @org.junit.jupiter.api.Test
    void navigatorThumbnailsAreWideEnoughToRead() {
        // 10 pixels a millimetre on a 2560 pixel window: 40mm, Keynote's navigator width,
        // where the old 22mm drew a slide's body text two pixels high
        assertEquals(400, SlideView.navigatorWidth(10, 2560));
        // a narrow window keeps four fifths of itself for the slide
        assertEquals(200, SlideView.navigatorWidth(10, 1000));
        // a phone, 65mm wide: an eighth of it
        assertEquals(48, SlideView.navigatorWidth(6, 390));
        // the floor still holds on a tiny window
        assertEquals(42, SlideView.navigatorWidth(6, 200));
    }

    @org.junit.jupiter.api.Test
    void phoneNavigatorIsANarrowStrip() {
        // the whole strip, gaps included, took 138 of a phone's 390 pixels: over a third
        int strip = SlideView.navigatorStripWidth(6, 390);
        assertEquals(75, strip);
        assertTrue(strip * 5 < 390, "the strip leaves the slide four fifths of a phone");
        // a desktop keeps its gaps and the room for the scroll bar
        assertEquals(400 + 20 * 5, SlideView.navigatorStripWidth(10, 2560));
    }

    private SlideView deck(int slides) {
        PresentationModel model = new PresentationModel(Decks.everything());
        while (model.getPresentation().slides.size() < slides) {
            model.addSlide(model.getPresentation().slides.size());
        }
        SlideView v = new SlideView(model);
        Form f = new Form("t", new BorderLayout());
        f.add(BorderLayout.CENTER, v);
        f.show();
        flushSerialCalls();
        f.setWidth(1200);
        f.setHeight(800);
        f.revalidate();
        return v;
    }

    private static Component byUiid(Component c, String uiid) {
        if (uiid.equals(c.getUIID()) && c.isVisible()) {
            return c;
        }
        if (c instanceof com.codename1.ui.Container) {
            com.codename1.ui.Container k = (com.codename1.ui.Container) c;
            for (int i = 0; i < k.getComponentCount(); i++) {
                Component r = byUiid(k.getComponentAt(i), uiid);
                if (r != null) {
                    return r;
                }
            }
        }
        return null;
    }

    @FormTest
    void theWheelAndADragScrollTheStripAndADragSelectsNothing() {
        SlideView v = deck(200);
        Component strip = byUiid(v, "SlideViewThumbnails");
        assertNotNull(strip);
        assertTrue(strip.getScrollDimension().getHeight() > strip.getHeight() + 400, "they do not fit: "
                + strip.getScrollDimension().getHeight() + " in " + strip.getHeight());
        int x = strip.getAbsoluteX() + strip.getWidth() / 2;
        int y = strip.getAbsoluteY() + strip.getHeight() / 2;
        // a negative delta is the wheel turned down
        assertTrue(Display.getInstance().fireMouseWheelEvent(x, y, 0, -120, true, 0), "the wheel was taken");
        assertTrue(strip.getScrollY() > 0, "the wheel scrolled the strip");
        assertEquals(0, v.getSlideIndex());
        Display.getInstance().fireMouseWheelEvent(x, y, 0, 100000, true, 0);
        assertEquals(0, strip.getScrollY(), "and back to the top");
        Form f = v.getComponentForm();
        f.pointerPressed(x, y + 200);
        for (int i = 1; i <= 10; i++) {
            f.pointerDragged(x, y + 200 - 40 * i);
        }
        f.pointerReleased(x, y - 200);
        assertTrue(strip.getScrollY() > 0, "the drag scrolled the strip");
        assertEquals(0, v.getSlideIndex(), "the end of a drag is not a tap");
    }

    @FormTest
    void theStripFollowsTheSlideBeingEdited() {
        SlideView v = deck(200);
        Component strip = byUiid(v, "SlideViewThumbnails");
        assertTrue(strip.getScrollDimension().getHeight() > strip.getHeight(), "they do not fit");
        v.setSlideIndex(199);
        int bottom = strip.getScrollDimension().getHeight();
        assertTrue(strip.getScrollY() + strip.getHeight() >= bottom - 2, "the last thumbnail is in view");
        v.setSlideIndex(0);
        assertEquals(0, strip.getScrollY());
    }

    @FormTest
    void theWheelScrollsTheSorter() {
        SlideView v = deck(300);
        v.setSorterShown(true);
        v.getComponentForm().revalidate();
        Component sorter = byUiid(v, "SlideSorter");
        assertNotNull(sorter);
        assertTrue(sorter.getScrollDimension().getHeight() > sorter.getHeight(), "they do not fit");
        Display.getInstance().fireMouseWheelEvent(sorter.getAbsoluteX() + sorter.getWidth() / 2,
                sorter.getAbsoluteY() + sorter.getHeight() / 2, 0, -120, true, 0);
        assertTrue(sorter.getScrollY() > 0, "the wheel scrolled the sorter");
    }
    @FormTest
    void aClickOnTheLastThumbnailsAfterScrollingToTheEndSelectsThem() {
        SlideView v = deck(40);
        Component strip = byUiid(v, "SlideViewThumbnails");
        int x = strip.getAbsoluteX() + strip.getWidth() / 2;
        int y = strip.getAbsoluteY() + strip.getHeight() / 2;
        // the wheel to the very end, as a user reaching the bottom of the list
        for (int i = 0; i < 40; i++) {
            Display.getInstance().fireMouseWheelEvent(x, y, 0, -120, true, 0);
        }
        int max = strip.getScrollDimension().getHeight() - strip.getHeight();
        assertEquals(max, strip.getScrollY(), "scrolled to the end");
        Form f = v.getComponentForm();
        int gap = Display.getInstance().convertToPixels(2);
        int pitch = (strip.getScrollDimension().getHeight() - gap) / 40;
        for (int k = 0; k < 3; k++) {
            int i = 39 - k;
            // the centre of thumbnail i on screen: the strip's top on screen is its
            // absolute Y plus its scroll, since getAbsoluteY() subtracts the scroll
            int top = strip.getAbsoluteY() + strip.getScrollY();
            int cy = top + gap + i * pitch + (pitch - gap) / 2 - strip.getScrollY();
            f.pointerPressed(x, cy);
            f.pointerReleased(x, cy);
            assertEquals(i, v.getSlideIndex(), "a click on thumbnail " + i + " at " + cy);
            assertEquals(max, strip.getScrollY(), "the click left the strip where it was");
        }
    }
    @FormTest
    void theSelectedThumbnailHasAnAccentRingAndATintedRow() {
        SlideView v = deck(5);
        v.setSlideIndex(1);
        Component strip = byUiid(v, "SlideViewThumbnails");
        com.codename1.testing.TestCodenameOneImplementation impl =
                com.codename1.testing.TestCodenameOneImplementation.getInstance();
        com.codename1.ui.Image img = com.codename1.ui.Image.createImage(strip.getWidth(), strip.getHeight());
        com.codename1.ui.Graphics g = img.getGraphics();
        g.translate(-strip.getX(), -strip.getY());
        impl.setRecordDrawCalls(true);
        try {
            strip.paint(g);
            int gap = Display.getInstance().convertToPixels(2);
            int pitch = (strip.getScrollDimension().getHeight() - gap) / 5;
            int top1 = gap + pitch;
            int rings = 0;
            boolean tint = false;
            for (Object[] c : impl.getDrawCalls()) {
                int y = ((Integer) c[2]).intValue();
                int color = ((Integer) c[6]).intValue() & 0xffffff;
                if ("drawRoundRect".equals(c[0]) && color == 0x1f6feb) {
                    // around the second thumbnail, and around no other
                    assertTrue(y < top1 && y >= top1 - SlideView.SELECTION_RING - 1, "ring at " + y);
                    rings++;
                }
                if ("fillRoundRect".equals(c[0]) && color == 0x1f6feb) {
                    // the row: the strip's whole width, translucent
                    assertTrue(((Integer) c[3]).intValue() >= strip.getWidth() - 2, "the whole row");
                    assertTrue(((Integer) c[5]).intValue() < 128, "translucent");
                    tint = true;
                }
            }
            assertEquals(SlideView.SELECTION_RING, rings, "a ring three pixels wide");
            assertTrue(tint, "the selected row is tinted");
        } finally {
            impl.setRecordDrawCalls(false);
        }
    }

    @FormTest
    void theKeysKeepTheSelectedThumbnailInView() {
        SlideView v = deck(40);
        Component strip = byUiid(v, "SlideViewThumbnails");
        Form f = v.getComponentForm();
        f.setFocused(strip);
        int down = Display.getInstance().getKeyCode(Display.GAME_DOWN);
        for (int i = 0; i < 39; i++) {
            f.keyPressed(down);
            f.keyReleased(down);
        }
        assertEquals(39, v.getSlideIndex());
        assertEquals(strip.getScrollDimension().getHeight() - strip.getHeight(), strip.getScrollY(),
                "the last thumbnail is scrolled into view");
    }

    /// A slide that is not selected still shows where it is: a white slide on the light
    /// strip had no edge at all, and one a script had just added looked missing.
    @org.junit.jupiter.api.Test
    void anUnselectedThumbnailHasAnEdge() {
        SlideView v = deck(3);
        Component strip = byUiid(v, "SlideViewThumbnails");
        assertNotNull(strip);
        com.codename1.ui.Image img = com.codename1.ui.Image.createImage(strip.getWidth(), strip.getHeight(), 0xffffffff);
        com.codename1.ui.Graphics g = img.getGraphics();
        g.translate(-strip.getX(), -strip.getY());
        strip.paint(g);
        int edge = 0;
        for (int p : img.getRGB()) {
            if ((p & 0xffffff) == SlideView.THUMB_EDGE) {
                edge++;
            }
        }
        assertTrue(edge > 0, "the unselected thumbnails are outlined");
    }

    // A window widened from a phone's size kept the phone's narrow strip, and the thumbnails,
    // sized for the wider window when they were drawn, were cut off by it.
    @FormTest
    void theStripWidensWithTheWindow() {
        int mm = Display.getInstance().convertToPixels(1);
        int w0 = Display.getInstance().getDisplayWidth();
        int h0 = Display.getInstance().getDisplayHeight();
        try {
            implementation.setDisplaySize(mm * 65, mm * 140);
            SlideView v = deck(4);
            Form f = v.getComponentForm();
            f.setWidth(mm * 65);
            f.setHeight(mm * 140);
            f.revalidate();
            Component strip = byUiid(v, "SlideViewThumbnails");
            assertNotNull(strip);
            assertEquals(SlideView.navigatorStripWidth(mm, mm * 65), strip.getWidth(), "a phone's strip");
            implementation.setDisplaySize(mm * 170, mm * 110);
            f.setWidth(mm * 170);
            f.setHeight(mm * 110);
            f.revalidate();
            assertEquals(SlideView.navigatorStripWidth(mm, mm * 170), strip.getWidth(),
                    "the strip is a tablet's once the window is");
        } finally {
            implementation.setDisplaySize(w0, h0);
        }
    }
}
