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
import com.codename1.ui.CN;
import com.codename1.ui.Component;
import com.codename1.ui.Container;
import com.codename1.ui.Form;
import com.codename1.ui.Label;
import com.codename1.ui.accessibility.AccessibilityInspector;
import com.codename1.ui.accessibility.AccessibilityNodeSnapshot;
import com.codename1.ui.accessibility.AccessibilityRole;
import com.codename1.ui.accessibility.AccessibilityTreeSnapshot;
import com.codename1.ui.layouts.BoxLayout;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;

/// A phone has no menu bar, so the menus are in the side menu. Listed whole they were one list
/// several screens long, so each menu is a row that opens to show its entries, one at a time,
/// and says whether it is open; each submenu is a heading over its entries.
@CodenameOneTest
public class SideMenuHeadingsTest {
    @Test
    public void eachMenuOpensAloneAndEachSubmenuIsAHeading() throws Exception {
        final Form[] shown = new Form[1];
        CN.callSeriallyAndWait(() -> {
            AppMenus menus = new AppMenus()
                    .menu("Quantum Office").item("About Quantum Office", () -> { })
                    .menu("File").submenu("New").item("Document", () -> { }).end()
                    .item("Save", () -> { })
                    .menu("Edit").item("Find", () -> { });
            Form form = new Form("Menus", BoxLayout.y());
            form.add(menus.sideMenuList(form));
            form.show();
            shown[0] = form;
        });
        AccessibilityTreeSnapshot tree = snapshot(shown[0]);
        // the first menu is the application's own: its entries stand above the menus
        assertEquals(AccessibilityRole.BUTTON, node(tree, "About Quantum Office").getRole());
        assertNull(find(tree, "Quantum Office"), "the application's menu is not a row of its own");
        AccessibilityNodeSnapshot file = node(tree, "File");
        assertEquals(AccessibilityRole.BUTTON, file.getRole(), "a menu is a button");
        assertEquals(Boolean.FALSE, file.getExpanded(), "that says it is closed");
        assertNull(find(tree, "Document"), "a closed menu's entries are not shown");

        tap(shown[0], "File");
        tree = snapshot(shown[0]);
        assertEquals(Boolean.TRUE, node(tree, "File").getExpanded(), "an open menu says so");
        AccessibilityNodeSnapshot sub = node(tree, "New");
        assertEquals(AccessibilityRole.HEADING, sub.getRole(), "a submenu is a heading");
        assertEquals(2, sub.getHeadingLevel());
        assertEquals(AccessibilityRole.BUTTON, node(tree, "Document").getRole(), "its entries are buttons");
        assertNotNull(find(tree, "Save"), tree.toJson());

        tap(shown[0], "Edit");
        tree = snapshot(shown[0]);
        assertEquals(Boolean.TRUE, node(tree, "Edit").getExpanded());
        assertNotNull(find(tree, "Find"), tree.toJson());
        assertEquals(Boolean.FALSE, node(tree, "File").getExpanded(), "opening a menu closes the open one");
        assertNull(find(tree, "Document"), tree.toJson());
    }

    private static AccessibilityTreeSnapshot snapshot(Form form) throws Exception {
        final AccessibilityTreeSnapshot[] tree = new AccessibilityTreeSnapshot[1];
        CN.callSeriallyAndWait(() -> tree[0] = AccessibilityInspector.snapshot(form));
        return tree[0];
    }

    // taps the row of the menu named `title`, as a finger does: the row is led by its arrow
    private static void tap(Form form, String title) throws Exception {
        final Button[] lead = new Button[1];
        CN.callSeriallyAndWait(() -> {
            Label label = findLabel(form, title);
            if (label != null && label.getParent().getLeadComponent() instanceof Button) {
                lead[0] = (Button) label.getParent().getLeadComponent();
            }
        });
        // asserted here, not on the EDT, where a failure would be logged and the test go on
        assertNotNull(lead[0], title + " is a row in the menu, led by its arrow");
        CN.callSeriallyAndWait(() -> {
            lead[0].pressed();
            lead[0].released();
        });
    }

    private static Label findLabel(Container c, String text) {
        for (int i = 0; i < c.getComponentCount(); i++) {
            Component cmp = c.getComponentAt(i);
            if (cmp instanceof Label && text.equals(((Label) cmp).getText())) {
                return (Label) cmp;
            }
            if (cmp instanceof Container) {
                Label l = findLabel((Container) cmp, text);
                if (l != null) {
                    return l;
                }
            }
        }
        return null;
    }

    private static AccessibilityNodeSnapshot find(AccessibilityTreeSnapshot tree, String label) {
        for (AccessibilityNodeSnapshot n : tree.getNodes().values()) {
            if (label.equals(n.getLabel())) {
                return n;
            }
        }
        return null;
    }

    private static AccessibilityNodeSnapshot node(AccessibilityTreeSnapshot tree, String label) {
        AccessibilityNodeSnapshot n = find(tree, label);
        assertNotNull(n, label + " is in the menu: " + tree.toJson());
        return n;
    }
}
