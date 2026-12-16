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
import com.codename1.ui.layouts.BorderLayout;

import static org.junit.jupiter.api.Assertions.assertTrue;

class DialogPackedBodyTest extends UITestBase {

    // a packed dialog's body is measured at the width it is shown at: a long message wrapped
    // at a stale width kept too few rows and showed half its text in a box that scrolled
    @FormTest
    void packedBodyShowsEveryLine() {
        Form host = new Form("Host", new BorderLayout());
        host.show();
        StringBuilder text = new StringBuilder();
        for (int i = 0; i < 4; i++) {
            text.append("A sentence long enough to wrap onto more than one row. ");
        }
        TextArea t = new TextArea(text.toString(), 3, 30);
        t.setEditable(false);
        Dialog d = new Dialog("About", new BorderLayout());
        d.add(BorderLayout.CENTER, t);
        d.showPacked(BorderLayout.CENTER, false);
        int needed = t.getLines() * t.getStyle().getFont().getHeight();
        assertTrue(t.getHeight() - t.getStyle().getVerticalPadding() >= needed,
                "body " + t.getHeight() + "px for " + t.getLines() + " lines of "
                        + t.getStyle().getFont().getHeight() + "px, width " + t.getWidth());
        d.dispose();
    }
}
