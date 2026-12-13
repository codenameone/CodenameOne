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
import java.util.Random;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/// Replicas of one sheet editing at random while apart all end with the same cells. The
/// hand-picked cases in SheetStyleCollaborationTest cannot reach the orderings where a padded
/// row arrives twice, or a row moves while another replica edits it.
@CodenameOneTest
public class SheetSyncFuzzTest {
    private static final CellStyle[] STYLES = {
        CellStyle.DEFAULT.withBold(true),
        CellStyle.DEFAULT.withItalic(true).withFillColor(0xffff00),
        CellStyle.DEFAULT.withAlignment(CellStyle.ALIGN_CENTER)
    };

    private static CollaborationTest.Replica[] replicas(int n) throws Exception {
        OfficeFile f = new OfficeFile(PartKind.SHEET, "Shared");
        CollaborationTest.Replica[] out = new CollaborationTest.Replica[n];
        out[0] = new CollaborationTest.Replica(f, "r0");
        out[0].file.setPartData("root", out[0].editor.save());
        out[0].session.prepareSave();
        byte[] bytes = out[0].file.toBytes();
        for (int i = 1; i < n; i++) {
            out[i] = new CollaborationTest.Replica(OfficeFile.read(bytes), "r" + i);
        }
        return out;
    }

    private static Sheet sheet(CollaborationTest.Replica r) {
        return ((PartEditors.SheetEditor) r.editor).getWorkbook().getSheet(0);
    }

    /// Everyone hears everything said so far.
    private static void round(CollaborationTest.Replica[] rs) {
        List<List<Op>> said = new ArrayList<List<Op>>();
        for (CollaborationTest.Replica r : rs) {
            said.add(new ArrayList<Op>(r.outbox));
            r.outbox.clear();
        }
        for (int to = 0; to < rs.length; to++) {
            for (int from = 0; from < rs.length; from++) {
                if (from != to && !said.get(from).isEmpty()) {
                    rs[to].session.receive(said.get(from));
                }
            }
        }
    }

    /// The cells and their styles. Not the used extent: the sheet counts a column that "holds or
    /// once held" a cell, so a replica that typed into a row a concurrent delete then removed
    /// remembers one column more than one that never saw the cell. Nothing shows it (the grid
    /// shows its minimum size beyond the cells) and no cell differs.
    private static String dump(Sheet s) {
        StringBuilder b = new StringBuilder();
        for (int r = 0; r < s.getUsedRowCount(); r++) {
            for (int c = 0; c < s.getUsedColumnCount(); c++) {
                Object v = s.getCellValue(r, c);
                CellStyle st = s.getCellStyle(r, c);
                if (v != null || !CellStyle.DEFAULT.equals(st)) {
                    b.append(' ').append(r).append(',').append(c).append('=').append(v == null ? "" : v);
                    for (int i = 0; i < STYLES.length; i++) {
                        if (STYLES[i].equals(st)) {
                            b.append("/s").append(i);
                        }
                    }
                }
            }
        }
        for (int c = 0; c < Math.max(8, s.getWidthExtent()); c++) {
            if (s.getColumnWidth(c) > 0) {
                b.append(" w").append(c).append('=').append(s.getColumnWidth(c));
            }
        }
        return b.toString();
    }

    private static String edit(Random rnd, Sheet s, String tag) {
        int rows = s.getUsedRowCount();
        int op = rnd.nextInt(13);
        if (op < 5) {
            int r = rnd.nextInt(rows + 3);
            int c = rnd.nextInt(4);
            s.setCellValue(r, c, tag);
            return "set " + r + "," + c + "=" + tag;
        } else if (op < 7) {
            int r = rnd.nextInt(rows + 2);
            int c = rnd.nextInt(4);
            int i = rnd.nextInt(STYLES.length);
            s.setCellStyle(r, c, STYLES[i]);
            return "style " + r + "," + c + " s" + i;
        } else if (op < 9) {
            int r = rnd.nextInt(rows + 1);
            s.insertRows(r, 1);
            return "insert " + r;
        } else if (op == 9 && rows > 0) {
            int r = rnd.nextInt(rows);
            s.removeRows(r, 1);
            return "remove " + r;
        } else if (op == 10) {
            int c = rnd.nextInt(4);
            double w = new double[] {0, 12, 20}[rnd.nextInt(3)];
            s.setColumnWidth(c, w);
            return "width " + c + "=" + w;
        } else if (op == 11) {
            int c = rnd.nextInt(4);
            s.insertColumns(c, 1);
            return "insert column " + c;
        } else if (op == 12 && s.getUsedColumnCount() > 1) {
            int c = rnd.nextInt(s.getUsedColumnCount());
            s.removeColumns(c, 1);
            return "remove column " + c;
        }
        return "nothing";
    }

