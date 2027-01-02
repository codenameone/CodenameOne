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

import com.codename1.junit.UITestBase;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/// Edits of a sheet and their undo: what an edit takes with it comes back, and what is not
/// touched stays.
class SheetEditDetailsTest extends UITestBase {
    private static final int LAST_ROW = 1048575;
    private static final int LAST_COLUMN = 16383;
    private Workbook book;
    private Sheet s;

    @BeforeEach
    void open() {
        book = new Workbook();
        s = book.addSheet("S");
    }

    private Object at(String address) {
        return s.getCellValue(address);
    }

    private static Double n(double d) {
        return Double.valueOf(d);
    }

    private static CellStyle bold() {
        return CellStyle.DEFAULT.withBold(true);
    }

    // ------------------------------------------------------------------ calculation

    @Test
    void aFormulaThatFillsMoreCellsIsReadByWhatReadsThem() {
        s.setCellValue("C1", n(2));
        s.setCellFormula("A1", "SEQUENCE(C1)");
        s.setCellFormula("D1", "SUM(A2:A9)");
        assertEquals(n(2), at("D1"));
        s.setCellValue("C1", n(4));
        // the cells past the first two are read before the formula that fills them
        assertEquals(n(9), at("D1"));
        s.setCellValue("C1", n(1));
        assertNull(at("A3"));
        assertEquals(n(0), at("D1"));
    }

    @Test
    void aMemberOfASpillIsStaleWithItsFormula() {
        s.setCellValue("C1", n(1));
        s.setCellFormula("A1", "SEQUENCE(3)*C1");
        assertEquals(n(3), at("A3"));
        s.setCellValue("C1", n(10));
        assertEquals(n(30), at("A3"));
    }

    @Test
    void whoeverIsToldOfAnEditReadsTheNewResults() {
        s.setCellValue("A1", n(1));
        s.setCellFormula("B1", "A1*2");
        assertEquals(n(2), at("B1"));
        final List<Object> seen = new ArrayList<Object>();
        book.addWorkbookListener(new WorkbookListener() {
            @Override
            public void cellEdited(Sheet sheet, int row, int column) {
                seen.add(s.getCellValue("B1"));
            }

            @Override
            public void structureChanged(Sheet sheet, boolean rows, int at, int delta) {
                // not looked at here
            }
        });
        s.setCellValue("A1", n(5));
        assertEquals(n(10), seen.get(0));
    }

    @Test
    void aSheetIsNotLostToAWrongPlace() {
        book.addSheet("T");
        assertThrows(IndexOutOfBoundsException.class, () -> book.moveSheet(0, 5));
        assertEquals(2, book.getSheetCount());
    }

    @Test
    void anXlsIsKnownByItsNameAlone() {
        assertEquals(Workbook.Format.XLS, Workbook.Format.detect("book.xls", null));
    }

    // ------------------------------------------------------------------ undo

    @Test
    void aSheetGivenAnothersNameHasItsOwnUndo() {
        Sheet t = book.addSheet("T");
        WorkbookHistory h = book.getHistory();
        h.beginGroup();
        s.setCellValue(0, 0, "s");
        book.renameSheet(0, "U");
        book.renameSheet(1, "S");
        t.setCellValue(0, 0, "t");
        h.endGroup();
        h.undo();
        assertNull(s.getCellValue(0, 0));
        assertNull(t.getCellValue(0, 0));
    }

    @Test
    void undoOfAnEditUnderASpillNotCalculatedYet() {
        WorkbookHistory h = book.getHistory();
        s.setCellFormula("A1", "SEQUENCE(3)");
        s.setCellValue("A2", "x");
        h.undo();
        assertEquals(Arrays.asList(n(1), n(2), n(3)), Arrays.asList(at("A1"), at("A2"), at("A3")));
        s.setCellFormula("A1", "SEQUENCE(1)");
        assertNull(at("A2"), "the cell was never a value of its own");
    }

    @Test
    void theRunsOfARichTextComeBack() throws Exception {
        Workbook read = SpreadsheetFileDetailsTest.xlsx("<row r=\"1\"><c r=\"A1\" t=\"inlineStr\"><is><r><rPr><b/></rPr>"
                + "<t>Bold</t></r><r><t> tail</t></r></is></c></row>", null);
        WorkbookHistory h = read.getHistory();
        read.getSheet(0).setCellValue(0, 0, "other");
        h.undo();
        assertEquals("Bold tail", read.getSheet(0).getCellValue(0, 0));
        String strings = SpreadsheetFileDetailsTest.saved(read, "xl/sharedStrings.xml");
        assertTrue(strings.indexOf("<t>Bold</t>") >= 0, strings);
    }

