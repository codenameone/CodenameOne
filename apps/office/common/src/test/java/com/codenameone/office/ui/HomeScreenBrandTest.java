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
import com.codename1.ui.Component;
import com.codename1.ui.Container;
import com.codename1.ui.Form;
import com.codename1.ui.layouts.BorderLayout;
import com.codename1.ui.plaf.UIManager;
import com.codenameone.office.storage.FileEntry;
import java.util.ArrayList;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/// The name beside the mark at the top of the places, and the side menu they move into on a
/// narrow window.
@CodenameOneTest
public class HomeScreenBrandTest {
    /// The name sat level with the top edge of the mark: the row centred its block of
    /// components in itself and left each one top aligned within it.
    @Test
    public void theNameIsCentredOnTheMark() throws Exception {
        OfficeScreensTest.installTheme();
        final String[] problem = new String[1];
        final Throwable[] failed = new Throwable[1];
        CN.callSeriallyAndWait(() -> {
            try {
                problem[0] = brandRowProblem();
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
        assertNull(problem[0], problem[0]);
    }

    private static String brandRowProblem() {
        Form f = new Form("Office", new BorderLayout());
        HomeScreen.build(f, new AppearanceToggleTest.NoHost(), new ArrayList<HomeScreen.Place>(),
                "device", "On this device", new ArrayList<FileEntry>(), null);
        f.show();
        f.revalidate();
        Component found = find(f, "BrandRow");
        if (found == null && f.getToolbar() != null) {
            // a narrow window keeps the places in the side menu
            found = find(f.getToolbar().getMenuBar(), "BrandRow");
        }
        if (!(found instanceof Container)) {
            return "the places show the brand row (narrow: " + HomeScreen.isNarrow() + ")";
        }
        Container brand = (Container) found;
        if (brand.getHeight() <= 0) {
            // a side menu lays its content out only when it opens: lay the row out as the
            // column of places would, at its own height
            brand.setWidth(brand.getPreferredW() * 2);
            brand.setHeight(brand.getPreferredH());
            brand.layoutContainer();
        }
        Component mark = brand.getComponentAt(0);
        Component name = brand.getComponentAt(1);
        assertEquals("BrandMark", mark.getUIID());
        if (name.getHeight() >= mark.getHeight()) {
            return "the name is shorter than the mark, or there is nothing to centre: " + name.getHeight()
                    + " / " + mark.getHeight();
        }
        int markMiddle = mark.getY() + mark.getHeight() / 2;
        int nameMiddle = name.getY() + name.getHeight() / 2;
        if (Math.abs(markMiddle - nameMiddle) > 1) {
            return "the name's middle " + nameMiddle + " is the mark's " + markMiddle + " (name at "
                    + name.getY() + ", mark at " + mark.getY() + ", narrow: " + HomeScreen.isNarrow() + ")";
        }
        return null;
    }

    private static Component find(Component c, String uiid) {
        if (c == null) {
            return null;
        }
        if (uiid.equals(c.getUIID())) {
            return c;
        }
        if (c instanceof Container) {
            Container k = (Container) c;
            for (int i = 0; i < k.getComponentCount(); i++) {
                Component r = find(k.getComponentAt(i), uiid);
                if (r != null) {
                    return r;
                }
            }
        }
        return null;
    }

    /// The side menu opened across three quarters of a desktop window, a few short entries in
    /// a panel as wide as the document; the theme holds it to a menu's width.
    @Test
    public void theThemeCapsTheSideMenu() throws Exception {
        OfficeScreensTest.installTheme();
        int[] mm = new int[1];
        CN.callSeriallyAndWait(() -> mm[0] = UIManager.getInstance().getThemeConstant("sideMenuMaxWidthMMInt", 0));
        assertTrue(mm[0] > 0 && mm[0] <= 90, "the side menu is capped at a menu's width: " + mm[0] + "mm");
    }
}
