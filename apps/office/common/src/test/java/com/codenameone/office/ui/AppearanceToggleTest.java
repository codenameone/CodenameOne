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
package com.codenameone.office.ui;

import com.codename1.settings.Setting;
import com.codename1.settings.Settings;
import com.codename1.testing.junit.CodenameOneTest;
import com.codename1.ui.Button;
import com.codename1.ui.CN;
import com.codename1.ui.Component;
import com.codename1.ui.Container;
import com.codename1.ui.Form;
import com.codename1.ui.layouts.BorderLayout;
import com.codenameone.office.model.PartKind;
import com.codenameone.office.storage.FileEntry;
import java.util.ArrayList;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;

/// The title bar's Light / Dark / Automatic switch: on the home screen and in an editor,
/// named for a screen reader, and one value with Settings, Appearance, Theme.
@CodenameOneTest
public class AppearanceToggleTest {

    @Test
    public void theHomeScreenAndAnEditorCarryTheSwitch() throws Exception {
        OfficeScreensTest.installTheme();
        com.codenameone.office.edit.PartEditor[] ed = new com.codenameone.office.edit.PartEditor[1];
        CN.callSeriallyAndWait(() -> {
            try {
                ed[0] = com.codenameone.office.edit.PartEditors.open(PartKind.DOCUMENT, PartKind.DOCUMENT.empty());
            } catch (java.io.IOException e) {
                throw new IllegalStateException(e);
            }
        });
        Throwable[] failed = new Throwable[1];
        CN.callSeriallyAndWait(() -> {
            try {
                run(ed[0]);
            } catch (Throwable t) {
                // an EDT failure would open the error dialog and hang the run: hand it back
                failed[0] = t;
            }
        });
        if (failed[0] instanceof Error) {
            throw (Error) failed[0];
        }
        if (failed[0] != null) {
            throw new IllegalStateException(failed[0]);
        }
    }

    private static void run(com.codenameone.office.edit.PartEditor ed) {
        {
            OfficePreferences.install();
            Appearance.setMode(Appearance.LIGHT);

            Form home = new Form("Office", new BorderLayout());
            HomeScreen.build(home, new NoHost(), new ArrayList<HomeScreen.Place>(), "device", "On My Mac",
                    new ArrayList<FileEntry>(), null);
            check(home);

            Form editor = new Form("Doc", new BorderLayout());
            new EditorShell(editor, PartKind.DOCUMENT, "Doc", ed.getComponent(),
                    new ArrayList<Component>(), new AppearanceToggleTest.EditorHost());
            check(editor);
            underADialog();
        }
    }

    // Settings is a dialog over the window: switching the look there must restyle the window
    // under it too, not only the dialog, or the old look shows around the dialog
    private static void underADialog() {
        final int[] refreshes = {0};
        Form base = new Form("Base", new BorderLayout()) {
            @Override
            public void refreshTheme(boolean merge) {
                refreshes[0]++;
                super.refreshTheme(merge);
            }
        };
        base.show();
        com.codename1.ui.Dialog d = new com.codename1.ui.Dialog("Settings");
        d.showModeless();
        try {
            refreshes[0] = 0;
            Appearance.setMode(Appearance.DARK);
            org.junit.jupiter.api.Assertions.assertTrue(refreshes[0] > 0, "the form under the dialog kept the old look");
        } finally {
            d.dispose();
            Appearance.setMode(Appearance.LIGHT);
        }
    }

    private static void check(Form f) {
        AppearanceToggle t = (AppearanceToggle) find(f, "appearance.toggle");
        assertNotNull(t, "no appearance switch on " + f.getTitle());
        String[] names = {"Light", "Dark", "Automatic"};
        int[] modes = {Appearance.LIGHT, Appearance.DARK, Appearance.SYSTEM};
        Setting theme = Settings.get("office.appearance");
        assertNotNull(theme);
        for (int i = 0; i < modes.length; i++) {
            Button b = t.segment(modes[i]);
            assertEquals("Appearance: " + names[i], b.getAccessibilityText());
            assertNotNull(b.getTooltip());
            b.pressed();
            b.released();
            assertEquals(modes[i], Appearance.getMode());
            assertEquals("AppearanceSegmentSelected", b.getUIID());
            assertEquals(new String[] {"light", "dark", "auto"}[i], ((com.codename1.settings.ChoiceSetting) theme).get());
        }
        // and the other way: Settings moves the switch
        ((com.codename1.settings.ChoiceSetting) theme).set("dark");
        t.sync();
        assertEquals("AppearanceSegmentSelected", t.segment(Appearance.DARK).getUIID());
        assertEquals("AppearanceSegment", t.segment(Appearance.SYSTEM).getUIID());
        Appearance.setMode(Appearance.LIGHT);
    }

    private static Component find(Container c, String name) {
        for (int i = 0; i < c.getComponentCount(); i++) {
            Component k = c.getComponentAt(i);
            if (name.equals(k.getName())) {
                return k;
            }
            if (k instanceof Container) {
                Component in = find((Container) k, name);
                if (in != null) {
                    return in;
                }
            }
        }
        return null;
    }

    private static Component find(Form f, String name) {
        Component c = find(f.getContentPane(), name);
        return c != null || f.getToolbar() == null ? c : find(f.getToolbar(), name);
    }

    /// A window's own editor, not one opened from inside a document.
    public static final class EditorHost implements EditorShell.Host {
        public void home() {
        }

        public void rename(String title) {
        }

        public void assistant() {
        }

        public void share() {
        }

        public void voice() {
        }
    }

    static final class NoHost implements HomeScreen.Host {
        public void create(PartKind kind) {
        }

        public void open(FileEntry entry) {
        }

        public void useStorage(String key) {
        }

        public void openFile() {
        }

        public void delete(FileEntry entry) {
        }

        public boolean hasTrash() {
            return false;
        }

        public void showTrash() {
        }
    }
}