    @Test
    void aFormulaThatCannotBeReadComesBackWithItsValue() throws Exception {
        Workbook read = SpreadsheetFileDetailsTest.xlsx("<row r=\"1\"><c r=\"A1\"><f>A2 ~~ B2</f><v>7</v></c></row>", null);
        Sheet r = read.getSheet(0);
        Object before = r.getCellValue(0, 0);
        String formula = r.getCellFormula(0, 0);
        WorkbookHistory h = read.getHistory();
        r.setCellValue(0, 0, "x");
        h.undo();
        assertEquals(before, r.getCellValue(0, 0));
        assertEquals(formula, r.getCellFormula(0, 0));
        r.setCellStyle(0, 0, bold());
        h.undo();
        assertEquals(before, r.getCellValue(0, 0));
        assertEquals(formula, r.getCellFormula(0, 0));
    }

    @Test
    void aRowAddedIsOneStep() {
        WorkbookHistory h = book.getHistory();
        s.addRow("a", n(1));
        s.addRow("b", n(2));
        h.undo();
        assertEquals(1, s.getRowCount());
        assertEquals("a", at("A1"));
        h.redo();
        assertEquals(2, s.getRowCount());
        assertEquals("b", at("A2"));
        h.undo();
        h.undo();
        assertEquals(0, s.getRowCount());
    }

    @Test
    void whatAnInsertionPushesOffTheSheetComesBack() {
        s.setCellValue(0, 0, "x");
        s.setRowHeight(LAST_ROW, 33);
        s.setColumnWidth(LAST_COLUMN, 21);
        s.setRowHidden(LAST_ROW - 1, true);
        s.setRowStyle(LAST_ROW, bold());
        s.setColumnStyle(LAST_COLUMN, bold());
        WorkbookHistory h = book.getHistory();
        s.insertRows(0, 2);
        s.insertColumns(0, 1);
        assertFalse(s.isRowHidden(LAST_ROW - 1));
        h.undo();
        h.undo();
        assertEquals(33, s.getRowHeight(LAST_ROW), 0.01);
        assertEquals(21, s.getColumnWidth(LAST_COLUMN), 0.01);
        assertTrue(s.isRowHidden(LAST_ROW - 1));
        assertFalse(s.isRowHidden(LAST_ROW));
        assertTrue(s.getCellStyle(LAST_ROW, 0).isBold());
        assertTrue(s.getCellStyle(0, LAST_COLUMN).isBold());
    }

    @Test
    void theProtectionsOwnTermsComeBack() throws Exception {
        Workbook read = SpreadsheetFileDetailsTest.xlsx("</sheetData><sheetProtection password=\"CC1A\" sheet=\"1\" "
                + "sort=\"0\"/><sheetData>", null);
        WorkbookHistory h = read.getHistory();
        read.getSheet(0).setProtected(false);
        h.undo();
        assertTrue(read.getSheet(0).isProtected());
        String xml = SpreadsheetFileDetailsTest.saved(read, "xl/worksheets/sheet1.xml");
        assertTrue(xml.indexOf("password=\"CC1A\"") >= 0, xml);
    }

    // ------------------------------------------------------------------ cells

    @Test
    void aFormatIsALookListenersHearOf() {
        s.setCellValue("A1", n(1));
        final int[] told = new int[1];
        book.addWorkbookListener(new WorkbookListener() {
            @Override
            public void cellEdited(Sheet sheet, int row, int column) {
                told[0]++;
            }

            @Override
            public void structureChanged(Sheet sheet, boolean rows, int at, int delta) {
                // not looked at here
            }
        });
        s.setCellFormat(0, 0, "0.00");
        assertEquals(1, told[0]);
    }

    @Test
    void aPlainCellInAStyledColumn() {
        s.setColumnStyle(0, bold());
        s.setCellStyle(0, 0, CellStyle.DEFAULT);
        assertFalse(s.getCellStyle(0, 0).isBold());
        assertTrue(s.getCellStyle(1, 0).isBold());
    }

    @Test
    void typingIntoATextColumnKeepsText() throws Exception {
        Workbook read = SpreadsheetFileDetailsTest.xlsx("</sheetData></worksheet><!--", "<styleSheet xmlns=\""
                + SpreadsheetFileDetailsTest.MAIN + "\"><cellXfs count=\"2\"><xf numFmtId=\"0\"/><xf numFmtId=\"49\"/></cellXfs></styleSheet>",
                "<cols><col min=\"1\" max=\"1\" width=\"9\" style=\"1\"/></cols>");
        read.getSheet(0).setCellInput(0, 0, "00123");
        assertEquals("00123", read.getSheet(0).getCellValue(0, 0));
    }

    @Test
    void aDateIsCopiedAsItsNumber() {
        double day = 45000.123456789;
        s.setCellValue("A1", n(day));
        s.setCellFormat(0, 0, "yyyy-mm-dd hh:mm");
        s.setCellValue("A2", n(day - 1));
        s.setCellFormat(1, 0, "yyyy-mm-dd hh:mm");
        s.copyCell(0, 0, 4, 1);
        s.sortRows(0, 1, 0, true);
        s.setCellFormat(4, 1, "General");
        s.setCellFormat(1, 0, "General");
        assertEquals(n(day), at("B5"));
        assertEquals(n(day), at("A2"));
    }

