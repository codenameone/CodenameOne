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

import com.codename1.junit.FormTest;
import com.codename1.junit.UITestBase;
import com.codename1.ui.plaf.UIManager;
import org.junit.jupiter.api.Assertions;

/// `Display.refreshTheme` restyles the form under a dialog too, and keeps the dialog's backdrop.
class DisplayRefreshThemeTest extends UITestBase {

    private static final class CountingForm extends Form {
        int refreshes;

        @Override
        public void refreshTheme(boolean merge) {
            refreshes++;
            super.refreshTheme(merge);
        }
    }

    @FormTest
    void refreshesEveryFormUnderTheCurrentOne() {
        CountingForm bottom = new CountingForm();
        bottom.show();
        CountingForm middle = new CountingForm();
        middle.setPreviousForm(bottom);
        middle.show();
        CountingForm top = new CountingForm();
        top.setPreviousForm(middle);
        top.show();
        Assertions.assertSame(top, Display.getInstance().getCurrent());

        CN.refreshTheme();

        Assertions.assertTrue(bottom.refreshes > 0, "the form under the dialogs was not restyled");
        Assertions.assertTrue(middle.refreshes > 0, "the middle form was not restyled");
        Assertions.assertTrue(top.refreshes > 0, "the current form was not restyled");
        // the backdrop painter that draws the form underneath survives the restyle
        Painter p = top.getStyle().getBgPainter();
        Assertions.assertTrue(p instanceof Component.BGPainter, "the backdrop painter was lost");
        Assertions.assertSame(middle, ((Component.BGPainter) p).getPreviousForm());
    }

    /// The same when the system switches to dark mode while a dialog is open.
    @FormTest
    void aSystemDarkModeChangeRefreshesTheFormUnderADialog() {
        Boolean wasDark = Display.getInstance().isDarkMode();
        try {
            CountingForm bottom = new CountingForm();
            bottom.show();
            CountingForm top = new CountingForm();
            top.setPreviousForm(bottom);
            top.show();
            UIManager.getInstance().refreshNativeThemeSettings();
            bottom.refreshes = 0;
            top.refreshes = 0;

            Display.getInstance().setDarkMode(Boolean.valueOf(!Boolean.TRUE.equals(wasDark)));
            UIManager.getInstance().refreshNativeThemeSettings();

            Assertions.assertEquals(1, top.refreshes);
            Assertions.assertEquals(1, bottom.refreshes);
            Painter p = top.getStyle().getBgPainter();
            Assertions.assertTrue(p instanceof Component.BGPainter, "the backdrop painter was lost");
            Assertions.assertSame(bottom, ((Component.BGPainter) p).getPreviousForm());
        } finally {
            Display.getInstance().setDarkMode(wasDark);
            UIManager.getInstance().refreshNativeThemeSettings();
        }
    }

    @FormTest
    void aCycleInThePreviousFormsEnds() {
        CountingForm a = new CountingForm();
        CountingForm b = new CountingForm();
        a.setPreviousForm(b);
        b.setPreviousForm(a);
        a.show();
        Display.getInstance().refreshTheme();
        Assertions.assertEquals(1, a.refreshes);
        Assertions.assertEquals(1, b.refreshes);
    }
}
