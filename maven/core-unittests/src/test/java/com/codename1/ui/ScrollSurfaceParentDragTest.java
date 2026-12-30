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
package com.codename1.ui;

import com.codename1.junit.FormTest;
import com.codename1.junit.UITestBase;
import com.codename1.ui.events.PointerEvent;
import com.codename1.ui.events.WheelEvent;
import com.codename1.ui.geom.Dimension;
import com.codename1.ui.layouts.BoxLayout;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/// A surface that cannot scroll along a drag hands the drag to the scrollable
/// that holds it, as a plain component does; it used to keep the drag and
/// trap the finger on a page whose only way down was through it.
class ScrollSurfaceParentDragTest extends UITestBase {
    /// Content as wide as `cw` and as tall as `ch`; preferred size is the content.
    private static final class Surface extends ScrollSurface {
        private final int cw;
        private final int ch;
        int hovers;
        float zoomed;

        Surface(int cw, int ch) {
            this.cw = cw;
            this.ch = ch;
        }

        @Override
        protected boolean zoomBy(float factor, int x, int y) {
            zoomed = factor;
            return true;
        }

        @Override
        protected void layoutSurface(int width, int height) {
        }

        @Override
        protected int getContentWidth() {
            return cw;
        }

        @Override
        protected int getContentHeight() {
            return ch;
        }

        @Override
        protected void paintContent(Graphics g, int x, int y) {
        }

        @Override
        protected void hoverAt(int x, int y) {
            hovers++;
        }

        @Override
        protected Dimension calcPreferredSize() {
            return new Dimension(200, ch);
        }
    }

    private Container page(Surface s) {
        Form form = new Form("Page", BoxLayout.y());
        Container page = form.getContentPane();
        page.setScrollableY(true);
        page.add(s);
        Container filler = new Container();
        filler.setPreferredH(4000);
        page.add(filler);
        form.show();
        form.revalidate();
        return page;
    }

    private static void drag(Component c, int dx, int dy) {
        int x = c.getAbsoluteX() + 50;
        int y = c.getAbsoluteY() + 200;
        // Through the form, as a port delivers it: once a parent takes the
        // drag the form routes the rest to it.
        Form f = c.getComponentForm();
        f.pointerPressed(x, y);
        for (int i = 1; i <= 5; i++) {
            f.pointerDragged(x + dx * i / 5, y + dy * i / 5);
        }
        f.pointerReleased(x + dx, y + dy);
    }

    /// A positive delta reveals what is above, as [com.codename1.ui.events.WheelEvent] says. It was taken the other
    /// way around, so a wheel turned down at the top of a table did nothing.
    @FormTest
    void theWheelShowsWhatIsBelowWhenItIsTurnedDown() {
        Surface s = new Surface(5000, 5000);
        page(s);
        s.setSize(new Dimension(200, 300));
        s.scrollTo(0, 0);
        assertFalse(s.mouseWheel(wheel(s, 0, 60, 0)), "nothing is above the top");
        assertTrue(s.mouseWheel(wheel(s, 0, -60, 0)));
        assertEquals(60, s.getOffsetY());
        assertTrue(s.mouseWheel(wheel(s, -40, 0, 0)));
        assertEquals(40, s.getOffsetX());
        assertTrue(s.mouseWheel(wheel(s, 0, 60, 0)));
        assertEquals(0, s.getOffsetY());
        assertTrue(s.mouseWheel(wheel(s, 0, 60, PointerEvent.MODIFIER_CONTROL)));
        assertTrue(s.zoomed > 1, "turned up it zooms in, as on a map");
    }

    private static WheelEvent wheel(Surface s, int dx, int dy, int modifiers) {
        return new WheelEvent(s, s.getAbsoluteX() + 50, s.getAbsoluteY() + 50, dx, dy, true, modifiers);
    }

    @FormTest
    void verticalDragOverAFittingSurfaceScrollsThePage() {
        Surface s = new Surface(5000, 800);
        Container page = page(s);
        assertEquals(0, s.getMaxOffsetY());
        drag(s, 0, -150);
        assertTrue(page.getScrollY() > 0, "the page should scroll, was " + page.getScrollY());
        assertEquals(0, s.getOffsetY());
    }

    @FormTest
    void horizontalDragStillPansTheSurface() {
        Surface s = new Surface(5000, 800);
        Container page = page(s);
        drag(s, -150, 0);
        assertTrue(s.getOffsetX() > 0, "the surface should pan, was " + s.getOffsetX());
        assertEquals(0, page.getScrollY());
    }

    @FormTest
    void dragThroughTheFormScrollsThePageAndHoverResumes() {
        Surface s = new Surface(5000, 800);
        Container page = page(s);
        Form form = s.getComponentForm();
        int x = s.getAbsoluteX() + 50;
        int y = s.getAbsoluteY() + 200;
        // As a port delivers it: every event to the form, which routes it.
        form.pointerPressed(x, y);
        for (int i = 1; i <= 5; i++) {
            form.pointerDragged(x, y - 30 * i);
        }
        form.pointerReleased(x, y - 150);
        assertTrue(page.getScrollY() > 0, "the page should scroll, was " + page.getScrollY());
        // The form released the page, not the surface; the surface must not
        // be left pressed, which would swallow every later hover.
        s.pointerHover(new int[]{x}, new int[]{s.getAbsoluteY() + 10});
        assertEquals(1, s.hovers);
    }
}