    @Test
    void aRuleComparesADateByItsNumber() {
        s.setCellValue("A1", n(45000));
        s.setCellFormat(0, 0, "yyyy-mm-dd");
        s.addConditionalFormat(ConditionalFormat.compare(ConditionalFormat.GREATER, 0, 0, 0, 0, 44000, 0, bold()));
        assertTrue(s.getEffectiveCellStyle(0, 0).isBold());
    }

    @Test
    void sortingAWideSparseSheetIsQuick() {
        for (int r = 0; r < 20000; r++) {
            s.setCellValue(r, 0, n(20000 - r));
        }
        s.setCellValue(0, LAST_COLUMN, "far");
        long t = System.currentTimeMillis();
        s.sortRows(0, 19999, 0, true);
        assertTrue(System.currentTimeMillis() - t < 20000);
        assertEquals(n(1), at("A1"));
        assertEquals("far", s.getCellValue(19999, LAST_COLUMN));
        assertNull(s.getCellValue(0, LAST_COLUMN));
    }

    @Test
    void typingBesideAFormulaThatFillsCellsDoesNotCalculateIt() {
        for (int i = 0; i < 3000; i++) {
            s.setCellValue(i, 0, n(i));
        }
        final int[] calls = new int[1];
        book.setCustomFunctions(new CustomFunctions() {
            @Override
            public boolean has(String name) {
                return "ALL".equals(name);
            }

            @Override
            public Object call(String name, Object[] args) {
                calls[0]++;
                return args[0];
            }
        });
        s.setCellFormula("C1", "ALL(A1:A3000)");
        book.getHistory();
        assertEquals(n(0), at("C1"));
        calls[0] = 0;
        for (int i = 0; i < 50; i++) {
            s.setCellValue(i, 0, n(-i));
        }
        assertTrue(calls[0] <= 1, "calculated " + calls[0] + " times");
        assertEquals(n(-7), at("C8"));
    }

    @Test
    void errorsOfSpillsAndArraysGoThroughFunctions() {
        s.setCellValue("C2", "in the way");
        s.setCellFormula("C1", "SEQUENCE(3)");
        s.setCellFormula("E1", "SUM(C1,1)");
        assertEquals(CellError.SPILL, at("E1"));
        s.setCellFormula("F1", "BYROW(A5:B6,LAMBDA(r,r))");
        s.setCellFormula("G1", "SUM(F1,1)");
        assertEquals(CellError.CALC, at("G1"));
    }

    @Test
    void undoOfTypingIntoAStyledRowLeavesNoCell() {
        WorkbookHistory h = book.getHistory();
        s.setRowStyle(3, bold());
        s.setCellValue(3, 3, "typed");
        h.undo();
        h.undo();
        assertFalse(s.getCellStyle(3, 3).isBold());
        h.redo();
        h.redo();
        assertEquals("typed", s.getCellValue(3, 3));
        assertTrue(s.getCellStyle(3, 3).isBold());
    }

    @Test
    void theCellsASpillMadeGoWithIt() {
        WorkbookHistory h = book.getHistory();
        s.setRowStyle(2, bold());
        s.setCellFormula(0, 3, "SEQUENCE(4)");
        assertEquals(n(3), s.getCellValue(2, 3));
        h.undo();
        h.undo();
        assertFalse(s.getCellStyle(2, 3).isBold());
        h.redo();
        h.redo();
        assertEquals(n(3), s.getCellValue(2, 3));
        assertTrue(s.getCellStyle(2, 3).isBold());
        s.setCellFormula(0, 4, "SEQUENCE(4)");
        s.setRowStyle(3, bold());
        assertFalse(s.getCellStyle(3, 4).isBold());
        s.setCellValue(2, 3, "typed");
        assertEquals("typed", s.getCellValue(2, 3));
        assertEquals(CellError.SPILL, s.getCellValue(0, 3));
    }

    @Test
    void aMergeCutDownToOneCellEnds() {
        WorkbookHistory h = book.getHistory();
        s.addMergedRegion(5, 0, 6, 0);
        s.addMergedRegion(8, 1, 8, 2);
        s.removeRows(6, 1);
        s.removeColumns(2, 1);
        assertEquals(0, s.getMergedRegionCount());
        h.undo();
        h.undo();
        assertEquals(2, s.getMergedRegionCount());
        s.addMergedRegion(0, 0, 0, 0);
        assertEquals(2, s.getMergedRegionCount());
    }

    @Test
    void sortingOverASpillIsUndoneWhole() {
        WorkbookHistory h = book.getHistory();
        s.setCellValue(1, 0, "b");
        s.setCellValue(2, 0, "a");
        s.setRowStyle(1, bold());
        s.setCellFormula(0, 5, "SEQUENCE(2)");
        assertEquals(n(2), s.getCellValue(1, 5));
        s.sortRows(1, 2, 0, true);
        for (int i = 0; i < 3; i++) {
            h.undo();
        }
        assertFalse(s.getCellStyle(1, 5).isBold());
    }

    @Test
    void theOutlineLevelOfARemovedRowComesBack() {
        s.setCellValue(12, 0, "x");
        s.setRowOutlineLevel(10, 2);
        WorkbookHistory h = book.getHistory();
        s.removeRows(10, 1);
        h.undo();
        assertEquals(2, s.getRowOutlineLevel(10));
    }

