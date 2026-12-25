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

import com.codename1.spreadsheet.Workbook;
import com.codename1.testing.junit.CodenameOneTest;
import com.codename1.ui.Form;
import com.codename1.ui.layouts.BorderLayout;
import com.codename1.ui.table.DataGrid;
import com.codenameone.office.UserInput;
import com.codenameone.office.commands.CommandSet;
import com.codenameone.office.model.PartKind;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/// A cell still being typed in when another sheet is shown. The edit stayed open over the
/// new sheet: its text turned up in the new sheet's first cell ("5Month"), or the new sheet's
/// first key went to the old edit and was lost ("onth"). As in any spreadsheet, the edit is
/// entered in the sheet it was made in, and the new sheet starts clean.
@CodenameOneTest
public class SheetSwitchCommitsEditTest {
    @Test
    public void anOpenEditIsEnteredBeforeAnotherSheetShows() throws Exception {
        final PartEditors.SheetEditor[] ed = new PartEditors.SheetEditor[1];
        final CommandSet[] set = new CommandSet[1];
        UserInput.onEdt(() -> {
            try {
                ed[0] = (PartEditors.SheetEditor) PartEditors.open(PartKind.SHEET, PartKind.SHEET.empty());
            } catch (java.io.IOException e) {
                throw new IllegalStateException(e);
            }
            ToolStrips s = new ToolStrips(ed[0]);
            s.build(ed[0]::undo, ed[0]::redo, k -> { });
            set[0] = s.getCommands();
            Form f = new Form("sheet", new BorderLayout());
            f.add(BorderLayout.CENTER, ed[0].getComponent());
            f.show();
            DataGrid grid = ed[0].getGrid();
            grid.selectCells(2, 2, 2, 2);
            grid.requestFocus();
        });
        UserInput.settle();
        UserInput.key('5');
        final DataGrid grid = ed[0].getGrid();
        final boolean[] editing = new boolean[1];
        UserInput.onEdt(() -> editing[0] = grid.isEditing());
        assertTrue(editing[0], "typing in C3");

        // from Search commands, as a person would: the palette takes the keyboard while open
        UserInput.onEdt(() -> com.codename1.ui.CN.callSerially(() -> com.codenameone.office.commands.TellMe.show(set[0])));
        UserInput.settle();
        final com.codename1.ui.TextField q = (com.codename1.ui.TextField) UserInput.byName("commands.query");
        UserInput.onEdt(() -> q.setText("New sheet"));
        UserInput.settle();
        com.codename1.ui.Component result = null;
        for (com.codename1.ui.Component c : UserInput.shown()) {
            if (c instanceof com.codename1.ui.Button && "New sheet".equals(((com.codename1.ui.Button) c).getText())) {
                result = c;
            }
        }
        assertTrue(result != null, "the palette offers New sheet");
        int[] at = UserInput.centre(result);
        UserInput.click(at[0], at[1]);
        UserInput.settle();
        final Workbook wb = ed[0].getWorkbook();
        final Object[] v = new Object[3];
        UserInput.onEdt(() -> {
            editing[0] = grid.isEditing();
            v[0] = wb.getSheet(0).getCellValue(2, 2);
            v[1] = wb.getSheetCount();
            v[2] = ed[0].getSheetIndex();
        });
        assertEquals(2, v[1], "a sheet was added");
        assertEquals(1, v[2], "and is shown");
        assertFalse(editing[0], "no edit is open over the new sheet");
        assertEquals("5", String.valueOf(v[0]).replace(".0", ""), "the 5 was entered in C3 of the first sheet");

        // no click: the keys go on to the grid, as they did into the edit
        final boolean[] focused = new boolean[1];
        UserInput.onEdt(() -> focused[0] = grid.hasFocus());
        assertTrue(focused[0], "the grid has the keyboard after the switch");
        UserInput.key('M');
        UserInput.key('o');
        UserInput.onEdt(() -> {
            grid.commitEdit();
            v[0] = wb.getSheet(1).getCellValue(0, 0);
            v[1] = wb.getSheet(1).getCellValue(2, 2);
        });
        assertEquals("Mo", v[0], "the new sheet's first cell holds what was typed in it");
        assertEquals(null, v[1], "and nothing of the first sheet's edit");
    }
}
