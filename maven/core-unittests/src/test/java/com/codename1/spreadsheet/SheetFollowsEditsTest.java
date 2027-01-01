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
import com.codename1.pdf.PdfFont;
import com.codename1.pdf.PdfPageSize;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/// What refers to cells by their place follows them when rows, columns and sheets change, and
/// undo puts all of it back.
class SheetFollowsEditsTest extends UITestBase {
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

    @Test
    void aRefusedInsertIsNoStepToUndo() {
        WorkbookHistory h = book.getHistory();
        s.setCellValue("A1", "first");
        s.setCellValue(1048575, 0, "last");
        assertThrows(IllegalArgumentException.class, () -> s.insertRows(0, 1));
        s.setCellValue(0, 16383, "edge");
        assertThrows(IllegalArgumentException.class, () -> s.insertColumns(0, 1));
        h.undo();
        h.undo();
        assertEquals("first", at("A1"));
        assertNull(s.getCellValue(1048575, 0));
    }

    @Test
    void aSpillMovesWithRowsPutIntoItAndTakenOutOfIt() {
        s.setCellFormula("A1", "SEQUENCE(3)");
        s.setCellFormula("C1", "SUM(A1:A9)");
        assertEquals(n(6), at("C1"));
        s.insertRows(1, 1);
        assertEquals(Arrays.asList(n(1), n(2), n(3), null), Arrays.asList(at("A1"), at("A2"), at("A3"), at("A4")));
        assertEquals(n(6), at("C1"));
        s.removeRows(1, 1);
        assertEquals(Arrays.asList(n(1), n(2), n(3), null), Arrays.asList(at("A1"), at("A2"), at("A3"), at("A4")));
        assertEquals(n(6), at("C1"));
        s.setCellFormula("E1", "SEQUENCE(1,3)");
        s.insertColumns(5, 1);
        assertEquals(Arrays.asList(n(1), n(2), n(3), null), Arrays.asList(at("E1"), at("F1"), at("G1"), at("H1")));
    }

    @Test
    void undoGivesASpillItsCellsBack() {
        WorkbookHistory h = book.getHistory();
        s.setCellFormula("A1", "SEQUENCE(3)");
        assertEquals(n(2), at("A2"));
        s.setCellValue("A2", "x");
        assertEquals(CellError.SPILL, at("A1"));
        h.undo();
        assertEquals(Arrays.asList(n(1), n(2), n(3)), Arrays.asList(at("A1"), at("A2"), at("A3")));
        s.setCellStyle(1, 0, CellStyle.DEFAULT.withBold(true));
        h.undo();
        assertFalse(s.getCellStyle(1, 0).isBold());
        assertEquals(Arrays.asList(n(1), n(2), n(3)), Arrays.asList(at("A1"), at("A2"), at("A3")));
        s.setCellFormula("A1", "SEQUENCE(4)");
        assertEquals(n(4), at("A4"), "and the cells still belong to the formula");
    }

    @Test
    void aCellAFormulaFillsIsReadBeforeTheFormulaIs() {
        s.setCellValue("C1", n(4));
        s.setCellValue("C2", n(5));
        s.setCellFormula("A1", "IF(C1>0,SEQUENCE(2)*C2,0)");
        assertEquals(n(10), at("A2"));
        s.setCellFormula("E1", "SEQUENCE(3)");
        s.setCellFormula("F1", "SUM(E2:E3)");
        assertEquals(n(5), at("F1"));
        s.insertRows(1, 1);
        assertEquals("3", s.getCellText(2, 4));
    }

    @Test
    void tablesFollowTheirCells() {
        WorkbookHistory h = book.getHistory();
        s.setCellValue("A1", "Name");
        s.setCellValue("B1", "Age");
        s.setCellValue("A2", "Ann");
        s.setTables(Collections.singletonList(new TableDefinition("Tab", 0, 0, 1, 1)
                .columnNames(Arrays.asList("Name", "Age")).styleName("TableStyleLight1")));
        s.insertRows(0, 2);
        s.insertColumns(1, 1);
        TableDefinition t = s.getTable("Tab");
        assertEquals("2,0,3,2", t.getFirstRow() + "," + t.getFirstColumn() + "," + t.getLastRow() + "," + t.getLastColumn());
        assertEquals(Arrays.asList("Name", "", "Age"), t.getColumnNames());
        assertEquals("TableStyleLight1", t.getStyleName());
        s.removeRows(3, 1);
        assertEquals(3, s.getTable("Tab").getLastRow(), "a table keeps a row for its next record");
        s.removeRows(0, 10);
        assertNull(s.getTable("Tab"));
        h.undo();
        h.undo();
        h.undo();
        h.undo();
        t = s.getTable("Tab");
        assertEquals("0,0,1,1", t.getFirstRow() + "," + t.getFirstColumn() + "," + t.getLastRow() + "," + t.getLastColumn());
        h.undo();
        assertTrue(s.getTables().isEmpty(), "setting the tables is a step too");
        h.redo();
        assertEquals(1, s.getTables().size());
    }

