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
import java.util.Arrays;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/// Formulas, rules and goal seek where their behaviour is easy to get nearly right.
class FormulaDetailsTest extends UITestBase {
    private Workbook book;
    private Sheet s;

    @BeforeEach
    void open() {
        book = new Workbook();
        s = book.addSheet("S");
    }

    private static Double n(double d) {
        return Double.valueOf(d);
    }

    private interface Body {
        Object call(Object[] args);
    }

    private void function(final String known, final Body body) {
        book.setCustomFunctions(new CustomFunctions() {
            @Override
            public boolean has(String name) {
                return known.equals(name);
            }

            @Override
            public Object call(String name, Object[] args) {
                return body.call(args);
            }
        });
    }

    private Object eval(String formula) {
        s.setCellFormula("H20", formula);
        return s.getCellValue("H20");
    }

    private void fill(double... column) {
        for (int i = 0; i < column.length; i++) {
            s.setCellValue(i, 0, n(column[i]));
        }
    }

    @Test
    void minusZeroEqualsZeroInARule() {
        s.addConditionalFormat(ConditionalFormat.compare(ConditionalFormat.EQUAL, 0, 0, 0, 0, 0, 0,
                CellStyle.DEFAULT.withBold(true)));
        s.setCellValue("A1", n(-0.0));
        assertTrue(s.getEffectiveCellStyle(0, 0).isBold());
    }

    @Test
    void aColorScaleSpansAllTheNumbersThereAre() {
        fill(-1.5e308, 0, 1.5e308);
        s.addConditionalFormat(ConditionalFormat.colorScale(0, 0, 2, 0, 0x000000, 0xffffff));
        assertEquals(0xffffff, s.getEffectiveCellStyle(2, 0).getFillColor());
        int middle = s.getEffectiveCellStyle(1, 0).getFillColor() & 0xff;
        assertTrue(middle > 120 && middle < 136, "half way: " + middle);
    }

    @Test
    void theMarkThatMakesAnEntryTextIsNotCounted() {
        s.addDataValidation(DataValidation.between(DataValidation.TEXT_LENGTH, 0, 0, 0, 0, 1, 3));
        assertNull(s.refusal(0, 0, "'abc"));
        assertNotNull(s.refusal(0, 0, "'"));
        assertNotNull(s.refusal(0, 0, "abcd"));
    }

    @Test
    void aRuleKeepsItsListWhenItsFirstRowsGo() {
        s.addDataValidation(DataValidation.list(2, 0, 9, 0, "=$C3:$E3"));
        s.removeRows(1, 3);
        DataValidation d = s.getDataValidations().get(0);
        assertEquals(1, d.getFirstRow());
        // the rule's first row was the third, and is now what was the fifth
        assertTrue(d.getSource().indexOf("$C2:$E2") >= 0, d.getSource());
    }

    @Test
    void aCustomFunctionsArrayHoldsWhatCellsHold() {
        function("ODD.ONES", args -> new Object[][] {{Integer.valueOf(4), n(Double.NaN), "x"}});
        s.setCellFormula("A1", "ODD.ONES()");
        assertEquals(Arrays.asList(n(4), CellError.NUM, "x"),
                Arrays.asList(s.getCellValue("A1"), s.getCellValue("B1"), s.getCellValue("C1")));
    }

    @Test
    void arithmeticOnARangeIsAnArrayInsideACustomFunction() {
        fill(1, 2, 3);
        function("TALL", args -> n(args[0] instanceof Object[][] ? ((Object[][]) args[0]).length : 1));
        assertEquals(n(3), eval("TALL(A1:A3*2)"));
        assertEquals(n(12), eval("LAMBDA(x,SUM(x))(A1:A3*2)"));
    }

    @Test
    void aVolatileFunctionIsCalledForEachRow() {
        fill(1, 1);
        // the rows past the last of the sheet, which is the 20th, share one
        assertEquals(Boolean.TRUE, eval("ROWS(UNIQUE(RANDBETWEEN(A1:A99,1000000000)))>50"));
    }

    @Test
    void helpersRefuseALambdaOfAnotherShape() {
        fill(1, 2);
        assertEquals(CellError.VALUE, eval("SUM(MAP(A1:A2,LAMBDA(a,b,a)))"));
        assertEquals(CellError.VALUE, eval("REDUCE(0,A1:A2,LAMBDA(a,a))"));
        assertEquals(CellError.VALUE, eval("SUM(BYROW(A1:A2,LAMBDA(a,b,1)))"));
    }