    @Test
    void anArrayFormulaReadFromAFileComesBackWhole() throws Exception {
        s.setCellValue(2, 0, n(20));
        s.setCellFormula(4, 5, "SEQUENCE(2,2)*A3");
        assertEquals(n(80), s.getCellValue(5, 6));
        for (int how = 0; how < 3; how++) {
            Workbook read = SpreadsheetFileDetailsTest.again(book, Workbook.Format.XLSX);
            Sheet r = read.getSheet(0);
            WorkbookHistory h = read.getHistory();
            if (how == 0) {
                r.removeRows(3, 3);
            } else if (how == 1) {
                r.removeColumns(5, 1);
            } else {
                r.setCellValue(5, 5, "over it");
            }
            h.undo();
            r.setCellValue(2, 0, n(10));
            assertEquals(Arrays.asList(n(10), n(20), n(30), n(40)), Arrays.asList(r.getCellValue(4, 5),
                    r.getCellValue(4, 6), r.getCellValue(5, 5), r.getCellValue(5, 6)), "edit " + how);
        }
    }

    @Test
    void whatOnlyTheFileSaysOfACellMovesWithIt() throws Exception {
        String side = "<border><left style=\"thin\"><color rgb=\"";
        Workbook read = SpreadsheetFileDetailsTest.xlsx("<row r=\"1\"><c r=\"A1\" s=\"1\" t=\"inlineStr\"><is><r><rPr><b/>"
                + "</rPr><t>b</t></r><r><t>b</t></r></is></c></row><row r=\"2\"><c r=\"A2\" s=\"2\" t=\"str\"><v>a</v></c></row>",
                "<styleSheet xmlns=\"" + SpreadsheetFileDetailsTest.MAIN + "\"><borders count=\"3\"><border/>" + side
                + "FFFF0000\"/></left></border>" + side + "FF0000FF\"/></left></border></borders><cellXfs count=\"3\"><xf/>"
                + "<xf borderId=\"1\" applyBorder=\"1\"/><xf borderId=\"2\" applyBorder=\"1\"/></cellXfs></styleSheet>");
        Sheet r = read.getSheet(0);
        CellStyle red = r.getCellStyle(0, 0);
        CellStyle blue = r.getCellStyle(1, 0);
        WorkbookHistory h = read.getHistory();
        r.sortRows(0, 1, 0, true);
        assertEquals("bb", r.getCellValue(1, 0));
        assertSame(red, r.getCellStyle(1, 0));
        assertSame(blue, r.getCellStyle(0, 0));
        assertTrue(SpreadsheetFileDetailsTest.saved(read, "xl/sharedStrings.xml").indexOf("<t>b</t>") >= 0);
        h.undo();
        assertSame(red, r.getCellStyle(0, 0));
        r.copyCell(1, 0, 0, 0);
        assertSame(blue, r.getCellStyle(0, 0));
        h.undo();
        assertSame(red, r.getCellStyle(0, 0));
    }

    @Test
    void sortingMovesAFormulaThatCannotBeRead() throws Exception {
        Workbook read = SpreadsheetFileDetailsTest.xlsx("<row r=\"1\"><c r=\"A1\"><v>2</v></c><c r=\"B1\"><f>A2 ~~ B2</f><v>7</v></c></row>"
                + "<row r=\"2\"><c r=\"A2\"><v>1</v></c></row>", null);
        Sheet r = read.getSheet(0);
        r.sortRows(0, 1, 0, true);
        assertEquals("=A2 ~~ B2", r.getCellFormula(1, 1));
        r.copyCell(1, 1, 4, 4);
        assertEquals("=A2 ~~ B2", r.getCellFormula(4, 4));
        assertEquals(n(7), r.getCellValue(4, 4));
    }

    // ------------------------------------------------------------------ charts and pictures

    @Test
    void onlyAMovingAverageHasAPeriod() {
        SheetChart c = new SheetChart(SheetChart.COLUMN, 0, 0, 3, 1);
        assertEquals(SheetChart.TREND_LINEAR, c.withTrendline(SheetChart.TREND_LINEAR, 0).getTrendline());
        assertThrows(IllegalArgumentException.class, () -> c.withTrendline(SheetChart.TREND_MOVING_AVERAGE, 1));
    }

    @Test
    void aChartPushedPastTheEdgeKeepsWhatIsLeftOfItsData() {
        s.addChart(new SheetChart(SheetChart.COLUMN, LAST_ROW - 4, 0, LAST_ROW, 1).withPlace(LAST_ROW - 1, 3, 2, 2));
        s.setSparklines(Arrays.asList(new SheetSparkline(SheetSparkline.LINE, 0, 5, LAST_ROW - 4, 0, LAST_ROW, 0)));
        s.insertRows(1, 2);
        assertEquals(LAST_ROW, s.getCharts().get(0).getLastRow());
        assertEquals(LAST_ROW - 2, s.getCharts().get(0).getFirstRow());
        assertTrue(s.getCharts().get(0).getRow() <= LAST_ROW);
        assertEquals(LAST_ROW, s.getSparklines().get(0).getLastRow());
        s.insertRows(1, 9);
        assertTrue(s.getCharts().isEmpty());
        assertTrue(s.getSparklines().isEmpty());
    }

