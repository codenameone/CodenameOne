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
import com.codename1.ui.Command;
import com.codename1.ui.Form;
import com.codename1.ui.Label;
import com.codename1.ui.events.ActionEvent;
import com.codename1.ui.geom.Rectangle;
import com.codename1.ui.layouts.BorderLayout;
import com.codenameone.office.ui.OfficeScreensTest;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertNull;

/// Android's Back with a menu open.
@CodenameOneTest
public class PopoverBackTest {
    /// Back went to the form under the menu: on the editor, which has no back command of its
    /// own, the app was sent to the background with the menu still open. Back closes the menu,
    /// and the next Back is the form's again.
    @Test
    public void backClosesTheMenuAndThenIsTheFormsAgain() throws Exception {
        OfficeScreensTest.installTheme();
        final String[] problem = new String[1];
        final Throwable[] failed = new Throwable[1];
        CN.callSeriallyAndWait(() -> {
            try {
                problem[0] = backProblem();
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

    private static String backProblem() {
        final int[] formBacks = new int[1];
        Command formBack = new Command("Files") {
            @Override
            public void actionPerformed(ActionEvent evt) {
                formBacks[0]++;
            }
        };
        Form f = new Form("Editor", new BorderLayout());
        f.setBackCommand(formBack);
        f.show();
        f.revalidate();
        Popover menu = new Popover();
        menu.getContent().add(new Label("Bold"));
        menu.show(new Rectangle(10, 10, 40, 20));
        if (!menu.isShowing()) {
            return "the menu opens";
        }
        // what the platform's Back runs: the form's back command
        Command back = f.getBackCommand();
        if (back == null) {
            return "Back has a command while the menu is open";
        }
        back.actionPerformed(new ActionEvent(back));
        if (menu.isShowing()) {
            return "Back closes the menu (it ran " + back.getCommandName() + ", the form's ran "
                    + formBacks[0] + " times)";
        }
        if (formBacks[0] != 0) {
            return "Back with the menu open goes no further than the menu";
        }
        if (f.getBackCommand() != formBack) {
            return "once the menu is closed Back is the form's again, not " + f.getBackCommand();
        }
        // a menu closed some other way (a press outside, a row chosen) hands Back back too
        menu.show(new Rectangle(10, 10, 40, 20));
        menu.close();
        if (f.getBackCommand() != formBack) {
            return "a menu closed by a press hands Back back to the form, not " + f.getBackCommand();
        }
        return null;
    }
}
