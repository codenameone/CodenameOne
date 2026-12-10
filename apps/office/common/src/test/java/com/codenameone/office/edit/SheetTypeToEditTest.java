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

import com.codename1.spreadsheet.Sheet;
import com.codename1.testing.junit.CodenameOneTest;
import com.codename1.ui.Display;
import com.codename1.ui.Form;
import com.codename1.ui.TextArea;
import com.codename1.ui.layouts.BorderLayout;
import com.codename1.ui.table.DataGrid;
import com.codenameone.office.UserInput;
import com.codenameone.office.model.PartKind;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/// The selected cell takes the keyboard as Excel and Numbers do: the first key replaces the
/// content, Enter or F2 edits in place, Delete clears. Keys go through the display's queue,
/// as the port feeds them, to a real sheet editor on a shown form.
@CodenameOneTest
public class SheetTypeToEditTest {
    @Test
    public void typingOnASelectedCellEditsIt() throws Exception {
        final PartEditors.SheetEditor ed = (PartEditors.SheetEditor) PartEditors.open(PartKind.SHEET,
                PartKind.SHEET.empty());
        final Sheet sheet = ed.getWorkbook().getSheet(0);
        final DataGrid grid = ed.getGrid();
        UserInput.onEdt(() -> {
            Form f = new Form("sheet", new BorderLayout());
            f.add(BorderLayout.CENTER, ed.getComponent());
            f.show();
            sheet.setCellValue(0, 0, "old");
            sheet.setCellValue(1, 0, "gone");
        });
        UserInput.settle();
        select(grid, 0);

        UserInput.key('7');
        assertTrue(grid.isEditing(), "a printable key starts an edit");
        assertEquals("7", text(grid), "the first key replaces the content");
        UserInput.onEdt(grid::commitEdit);
        assertEquals("7", String.valueOf(value(sheet, 0)).replace(".0", ""));

        select(grid, 0);
        UserInput.key(DataGrid.KEY_CODE_F2);
        assertTrue(grid.isEditing(), "F2 edits in place");
        assertEquals("7", text(grid), "F2 keeps the content");
        UserInput.onEdt(grid::cancelEdit);

        select(grid, 1);
        UserInput.key(127);
        assertFalse(grid.isEditing());
        Object cleared = value(sheet, 1);
        assertTrue(cleared == null || "".equals(cleared), "Delete clears the cell: " + cleared);

        // a shortcut-free letter that the desktop port also maps to a soft key
        select(grid, 0);
        UserInput.key('p');
        assertEquals("p", text(grid));
        UserInput.onEdt(grid::cancelEdit);
    }

    private static void select(final DataGrid grid, final int modelRow) {
        UserInput.onEdt(() -> {
            int r = SheetData.viewRow(grid, modelRow);
            grid.selectCells(r, 0, r, 0);
            grid.requestFocus();
        });
        UserInput.settle();
    }

    private static Object value(Sheet sheet, int row) {
        final Object[] v = new Object[1];
        UserInput.onEdt(() -> v[0] = sheet.getCellValue(row, 0));
        return v[0];
    }

    private static String find(com.codename1.ui.Container c) {
        for (int i = 0; i < c.getComponentCount(); i++) {
            com.codename1.ui.Component k = c.getComponentAt(i);
            if (k instanceof com.codename1.ui.editor.EditorView) {
                return ((com.codename1.ui.editor.EditorView) k).getText();
            }
            if (k instanceof TextArea) {
                return ((TextArea) k).getText();
            }
            if (k instanceof com.codename1.ui.Container) {
                String t = find((com.codename1.ui.Container) k);
                if (t != null) {
                    return t;
                }
            }
        }
        return null;
    }

    private static String text(final DataGrid grid) {
        final String[] t = new String[1];
        UserInput.onEdt(() -> {
            // the editor the grid laid over the cell, wherever the focus went
            t[0] = find(Display.getInstance().getCurrent().getFormLayeredPane(DataGrid.class, true));
        });
        return t[0];
    }
}
