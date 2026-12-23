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

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.codename1.testing.junit.CodenameOneTest;
import com.codename1.ui.Component;
import com.codename1.ui.Container;
import com.codename1.ui.Form;
import com.codename1.ui.accessibility.AccessibilityInspector;
import com.codename1.ui.accessibility.AccessibilityNodeSnapshot;
import com.codename1.ui.accessibility.AccessibilityTreeSnapshot;
import com.codename1.ui.layouts.BorderLayout;
import com.codename1.ui.layouts.BoxLayout;
import com.codenameone.office.UserInput;
import com.codenameone.office.edit.PartEditor;
import com.codenameone.office.edit.PartEditors;
import com.codenameone.office.edit.ToolStrips;
import com.codenameone.office.model.PartKind;
import com.codenameone.office.ui.Appearance;
import java.util.List;
import org.junit.jupiter.api.Test;

/// The panel a phone raises from the bottom over the page, as a screen reader reads it.
@CodenameOneTest
public class PhoneSheetReaderTest {

    // A tap on the page above the sheet only puts it away, so nothing under it can be reached
    // while it shows. TalkBack read the whole editor under it, the bars and the drawing, in
    // front of the sheet, and "Close" twice: the scrim's and the sheet's own.
    @Test
    public void theSheetIsReadAloneAndTheEditorAgainOnceItIsPutAway() throws Exception {
        UserInput.onEdt(() -> {
            try {
                PartEditor ed = PartEditors.open(PartKind.DRAWING, PartKind.DRAWING.empty());
                List<Component> built = new ToolStrips(ed).build(ed::undo, ed::redo, i -> { });
                Form f = new Form("Office", new BorderLayout());
                Container top = new Container(BoxLayout.y());
                CommandBar bar = null;
                for (Component c : built) {
                    top.add(c);
                    if (c instanceof CommandBar) {
                        bar = (CommandBar) c;
                    }
                }
                f.add(BorderLayout.NORTH, top);
                f.add(BorderLayout.CENTER, ed.getComponent());
                Appearance.decorate(ed.getComponent());
                f.show();
                assertNotNull(bar, "the drawing has a command bar");
                Container layer = f.getLayeredPane(CommandBar.class, true);

                bar.toggleSheet(true);
                f.getContentPane().layoutContainer();
                int closes = 0;
                boolean sheetRead = false;
                for (AccessibilityNodeSnapshot n : AccessibilityInspector.snapshot(f).getNodes().values()) {
                    Component c = n.getComponent();
                    if (c == null || c == f) {
                        continue;
                    }
                    assertTrue(inside(c, layer), "only the sheet is read, not " + n.getLabel());
                    sheetRead = true;
                    if ("Close".equals(n.getLabel())) {
                        closes++;
                    }
                }
                assertTrue(sheetRead, "the sheet is read");
                assertTrue(closes == 1, "one Close, not " + closes);

                bar.toggleSheet(false);
                AccessibilityTreeSnapshot after = AccessibilityInspector.snapshot(f);
                boolean barRead = false;
                for (AccessibilityNodeSnapshot n : after.getNodes().values()) {
                    Component c = n.getComponent();
                    assertFalse(c == layer, "the empty layer is not read");
                    barRead |= c != null && inside(c, bar);
                }
                assertTrue(barRead, "the bars are read again once the sheet is put away");
            } catch (java.io.IOException ex) {
                throw new IllegalStateException(ex);
            }
        });
    }

    private static boolean inside(Component c, Component ancestor) {
        for (Component p = c; p != null; p = p.getParent()) {
            if (p == ancestor) {
                return true;
            }
        }
        return false;
    }
}