    @Test
    void aListRuleReadsItsChoicesWhereTheyAre() {
        Sheet data = book.addSheet("My data");
        data.setCellValue("A1", "red");
        data.setCellValue("A2", "blue");
        s.setCellValue("E1", "one");
        s.setCellValue("E2", "two");
        book.setDefinedName("Colors", "'My data'!$A$1:$A$2");
        s.addDataValidation(DataValidation.list(0, 0, 5, 0, "$E$1:$E$2"));
        s.addDataValidation(DataValidation.list(0, 1, 5, 1, "='My data'!$A$1:$A$2"));
        s.addDataValidation(DataValidation.list(0, 2, 5, 2, "=Colors"));
        s.addDataValidation(DataValidation.list(0, 3, 5, 3, "=NoSuchName"));
        s.addDataValidation(DataValidation.list(0, 6, 5, 6, "=E1"));
        s.insertRows(0, 3);
        data.insertRows(0, 1);
        book.renameSheet(1, "Data");
        List<String> colors = Arrays.asList("red", "blue");
        assertEquals(Arrays.asList("one", "two"), s.getValidationChoices(3, 0));
        assertEquals(colors, s.getValidationChoices(4, 1));
        assertEquals(colors, s.getValidationChoices(4, 2));
        assertEquals(Collections.singletonList("two"), s.getValidationChoices(4, 6), "a relative source moves with the cell");
        assertNull(s.refusal(4, 1, "red"));
        assertNotNull(s.refusal(4, 1, "green"));
        assertNull(s.refusal(4, 3, "anything"), "a list that cannot be read refuses nothing");
    }

    @Test
    void aNumberRuleReadsWhatIsTypedAsTheCellDoes() {
        s.addDataValidation(DataValidation.between(DataValidation.DECIMAL, 0, 0, 5, 0, 0, 2000));
        assertNull(s.refusal(0, 0, "50%"));
        assertNull(s.refusal(0, 0, "1,500"));
        assertNotNull(s.refusal(0, 0, "5d"));
        assertNotNull(s.refusal(0, 0, "2001"));
    }

    @Test
    void aSavedTableIsFoundWhereItNowIs() {
        s.setCellValue("A1", "Who");
        s.setCellValue("B1", "State");
        s.setCellValue("A2", "Ann");
        s.setCellValue("B2", "Open");
        SheetTable t = new SheetTable("Jobs", s, 0, 0);
        t.addColumn(new SheetTable.Column("Who", SheetTable.TEXT));
        t.addColumn(new SheetTable.Column("State", SheetTable.CHOICE).choices("Open", "Doe, Jane"));
        t.save(book);
        book.renameSheet(0, "Work");
        s.insertRows(0, 2);
        SheetTable found = SheetTable.load(book).get(0);
        assertEquals(Arrays.asList("Open", "Doe, Jane"), found.getColumn("State").getChoices());
        assertEquals(1, found.getRowCount());
        assertEquals("Ann", found.getRow(0).get("Who"));
        assertNull(s.refusal(3, 1, "Doe, Jane"), "a choice with a comma is not parted in two");
    }

    @Test
    void undoingARemovalBringsNamesAndLineStylesBack() {
        WorkbookHistory h = book.getHistory();
        s.setCellValue("A2", n(5));
        book.setDefinedName("Rate", "S!$A$2");
        s.setDefinedName("Loc", "$A$2");
        s.setCellFormula("C1", "Rate*2+Loc");
        s.setRowStyle(1, CellStyle.DEFAULT.withBold(true));
        s.setColumnStyle(0, CellStyle.DEFAULT.withItalic(true));
        s.removeRows(1, 1);
        assertEquals(CellError.REF, at("C1"));
        h.undo();
        assertEquals(n(15), at("C1"));
        assertTrue(s.getRowStyle(1).isBold());
        h.redo();
        assertEquals(CellError.REF, at("C1"));
        h.undo();
        s.removeColumns(0, 1);
        h.undo();
        assertEquals(n(15), at("C1"));
        assertTrue(s.getColumnStyle(0).isItalic());
        book.setDefinedName("Later", "1");
        h.undo();
        assertNull(book.getDefinedName("Later"), "a name is a step of its own");
        assertNotNull(book.getDefinedName("Rate"));
    }

