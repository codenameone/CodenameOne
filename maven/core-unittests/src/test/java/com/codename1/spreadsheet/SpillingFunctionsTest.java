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

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/// The dynamic array functions, read through the cells their results spill into, and the
/// functions of `LAMBDA`. Expectations are Excel's answers.
class SpillingFunctionsTest {
    private Workbook book;
    private Sheet sheet;

    @BeforeEach
    void data() {
        book = new Workbook();
        sheet = book.addSheet("Data");
        String[] names = {"pear", "apple", "fig", "apple"};
        double[] qty = {3, 1, 4, 2};
        for (int i = 0; i < 4; i++) {
            sheet.setCellValue(i, 0, names[i]);
            sheet.setCellValue(i, 1, Double.valueOf(qty[i]));
        }
    }

    // the formula in E1 and the values of the cells from E1 on, row by row
    private void spills(String formula, Object[][] expected) {
        sheet.setCellFormula(0, 4, formula);
        for (int r = 0; r < expected.length; r++) {
            for (int c = 0; c < expected[r].length; c++) {
                assertEquals(expected[r][c], sheet.getCellValue(r, 4 + c), formula + " at " + r + "," + c);
            }
        }
    }

    private static Double d(double v) {
        return Double.valueOf(v);
    }

    static String entry(byte[] zip, String name) throws java.io.IOException {
        java.util.zip.ZipInputStream in = new java.util.zip.ZipInputStream(new ByteArrayInputStream(zip));
        byte[] buf = new byte[8192];
        for (java.util.zip.ZipEntry e = in.getNextEntry(); e != null; e = in.getNextEntry()) {
            if (e.getName().equals(name)) {
                ByteArrayOutputStream b = new ByteArrayOutputStream();
                for (int n = in.read(buf); n > 0; n = in.read(buf)) {
                    b.write(buf, 0, n);
                }
                return new String(b.toByteArray(), "UTF-8");
            }
        }
        return null;
    }

    @Test
    void dynamicArraysSpill() {
        spills("SEQUENCE(2,3)", new Object[][] {{d(1), d(2), d(3)}, {d(4), d(5), d(6)}});
        spills("FILTER(A1:A4,B1:B4>2)", new Object[][] {{"pear"}, {"fig"}});
        spills("SORT(B1:B4)", new Object[][] {{d(1)}, {d(2)}, {d(3)}, {d(4)}});
        spills("SORTBY(A1:A4,B1:B4,-1)", new Object[][] {{"fig"}, {"pear"}, {"apple"}, {"apple"}});
        spills("UNIQUE(A1:A4)", new Object[][] {{"pear"}, {"apple"}, {"fig"}});
        spills("XLOOKUP(\"fig\",A1:A4,A1:B4)", new Object[][] {{"fig", d(4)}});
        spills("XMATCH({\"fig\",\"pear\"},A1:A4)", new Object[][] {{d(3), d(1)}});
        spills("LET(x,SEQUENCE(3),x*x)", new Object[][] {{d(1)}, {d(4)}, {d(9)}});
        spills("IFS(B1:B4>2,\"big\",TRUE,\"small\")", new Object[][] {{"big"}, {"small"}, {"big"}, {"small"}});
        spills("SWITCH(B1:B4,1,\"one\",\"other\")", new Object[][] {{"other"}, {"one"}, {"other"}, {"other"}});
        spills("CONCAT(\"a\",\"b\")", new Object[][] {{"ab"}});
        spills("TEXTJOIN(\"-\",TRUE,A1:A2)", new Object[][] {{"pear-apple"}});
    }