    @Test
    void aSparklineOverAWholeSheetIsCountedAsALong() {
        // more cells than an int counts, and a multiple of what one wraps at
        assertEquals(10000, new SheetSparkline(SheetSparkline.LINE, 0, 0, 0, 0, LAST_ROW, 4095).values(s).length);
    }

    // ------------------------------------------------------------------ tables

    private SheetTable people() {
        SheetTable t = new SheetTable("People", s, 0, 0);
        t.addColumn(new SheetTable.Column("Name", SheetTable.TEXT));
        t.addColumn(new SheetTable.Column("Age", SheetTable.NUMBER).range(n(0), n(150)));
        t.save(book);
        t.append(row("Name", "Ann", "Age", n(30)));
        t.append(row("Name", "Bob", "Age", n(40)));
        return t;
    }

    private static Map<String, Object> row(Object... pairs) {
        Map<String, Object> m = new LinkedHashMap<String, Object>();
        for (int i = 0; i < pairs.length; i += 2) {
            m.put((String) pairs[i], pairs[i + 1]);
        }
        return m;
    }

    @Test
    void aTableFollowsRowsAndColumnsPutInFrontOfIt() {
        SheetTable t = people();
        s.insertRows(0, 2);
        s.insertColumns(0, 1);
        assertEquals(2, t.getHeaderRow());
        assertEquals(1, t.getFirstColumn());
        assertEquals("Bob", t.getRow(1).get("Name"));
        t.append(row("Name", "Cy", "Age", n(50)));
        assertEquals("Cy", s.getCellValue(5, 1));
    }

    @Test
    void aTableFollowsAColumnPutIntoItAndOneTakenOut() {
        SheetTable t = people();
        s.insertColumns(1, 1);
        assertEquals(3, t.getColumns().size());
        assertEquals(n(40), t.getRow(1).get("Age"));
        s.removeColumns(0, 1);
        assertNull(t.getColumn("Name"));
        assertEquals(n(40), t.getRow(1).get("Age"));
        assertEquals(SheetTable.NUMBER, t.getColumn("Age").getType());
    }

    @Test
    void aTableThatLostItsHeaderRowIsSavedWithoutOne() {
        for (int title = 0; title < 2; title++) {
            book = new Workbook();
            s = book.addSheet("S");
            if (title > 0) {
                s.setCellValue(0, 0, "Report title");
            }
            SheetTable t = new SheetTable("People", s, title, 0);
            t.addColumn(new SheetTable.Column("Name", SheetTable.TEXT));
            t.save(book);
            t.append(row("Name", "Ann"));
            t.append(row("Name", "Bob"));
            s.removeRows(title, 1);
            t.save(book);
            TableDefinition d = s.getTable("People");
            assertFalse(d.hasHeaderRow());
            assertEquals(title, d.getFirstRow());
            SheetTable again = SheetTable.load(book).get(0);
            assertEquals(2, again.getRowCount());
            assertEquals("Ann", again.getRow(0).get("Name"));
        }
    }

    @Test
    void theRuleOfAnEarlierTypeGoesWithIt() {
        people();
        assertEquals(1, s.getDataValidations().size());
        SheetTable again = new SheetTable("People", s, 0, 0);
        again.addColumn(new SheetTable.Column("Name", SheetTable.TEXT));
        again.addColumn(new SheetTable.Column("Age", SheetTable.TEXT));
        again.save(book);
        assertTrue(s.getDataValidations().isEmpty());
    }

    @Test
    void aTypeIsInferredWithoutComparingEveryPairOfValues() {
        List<Object> values = new ArrayList<Object>();
        for (int i = 0; i < 200000; i++) {
            values.add("value " + i);
        }
        long t = System.currentTimeMillis();
        assertEquals(SheetTable.TEXT, SheetTable.inferType(values));
        assertTrue(System.currentTimeMillis() - t < 20000);
    }

    @Test
    void noNumberAndNoDayOfTheCalendarAreRefused() {
        SheetTable t = new SheetTable("T", s, 0, 0);
        t.addColumn(new SheetTable.Column("N", SheetTable.NUMBER));
        t.addColumn(new SheetTable.Column("D", SheetTable.DATE));
        assertEquals(1, t.validate(row("N", n(Double.NaN))).size());
        assertEquals(1, t.validate(row("N", n(Double.POSITIVE_INFINITY))).size());
        assertEquals(1, t.validate(row("D", "2027-02-29")).size());
        assertEquals(1, t.validate(row("D", "2027-04-31")).size());
        assertEquals(0, t.validate(row("D", "2028-02-29", "N", n(1))).size());
    }

