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

import com.codename1.junit.EdtTest;
import com.codename1.junit.UITestBase;
import com.codename1.ui.events.ActionEvent;
import com.codename1.ui.geom.Rectangle;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;

/// The desktop popup menu placement and the form keyboard shortcuts.
class DesktopPopupAndShortcutTest extends UITestBase {

    /// Opens over the anchor, the current item on the anchor's middle, right edges flush.
    @EdtTest
    void menuOpensOverItsButton() {
        // anchor 100 wide at (300, 200), 20 high; menu 160 x 90; current item's middle 50 down
        int[] p = Dialog.popupMenuPosition(new Rectangle(300, 200, 100, 20), 160, 90, 1000, 800, 50);
        assertArrayEquals(new int[] {240, 160, 160, 90}, p);
    }

    /// Where over the button does not fit, the menu drops below it, inside the window.
    @EdtTest
    void menuDropsBelowWhenItDoesNotFitOver() {
        int[] p = Dialog.popupMenuPosition(new Rectangle(0, 10, 100, 20), 160, 90, 1000, 800, 70);
        assertArrayEquals(new int[] {0, 30, 160, 90}, p);
        // and is pushed up and in when below runs off the bottom-right
        p = Dialog.popupMenuPosition(new Rectangle(950, 760, 40, 20), 160, 90, 1000, 800, -1);
        assertArrayEquals(new int[] {830, 710, 160, 90}, p);
    }

    /// Cmd+W runs the bound command; W alone and Cmd+Shift+W do not.
    @EdtTest
    void keyboardShortcutRunsOnlyWithItsModifiers() {
        implementation.setDesktop(true);
        Form f = new Form("Shortcuts");
        f.show();
        final int[] runs = new int[1];
        Command close = new Command("Close") {
            @Override
            public void actionPerformed(ActionEvent evt) {
                runs[0]++;
            }
        };
        close.setDesktopShortcut('W');
        f.addKeyboardShortcut(close);
        f.keyPressed('w');
        assertEquals(0, runs[0], "a bare W is typing");
        implementation.setMetaKeyDown(true);
        implementation.setShiftKeyDown(true);
        f.keyPressed('w');
        assertEquals(0, runs[0], "Cmd+Shift+W is another shortcut");
        implementation.setShiftKeyDown(false);
        f.keyPressed('w');
        assertEquals(1, runs[0], "Cmd+W closes");
        f.removeKeyboardShortcut(close);
        f.keyPressed('w');
        assertEquals(1, runs[0]);
        implementation.setMetaKeyDown(false);
        implementation.setDesktop(false);
    }
}