    @Test
    void mapIsAsLargeAsItsLargestArray() {
        fill(1, 2, 3);
        assertEquals(n(3), eval("ROWS(MAP(A1:A2,A1:A3,LAMBDA(a,b,1)))"));
    }

    @Test
    void aRowThatGivesAnArrayIsACalculationError() {
        fill(1, 2);
        s.setCellFormula("C1", "BYROW(A1:B2,LAMBDA(r,r))");
        assertEquals("#CALC!", String.valueOf(s.getCellValue("C1")));
        assertEquals("#CALC!", String.valueOf(CellError.valueOf("#CALC!")));
    }

    @Test
    void reduceMayBuildAnArray() {
        fill(1, 2, 3);
        assertEquals(n(4), eval("ROWS(REDUCE(0,A1:A3,LAMBDA(a,b,VSTACK(a,b))))"));
    }

    @Test
    void aLetNameIsNotKnownInItsOwnValue() throws Exception {
        book.setDefinedName("x", "S!$A$1");
        fill(5);
        assertEquals(n(6), eval("LET(x,x+1,x)"));
        java.io.ByteArrayOutputStream out = new java.io.ByteArrayOutputStream();
        book.write(out, Workbook.Format.XLSX);
        String xml = new String(SpreadsheetFileDetailsTest.part(out.toByteArray(), "xl/worksheets/sheet1.xml"), "UTF-8");
        assertTrue(xml.indexOf("LET(_xlpm.x,x+1,_xlpm.x)") >= 0, xml);
    }

    @Test
    void aStepTheTargetIsInsideOfIsNoAnswer() {
        s.setCellValue("A1", n(0));
        s.setCellFormula("B1", "IF(A1<3.3,0,10)");
        assertNull(GoalSeek.seek(s, 0, 1, 5, 0, 0));
    }

    @Test
    void aCallThatGivesARangeMayStandWhereARangeDoes() {
        fill(1, 2, 3);
        assertEquals(n(6), eval("SUM(LAMBDA(A1:A3)())"));
        assertEquals(n(1), eval("SUM(LAMBDA(x,x)(A1) A1:A2)"));
    }

    @Test
    void runningTotalsOfALongColumnAreCalculated() {
        for (int i = 0; i < 9000; i++) {
            s.setCellValue(i, 0, n(1));
            s.setCellFormula(i, 1, "SUM(A$1:A" + (i + 1) + ")");
        }
        book.recalculate();
        assertEquals(n(9000), s.getCellValue(8999, 1));
    }

    @Test
    void addingUpARangeOverAndOverIsCalculationToo() {
        for (int i = 0; i < 20000; i++) {
            s.setCellValue(i, 0, n(1));
        }
        // well over a thousand million cells
        s.setCellFormula("C1", "SUM(MAP(SEQUENCE(70000),LAMBDA(x,SUM(A$1:A$20000))))");
        assertEquals(CellError.NUM, s.getCellValue("C1"));
    }

    @Test
    void splittingALongTextIsCalculationToo() {
        StringBuilder b = new StringBuilder();
        for (int i = 0; i < 16000; i++) {
            b.append("ab");
        }
        s.setCellValue("A1", b.toString());
        for (int i = 0; i < 1000; i++) {
            s.setCellValue(i, 3, "x" + i);
        }
        // as many comparisons as a calculation may not make
        assertTrue(eval("TEXTSPLIT(A1,D1:D1000)") instanceof CellError);
        assertEquals(b.toString(), eval("TEXTSPLIT(A1,D1:D5)"));
    }

    @Test
    void aBuiltInFunctionKeepsItsNameBesideAValueOfThatName() {
        assertEquals("_xlfn.LET(_xlpm.sum,1,SUM(_xlpm.sum,2))", file("LET(sum,1,SUM(sum,2))"));
        assertEquals("_xlfn.LET(_xlpm.sum,_xlfn.LAMBDA(_xlpm.x,_xlpm.x),_xlpm.sum(2))", file("LET(sum,LAMBDA(x,x),sum(2))").replace("SUM(", "sum("));
        assertEquals("_xlfn.LET(_xlpm.f,1,_xlpm.f(2))", file("LET(f,1,f(2))").replace("F(", "f("));
        assertEquals("_xlfn.LET(_xlpm.sort,1,_xlfn._xlws.SORT(A1:A2,_xlpm.sort))", file("LET(sort,1,SORT(A1:A2,sort))"));
    }

