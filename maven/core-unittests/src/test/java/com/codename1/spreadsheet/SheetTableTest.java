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
package com.codename1.spreadsheet;

import org.junit.jupiter.api.Test;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class SheetTableTest {
    private static Sheet tasks(Workbook book) {
        Sheet s = book.addSheet("Task List");
        Object[][] rows = {
            {"Title", "Points", "Due", "Status", "Done", "Owner"},
            {"Write spec", Double.valueOf(3), "2026-12-01", "Open", Boolean.FALSE, "ann"},
            {"Review", Double.valueOf(1), "2026-12-02", "Doing", Boolean.TRUE, "bob"},
            {"Ship", Double.valueOf(5), "2026-12-01", "Open", Boolean.FALSE, "ann"},
            {"Test", Double.valueOf(2), "2026-12-03", "Doing", Boolean.FALSE, "bob"},
        };
        for (int r = 0; r < rows.length; r++) {
            for (int c = 0; c < rows[r].length; c++) {
                s.setCellValue(r, c, rows[r][c]);
            }
        }
        return s;
    }

    private static Map<String, Object> rec(Object... kv) {
        Map<String, Object> m = new HashMap<String, Object>();
        for (int i = 0; i < kv.length; i += 2) {
            m.put(String.valueOf(kv[i]), kv[i + 1]);
        }
        return m;
    }

    @Test
    void infersTypes() {
        Workbook book = new Workbook();
        SheetTable t = SheetTable.infer("Tasks", tasks(book), 0, 0, 4, 5);
        int[] want = {SheetTable.TEXT, SheetTable.NUMBER, SheetTable.DATE, SheetTable.CHOICE, SheetTable.BOOLEAN,
            SheetTable.CHOICE};
        for (int i = 0; i < want.length; i++) {
            assertEquals(want[i], t.getColumns().get(i).getType(), t.getColumns().get(i).getName());
        }
        assertEquals(Arrays.asList("Open", "Doing"), t.getColumn("status").getChoices());
        assertEquals(SheetTable.IMAGE, SheetTable.inferType(new ArrayList<Object>(Arrays.asList("a.png", "b.JPG"))));
        assertEquals(4, t.getRowCount());
    }

    @Test
    void validatesAndHonoursVisibleIf() {
        Workbook book = new Workbook();
        SheetTable t = SheetTable.infer("Tasks", tasks(book), 0, 0, 4, 5);
        t.getColumn("Title").required(true);
        t.getColumn("Points").range(Double.valueOf(0), Double.valueOf(8));
        t.getColumn("Owner").visibleIf("Status", "Doing").required(true);
        assertEquals(Arrays.asList("Title is required"), t.validate(rec("Status", "Open")));
        assertFalse(t.validate(rec("Title", "x", "Points", "9")).isEmpty());
        assertFalse(t.validate(rec("Title", "x", "Due", "soon")).isEmpty());
        assertFalse(t.validate(rec("Title", "x", "Status", "Blocked")).isEmpty());
        assertEquals(Arrays.asList("Owner is required"), t.validate(rec("Title", "x", "Status", "doing")));
        assertTrue(t.validate(rec("Title", "x", "Status", "Open", "Points", "4", "Done", "true")).isEmpty());
    }

    @Test
    void submitAppendsRowAndRunsHook() {
        Workbook book = new Workbook();
        Sheet s = tasks(book);
        final SheetTable t = SheetTable.infer("Tasks", s, 0, 0, 4, 5);
        t.getColumn("Title").required(true);
        final int[] hooked = {-1};
        t.addSubmitListener(new SheetTable.SubmitListener() {
            @Override
            public void submitted(SheetTable table, int row) {
                hooked[0] = row;
            }
        });
        assertThrows(IllegalArgumentException.class, () -> t.append(rec("Points", "1")));
        assertEquals(-1, hooked[0]);
        int row = t.append(rec("Title", "Deploy", "Points", "8", "Status", "open", "Done", "false", "Owner", "ann"));
        assertEquals(4, row);
        assertEquals(4, hooked[0]);
        assertEquals("Deploy", s.getCellValue(5, 0));
        assertEquals(Double.valueOf(8), s.getCellValue(5, 1));
        assertEquals(Boolean.FALSE, s.getCellValue(5, 4));
        assertEquals(5, t.getRowCount());
    }

    @Test
    void viewsAndRoles() {
        Workbook book = new Workbook();
        SheetTable t = SheetTable.infer("Tasks", tasks(book), 0, 0, 4, 5);
        SheetTable.Role member = t.addRole(new SheetTable.Role("member").view("Title", "Status").edit("Status")
                .ownedBy("Owner"));
        assertEquals(Arrays.asList(Integer.valueOf(0), Integer.valueOf(2)), t.search(member, "ANN", null));
        assertEquals(Arrays.asList(Integer.valueOf(2)), t.search(member, "ann", "shi"));
        assertTrue(t.search(member, "ann", "5").isEmpty(), "Points is not visible to members");
        assertFalse(member.canEdit("Title"));
        Map<String, List<Integer>> board = t.groupBy(t.search(null, null, null), "Status");
        assertEquals(Arrays.asList("Open", "Doing"), new ArrayList<String>(board.keySet()));
        assertEquals(2, board.get("Doing").size());
        Map<String, List<Integer>> cal = t.byDay(t.search(null, null, ""), "Due");
        assertEquals(2, cal.get("2026-12-01").size());
    }

    @Test
    void definitionRoundTripsThroughXlsx() throws IOException {
        Workbook book = new Workbook();
        Sheet s = tasks(book);
        SheetTable t = SheetTable.infer("Tasks", s, 0, 0, 4, 5);
        t.getColumn("Title").required(true).section("Basics");
        t.getColumn("Points").range(Double.valueOf(0), Double.valueOf(8)).section("Details, more");
        t.getColumn("Owner").visibleIf("Status", "Doing");
        t.addRole(new SheetTable.Role("member").view("Title").ownedBy("Owner"));
        StringBuilder longText = new StringBuilder();
        for (int i = 0; i < 60; i++) {
            longText.append("Choice;").append(i).append(" \"q\" ");
        }
        t.addColumn(new SheetTable.Column("Notes", SheetTable.TEXT).visibleIf("Status", longText.toString()));
        t.save(book);
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        book.write(out, Workbook.Format.XLSX);
        Workbook back = Workbook.read(new ByteArrayInputStream(out.toByteArray()), Workbook.Format.XLSX);
        assertNotNull(back.getDefinedName("Tasks"));
        assertTrue(back.getDefinedName("Tasks").indexOf("$A$1:$G$5") >= 0, back.getDefinedName("Tasks"));
        assertEquals(Arrays.asList("Open", "Doing"), back.getSheet("Task List").getValidationChoices(7, 3));
        assertNotNull(back.getSheet("Task List").refusal(7, 1, "9"), "number bound is a data validation");
        List<SheetTable> tables = SheetTable.load(back);
        assertEquals(1, tables.size());
        SheetTable r = tables.get(0);
        assertEquals("Tasks", r.getName());
        assertEquals(7, r.getColumns().size());
        assertTrue(r.getColumn("Title").isRequired());
        assertEquals("Details, more", r.getColumn("Points").getSection());
        assertEquals(Double.valueOf(8), r.getColumn("Points").getMaximum());
        assertEquals(SheetTable.DATE, r.getColumn("Due").getType());
        assertEquals("Doing", r.getColumn("Owner").getVisibleIfValue());
        assertEquals(longText.toString(), r.getColumn("Notes").getVisibleIfValue());
        assertEquals("Owner", r.getRole("MEMBER").getOwnerColumn());
        assertFalse(r.getRole("member").canView("Points"));
        assertEquals(4, r.getRowCount());
    }
}