    @Test
    void aBlockedSpillAnswersSpillUntilFreed() {
        sheet.setCellValue(2, 4, "x");
        sheet.setCellFormula(0, 4, "SEQUENCE(3)");
        assertEquals(CellError.SPILL, sheet.getCellValue(0, 4));
        sheet.setCellValue(2, 4, null);
        assertEquals(d(1), sheet.getCellValue(0, 4));
        assertEquals(d(3), sheet.getCellValue(2, 4));
        // a result that shrinks empties the cells it no longer fills
        sheet.setCellFormula(0, 4, "SEQUENCE(2)");
        assertEquals(d(1), sheet.getCellValue(0, 4));
        assertEquals(null, sheet.getCellValue(2, 4));
        // a formula reading a spilled cell follows it
        sheet.setCellFormula(0, 6, "E2*100");
        assertEquals(d(200), sheet.getCellValue(0, 6));
        sheet.setCellFormula(0, 4, "SEQUENCE(2,1,5)");
        assertEquals(d(6), sheet.getCellValue(1, 4));
        assertEquals(d(600), sheet.getCellValue(0, 6));
        // typing into the spilled place blocks it
        sheet.setCellValue(1, 4, "y");
        assertEquals(CellError.SPILL, sheet.getCellValue(0, 4));
        assertEquals("y", sheet.getCellValue(1, 4));
    }

    @Test
    void lambdaHelpers() {
        spills("LET(sq,LAMBDA(x,x*x),sq(5))", new Object[][] {{d(25)}});
        spills("MAP(B1:B4,LAMBDA(v,v*10))", new Object[][] {{d(30)}, {d(10)}, {d(40)}, {d(20)}});
        spills("REDUCE(0,B1:B4,LAMBDA(a,v,a+v))", new Object[][] {{d(10)}});
        spills("SCAN(0,B1:B4,LAMBDA(a,v,a+v))", new Object[][] {{d(3)}, {d(4)}, {d(8)}, {d(10)}});
        spills("BYROW(SEQUENCE(2,3),LAMBDA(r,SUM(r)))", new Object[][] {{d(6)}, {d(15)}});
        spills("BYCOL(SEQUENCE(2,3),LAMBDA(c,SUM(c)))", new Object[][] {{d(5), d(7), d(9)}});
        spills("MAKEARRAY(2,2,LAMBDA(r,c,r*10+c))", new Object[][] {{d(11), d(12)}, {d(21), d(22)}});
        spills("LET(f,LAMBDA(a,b,IF(ISOMITTED(b),a,a+b)),f(4))", new Object[][] {{d(4)}});
        spills("LAMBDA(x,x)", new Object[][] {{CellError.VALUE}});
    }

    @Test
    void lambdaInDefinedName() {
        book.setDefinedName("DOUBLE", "LAMBDA(x,x*2)");
        spills("DOUBLE(21)", new Object[][] {{d(42)}});
    }

    @Test
    void textSplit() {
        spills("TEXTSPLIT(\"a,b;c,d\",\",\",\";\")", new Object[][] {{"a", "b"}, {"c", "d"}});
        spills("TEXTSPLIT(\"a,,b\",\",\",,TRUE)", new Object[][] {{"a", "b"}});
        spills("TEXTSPLIT(\"a,b;c\",\",\",\";\",FALSE,0,\"-\")", new Object[][] {{"a", "b"}, {"c", "-"}});
    }

    @Test
    void lambdaParametersCarryTheExcelPrefix() throws Exception {
        sheet.setCellFormula(0, 4, "LET(x,2,MAP(B1:B2,LAMBDA(v,v*x)))");
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        book.write(out, Workbook.Format.XLSX);
        String xml = entry(out.toByteArray(), "xl/worksheets/sheet1.xml");
        assertTrue(xml.indexOf("_xlfn.LET(_xlpm.x,2,_xlfn.MAP(B1:B2,_xlfn.LAMBDA(_xlpm.v,_xlpm.v*_xlpm.x)))") >= 0,
                xml);
        Workbook back = Workbook.read(new ByteArrayInputStream(out.toByteArray()), Workbook.Format.XLSX);
        assertEquals(d(6), back.getSheet(0).getCellValue(0, 4));
        assertEquals("=LET(x,2,MAP(B1:B2,LAMBDA(v,v*x)))", back.getSheet(0).getCellFormula(0, 4));
    }
}
