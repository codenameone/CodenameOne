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

import com.codename1.collab.Op;
import com.codename1.spreadsheet.CellStyle;
import com.codename1.spreadsheet.Sheet;
import com.codename1.testing.junit.CodenameOneTest;
import com.codenameone.office.model.OfficeFile;
import com.codenameone.office.model.PartKind;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/// Cell styles edited on two replicas of one workbook converge.
@CodenameOneTest
public class SheetStyleCollaborationTest {
    private static CollaborationTest.Replica[] pair() throws Exception {
        OfficeFile f = new OfficeFile(PartKind.SHEET, "Shared");
        CollaborationTest.Replica a = new CollaborationTest.Replica(f, "a");
        a.file.setPartData("root", a.editor.save());
        a.session.prepareSave();
        CollaborationTest.Replica b = new CollaborationTest.Replica(OfficeFile.read(a.file.toBytes()), "b");
        return new CollaborationTest.Replica[] {a, b};
    }

    private static void exchange(CollaborationTest.Replica a, CollaborationTest.Replica b) {
        List<Op> fromA = new ArrayList<Op>(a.outbox);
        List<Op> fromB = new ArrayList<Op>(b.outbox);
        a.outbox.clear();
        b.outbox.clear();
        a.session.receive(fromB);
        b.session.receive(fromA);
    }

    private static Sheet sheet(CollaborationTest.Replica r) {
        return ((PartEditors.SheetEditor) r.editor).getWorkbook().getSheet(0);
    }

    @Test
    public void stylesOnDifferentCellsBothLand() throws Exception {
        CollaborationTest.Replica[] p = pair();
        Sheet a = sheet(p[0]);
        Sheet b = sheet(p[1]);
        // the rows and columns exist on both before the styles race: two replicas that each
        // grow the sheet before hearing from the other append rows of their own
        a.setCellValue(0, 0, "x");
        a.setCellValue(1, 1, "y");
        exchange(p[0], p[1]);
        CellStyle bold = CellStyle.DEFAULT.withBold(true).withFillColor(0xffff00);
        CellStyle centred = CellStyle.DEFAULT.withAlignment(CellStyle.ALIGN_CENTER).withTextColor(0xff0000);
        a.setCellStyle(0, 0, bold);
        b.setCellStyle(1, 1, centred);
        exchange(p[0], p[1]);
        for (Sheet s : new Sheet[] {a, b}) {
            assertEquals(bold, s.getCellStyle(0, 0));
            assertEquals(centred, s.getCellStyle(1, 1));
            assertEquals("x", s.getCellValue(0, 0));
            assertEquals("y", s.getCellValue(1, 1));
        }
    }

    /// Two people who each type below the last row while apart grow the sheet by the same
    /// rows: both values land, on the rows they were typed on, and neither sheet gains rows
    /// the other does not have. Each used to append rows of its own, and a value landed on a
    /// row missing from the other replica.
    @Test
    public void bothGrowingTheSheetWhileApartKeepBothValues() throws Exception {
        CollaborationTest.Replica[] p = pair();
        Sheet a = sheet(p[0]);
        Sheet b = sheet(p[1]);
        a.setCellValue(2, 0, "x");
        b.setCellValue(3, 1, "y");
        b.setCellStyle(3, 1, CellStyle.DEFAULT.withBold(true));
        exchange(p[0], p[1]);
        for (Sheet s : new Sheet[] {a, b}) {
            assertEquals("x", s.getCellValue(2, 0));
            assertEquals("y", s.getCellValue(3, 1));
            assertTrue(s.getCellStyle(3, 1).isBold());
            assertEquals(4, s.getUsedRowCount());
            assertEquals(2, s.getUsedColumnCount());
        }
    }

    /// A row inserted on one replica while the other types below the last row: both
    /// replicas end with the same cells in the same places.
    @Test
    public void aRowInsertAndGrowingTheSheetConverge() throws Exception {
        CollaborationTest.Replica[] p = pair();
        Sheet a = sheet(p[0]);
        Sheet b = sheet(p[1]);
        a.setCellValue(0, 0, "top");
        a.setCellValue(1, 0, "second");
        exchange(p[0], p[1]);
        a.insertRows(0, 1);
        a.setCellValue(0, 0, "inserted");
        b.setCellValue(4, 0, "far");
        b.setCellValue(1, 0, "edited");
        exchange(p[0], p[1]);
        for (int r = 0; r < 7; r++) {
            assertEquals(a.getCellValue(r, 0), b.getCellValue(r, 0), "row " + r);
        }
        assertEquals("inserted", a.getCellValue(0, 0));
        assertEquals("top", a.getCellValue(1, 0));
        assertEquals("edited", a.getCellValue(2, 0));
        assertEquals("far", a.getCellValue(5, 0));
    }

    @Test
    public void conflictingStylesOnOneCellConverge() throws Exception {
        CollaborationTest.Replica[] p = pair();
        Sheet a = sheet(p[0]);
        Sheet b = sheet(p[1]);
        a.setCellValue(0, 0, "x");
        exchange(p[0], p[1]);
        a.setCellStyle(0, 0, CellStyle.DEFAULT.withItalic(true));
        b.setCellStyle(0, 0, CellStyle.DEFAULT.withUnderline(true));
        exchange(p[0], p[1]);
        assertEquals(a.getCellStyle(0, 0), b.getCellStyle(0, 0));
        CellStyle won = a.getCellStyle(0, 0);
        assertTrue(won.isItalic() || won.isUnderline());
    }

    @Test
    public void aValueAndAStyleOnOneCellBothSurvive() throws Exception {
        CollaborationTest.Replica[] p = pair();
        Sheet a = sheet(p[0]);
        Sheet b = sheet(p[1]);
        a.setCellValue(0, 0, "old");
        exchange(p[0], p[1]);
        a.setCellValue(0, 0, "new");
        CellStyle strike = CellStyle.DEFAULT.withStrikethrough(true).withWrap(true);
        b.setCellStyle(0, 0, strike);
        exchange(p[0], p[1]);
        for (Sheet s : new Sheet[] {a, b}) {
            assertEquals("new", s.getCellValue(0, 0));
            assertEquals(strike, s.getCellStyle(0, 0));
        }
    }
}
