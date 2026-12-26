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
import com.codename1.ui.Component;
import com.codename1.ui.Container;
import com.codename1.ui.Form;
import com.codename1.ui.layouts.BorderLayout;
import com.codenameone.office.UserInput;
import com.codenameone.office.storage.FileEntry;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

/// Recent listed files in the order the server made them, oldest first, so a file just
/// made sat below the fold. It lists the most recently changed first, whatever order the
/// place hands them over in.
@CodenameOneTest
public class RecentOrderTest {
    private static void deletes(Component c, List<String> out) {
        if (c.getName() != null && c.getName().startsWith("delete-")) {
            out.add(c.getName().substring(7));
        }
        if (c instanceof Container) {
            Container k = (Container) c;
            for (int i = 0; i < k.getComponentCount(); i++) {
                deletes(k.getComponentAt(i), out);
            }
        }
    }

    @Test
    public void theFileChangedLastComesFirst() throws Exception {
        final List<String> order = new ArrayList<String>();
        UserInput.onEdt(() -> {
            Form f = new Form("home", new BorderLayout());
            List<FileEntry> files = Arrays.asList(new FileEntry("old", "Old", 1000L),
                    new FileEntry("new", "New", 5000L), new FileEntry("mid", "Mid", 3000L),
                    new FileEntry("mid2", "Mid two", 3000L));
            HomeScreen.build(f, new AppearanceToggleTest.NoHost(), new ArrayList<HomeScreen.Place>(),
                    "device", "On this device", files, null);
            deletes(f.getContentPane(), order);
        });
        assertEquals(Arrays.asList("new", "mid", "mid2", "old"), order);
    }
}
