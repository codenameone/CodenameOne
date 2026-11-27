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
import com.codename1.spreadsheet.WorkbookListener;

/// Writes a JavaScript macro from what the user does in a spreadsheet: each cell they
/// edit becomes an `office.setCell` line with what the cell holds afterwards, so
/// replaying the macro on another file repeats the edits.
///
/// Only cell edits are recorded. Row and column inserts are noted as comments, since
/// the scripting API has no call for them; documents, slides and drawings are not
/// recorded, because their models report whole snapshots rather than the user's
/// steps.
public final class MacroRecorder {
    private final Workbook workbook;
    private final StringBuilder script = new StringBuilder(); //NOPMD AvoidStringBufferField - the macro being recorded is this object's whole state, dropped with it
    private final WorkbookListener listener = new WorkbookListener() {
        @Override
        public void cellEdited(Sheet sheet, int row, int column) {
            String f = sheet.getCellFormula(row, column);
            Object v = sheet.getCellValue(row, column);
            String value = f != null ? (f.startsWith("=") ? f : "=" + f) : v == null ? "" : text(v);
            script.append("office.setCell(").append(quote(address(row, column))).append(", ")
                    .append(quote(value)).append(");\n");
        }

        @Override
        public void structureChanged(Sheet sheet, boolean rows, int at, int delta) {
            script.append("// ").append(delta > 0 ? "inserted " : "removed ").append(Math.abs(delta))
                    .append(rows ? " row(s) at row " + (at + 1) : " column(s) at column " + (at + 1))
                    .append(" (not replayed)\n");
        }
    };

    private MacroRecorder(Workbook workbook) {
        this.workbook = workbook;
    }

    /// Starts recording the editor's spreadsheet.
    ///
    /// #### Parameters
    ///
    /// - `editor`: the open editor
    ///
    /// #### Returns
    ///
    /// the recorder, or null when the editor is not a spreadsheet
    public static MacroRecorder start(PartEditor editor) {
        if (!(editor instanceof PartEditors.SheetEditor)) {
            return null;
        }
        MacroRecorder r = new MacroRecorder(((PartEditors.SheetEditor) editor).getWorkbook());
        r.workbook.addWorkbookListener(r.listener);
        return r;
    }

    /// Stops recording.
    ///
    /// #### Returns
    ///
    /// the macro's source
    public String stop() {
        workbook.removeWorkbookListener(listener);
        return script.toString();
    }

    static String address(int row, int col) {
        StringBuilder b = new StringBuilder();
        int c = col + 1;
        while (c > 0) {
            b.insert(0, (char) ('A' + (c - 1) % 26));
            c = (c - 1) / 26;
        }
        return b.append(row + 1).toString();
    }

    private static String text(Object v) {
        if (v instanceof Double) {
            double d = ((Double) v).doubleValue();
            if (d == Math.rint(d) && Math.abs(d) < 1e15) {
                return Long.toString((long) d);
            }
        }
        return String.valueOf(v);
    }

    private static String quote(String s) {
        StringBuilder b = new StringBuilder(s.length() + 2).append('"');
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (c == '"' || c == '\\') {
                b.append('\\').append(c);
            } else if (c == '\n') {
                b.append("\\n");
            } else if (c >= 0x20) {
                b.append(c);
            }
        }
        return b.append('"').toString();
    }
}
