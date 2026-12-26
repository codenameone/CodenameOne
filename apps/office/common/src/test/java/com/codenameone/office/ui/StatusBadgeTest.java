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
import com.codename1.ui.Container;
import com.codename1.ui.Form;
import com.codename1.ui.Label;
import com.codename1.ui.layouts.BorderLayout;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertNull;

/// A server document's sensitivity label sat in the status bar's centre slot and "Internal"
/// stretched across the whole bar. It is as wide as its word, after the status at the left.
@CodenameOneTest
public class StatusBadgeTest {
    @Test
    public void theLabelIsAsWideAsItsWord() throws Exception {
        OfficeScreensTest.installTheme();
        final String[] problem = new String[1];
        final Throwable[] failed = new Throwable[1];
        CN.callSeriallyAndWait(() -> {
            try {
                Form f = new Form("s", new BorderLayout());
                Container status = new Container(new BorderLayout(), "StatusBar");
                status.add(BorderLayout.WEST, new Label("1 page", "StatusText"));
                Button badge = new Button("Internal", "LabelBadge");
                status.add(BorderLayout.CENTER, EditorShell.statusBadge(badge));
                status.add(BorderLayout.EAST, new Label("100%", "StatusText"));
                f.add(BorderLayout.SOUTH, status);
                f.show();
                f.setWidth(1000);
                f.revalidate();
                if (badge.getWidth() > badge.getPreferredW() + 1) {
                    problem[0] = "Internal is " + badge.getWidth() + "px wide for its "
                            + badge.getPreferredW() + "px word";
                }
            } catch (Throwable t) {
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
}
