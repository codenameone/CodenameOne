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
import com.codename1.spreadsheet.Workbook;
import com.codename1.testing.junit.CodenameOneTest;
import com.codenameone.office.commands.CommandSet;
import com.codenameone.office.model.PartKind;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;

/// A pivot table summarises the data on a new sheet in live formulas: rows by one column,
/// columns by another, totals both ways, and it follows an edit to the data.
@CodenameOneTest
public class SheetPivotTest {
    @Test
    public void pivotSummarisesAndFollowsTheData() throws Throwable {
        DocCommandsTest.onEdt(this::run);
    }

    private void run() throws Exception {
        PartEditors.SheetEditor ed = (PartEditors.SheetEditor) PartEditors.open(PartKind.SHEET, PartKind.SHEET.empty());
        ToolStrips s = new ToolStrips(ed);
        s.build(ed::undo, ed::redo, k -> { });
        CommandSet set = s.getCommands();
        Workbook w = ed.getWorkbook();
        Sheet data = w.getSheet(0);
        String[][] rows = {{"Region", "Product", "Sales"}, {"North", "Pens", "4"}, {"South", "Pens", "6"},
            {"North", "Ink", "10"}, {"North", "Pens", "1"}};
        for (int r = 0; r < rows.length; r++) {
            for (int c = 0; c < 3; c++) {
                data.setCellInput(r, c, rows[r][c]);
            }
        }
        assertNull(set.run("data.pivot", "rows Region columns Product values Sales sum"));
        Sheet p = w.getSheet("Pivot1");
        assertNotNull(p);
        assertEquals("Sum of Sales", p.getCellValue(0, 0));
        assertEquals("North", p.getCellValue(1, 0));
        assertEquals("Pens", p.getCellValue(0, 1));
        assertEquals(5.0, ((Number) p.getCellValue(1, 1)).doubleValue(), 1e-9, "North pens");
        assertEquals(10.0, ((Number) p.getCellValue(1, 2)).doubleValue(), 1e-9, "North ink");
        assertEquals(15.0, ((Number) p.getCellValue(1, 3)).doubleValue(), 1e-9, "North total");
        assertEquals(21.0, ((Number) p.getCellValue(3, 3)).doubleValue(), 1e-9, "grand total");
        data.setCellInput(2, 2, "16");
        assertEquals(16.0, ((Number) p.getCellValue(2, 1)).doubleValue(), 1e-9, "follows the data");
        assertEquals(w.getSheetCount() - 1, ed.getSheetIndex(), "the pivot is shown");
        ed.showSheet(0);
        assertNull(set.run("data.pivot", "rows B values Sales count"));
        Sheet q = w.getSheet("Pivot2");
        assertEquals(3.0, ((Number) q.getCellValue(1, 1)).doubleValue(), 1e-9, "count of pens");
        assertEquals(4.0, ((Number) q.getCellValue(3, 1)).doubleValue(), 1e-9, "count total");
    }
}