    private static String file(String formula) {
        return FormulaParser.print(FormulaParser.parse(formula, false), false);
    }

    @Test
    void everyErrorCanBeWrittenInAFormula() {
        assertEquals(n(0), eval("IFERROR(#SPILL!,0)"));
        assertEquals(n(0), eval("IFERROR(#CALC!,0)"));
        assertEquals(CellError.CALC, eval("#CALC!"));
    }

    @Test
    void aFunctionIsCalledWithAPlaceForEachParameter() {
        assertEquals(CellError.VALUE, eval("LET(f,LAMBDA(a,b,a),f(4))"));
        assertEquals(n(4), eval("LET(f,LAMBDA(a,b,a),f(4,))"));
        assertEquals(n(5), eval("LAMBDA(x,x)(5)"));
        assertEquals(CellError.CALC, eval("LAMBDA(x,x)"));
    }

    // whichever cell is read first, a formula that fills more than its own has filled it
    @Test
    void theCellsAFormulaFillsDoNotWaitForIt() {
        fill(3, 1, 2);
        for (String f : new String[] {"TEXTSPLIT(\"a,b\",\",\")", "SEQUENCE(1,2)", "TRANSPOSE(A1:A3)",
            "INDEX(TRANSPOSE(A1:A3),0)", "MMULT({1;2},{3,4})", "LET(x,TEXTSPLIT(\"a b\",\" \"),x)", "OFFSET(A1,0,0,1,2)*1"}) {
            s.setCellFormula("E5", f);
            Object first = s.getCellValue("F5");
            s.getCellValue("E5");
            assertEquals(s.getCellValue("F5"), first, f);
        }
    }

    @Test
    void aNameThatChangesChangesWhatItsFormulaFilled() {
        book.setDefinedName("Start", "1");
        s.setCellFormula("A1", "SEQUENCE(2,1,Start)");
        assertEquals(n(2), s.getCellValue("A2"));
        book.setDefinedName("Start", "10");
        assertEquals(n(11), s.getCellValue("A2"));
    }

    @Test
    void aSheetNamedByTextIsLostWhenItIsRenamed() {
        book.addSheet("Data").setCellValue("A1", n(7));
        s.setCellFormula("B1", "INDIRECT(\"Data!A1\")");
        s.setCellFormula("B2", "Later!A1");
        assertEquals(n(7), s.getCellValue("B1"));
        assertEquals(CellError.REF, s.getCellValue("B2"));
        book.renameSheet(1, "Input");
        assertEquals(CellError.REF, s.getCellValue("B1"));
        book.addSheet("Data").setCellValue("A1", n(8));
        assertEquals(n(8), s.getCellValue("B1"));
    }

    // each call gives a text of its own, and an array holds no more of them than it does elsewhere
    @Test
    void theTextsAFunctionGivesAreLimited() {
        s.setCellValue("A1", "x");
        String big = "REPT(\"x\",32767)";
        for (String f : new String[] {"MAKEARRAY(200,1,LAMBDA(r,c," + big + "))", "MAP(SEQUENCE(200),LAMBDA(a," + big + "))",
            "SCAN(\"\",SEQUENCE(200),LAMBDA(a,b," + big + "))", "BYROW(SEQUENCE(200),LAMBDA(a," + big + "))",
            "BYCOL(SEQUENCE(1,200),LAMBDA(a," + big + "))",
            "ROWS(REDUCE(\"\",SEQUENCE(200),LAMBDA(a,b,VSTACK(a," + big + "))))"}) {
            assertEquals(CellError.VALUE, eval(f), f);
        }
        assertEquals(n(32767), eval("LEN(REDUCE(\"\",SEQUENCE(200),LAMBDA(a,b," + big + ")))"));
        assertEquals(n(100), eval("ROWS(MAKEARRAY(100,1,LAMBDA(r,c," + big + ")))"));
    }

    @Test
    void aLongTotalIsPaidForInEachStep() {
        long t = System.currentTimeMillis();
        assertTrue(eval("ROWS(REDUCE(SEQUENCE(100000),SEQUENCE(100000),LAMBDA(a,b,a)))") instanceof CellError);
        assertTrue(System.currentTimeMillis() - t < 8000, "took " + (System.currentTimeMillis() - t));
        assertEquals(n(1001), eval("ROWS(REDUCE(0,SEQUENCE(1000),LAMBDA(a,b,VSTACK(a,b))))"));
    }
}
