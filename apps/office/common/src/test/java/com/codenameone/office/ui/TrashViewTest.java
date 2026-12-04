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

import com.codename1.testing.junit.CodenameOneTest;
import com.codename1.ui.Button;
import com.codename1.ui.Component;
import com.codename1.ui.Container;
import com.codename1.ui.Form;
import com.codename1.ui.layouts.BorderLayout;
import com.codenameone.office.model.PartKind;
import com.codenameone.office.storage.FileEntry;

import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;

@CodenameOneTest
public class TrashViewTest {
    static Button named(Container c, String name) {
        for (int i = 0; i < c.getComponentCount(); i++) {
            Component k = c.getComponentAt(i);
            if (name.equals(k.getName()) && k instanceof Button) {
                return (Button) k;
            }
            if (k instanceof Container) {
                Button b = named((Container) k, name);
                if (b != null) {
                    return b;
                }
            }
        }
        return null;
    }

    // the button's own listeners, run directly: the test runner may queue pointer events
    static void press(Button b) {
        for (Object l : b.getListeners()) {
            if (l instanceof com.codename1.ui.events.ActionListener) {
                ((com.codename1.ui.events.ActionListener) l).actionPerformed(
                        new com.codename1.ui.events.ActionEvent(b));
            }
        }
    }

    @Test
    public void homeDeleteAndTrashButtonsReachTheHost() {
        final List<String> calls = new ArrayList<String>();
        HomeScreen.Host host = new HomeScreen.Host() {
            public void create(PartKind kind) {
            }

            public void open(FileEntry entry) {
            }

            public void useStorage(String key) {
            }

            public void openFile() {
            }

            public void delete(FileEntry entry) {
                calls.add("delete " + entry.getId());
            }

            public boolean hasTrash() {
                return true;
            }

            public void showTrash() {
                calls.add("trash");
            }
        };
        Form f = new Form("Office", new BorderLayout());
        HomeScreen.build(f, host, new ArrayList<HomeScreen.Place>(), "server", "Server",
                Arrays.asList(new FileEntry("d1", "Plan", 0L)), null);
        press(named(f.getContentPane(), "delete-d1"));
        press(named(f.getContentPane(), "trash"));
        assertEquals("[delete d1, trash]", calls.toString());
    }

    @Test
    public void restoreButtonRestoresThatFile() {
        final List<String> restored = new ArrayList<String>();
        Container list = TrashView.create(Arrays.asList(new FileEntry("a", "A", 0L), new FileEntry("b", "B", 0L)),
                fe -> restored.add(fe.getId()));
        Form shown = new Form("Trash", new BorderLayout());
        shown.add(BorderLayout.CENTER, list);
        press(named(list, "restore-b"));
        assertEquals("[b]", restored.toString());
        Container empty = TrashView.create(new ArrayList<FileEntry>(), fe -> restored.add(fe.getId()));
        assertNull(named(empty, "restore-a"));
        assertNotNull(empty.getComponentAt(0));
    }
}