    @Test
    void sparklinesFollowDataOnAnotherSheet() {
        Sheet d = book.addSheet("D");
        d.setCellValue("A1", n(1));
        d.setCellValue("B1", n(2));
        s.setSparklines(Collections.singletonList(
                new SheetSparkline(0, 0, 0, 0, 0, 0, 1).withDataSheet("D")));
        d.insertRows(0, 1);
        book.renameSheet(1, "Numbers");
        double[] v = s.getSparklines().get(0).values(s);
        assertEquals("[1.0, 2.0]", Arrays.toString(v));
    }

    @Test
    void aGoalSeekIsOneStep() {
        WorkbookHistory h = book.getHistory();
        s.setCellValue("A1", n(3));
        s.setCellFormula("B1", "A1*A1*A1");
        assertEquals(10, GoalSeek.seek(s, 0, 1, 1000, 0, 0).doubleValue(), 1e-4);
        h.undo();
        assertEquals(n(3), at("A1"));
        assertEquals("=A1*A1*A1", s.getCellFormula(0, 1));
    }

    @Test
    void aFunctionKeepsTheNamesItWasWrittenAmong() {
        s.setCellFormula("A1", "LET(x,10,f,LAMBDA(y,x+y),LET(x,1,f(5)))");
        s.setCellFormula("A2", "LET(add,LAMBDA(a,LAMBDA(b,a+b)),g,add(1),g(2))");
        s.setCellFormula("A3", "LAMBDA(x,x+1)(5)");
        s.setCellFormula("A4", "LET(add,LAMBDA(a,LAMBDA(b,a+b)),add(1)(2))");
        assertEquals(Arrays.asList(n(15), n(3), n(6), n(3)), Arrays.asList(at("A1"), at("A2"), at("A3"), at("A4")));
        assertEquals("=LAMBDA(x,x+1)(5)", s.getCellFormula(2, 0));
        s.setCellFormula("B1", "LAMBDA(x,x+C1)(5)");
        s.setCellValue("C1", n(2));
        s.insertRows(0, 1);
        assertEquals("=LAMBDA(x,x+C2)(5)", s.getCellFormula(1, 1));
        assertEquals(n(7), at("B2"));
    }

    @Test
    void anUnlockedCellIsEditedOnAProtectedSheet() {
        s.setCellStyle(0, 0, CellStyle.DEFAULT.withLocked(false));
        s.setProtected(true);
        assertTrue(s.isCellEditable(0, 0));
        assertFalse(s.isCellEditable(0, 1));
    }

    @Test
    void sortedRowsTakeTheirNotesAndLinks() {
        WorkbookHistory h = book.getHistory();
        s.setCellValue("A1", n(2));
        s.setCellValue("A2", n(1));
        s.setCellComment(0, 0, "about two");
        s.setCellLink(1, 0, "https://example.com/one");
        s.sortRows(0, 1, 0, true);
        assertNull(s.getCellComment(0, 0));
        assertEquals("about two", s.getCellComment(1, 0));
        assertEquals("https://example.com/one", s.getCellLink(0, 0));
        assertNull(s.getCellLink(1, 0));
        h.undo();
        assertEquals("about two", s.getCellComment(0, 0));
        assertEquals("https://example.com/one", s.getCellLink(1, 0));
    }

    @Test
    void aColourScaleSeesEveryChange() {
        s.setCellValue("A1", n(0));
        s.setCellValue("A2", n(10));
        s.setCellFormula("A3", "A2*2");
        s.addConditionalFormat(ConditionalFormat.colorScale(0, 0, 2, 0, 0x000000, 0xffffff));
        assertEquals(0x808080, s.getEffectiveCellStyle(1, 0).getFillColor());
        s.setCellValue("A2", n(100));
        assertEquals(0x808080, s.getEffectiveCellStyle(1, 0).getFillColor());
        assertEquals(0xffffff, s.getEffectiveCellStyle(2, 0).getFillColor());
        s.setCellFormula("A3", "A2/2");
        assertEquals(0xffffff, s.getEffectiveCellStyle(1, 0).getFillColor());
    }

    @Test
    void aPrintedCellWrapsAndShowsItsRules() throws Exception {
        List<String> lines = SheetPdfExport.lines("alpha beta gamma\ndelta", true, PdfFont.HELVETICA, 10, 60);
        assertEquals(Arrays.asList("alpha beta", "gamma", "delta"), lines);
        assertEquals(Arrays.asList("aaaaaaaaaa", "aa"),
                SheetPdfExport.lines("aaaaaaaaaaaa", true, PdfFont.HELVETICA, 10, 56));
        s.setCellValue("A1", "alpha beta gamma");
        s.setCellStyle(0, 0, CellStyle.DEFAULT.withWrap(true));
        assertTrue(SheetPdfExport.rowPoints(s, 0) > 20, "a row grows with its wrapped text");
        s.setCellValue("B1", n(5));
        int plain = size();
        s.addConditionalFormat(ConditionalFormat.compare(ConditionalFormat.GREATER, 0, 1, 0, 1, 1, 0,
                CellStyle.DEFAULT.withFillColor(0xff0000)));
        int filled = size();
        assertTrue(filled > plain, "the rule's fill is drawn");
        s.setCellStyle(0, 1, CellStyle.DEFAULT.withUnderline(true));
        assertTrue(size() > filled, "and the underline");
    }