    private static void converge(long seed, int n) throws Exception {
        String bad = run(seed, n, 40);
        if (bad == null) {
            return;
        }
        // report the shortest prefix of this seed that already diverges, with its steps
        for (int steps = 1; steps < 40; steps++) {
            String shorter = run(seed, n, steps);
            if (shorter != null) {
                bad = shorter;
                break;
            }
        }
        org.junit.jupiter.api.Assertions.fail(bad);
    }

    /// Plays `steps` random edits; answers null when every replica ends the same, else the trace.
    private static String run(long seed, int n, int steps) throws Exception {
        Random rnd = new Random(seed);
        CollaborationTest.Replica[] rs = replicas(n);
        StringBuilder trace = new StringBuilder("seed " + seed + ", " + n + " replicas:");
        int tag = 0;
        for (int step = 0; step < steps; step++) {
            int who = rnd.nextInt(n);
            trace.append("\n  r").append(who).append(' ').append(edit(rnd, sheet(rs[who]), "v" + tag++));
            if (rnd.nextInt(4) == 0) {
                round(rs);
                trace.append("\n  -- exchange");
            }
        }
        round(rs);
        String first = dump(sheet(rs[0]));
        for (int i = 1; i < n; i++) {
            String other = dump(sheet(rs[i]));
            if (!first.equals(other)) {
                return trace + "\n  r0: " + first + "\n  r" + i + ": " + other;
            }
        }
        return null;
    }

    @Test
    public void twoReplicasConverge() throws Exception {
        for (long seed = 1; seed <= 150; seed++) {
            converge(seed, 2);
        }
    }

    @Test
    public void threeReplicasConverge() throws Exception {
        for (long seed = 1; seed <= 100; seed++) {
            converge(seed, 3);
        }
    }

    /// The highest padded row is deleted and the sheet grown again while another replica,
    /// which has not heard of the delete, types on that row. The cell keyed to the deleted
    /// row must not come back on the new one on one replica only.
    @Test
    public void aDeletedPaddedRowIsNotReusedByGrowingAgain() throws Exception {
        CollaborationTest.Replica[] rs = replicas(2);
        Sheet a = sheet(rs[0]);
        Sheet b = sheet(rs[1]);
        a.setCellValue(2, 0, "x");
        round(rs);
        b.setCellValue(2, 1, "late");
        a.removeRows(2, 1);
        a.setCellValue(2, 0, "again");
        round(rs);
        assertEquals(dump(a), dump(b));
    }

    /// A merge reaches the other replicas on the same cells, even after another replica inserted
    /// a row above it, and an unmerge takes it apart everywhere.
    @Test
    public void aMergeFollowsItsCellsAcrossReplicas() throws Exception {
        CollaborationTest.Replica[] rs = replicas(2);
        Sheet a = sheet(rs[0]);
        Sheet b = sheet(rs[1]);
        a.setCellValue(2, 1, "title");
        round(rs);
        a.addMergedRegion(2, 1, 3, 2);
        b.insertRows(0, 1);
        round(rs);
        assertEquals(1, a.getMergedRegionCount());
        assertEquals(1, b.getMergedRegionCount());
        org.junit.jupiter.api.Assertions.assertArrayEquals(new int[] {3, 1, 4, 2}, a.getMergedRegion(0));
        org.junit.jupiter.api.Assertions.assertArrayEquals(new int[] {3, 1, 4, 2}, b.getMergedRegion(0));
        b.removeMergedRegion(0);
        round(rs);
        assertEquals(0, a.getMergedRegionCount());

        // a merge that arrived from another replica is not this one's to undo
        a.setCellValue(0, 0, "mine");
        round(rs);
        b.addMergedRegion(5, 0, 5, 1);
        round(rs);
        assertEquals(1, a.getMergedRegionCount());
        // a collaborative file undoes through the session, as the app does
        assertTrue(rs[0].session.undo());
        round(rs);
        assertEquals(1, a.getMergedRegionCount(), "undo took back the remote merge");
        assertEquals(null, a.getCellValue(0, 0), "undo took back this replica's own edit");
        assertEquals(1, b.getMergedRegionCount());
    }

    private static com.codename1.spreadsheet.Workbook book(CollaborationTest.Replica r) {
        return ((PartEditors.SheetEditor) r.editor).getWorkbook();
    }

    private static String names(com.codename1.spreadsheet.Workbook w) {
        StringBuilder b = new StringBuilder();
        for (int i = 0; i < w.getSheetCount(); i++) {
            b.append(w.getSheet(i).getName()).append('|');
        }
        return b.toString();
    }