    @Test
    void aTablePushedOverTheEdgeStaysOnTheSheet() {
        s.setTables(Arrays.asList(new TableDefinition("E", LAST_ROW - 1, 0, LAST_ROW, 1)));
        s.insertRows(5, 1);
        assertEquals(1, s.getTables().size());
        TableDefinition t = s.getTables().get(0);
        assertEquals("E", t.getName());
        assertEquals(LAST_ROW, t.getFirstRow());
        assertEquals(LAST_ROW, t.getLastRow());
    }

    @Test
    void aTotalThatNamesCellsFollowsThem() {
        TableDefinition t = new TableDefinition("E", 0, 0, 3, 0);
        TableDefinition.Column c = t.column(0);
        c.totalFunction = "custom";
        c.totalFormula = "SUM(Other!B2:B4)";
        c.formula = "D1*2";
        s.setTables(Arrays.asList(t));
        Sheet other = book.addSheet("Other");
        other.insertRows(0, 1);
        s.insertColumns(2, 1);
        TableDefinition.Column now = s.getTables().get(0).column(0);
        assertEquals("SUM(Other!B3:B5)", now.totalFormula);
        assertEquals("E1*2", now.formula);
    }

    @Test
    void rulesPushedOverTheEdgeEndAtIt() {
        s.addConditionalFormat(ConditionalFormat.compare(ConditionalFormat.GREATER, 0, 0, LAST_ROW, 0, 1, 0, bold()));
        s.setDataValidations(Arrays.asList(DataValidation.list(0, 0, LAST_ROW, 0, "a,b"),
                DataValidation.list(LAST_ROW, 2, LAST_ROW, 2, "c")));
        s.insertRows(0, 1);
        ConditionalFormat f = s.getConditionalFormats().get(0);
        assertEquals(1, f.getFirstRow());
        assertEquals(LAST_ROW, f.getLastRow());
        assertEquals(1, s.getDataValidations().size());
        assertEquals(LAST_ROW, s.getDataValidations().get(0).getLastRow());
        s.setDataValidations(Arrays.asList(DataValidation.list(0, 0, 0, LAST_COLUMN, "a,b")));
        s.insertColumns(0, 2);
        assertEquals(LAST_COLUMN, s.getDataValidations().get(0).getLastColumn());
    }

    @Test
    void aSparklineIsOnTheSheet() {
        assertThrows(IllegalArgumentException.class, () -> new SheetSparkline(SheetSparkline.LINE, LAST_ROW + 1, 0, 0, 0, 1, 1));
        assertThrows(IllegalArgumentException.class, () -> new SheetSparkline(SheetSparkline.LINE, 0, LAST_COLUMN + 1, 0, 0, 1, 1));
        assertThrows(IllegalArgumentException.class, () -> new SheetSparkline(SheetSparkline.LINE, 0, 0, 0, 0, LAST_ROW + 1, 1));
        new SheetSparkline(SheetSparkline.LINE, LAST_ROW, LAST_COLUMN, 0, 0, LAST_ROW, LAST_COLUMN);
    }

    @Test
    void undoOfAnInsertionGivesTheSizeBack() {
        s.setMinimumSize(10, 1);
        WorkbookHistory h = book.getHistory();
        s.insertRows(0, 1);
        for (int i = 0; i < 3; i++) {
            assertEquals(11, s.getRowCount());
            h.undo();
            assertEquals(10, s.getRowCount());
            h.redo();
        }
        s.setCellValue(3, 0, "x");
        s.removeRows(2, 2);
        h.undo();
        assertEquals(11, s.getRowCount());
    }

    @Test
    void theFormulasOfATableFollowARenamedSheet() {
        Sheet data = book.addSheet("Data");
        TableDefinition t = new TableDefinition("T", 0, 0, 3, 0);
        t.column(0).formula = "Data!$A$1*2";
        t.column(0).totalFormula = "SUM(Data!A1:A3)+Other!A1";
        s.setTables(Arrays.asList(t));
        WorkbookHistory h = book.getHistory();
        book.renameSheet(1, "My data");
        assertEquals("'My data'!$A$1*2", s.getTables().get(0).column(0).formula);
        assertEquals("SUM('My data'!A1:A3)+Other!A1", s.getTables().get(0).column(0).totalFormula);
        h.undo();
        assertEquals("Data!$A$1*2", s.getTables().get(0).column(0).formula);
        assertEquals("Data", data.getName());
    }

    @Test
    void protectionComesBackWithItsPassword() {
        WorkbookHistory h = book.getHistory();
        s.setProtected(true);
        final String[] password = {"password", "ABCD"};
        s.protectionAttributes = password;
        s.setProtected(false);
        final List<Object> seen = new ArrayList<Object>();
        book.addLayoutListener(new SheetLayoutListener() {
            public void columnWidthChanged(Sheet sheet, int column) {
                seen.add(null);
            }

            public void mergesChanged(Sheet sheet) {
                seen.add(null);
            }

            public void visibilityChanged(Sheet sheet) {
                seen.add(null);
            }

            public void sheetsChanged(Workbook workbook) {
                seen.add(s.isProtected() ? s.protectionAttributes : null);
            }
        });
        h.undo();
        assertTrue(s.isProtected());
        assertEquals(1, seen.size());
        assertSame(password, seen.get(0));
    }

