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

import com.codename1.testing.junit.CodenameOneTest;
import com.codename1.ui.Button;
import com.codename1.ui.CN;
import com.codename1.ui.Command;
import com.codename1.ui.Form;
import com.codename1.ui.Toolbar;
import com.codename1.ui.accessibility.AccessibilityInspector;
import com.codename1.ui.accessibility.AccessibilityNodeSnapshot;
import com.codename1.ui.accessibility.AccessibilityRole;
import com.codename1.ui.accessibility.AccessibilityTreeSnapshot;
import com.codename1.ui.events.ActionEvent;
import com.codename1.ui.layouts.BoxLayout;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/// A document on a phone or a tablet has a way back to the file list that can be seen and
/// tapped. It had only a back command: Android's Back key reached it, and an iPhone, which has
/// no Back key, showed nothing at all.
@CodenameOneTest
public class CloseOnBackTest {
    @Test
    public void aDocumentShowsAnArrowThatClosesIt() throws Exception {
        final int[] closed = new int[1];
        final Form[] shown = new Form[1];
        final AccessibilityTreeSnapshot[] tree = new AccessibilityTreeSnapshot[1];
        CN.callSeriallyAndWait(() -> {
            Form f = new Form("Report", BoxLayout.y());
            if (f.getToolbar() == null) {
                f.setToolbar(new Toolbar());
            }
            // the menus are in the side menu on a phone, so its button is in the title bar too
            f.getToolbar().addCommandToSideMenu(Command.create("Save", null, e -> { }));
            OfficeApp.closeOnBack(f, () -> closed[0]++);
            f.show();
            shown[0] = f;
            tree[0] = AccessibilityInspector.snapshot(f);
        });
        AccessibilityNodeSnapshot close = null;
        for (AccessibilityNodeSnapshot n : tree[0].getNodes().values()) {
            if ("Close".equals(n.getLabel())) {
                close = n;
            }
        }
        assertNotNull(close, "the way out is named: " + tree[0].toJson());
        assertEquals(AccessibilityRole.BUTTON, close.getRole());
        com.codenameone.office.UserInput.onEdt(() -> {
            Form f = shown[0];
            Command back = f.getBackCommand();
            assertNotNull(back, "Android's Back closes the file too");
            Button arrow = f.getToolbar().findCommandComponent(back);
            assertNotNull(arrow, "the back command is a button in the title bar");
            assertTrue(arrow.isVisible() && arrow.getWidth() > 0 && arrow.getHeight() > 0,
                    "the arrow is on screen");
            assertFalse(arrow.getIcon() == null, "it is drawn as an arrow");
            arrow.pressed();
            arrow.released();
            assertEquals(1, closed[0], "a tap closes the file");
            back.actionPerformed(new ActionEvent(back));
            assertEquals(2, closed[0], "and so does Back");
        });
    }
}
