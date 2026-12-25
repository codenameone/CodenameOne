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
import com.codename1.ui.layouts.BorderLayout;
import com.codenameone.office.storage.FileEntry;
import java.util.ArrayList;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/// Who you are, at the top of the places. The app said nowhere whether it was signed in, so
/// files kept on this device looked like synced ones and nobody could tell why others did not
/// see them edit.
@CodenameOneTest
public class AccountRowTest {
    @Test
    public void signedOutItOffersTheWayIn() throws Exception {
        assertNull(run(null), "signed out");
    }

    @Test
    public void signedInItSaysWho() throws Exception {
        assertNull(run("alice@office.example"), "signed in");
    }

    @Test
    public void aLongAddressIsShortenedNotClipped() throws Exception {
        assertNull(run("someone.with.a.long.name@a-rather-long-organization.example"), "long address");
    }

    private static String run(final String who) throws Exception {
        OfficeScreensTest.installTheme();
        final String[] problem = new String[1];
        final Throwable[] failed = new Throwable[1];
        CN.callSeriallyAndWait(() -> {
            try {
                problem[0] = rowProblem(who);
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
        return problem[0];
    }

    private static String rowProblem(final String who) {
        final int[] chosen = new int[1];
        Form f = new Form("Office", new BorderLayout());
        HomeScreen.build(f, new HomeScreen.Host() {
            public void create(com.codenameone.office.model.PartKind kind) {
            }

            public void open(FileEntry entry) {
            }

            public void useStorage(String key) {
            }

            public void openFile() {
            }

            public void delete(FileEntry entry) {
            }

            public boolean hasTrash() {
                return false;
            }

            public void showTrash() {
            }

            @Override
            public String signedInAs() {
                return who;
            }

            @Override
            public void account() {
                chosen[0]++;
            }
        }, new ArrayList<HomeScreen.Place>(), "device", "On this device", new ArrayList<FileEntry>(), null);
        f.show();
        Component found = find(f, "home.account");
        if (found == null && f.getToolbar() != null) {
            // a narrow window keeps the places in the side menu
            found = find(f.getToolbar().getMenuBar(), "home.account");
        }
        if (!(found instanceof Button)) {
            return "the places have an account row (narrow: " + HomeScreen.isNarrow() + ")";
        }
        Button row = (Button) found;
        if (!row.isEndsWith3Points()) {
            return "a label too long for the sidebar ends in an ellipsis, not clipped mid-word";
        }
        String text = row.getText();
        String spoken = row.getAccessibilityText();
        if (who == null) {
            if (!"Sign in".equals(text)) {
                return "signed out, the row offers the way in: " + text;
            }
            if (spoken == null || spoken.indexOf("sync") < 0) {
                return "and says what an account is for: " + spoken;
            }
        } else {
            if (!who.equals(text)) {
                return "signed in, the row names the account: " + text;
            }
            if (spoken == null || spoken.indexOf("Signed in as " + who) < 0) {
                return "and a screen reader hears it: " + spoken;
            }
        }
        row.released();
        if (chosen[0] != 1) {
            return "choosing the row goes to the account, " + chosen[0] + " times";
        }
        return null;
    }

    private static Component find(Component c, String name) {
        if (c == null) {
            return null;
        }
        if (name.equals(c.getName())) {
            return c;
        }
        if (c instanceof Container) {
            Container k = (Container) c;
            for (int i = 0; i < k.getComponentCount(); i++) {
                Component r = find(k.getComponentAt(i), name);
                if (r != null) {
                    return r;
                }
            }
        }
        return null;
    }
}