    @Test
    void aMergeOfOneCellIsNoEdit() {
        WorkbookHistory h = book.getHistory();
        int before = h.getEditState();
        s.addMergedRegion(0, 0, 0, 0);
        assertFalse(h.canUndo());
        assertEquals(before, h.getEditState());
    }

    @Test
    void aColumnPutInKeepsWhatItWasSetTo() {
        SheetTable t = new SheetTable("T", s, 0, 0);
        t.addColumn(new SheetTable.Column("A", SheetTable.TEXT));
        t.addColumn(new SheetTable.Column("B", SheetTable.TEXT));
        t.save(book);
        t.append(row("A", "x", "B", "y"));
        s.insertColumns(1, 1);
        String name = t.getColumns().get(1).getName();
        SheetTable.Column put = t.getColumn(name);
        s.insertRows(1, 1);
        assertEquals(3, t.getColumns().size());
        assertSame(put, t.getColumn(name));
    }

    @Test
    void aColumnNotSavedYetStaysThroughEveryEdit() {
        SheetTable t = new SheetTable("T", s, 0, 0);
        t.addColumn(new SheetTable.Column("A", SheetTable.TEXT));
        t.save(book);
        t.append(row("A", "x"));
        t.addColumn(new SheetTable.Column("New", SheetTable.NUMBER));
        for (int i = 0; i < 3; i++) {
            s.insertRows(0, 1);
            assertNotNull(t.getColumn("New"), "edit " + i);
        }
    }

    @Test
    void theDayBeforeMarch1900ComesBack() {
        s.setCellValue(0, 0, n(60));
        s.setCellFormat(0, 0, "yyyy-mm-dd");
        WorkbookHistory h = book.getHistory();
        s.setCellValue(0, 0, "x");
        h.undo();
        assertEquals(n(60), book.valueOf(s.cell(0, 0)));
    }

    @Test
    void aFormulaTakesItsOneValueAfterUndoAndACopy() {
        s.setCellValue(0, 0, n(-1));
        s.setCellValue(1, 0, n(-2));
        s.loadFormula(0, 1, "ABS(A1:A2)", false, null, false, false);
        s.cell(0, 1).implicit = true;
        s.setCellValue(1, 1, "kept");
        assertEquals(n(1), at("B1"));
        WorkbookHistory h = book.getHistory();
        s.setCellValue(0, 1, "typed");
        h.undo();
        assertEquals(n(1), at("B1"));
        assertEquals("kept", at("B2"));
        s.copyCell(0, 1, 0, 3);
        assertTrue(s.cell(0, 3).implicit);
        h.undo();
        h.redo();
        assertTrue(s.cell(0, 3).implicit);
        s.loadFormula(0, 5, "SUM(A1:A2*2)", false, null, false, true);
        s.setCellValue(0, 5, null);
        h.undo();
        assertTrue(s.cell(0, 5).arrayFormula);
    }

    @Test
    void aSheetAddedIsUndoneBeforeARenameOlderThanIt() {
        WorkbookHistory h = book.getHistory();
        book.renameSheet(0, "First");
        Sheet added = book.addSheet("S");
        added.setCellValue("A1", n(5));
        s.setCellFormula("B1", "S!A1");
        h.undo();
        h.undo();
        h.undo();
        assertEquals(1, book.getSheetCount());
        h.undo();
        assertEquals("S", s.getName());
        assertFalse(h.canUndo());
        for (int i = 0; i < 4; i++) {
            h.redo();
        }
        assertEquals("First", s.getName());
        assertSame(added, book.getSheet(1));
        assertEquals(n(5), at("B1"));
    }

    @Test
    void aChoiceWithSpacesAroundItCanBeTyped() {
        s.setCellValue(0, 5, " b ");
        s.setDataValidations(Arrays.asList(DataValidation.list(0, 0, 0, 0, "={\" a \"}"), DataValidation.list(1, 0, 1, 0, "F1:F2")));
        assertNull(s.refusal(0, 0, " a "));
        assertNull(s.refusal(0, 0, "A"));
        assertNull(s.refusal(1, 0, " b "));
        assertNotNull(s.refusal(0, 0, "b"));
    }

    @Test
    void howAFormulaIsEvaluatedCanBeRedone() {
        s.loadFormula(0, 1, "ABS(A1:A2)", false, null, false, false);
        s.cell(0, 1).implicit = true;
        WorkbookHistory h = book.getHistory();
        s.setCellFormula(0, 1, "ABS(A1:A2)");
        assertFalse(s.cell(0, 1).implicit);
        for (int i = 0; i < 3; i++) {
            h.undo();
            assertTrue(s.cell(0, 1).implicit);
            assertTrue(h.canRedo());
            h.redo();
            assertFalse(s.cell(0, 1).implicit);
        }
    }

