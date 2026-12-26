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
package com.codenameone.office.edit;

import com.codename1.testing.junit.CodenameOneTest;
import com.codename1.ui.Form;
import com.codename1.ui.layouts.BorderLayout;
import com.codename1.ui.table.DataGrid;
import com.codename1.wordprocessing.DocumentView;
import com.codenameone.office.UserInput;
import com.codenameone.office.commands.CommandSet;
import com.codenameone.office.commands.OfficeCommand;
import com.codenameone.office.model.PartKind;
import com.codenameone.office.server.LiveEditing;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/// Someone a document is shared with to view could type into it, and run every command:
/// nothing they did reached anyone, and the editor never said they could not edit. Viewing
/// now stops the typing on the page and refuses the commands that change the document,
/// saying why, while finding, copying and zooming go on.
@CodenameOneTest
public class ViewOnlyTest {
    private static CommandSet open(final PartEditor e) {
        final CommandSet[] set = new CommandSet[1];
        UserInput.onEdt(() -> {
            ToolStrips s = new ToolStrips(e);
            s.build(e::undo, e::redo, k -> { });
            set[0] = s.getCommands();
            Form f = new Form("view", new BorderLayout());
            f.add(BorderLayout.CENTER, e.getComponent());
            f.show();
        });
        UserInput.settle();
        return set[0];
    }

    @Test
    public void aViewerCannotTypeInASheetOrRunWhatChangesIt() throws Exception {
        final PartEditors.SheetEditor ed = (PartEditors.SheetEditor) PartEditors.open(PartKind.SHEET,
                PartKind.SHEET.empty());
        final CommandSet set = open(ed);
        final DataGrid grid = ed.getGrid();
        UserInput.onEdt(() -> {
            set.setViewOnly(LiveEditing.VIEW_ONLY_REASON);
            ed.setViewOnly(true);
            grid.selectCells(2, 2, 2, 2);
            grid.requestFocus();
        });
        UserInput.settle();
        UserInput.key('5');
        final Object[] v = new Object[2];
        UserInput.onEdt(() -> {
            v[0] = grid.isEditing();
            v[1] = ed.getWorkbook().getSheet(0).getCellValue(2, 2);
        });
        assertFalse((Boolean) v[0], "typing opens no edit");
        assertNull(v[1], "and changes no cell");
        int refused = 0;
        int allowed = 0;
        for (OfficeCommand c : set.all()) {
            if (CommandSet.viewerMay(c.getId())) {
                allowed++;
            } else {
                refused++;
                assertFalse(c.isEnabled(), c.getId());
                assertEquals(LiveEditing.VIEW_ONLY_REASON, c.getDisabledReason(), c.getId());
                assertFalse(c.run((com.codename1.ui.Component) null), c.getId() + " does not run");
            }
        }
        assertTrue(refused > 10 && allowed > 3, refused + " refused, " + allowed + " allowed");
        assertTrue(set.get("edit.copy") == null || set.get("edit.copy").isEnabled(), "copying goes on");
        assertTrue(set.get("view.zoomIn") == null || set.get("view.zoomIn").isEnabled(), "and zooming");
        // the bar the person fills with their own commands greys them too, and lights them again
        final com.codename1.ui.Container slot = new com.codename1.ui.Container();
        final boolean[] bold = new boolean[2];
        UserInput.onEdt(() -> {
            java.util.List<String> was = com.codenameone.office.ui.TopBarCommands.ids("SHEET");
            String may = null;
            String mayNot = null;
            for (OfficeCommand c : set.all()) {
                if (c.isHidden()) {
                    continue;
                }
                if (may == null && CommandSet.viewerMay(c.getId())) {
                    may = c.getId();
                } else if (mayNot == null && !CommandSet.viewerMay(c.getId())) {
                    mayNot = c.getId();
                }
            }
            com.codenameone.office.ui.TopBarCommands.save("SHEET", java.util.Arrays.asList(mayNot, may));
            try {
                com.codenameone.office.ui.TopBarCommands.fill(slot, "SHEET", set);
                assertEquals(2, slot.getComponentCount());
                bold[0] = slot.getComponentAt(0).isEnabled();
                bold[1] = slot.getComponentAt(1).isEnabled();
            } finally {
                com.codenameone.office.ui.TopBarCommands.save("SHEET", was);
            }
        });
        assertFalse(bold[0], "a refused command is greyed on the bar");
        assertTrue(bold[1], "what a viewer may do is not");

        // the owner lets them edit
        UserInput.onEdt(() -> {
            set.setViewOnly(null);
            ed.setViewOnly(false);
            grid.selectCells(2, 2, 2, 2);
            grid.requestFocus();
        });
        UserInput.settle();
        UserInput.onEdt(() -> bold[0] = slot.getComponentAt(0).isEnabled());
        assertTrue(bold[0], "and lit again");
        UserInput.key('5');
        UserInput.onEdt(() -> {
            grid.commitEdit();
            v[1] = ed.getWorkbook().getSheet(0).getCellValue(2, 2);
        });
        assertEquals("5", String.valueOf(v[1]).replace(".0", ""), "then typing works again");
    }

    @Test
    public void aViewerCannotTypeInADocument() throws Exception {
        final PartEditors.DocEditor ed = (PartEditors.DocEditor) PartEditors.open(PartKind.DOCUMENT,
                PartKind.DOCUMENT.empty());
        open(ed);
        UserInput.onEdt(() -> ed.setViewOnly(true));
        final DocumentView view = (DocumentView) ed.getComponent();
        int[] at = UserInput.centre(view);
        UserInput.click(at[0], at[1]);
        UserInput.settle();
        UserInput.key('x');
        UserInput.key('y');
        final String[] text = new String[1];
        UserInput.onEdt(() -> text[0] = ed.getModel().getDocument().plainText().trim());
        assertEquals("", text[0], "nothing typed reaches the page");
        UserInput.onEdt(() -> ed.setViewOnly(false));
        UserInput.click(at[0], at[1]);
        UserInput.settle();
        UserInput.key('x');
        UserInput.onEdt(() -> text[0] = ed.getModel().getDocument().plainText().trim());
        assertEquals("x", text[0], "and editing again types");
    }
}
