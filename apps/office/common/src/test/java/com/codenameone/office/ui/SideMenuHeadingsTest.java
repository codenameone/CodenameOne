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
import com.codename1.ui.CN;
import com.codename1.ui.Form;
import com.codename1.ui.accessibility.AccessibilityInspector;
import com.codename1.ui.accessibility.AccessibilityNodeSnapshot;
import com.codename1.ui.accessibility.AccessibilityRole;
import com.codename1.ui.accessibility.AccessibilityTreeSnapshot;
import com.codename1.ui.layouts.BoxLayout;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;

/// A phone has no menu bar, so the menus are a list in the side menu with each menu and
/// submenu a heading over its entries. They were drawn as plain text: a screen reader read
/// "File" and "New" as text, and its heading navigation skipped them.
@CodenameOneTest
public class SideMenuHeadingsTest {
    @Test
    public void eachMenuAndSubmenuIsAHeading() throws Exception {
        final AccessibilityTreeSnapshot[] tree = new AccessibilityTreeSnapshot[1];
        CN.callSeriallyAndWait(() -> {
            AppMenus menus = new AppMenus()
                    .menu("Quantum Office").item("About Quantum Office", () -> { })
                    .menu("File").submenu("New").item("Document", () -> { }).end()
                    .item("Save", () -> { });
            Form form = new Form("Menus", BoxLayout.y());
            form.add(menus.sideMenuList(form));
            form.show();
            tree[0] = AccessibilityInspector.snapshot(form);
        });
        AccessibilityNodeSnapshot file = node(tree[0], "File");
        assertEquals(AccessibilityRole.HEADING, file.getRole(), "a menu is a heading");
        assertEquals(1, file.getHeadingLevel());
        AccessibilityNodeSnapshot sub = node(tree[0], "New");
        assertEquals(AccessibilityRole.HEADING, sub.getRole(), "a submenu is a smaller one");
        assertEquals(2, sub.getHeadingLevel());
        assertEquals(AccessibilityRole.BUTTON, node(tree[0], "Document").getRole(), "its entries are buttons");
    }

    private static AccessibilityNodeSnapshot node(AccessibilityTreeSnapshot tree, String label) {
        for (AccessibilityNodeSnapshot n : tree.getNodes().values()) {
            if (label.equals(n.getLabel())) {
                return n;
            }
        }
        assertNotNull(null, label + " is in the menu: " + tree.toJson());
        return null;
    }
}