    // a listener that asks for the columns before the new one has its header changes nothing
    @Test
    void aListenerThatReadsTheColumnsChangesNone() {
        for (int listening = 0; listening < 2; listening++) {
            Sheet on = book.addSheet("Items" + listening);
            final SheetTable t = new SheetTable("Items" + listening, on, 0, 0);
            t.addColumn(new SheetTable.Column("Name", SheetTable.TEXT));
            SheetTable.Column number = new SheetTable.Column("Column2", SheetTable.NUMBER);
            t.addColumn(number);
            t.save(book);
            t.append(row("Name", "x", "Column2", n(1)));
            if (listening == 1) {
                on.addDataChangeListener((type, index) -> t.getColumns());
                book.addWorkbookListener(new WorkbookListener() {
                    public void cellEdited(Sheet sheet, int row, int column) {
                        t.getColumns();
                    }

                    public void structureChanged(Sheet sheet, boolean rows, int at, int delta) {
                        t.getColumns();
                    }
                });
            }
            on.insertColumns(1, 2);
            assertEquals(4, t.getColumns().size());
            assertSame(number, t.getColumns().get(3));
            assertEquals("Column1", t.getColumns().get(1).getName());
            assertEquals("Column3", t.getColumns().get(2).getName());
            assertSame(t.getColumns().get(1), t.getColumns().get(1));
        }
    }

    @Test
    void theRulesOfATableEndWithTheSheet() {
        SheetTable t = new SheetTable("T", s, LAST_ROW - 1, 0);
        t.addColumn(new SheetTable.Column("A", SheetTable.CHOICE).choices("x", "y"));
        t.save(book);
        assertEquals(1, s.getDataValidations().size());
        assertEquals(LAST_ROW, s.getDataValidations().get(0).getLastRow());
    }

    @Test
    void cellsNamedBesideColumnsOfATableAreFollowed() {
        book.addSheet("Old");
        TableDefinition t = new TableDefinition("T", 0, 0, 3, 1);
        t.column(0).formula = "SUM(T[Qty])*Old!$A$1+T[[#This Row],[a']b]]&\"Old!A1[\"";
        t.column(1).totalFormula = "SUM(T[Qty],'[1]Old'!A1,[2]Old!A1)+Old!B2";
        s.setTables(Arrays.asList(t));
        book.renameSheet(1, "New one");
        assertEquals("SUM(T[Qty])*'New one'!$A$1+T[[#This Row],[a']b]]&\"Old!A1[\"", s.getTables().get(0).column(0).formula);
        assertTrue(s.getTables().get(0).column(1).totalFormula.endsWith("[2]Old!A1)+'New one'!B2"),
                s.getTables().get(0).column(1).totalFormula);
        book.getSheet(1).insertRows(0, 2);
        assertEquals("SUM(T[Qty])*'New one'!$A$3+T[[#This Row],[a']b]]&\"Old!A1[\"", s.getTables().get(0).column(0).formula);
        assertTrue(s.getTables().get(0).column(1).totalFormula.endsWith("+'New one'!B4"));
        t = new TableDefinition("U", 0, 0, 3, 1);
        t.column(0).formula = "U[[x]]]:::'New one'!A1";
        s.setTables(Arrays.asList(t));
        book.renameSheet(1, "Z");
        book.getSheet(1).insertRows(0, 2);
        assertEquals("U[[x]]]:::'New one'!A1", s.getTables().get(0).column(0).formula, "what cannot be read stays");
    }

    @Test
    void aSheetThatIsAddedIsSeen() {
        s.setCellFormula("A1", "IFERROR(B!A1+1,-1)");
        assertEquals(n(-1), at("A1"));
        WorkbookHistory h = book.getHistory();
        book.addSheet("B");
        assertEquals(n(1), at("A1"));
        h.undo();
        assertEquals(n(-1), at("A1"));
        final List<Object> seen = new ArrayList<Object>();
        book.addLayoutListener(new SheetLayoutListener() {
            public void columnWidthChanged(Sheet sheet, int column) {
                seen.add(null);
            }

            public void mergesChanged(Sheet sheet) {
                seen.add(null);
            }

            public void visibilityChanged(Sheet sheet) {
                seen.add(null);
            }

            public void sheetsChanged(Workbook workbook) {
                seen.add(at("A1"));
            }
        });
        h.redo();
        h.undo();
        assertEquals(Arrays.<Object>asList(n(1), n(-1)), seen);
    }

    @Test
    void aSpanOfSheetsOutlivesTheUndoOfItsLast() {
        book.addSheet("B").setCellValue("B1", n(2));
        s.setCellFormula("A1", "SUM(" + s.getName() + ":C!B1)");
        book.setDefinedName("Span", "SUM(" + s.getName() + ":C!$B$1)");
        WorkbookHistory h = book.getHistory();
        book.addSheet("C").setCellValue("B1", n(5));
        assertEquals(n(7), at("A1"));
        String was = s.getCellFormula(0, 0);
        h.undo();
        h.undo();
        assertEquals(was, s.getCellFormula(0, 0));
        h.redo();
        h.redo();
        assertEquals(was, s.getCellFormula(0, 0));
        assertEquals(n(7), at("A1"));
        s.setCellFormula("A2", "Span");
        assertEquals(n(7), at("A2"));
    }
}