    private int size() throws Exception {
        java.io.ByteArrayOutputStream out = new java.io.ByteArrayOutputStream();
        SheetPdfExport.toPdf(book, PdfPageSize.A4).save(out);
        return out.size();
    }

    @Test
    void linesAreKeptAsRuns() {
        java.util.Random random = new java.util.Random(7);
        for (int round = 0; round < 300; round++) {
            LineSet set = new LineSet();
            boolean[] plain = new boolean[40];
            for (int step = 0; step < 40; step++) {
                int a = random.nextInt(40);
                int b = Math.min(39, a + random.nextInt(6));
                int kind = random.nextInt(4);
                if (kind < 2) {
                    set.set(a, b, kind == 0);
                    java.util.Arrays.fill(plain, a, b + 1, kind == 0);
                } else {
                    int n = b - a + 1;
                    boolean end = plain[39];
                    boolean[] next = new boolean[40];
                    System.arraycopy(plain, 0, next, 0, a);
                    if (kind == 2) {
                        System.arraycopy(plain, a, next, b + 1, 39 - b);
                    } else {
                        System.arraycopy(plain, b + 1, next, a, 39 - b);
                        java.util.Arrays.fill(next, 40 - n, 40, end);
                    }
                    plain = next;
                    set.shift(a, kind == 2 ? n : -n, 39);
                }
                int last = -2;
                for (int[] r : set.runs()) {
                    assertTrue(r[0] > last + 1 && r[1] >= r[0]);
                    last = r[1];
                }
                for (int i = 0; i < 40; i++) {
                    assertEquals(plain[i], set.contains(i), "line " + i + " of round " + round);
                }
            }
        }
    }

    @Test
    void aListRuleReadsASpillNobodyAskedFor() {
        s.setCellFormula("D1", "SEQUENCE(3)");
        s.addDataValidation(DataValidation.list(0, 0, 0, 0, "=$D$1:$D$3"));
        assertNull(s.refusal(0, 0, "3"));
    }

    @Test
    void aTableAtTheEdgeOfTheSheetStays() {
        s.setTables(java.util.Collections.singletonList(new TableDefinition("T", 0, 16380, 2, 16383)));
        s.insertColumns(16382, 1);
        assertEquals(16383, s.getTables().get(0).getLastColumn());
    }

    @Test
    void aColumnPutIntoATableIsNamed() {
        s.addRow("Column1", "B");
        s.setTables(java.util.Collections.singletonList(new TableDefinition("T", 0, 0, 2, 1)));
        book.getHistory();
        s.insertColumns(1, 1);
        assertEquals("Column2", s.getCellText(0, 1));
        book.getHistory().undo();
        assertEquals("B", s.getCellText(0, 1));
        book.getHistory().redo();
        assertEquals("Column2", s.getCellText(0, 1));
        s.setCellValue(0, 1, null);
        s.removeColumns(1, 1);
        book.getHistory().undo();
        assertEquals("", s.getCellText(0, 1));
    }

    @Test
    void savingATableKeepsARuleOfSomebodyElse() {
        s.addRow("Name", "Qty");
        s.addRow("x", n(1));
        s.addRow("y", n(2));
        SheetTable t = SheetTable.infer("T", s, 0, 0, 2, 1);
        DataValidation mine = DataValidation.between(DataValidation.WHOLE, 1, 1, 2, 1, 1, 10);
        s.addDataValidation(mine);
        t.save(book);
        t.save(book);
        assertTrue(s.getDataValidations().contains(mine));
    }

    @Test
    void aCalledParameterIsWrittenAsOne() {
        Node f = FormulaParser.parse("LET(f,LAMBDA(a,a+1),f(2))", false);
        String file = FormulaParser.print(f, false);
        assertTrue(file.endsWith("_xlpm.F(2))"), file);
        assertEquals(FormulaParser.display(f), FormulaParser.display(FormulaParser.parse(file, false)));
        s.setCellValue("A1", n(2));
        s.setCellValue("A2", n(1));
        s.setCellFormula("B1", "SUM(SEQUENCE(3))");
        s.sortRows(0, 1, 0, true);
        assertEquals("=SUM(SEQUENCE(3))", s.getCellFormula(1, 1));
    }
}
