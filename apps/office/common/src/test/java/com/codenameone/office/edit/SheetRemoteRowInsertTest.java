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
import com.codename1.ui.Form;
import com.codename1.ui.layouts.BorderLayout;
import com.codename1.ui.table.DataGrid;
import com.codenameone.office.UserInput;
import com.codenameone.office.model.OfficeFile;
import com.codenameone.office.model.PartKind;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/// Bob is typing in a cell when Alice's row insert arrives over the shared session. The
/// typing was thrown away and the selection stayed on the row number, now someone else's
/// row; it goes on in its own row and is entered there, on both replicas.
@CodenameOneTest
public class SheetRemoteRowInsertTest {
    @Test
    public void aRowInsertedByAnotherKeepsTheCellBeingTyped() throws Exception {
        final CollaborationTest.Replica[] p = new CollaborationTest.Replica[2];
        UserInput.onEdt(() -> {
            try {
                OfficeFile f = new OfficeFile(PartKind.SHEET, "Shared");
                p[0] = new CollaborationTest.Replica(f, "alice");
                p[0].file.setPartData("root", p[0].editor.save());
                p[0].session.prepareSave();
                p[1] = new CollaborationTest.Replica(OfficeFile.read(p[0].file.toBytes()), "bob");
            } catch (Exception e) {
                throw new IllegalStateException(e);
            }
        });
        final PartEditors.SheetEditor bob = (PartEditors.SheetEditor) p[1].editor;
        final Sheet alice = ((PartEditors.SheetEditor) p[0].editor).getWorkbook().getSheet(0);
        final Sheet bobs = bob.getWorkbook().getSheet(0);
        final DataGrid grid = bob.getGrid();
        UserInput.onEdt(() -> {
            Form f = new Form("sheet", new BorderLayout());
            f.add(BorderLayout.CENTER, bob.getComponent());
            f.show();
            int r = SheetData.viewRow(grid, 11);
            grid.selectCells(r, 6, r, 6);
            grid.requestFocus();
        });
        UserInput.settle();
        UserInput.key('h');
        UserInput.key('i');
        assertTrue(grid.isEditing(), "Bob is typing in G12");

        UserInput.onEdt(() -> {
            alice.insertRows(0, 1);
            p[1].session.receive(new ArrayList<>(p[0].outbox));
            p[0].outbox.clear();
        });
        UserInput.settle();
        final int[] at = new int[3];
        UserInput.onEdt(() -> {
            at[0] = grid.isEditing() ? 1 : 0;
            at[1] = SheetData.selectedRow(grid);
            at[2] = grid.getSelectedColumn();
        });
        assertEquals(1, at[0], "still typing after Alice's insert");
        assertEquals(12, at[1], "the selection went down with its row");
        assertEquals(6, at[2]);

        UserInput.onEdt(() -> {
            grid.commitEdit();
            p[0].session.receive(new ArrayList<>(p[1].outbox));
        });
        final Object[] v = new Object[4];
        UserInput.onEdt(() -> {
            v[0] = bobs.getCellValue(12, 6);
            v[1] = bobs.getCellValue(11, 6);
            v[2] = alice.getCellValue(12, 6);
            v[3] = alice.getCellValue(11, 6);
        });
        assertEquals("hi", v[0], "entered in G13, where the row went");
        assertNull(v[1]);
        assertEquals("hi", v[2], "and Alice sees it there too");
        assertNull(v[3]);
    }
}
