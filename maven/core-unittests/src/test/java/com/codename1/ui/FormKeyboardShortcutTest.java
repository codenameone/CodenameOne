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

import static org.junit.jupiter.api.Assertions.assertEquals;

/// The form keyboard shortcuts.
class FormKeyboardShortcutTest extends UITestBase {

    /// Cmd+W runs the bound command; W alone and Cmd+Shift+W do not.
    @EdtTest
    void keyboardShortcutRunsOnlyWithItsModifiers() {
        implementation.setDesktop(true);
        implementation.setPlatformName("mac");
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
        implementation.setPlatformName(null);
    }

    /// The primary modifier is Command on a Mac and Control elsewhere: Ctrl+W on a Mac is an
    /// editing key and must not close, and Cmd (the Windows key) does nothing on Windows.
    @EdtTest
    void primaryModifierFollowsThePlatform() {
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
        try {
            implementation.setPlatformName("mac");
            implementation.setControlKeyDown(true);
            f.keyPressed('w');
            assertEquals(0, runs[0], "Ctrl+W on a Mac is not Close");
            implementation.setControlKeyDown(false);
            implementation.setMetaKeyDown(true);
            f.keyPressed('w');
            assertEquals(1, runs[0], "Cmd+W on a Mac closes");
            implementation.setPlatformName("win");
            f.keyPressed('w');
            assertEquals(1, runs[0], "the Windows key is not the primary modifier");
            implementation.setMetaKeyDown(false);
            implementation.setControlKeyDown(true);
            f.keyPressed('w');
            assertEquals(2, runs[0], "Ctrl+W on Windows closes");
        } finally {
            implementation.setControlKeyDown(false);
            implementation.setMetaKeyDown(false);
            implementation.setPlatformName(null);
            implementation.setDesktop(false);
        }
    }
    /// In a browser the platform is the page's, and the primary modifier is the one of the
    /// computer under it: Cmd in a browser on a Mac, where Cmd+Z did nothing because Ctrl was
    /// taken for the primary modifier everywhere.
    @EdtTest
    void aBrowserTakesThePrimaryModifierOfItsComputer() {
        implementation.setDesktop(true);
        Form f = new Form("Shortcuts");
        f.show();
        final int[] runs = new int[1];
        Command undo = new Command("Undo") {
            @Override
            public void actionPerformed(ActionEvent evt) {
                runs[0]++;
            }
        };
        undo.setDesktopShortcut('Z');
        f.addKeyboardShortcut(undo);
        try {
            implementation.setPlatformName("HTML5");
            implementation.putProperty("HTML5.platformName", "mac");
            implementation.setMetaKeyDown(true);
            f.keyPressed('z');
            assertEquals(1, runs[0], "Cmd+Z in a browser on a Mac");
            implementation.setMetaKeyDown(false);
            implementation.setControlKeyDown(true);
            f.keyPressed('z');
            assertEquals(1, runs[0], "Ctrl+Z there is not the shortcut");
            implementation.putProperty("HTML5.platformName", "win");
            f.keyPressed('z');
            assertEquals(2, runs[0], "Ctrl+Z in a browser on Windows");
        } finally {
            implementation.setControlKeyDown(false);
            implementation.setMetaKeyDown(false);
            implementation.setPlatformName(null);
            implementation.setDesktop(false);
        }
    }
}
