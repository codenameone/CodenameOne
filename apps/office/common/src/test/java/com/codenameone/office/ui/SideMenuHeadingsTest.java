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
import static org.junit.jupiter.api.Assertions.assertTrue;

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
        // and opens to its full height, not into the closed row's
        settle(shown[0]);
        final int[] box = new int[6];
        CN.callSeriallyAndWait(() -> {
            Component doc = findLabel(shown[0], "Document");
            Component save = findLabel(shown[0], "Save");
            Component sections = ancestor(save, com.codename1.components.Accordion.class);
            Component list = ancestor(save, null);
            box[0] = doc.getHeight();
            box[1] = save.getHeight();
            box[2] = save.getAbsoluteY() + save.getHeight();
            box[3] = sections.getAbsoluteY() + sections.getHeight();
            box[4] = list.getAbsoluteY() + list.getHeight();
            box[5] = doc.getAbsoluteY();
        });
        assertTrue(box[0] > 0 && box[1] > 0, "an open menu's entries have a height: " + box[0] + ", " + box[1]);
        assertTrue(box[2] <= box[3], "the last entry is inside the menus: " + box[2] + " > " + box[3]);
        assertTrue(box[2] <= box[4], "and inside the side menu's list: " + box[2] + " > " + box[4]);
        assertTrue(box[5] + box[0] <= box[2] - box[1], "Document is above Save, not over it");

        tap(shown[0], "Edit");
        tree = snapshot(shown[0]);
        assertEquals(Boolean.TRUE, node(tree, "Edit").getExpanded());
        assertNotNull(find(tree, "Find"), tree.toJson());
        assertEquals(Boolean.FALSE, node(tree, "File").getExpanded(), "opening a menu closes the open one");
        assertNull(find(tree, "Document"), tree.toJson());
    }

    /// A menu is one row however its entries were added. A row opened at each change of menu,
    /// so a menu whose entries came in two runs -- Insert, then Format, then Insert again, as
    /// the editors' menus are built -- was listed twice, each time with some of its entries.
    @Test
    public void aMenuIsOneRowWhateverOrderItsEntriesCameIn() throws Exception {
        final Form[] shown = new Form[1];
        CN.callSeriallyAndWait(() -> {
            // the first menu is the application's own, as OfficeApp's is
            AppMenus menus = new AppMenus()
                    .menu("Quantum Office").item("About Quantum Office", () -> { })
                    .menu("Insert").item("Table", () -> { })
                    .menu("Format").item("Bold", () -> { })
                    .menu("Insert").item("Image", () -> { });
            Form form = new Form("Menus", BoxLayout.y());
            form.add(menus.sideMenuList(form));
            form.show();
            shown[0] = form;
        });
        AccessibilityTreeSnapshot tree = snapshot(shown[0]);
        int rows = 0;
        for (AccessibilityNodeSnapshot n : tree.getNodes().values()) {
            if ("Insert".equals(n.getLabel())) {
                rows++;
            }
        }
        assertEquals(1, rows, "Insert is one row: " + tree.toJson());
        tap(shown[0], "Insert");
        tree = snapshot(shown[0]);
        assertNotNull(find(tree, "Table"), tree.toJson());
        assertNotNull(find(tree, "Image"), "with all its entries: " + tree.toJson());
    }

    // the section opens with a 250 ms animation; let it end and lay the form out again
    private static void settle(Form form) throws Exception {
        for (int pass = 0; pass < 6; pass++) {
            Thread.sleep(100);
            CN.callSeriallyAndWait(form::revalidate);
        }
    }

    // the nearest container above `c` of `type`, or with the side menu list's UIID when null
    private static Component ancestor(Component c, Class<?> type) {
        Container p = c.getParent();
        while (p != null) {
            if (type != null ? type.isInstance(p) : "SideMenuList".equals(p.getUIID())) {
                return p;
            }
            p = p.getParent();
        }
        throw new AssertionError("no " + (type != null ? type.getSimpleName() : "SideMenuList") + " above " + c);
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
