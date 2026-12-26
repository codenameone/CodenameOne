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

import com.codename1.spreadsheet.CellStyle;
import com.codename1.spreadsheet.Sheet;
import com.codename1.testing.junit.CodenameOneTest;
import com.codename1.ui.Display;
import com.codename1.ui.Form;
import com.codename1.ui.layouts.BorderLayout;
import com.codename1.ui.table.DataGrid;
import com.codenameone.office.commands.CommandSet;
import com.codenameone.office.model.PartKind;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/// The cell formatting commands style the selected cells, show the lead cell's state, and
/// undo as one step however many cells they changed.
@CodenameOneTest
public class SheetFormatTest {
    @Test
    public void formattingCommandsStyleTheSelectedCells() throws Exception {
        PartEditors.SheetEditor ed = (PartEditors.SheetEditor) PartEditors.open(PartKind.SHEET, PartKind.SHEET.empty());
        ToolStrips s = new ToolStrips(ed);
        s.build(ed::undo, ed::redo, k -> { });
        CommandSet set = s.getCommands();
        Sheet sheet = ed.getWorkbook().getSheet(0);
        DataGrid grid = ed.getGrid();
        // a new sheet opens on A1; with the selection cleared the command has no cell
        grid.setSelectedRow(-1);
        assertNotNull(set.run("cell.bold", null), "with no cell selected the command says why");

        Form f = new Form("sheet", new BorderLayout());
        f.add(BorderLayout.CENTER, ed.getComponent());
        f.show();
        Display.getInstance().callSeriallyAndWait(() -> { });
        int[] b = new int[4];
        grid.getCellBounds(1, 0, b);
        int x = grid.getAbsoluteX() + b[0] + b[2] / 2;
        int y = grid.getAbsoluteY() + b[1] + b[3] / 2;
        grid.pointerPressed(x, y);
        grid.pointerReleased(x, y);
        assertEquals(1, grid.getSelectedRow());

        assertNull(set.run("cell.bold", null));
        assertTrue(sheet.getCellStyle(1, 0).isBold());
        assertTrue(set.get("cell.bold").isOn(), "the button shows the lead cell is bold");
        assertNull(set.run("cell.bold", null));
        assertFalse(sheet.getCellStyle(1, 0).isBold(), "a second press takes it off");

        assertNull(set.run("cell.fill", "Yellow"));
        assertEquals(0xffff00, sheet.getCellStyle(1, 0).getFillColor());
        assertNull(set.run("cell.color", "#2f6bff"));
        assertEquals(0x2f6bff, sheet.getCellStyle(1, 0).getTextColor());
        assertNotNull(set.run("cell.color", "chartreuse-ish"), "a colour it cannot read says so");
        assertNull(set.run("cell.color", "Automatic"));
        assertEquals(CellStyle.NO_COLOR, sheet.getCellStyle(1, 0).getTextColor(), "Automatic clears it");
        assertNull(set.run("cell.alignCenter", null));
        assertEquals(CellStyle.ALIGN_CENTER, sheet.getCellStyle(1, 0).getAlignment());
        assertTrue(set.get("cell.alignCenter").isOn());
        assertFalse(set.get("cell.alignLeft").isOn());
        assertNull(set.run("cell.alignTop", null));
        assertEquals(CellStyle.VALIGN_TOP, sheet.getCellStyle(1, 0).getVerticalAlignment());
        assertNull(set.run("cell.wrap", null));
        assertTrue(sheet.getCellStyle(1, 0).isWrap());

        sheet.setCellValue(3, 2, "wide");
        grid.selectCells(2, 0, 4, 2);
        assertEquals(3, grid.getSelectedRowCount());
        assertNull(set.run("cell.italic", null));
        for (int r = 2; r <= 4; r++) {
            assertTrue(sheet.getCellStyle(r, 0).isItalic(), "row " + r);
        }
        assertTrue(sheet.getCellStyle(2, 2).isItalic(), "every cell of the selected range is formatted");
        assertFalse(sheet.getCellStyle(1, 0).isItalic(), "a row outside the selection is left alone");
        assertNull(set.run("edit.undo", null));
        for (int r = 2; r <= 4; r++) {
            assertFalse(sheet.getCellStyle(r, 0).isItalic(), "one undo takes back every cell, row " + r);
            assertFalse(sheet.getCellStyle(r, 2).isItalic(), "row " + r + ", column C");
        }
        assertTrue(sheet.getCellStyle(1, 0).isWrap(), "and only that step");

        // borders, sizes and fonts reach the range too
        grid.selectCells(2, 0, 4, 2);
        assertNull(set.run("cell.borders", "outside"));
        assertEquals(CellStyle.BORDER_TOP | CellStyle.BORDER_LEFT, sheet.getCellStyle(2, 0).getBorders());
        assertEquals(0, sheet.getCellStyle(3, 1).getBorders(), "the middle of the range has none");
        assertEquals(CellStyle.BORDER_BOTTOM | CellStyle.BORDER_RIGHT, sheet.getCellStyle(4, 2).getBorders());
        assertNull(set.run("cell.borders", "none"));
        assertEquals(0, sheet.getCellStyle(2, 0).getBorders());
        assertNotNull(set.run("cell.borders", "dotted"));
        assertNull(set.run("cell.size", "14"));
        assertEquals(14, sheet.getCellStyle(3, 1).getFontSize());
        assertNotNull(set.run("cell.size", "huge"));
        assertNull(set.run("cell.font", "Georgia"));
        assertEquals("Georgia", sheet.getCellStyle(4, 2).getFontName());
        assertNull(set.run("cell.font", "Default"));
        assertNull(sheet.getCellStyle(4, 2).getFontName());

        // and a live replica reads them as written, the font name last since it may hold a comma
        CellStyle rich = CellStyle.DEFAULT.withBold(true).withFontSize(18).withBorders(CellStyle.BORDER_ALL)
                .withFontName("Odd, Name");
        assertEquals(rich, com.codenameone.office.sync.SheetSync.decodeStyle(
                com.codenameone.office.sync.SheetSync.encodeStyle(rich)));
        CellStyle old = CellStyle.DEFAULT.withItalic(true);
        assertEquals(old, com.codenameone.office.sync.SheetSync.decodeStyle(
                com.codenameone.office.sync.SheetSync.encodeStyle(old)));
        assertEquals("2,-1,-1,0,0", com.codenameone.office.sync.SheetSync.encodeStyle(old),
                "a style without the new fields keeps the five-field form");
        CellStyle turned = rich.withRotation(-45);
        assertEquals(turned, com.codenameone.office.sync.SheetSync.decodeStyle(
                com.codenameone.office.sync.SheetSync.encodeStyle(turned)));
        CellStyle stacked = CellStyle.DEFAULT.withRotation(CellStyle.ROTATION_STACKED);
        assertEquals(stacked, com.codenameone.office.sync.SheetSync.decodeStyle(
                com.codenameone.office.sync.SheetSync.encodeStyle(stacked)));

        // text direction and conditional formats over the range
        assertNull(set.run("cell.rotate", "45"));
        assertEquals(45, sheet.getCellStyle(3, 1).getRotation());
        assertNull(set.run("cell.rotate", "Vertical"));
        assertEquals(CellStyle.ROTATION_STACKED, sheet.getCellStyle(2, 0).getRotation());
        assertNotNull(set.run("cell.rotate", "120"));
        assertNull(set.run("cell.conditional", "greater 0"));
        assertEquals(1, sheet.getConditionalFormats().size());
        com.codename1.spreadsheet.ConditionalFormat rule = sheet.getConditionalFormats().get(0);
        assertEquals(2, rule.getFirstRow());
        assertEquals(4, rule.getLastRow());
        assertEquals(2, rule.getLastColumn());
        assertNull(set.run("cell.conditional", "between 1 5"));
        assertNull(set.run("cell.conditional", "scale"));
        assertNotNull(set.run("cell.conditional", "between 1"));
        assertNotNull(set.run("cell.conditional", "sideways 3"));
        assertEquals(3, sheet.getConditionalFormats().size());
        assertNull(set.run("edit.undo", null));
        assertEquals(2, sheet.getConditionalFormats().size());
        assertNull(set.run("cell.conditional", "clear"));
        assertTrue(sheet.getConditionalFormats().isEmpty());
    }
}
