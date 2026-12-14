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
import com.codename1.ui.geom.Dimension;
import com.codename1.ui.layouts.BoxLayout;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/// A surface that cannot scroll along a drag hands the drag to the scrollable
/// that holds it, as a plain component does; it used to keep the drag and
/// trap the finger on a page whose only way down was through it.
class ScrollSurfaceParentDragTest extends UITestBase {
    /// Content as wide as `cw` and as tall as `ch`; preferred size is the content.
    private static final class Surface extends ScrollSurface {
        private final int cw;
        private final int ch;

        Surface(int cw, int ch) {
            this.cw = cw;
            this.ch = ch;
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
        c.pointerPressed(x, y);
        for (int i = 1; i <= 5; i++) {
            c.pointerDragged(x + dx * i / 5, y + dy * i / 5);
        }
        c.pointerReleased(x + dx, y + dy);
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
}