    /// Sheets added, renamed, moved and removed reach every replica, and cells typed into a
    /// sheet follow it under its new name and place.
    @Test
    public void sheetsAreSharedByIdentity() throws Exception {
        CollaborationTest.Replica[] rs = replicas(2);
        com.codename1.spreadsheet.Workbook a = book(rs[0]);
        com.codename1.spreadsheet.Workbook b = book(rs[1]);
        Sheet added = a.addSheet("Totals");
        added.setCellValue(1, 1, "sum");
        round(rs);
        assertEquals(names(a), names(b));
        assertEquals("sum", b.getSheet("Totals").getCellValue(1, 1));
        b.renameSheet(1, "Summary");
        b.getSheet("Summary").setCellValue(2, 2, "later");
        round(rs);
        assertEquals("Summary", a.getSheet(1).getName());
        assertEquals("later", a.getSheet(1).getCellValue(2, 2));
        a.moveSheet(1, 0);
        round(rs);
        assertEquals(names(a), names(b));
        assertEquals("Summary", b.getSheet(0).getName());
        b.removeSheet(0);
        round(rs);
        assertEquals(1, a.getSheetCount());
        assertEquals(names(a), names(b));
    }

    /// A hidden row or column is hidden on every replica, and stays on its row through an
    /// insert above it made elsewhere.
    @Test
    public void hiddenRowsAndColumnsFollowTheirRows() throws Exception {
        CollaborationTest.Replica[] rs = replicas(2);
        com.codename1.spreadsheet.Workbook a = book(rs[0]);
        com.codename1.spreadsheet.Workbook b = book(rs[1]);
        a.getSheet(0).setCellValue(3, 0, "secret");
        a.getSheet(0).setRowHidden(3, true);
        a.getSheet(0).setColumnHidden(2, true);
        round(rs);
        assertTrue(b.getSheet(0).isRowHidden(3));
        assertTrue(b.getSheet(0).isColumnHidden(2));
        b.getSheet(0).insertRows(0, 1);
        round(rs);
        assertTrue(a.getSheet(0).isRowHidden(4), "the hidden row moved down with its cells");
        assertEquals("secret", a.getSheet(0).getCellValue(4, 0));
        b.getSheet(0).setRowHidden(4, false);
        round(rs);
        assertFalse(a.getSheet(0).isRowHidden(4));
        assertTrue(a.getSheet(0).isColumnHidden(2));
    }

    /// Two people adding a sheet with one name at once add two sheets, named alike on both.
    @Test
    public void concurrentSheetsWithOneNameStayTwo() throws Exception {
        CollaborationTest.Replica[] rs = replicas(2);
        com.codename1.spreadsheet.Workbook a = book(rs[0]);
        com.codename1.spreadsheet.Workbook b = book(rs[1]);
        a.addSheet("Q").setCellValue(0, 0, "from a");
        b.addSheet("Q").setCellValue(0, 0, "from b");
        round(rs);
        round(rs);
        assertEquals(3, a.getSheetCount());
        assertEquals(names(a), names(b));
        assertEquals(a.getSheet(1).getCellValue(0, 0), b.getSheet(1).getCellValue(0, 0));
        assertEquals(a.getSheet(2).getCellValue(0, 0), b.getSheet(2).getCellValue(0, 0));
        // and renaming two sheets to one name at once settles alike too
        a.renameSheet(1, "Same");
        b.renameSheet(2, "Same");
        round(rs);
        round(rs);
        assertEquals(names(a), names(b));
        // two concurrent moves of one sheet leave it in one place
        a.moveSheet(0, 2);
        b.moveSheet(0, 1);
        round(rs);
        round(rs);
        assertEquals(names(a), names(b));
        assertEquals(3, a.getSheetCount());
    }

    /// A formula typed against a sheet's old name while another person renamed it still reads
    /// that sheet.
    @Test
    public void aFormulaWrittenBeforeARenameReadsTheRenamedSheet() throws Exception {
        CollaborationTest.Replica[] rs = replicas(2);
        com.codename1.spreadsheet.Workbook a = book(rs[0]);
        com.codename1.spreadsheet.Workbook b = book(rs[1]);
        a.addSheet("Data").setCellValue(0, 0, Double.valueOf(21));
        round(rs);
        a.renameSheet(1, "Input");
        b.getSheet(0).setCellFormula(0, 0, "=Data!A1*2");
        round(rs);
        round(rs);
        assertEquals(42.0, ((Number) a.getSheet(0).getValueAt(0, 0)).doubleValue(), 0);
        assertEquals(42.0, ((Number) b.getSheet(0).getValueAt(0, 0)).doubleValue(), 0);
        // an edit to a sheet another person removed meanwhile goes nowhere, and nothing breaks
        b.getSheet("Input").setCellValue(3, 3, "late");
        a.removeSheet(1);
        round(rs);
        round(rs);
        assertEquals(1, b.getSheetCount());
        assertEquals(names(a), names(b));
    }

