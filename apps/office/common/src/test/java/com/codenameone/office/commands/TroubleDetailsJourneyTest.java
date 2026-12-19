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
package com.codenameone.office.commands;

import com.codename1.testing.junit.CodenameOneTest;
import com.codename1.ui.CN;
import com.codename1.ui.Component;
import com.codename1.ui.Dialog;
import com.codename1.ui.Display;
import com.codename1.ui.Form;
import com.codename1.ui.layouts.BorderLayout;
import com.codenameone.office.UserInput;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/// "Show details" in the Cannot open dialog, clicked as a person clicks it: the dialog grows to
/// show the details. It once stayed the size it opened with and the details were never seen.
@CodenameOneTest
public class TroubleDetailsJourneyTest {
    @Test
    public void showDetailsGrowsTheDialogToShowThem() {
        UserInput.onEdt(() -> new Form("main", new BorderLayout()).show());
        UserInput.settle();
        CN.callSerially(() -> Trouble.show("Cannot open", new java.io.IOException("Office cannot open .pages files")));
        UserInput.settle();
        Component toggle = UserInput.byName("troubleToggle");
        assertNotNull(toggle, "no Show details button");
        Dialog d = (Dialog) Display.getInstance().getCurrent();
        int before = d.getDialogComponent().getHeight();
        int[] at = UserInput.centre(toggle);
        UserInput.click(at[0], at[1]);
        UserInput.settle();
        int after = d.getDialogComponent().getHeight();
        // looked up once shown: the lookup sees what is on screen, and hidden details are not
        Component details = UserInput.byName("troubleDetails");
        assertNotNull(details, "the details did not show");
        assertTrue(details.getHeight() > 0, "the details have no height");
        assertTrue(after >= before + details.getHeight(),
                "the dialog did not grow to show the details: " + before + " -> " + after + ", details "
                        + details.getHeight());
        UserInput.onEdt(d::dispose);
        UserInput.settle();
    }
}
