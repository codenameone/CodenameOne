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

import com.codename1.components.SpanLabel;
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

import static org.junit.jupiter.api.Assertions.assertNull;

/// On a phone in the browser the empty Recent box drew no "Open a file" button: the box's
/// height was fixed when it was built, before the web font arrived, and when the sentence
/// above re-wrapped to more lines the button was left one pixel. Whatever wraps, the box
/// grows to hold it.
@CodenameOneTest
public class EmptyStateReflowTest {
    @Test
    public void theButtonKeepsItsHeightWhenTheTextAboveReflows() throws Exception {
        OfficeScreensTest.installTheme();
        final String[] problem = new String[1];
        final Throwable[] failed = new Throwable[1];
        CN.callSeriallyAndWait(() -> {
            try {
                problem[0] = check();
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

    private static String check() {
        Form f = new Form("Office", new BorderLayout());
        HomeScreen.build(f, new AppearanceToggleTest.NoHost(), new ArrayList<HomeScreen.Place>(),
                "device", "On this device", new ArrayList<FileEntry>(), null);
        f.show();
        f.revalidate();
        Button open = (Button) find(f, "Open a file", "SectionAction");
        SpanLabel body = (SpanLabel) find(f, null, null);
        if (open == null || body == null) {
            return "the empty state shows its sentence and Open a file";
        }
        // as the late web font does: the same sentence now takes more lines
        String t = body.getText();
        body.setText(t + " " + t + " " + t + " " + t + " " + t + " " + t);
        f.revalidate();
        if (body.getHeight() < body.getPreferredH() - 1) {
            return "the sentence is cut to " + body.getHeight() + "px of its " + body.getPreferredH() + "px";
        }
        if (open.getHeight() < open.getPreferredH() - 1) {
            return "Open a file is " + open.getHeight() + "px of its " + open.getPreferredH() + "px";
        }
        return null;
    }

    // a SpanLabel when text is null, else the button with that text and UIID
    private static Component find(Container c, String text, String uiid) {
        for (int i = 0; i < c.getComponentCount(); i++) {
            Component k = c.getComponentAt(i);
            if (text == null && k instanceof SpanLabel && String.valueOf(((SpanLabel) k).getText()).startsWith("Start one")) {
                return k;
            }
            if (text != null && k instanceof Button && text.equals(((Button) k).getText()) && uiid.equals(k.getUIID())) {
                return k;
            }
            if (k instanceof Container && !(k instanceof SpanLabel)) {
                Component r = find((Container) k, text, uiid);
                if (r != null) {
                    return r;
                }
            }
        }
        return null;
    }
}
