/*
 * Copyright (c) 2026, Codename One and/or its affiliates. All rights reserved.
 * DO NOT ALTER OR REMOVE COPYRIGHT NOTICES OR THIS FILE HEADER.
 *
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
import com.codename1.ui.geom.Rectangle;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/// The side menu's top padding makes room for the status bar. Padding is inside the panel, so
/// entries scrolled up were drawn through it, over the clock and the battery; they pass under
/// the status bar instead.
class SideMenuStatusBarTest extends UITestBase {
    private static final int STATUS_BAR = 40;

    // an entry that fills itself red, whatever the theme gives a label
    private static final class Entry extends Component {
        @Override
        public void paint(Graphics g) {
            g.setColor(0xff0000);
            g.fillRect(getX(), getY(), getWidth(), getHeight());
        }

        @Override
        protected com.codename1.ui.geom.Dimension calcPreferredSize() {
            return new com.codename1.ui.geom.Dimension(100, 20);
        }
    }

    @FormTest
    void entriesScrolledUpPassUnderTheStatusBar() {
        int w = Display.getInstance().getDisplayWidth();
        int h = Display.getInstance().getDisplayHeight();
        implementation.setDisplaySafeArea(new Rectangle(0, STATUS_BAR, w, h - STATUS_BAR));
        Form f = Display.getInstance().getCurrent();
        Toolbar tb = new Toolbar();
        f.setToolbar(tb);
        Container panel = tb.constructSideNavigationComponent();
        panel.getAllStyles().setBgColor(0xffffff);
        panel.getAllStyles().setBgTransparency(255);
        for (int i = 0; i < 200; i++) {
            panel.add(new Entry());
        }
        int pw = w / 2;
        panel.setX(0);
        panel.setY(0);
        panel.setWidth(pw);
        panel.setHeight(h);
        panel.layoutContainer();
        panel.setScrollY(STATUS_BAR * 3);
        assertEquals(STATUS_BAR * 3, panel.getScrollY(), "the menu is scrolled");

        Image img = Image.createImage(pw, h, 0xff00ff00);
        panel.paintComponent(img.getGraphics(), true);
        int[] rgb = img.getRGB();
        int x = pw / 2;
        assertEquals(0xffffff, rgb[(STATUS_BAR / 2) * pw + x] & 0xffffff,
                "the status bar's band shows the panel, not an entry under the clock");
        assertEquals(0xff0000, rgb[(STATUS_BAR + 10) * pw + x] & 0xffffff, "entries show below it");

        // at rest nothing is under the status bar to clip, and the panel paints as it did
        panel.setScrollY(0);
        img = Image.createImage(pw, h, 0xff00ff00);
        panel.paintComponent(img.getGraphics(), true);
        rgb = img.getRGB();
        assertTrue((rgb[(STATUS_BAR / 2) * pw + x] & 0xffffff) == 0xffffff, "the padding shows the panel");
    }
}