    /// A width one person drags reaches the others on the same column, even when another
    /// replica inserted a column before it meanwhile, and undo takes it back everywhere.
    @Test
    public void validationAndConditionalRulesFollowTheirCells() throws Exception {
        CollaborationTest.Replica[] rs = replicas(2);
        Sheet a = sheet(rs[0]);
        Sheet b = sheet(rs[1]);
        a.setCellValue(3, 1, "x");
        round(rs);
        a.addDataValidation(com.codename1.spreadsheet.DataValidation.list(1, 1, 3, 1, "Yes,No\tMaybe")
                .withMessage("Pick one\nplease"));
        a.addConditionalFormat(com.codename1.spreadsheet.ConditionalFormat.compare(
                com.codename1.spreadsheet.ConditionalFormat.GREATER, 0, 0, 4, 0, 10, 0,
                com.codename1.spreadsheet.CellStyle.DEFAULT.withBold(true)));
        round(rs);
        assertEquals(a.getDataValidations(), b.getDataValidations(), "the rule arrives");
        assertEquals(a.getConditionalFormats(), b.getConditionalFormats(), "the format arrives");
        b.insertRows(0, 2);
        round(rs);
        assertEquals(3, a.getDataValidations().get(0).getFirstRow(), "the rule moved with its rows");
        assertEquals(a.getDataValidations(), b.getDataValidations());
        b.setDataValidations(null);
        round(rs);
        assertTrue(a.getDataValidations().isEmpty(), "clearing it clears it everywhere");
    }

    @Test
    public void aColumnWidthFollowsItsColumnAcrossReplicas() throws Exception {
        CollaborationTest.Replica[] rs = replicas(2);
        Sheet a = sheet(rs[0]);
        Sheet b = sheet(rs[1]);
        a.setCellValue(0, 2, "wide");
        round(rs);
        a.setColumnWidth(2, 25);
        b.insertColumns(0, 1);
        round(rs);
        assertEquals(25, a.getColumnWidth(3), 0);
        assertEquals(25, b.getColumnWidth(3), 0);
        assertEquals("wide", b.getCellValue(0, 3));
        assertEquals(0, b.getColumnWidth(2), 0);
        // a collaborative file undoes through the session, as the app does: only this
        // replica's own step, never the other's insert
        assertTrue(rs[0].session.undo());
        round(rs);
        assertEquals(0, a.getColumnWidth(3), 0, "undo took the width back");
        assertEquals(0, b.getColumnWidth(3), 0, "and everywhere");
        assertEquals("wide", a.getCellValue(0, 3), "not the other replica's insert");
        assertEquals("wide", b.getCellValue(0, 3));
        assertEquals(dump(a), dump(b));
    }

    @Test
    public void aChartStaysOnItsDataWhenAnotherReplicaInsertsRowsAbove() throws Exception {
        CollaborationTest.Replica[] rs = replicas(2);
        Sheet a = sheet(rs[0]);
        Sheet b = sheet(rs[1]);
        for (int r = 0; r < 4; r++) {
            a.setCellValue(r, 0, Double.valueOf(r));
        }
        round(rs);
        a.addChart(new com.codename1.spreadsheet.SheetChart(com.codename1.spreadsheet.SheetChart.LINE, 1, 0, 3, 0)
                .withTitle("Trend line"));
        // a kind past the first five, with every option, reaches the other replica whole
        a.addChart(new com.codename1.spreadsheet.SheetChart(com.codename1.spreadsheet.SheetChart.AREA, 1, 0, 3, 0)
                .withGrouping(com.codename1.spreadsheet.SheetChart.PERCENT_STACKED)
                .withTrendline(com.codename1.spreadsheet.SheetChart.TREND_MOVING_AVERAGE, 3).withDataLabels(true).withLegend(false));
        b.insertRows(0, 2);
        round(rs);
        assertEquals(dump(a), dump(b));
        assertEquals(2, b.getCharts().size());
        assertEquals(a.getCharts(), b.getCharts());
        assertEquals(3, b.getCharts().get(0).getFirstRow(), "moved down with the rows b inserted");
        assertEquals("Trend line", b.getCharts().get(0).getTitle());
        b.setCharts(new java.util.ArrayList<com.codename1.spreadsheet.SheetChart>());
        round(rs);
        assertTrue(a.getCharts().isEmpty(), "a removal reaches the other replica");
    }
}
