/*
 * Copyright (c) 2026, Codename One and/or its affiliates. All rights reserved.
 * DO NOT ALTER OR REMOVE COPYRIGHT NOTICES OR THIS FILE HEADER.
 *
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
package com.codename1.ui.plaf;

import com.codename1.junit.FormTest;
import com.codename1.junit.UITestBase;
import com.codename1.ui.Component;
import com.codename1.ui.RadioButton;

import java.util.Hashtable;

import static org.junit.jupiter.api.Assertions.assertEquals;

/// With no theme, a tab takes the same room whether it is idle, focused or chosen (which is
/// painted as pressed). Otherwise the chosen tab stands a pixel out of line with the others.
class UIManagerTabDefaultsTest extends UITestBase {

    @FormTest
    void everyStateOfATabHasTheSameMargins() {
        UIManager.getInstance().setThemeProps(new Hashtable());
        RadioButton tab = tab();
        assertMargins(1, tab.getUnselectedStyle());
        assertMargins(1, tab.getSelectedStyle());
        assertMargins(1, tab.getPressedStyle());
    }

    @FormTest
    void aThemeThatDerivesThePressedTabKeepsItsOwnMargins() {
        Hashtable theme = new Hashtable();
        theme.put("Tab.margin", "4,4,4,4");
        theme.put("Tab.press#derive", "Tab");
        UIManager.getInstance().setThemeProps(theme);
        assertMargins(4, tab().getPressedStyle());
    }

    private static RadioButton tab() {
        RadioButton tab = new RadioButton("One");
        tab.setToggle(true);
        tab.setUIID("Tab");
        return tab;
    }

    private static void assertMargins(int expected, Style s) {
        for (int side : new int[]{Component.TOP, Component.BOTTOM, Component.LEFT, Component.RIGHT}) {
            assertEquals(expected, s.getMarginValue(false, side), "side " + side);
        }
    }
}
