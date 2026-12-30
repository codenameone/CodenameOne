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

import static org.junit.jupiter.api.Assertions.assertEquals;

class CustomFunctionsTest {
    @Test
    void customFunctionsSeeValuesAndRangesButNeverShadowBuiltIns() {
        Workbook w = new Workbook();
        Sheet s = w.addSheet("S");
        s.setCellValue(0, 0, Double.valueOf(2));
        s.setCellValue(1, 0, Double.valueOf(5));
        s.setCellFormula(0, 1, "=TWICE(A1)");
        s.setCellFormula(1, 1, "=COUNTCELLS(A1:A2)");
        s.setCellFormula(2, 1, "=SUM(A1:A2)");
        assertEquals(CellError.NAME, s.getCellValue(0, 1));
        w.setCustomFunctions(new CustomFunctions() {
            @Override
            public boolean has(String name) {
                return "TWICE".equals(name) || "COUNTCELLS".equals(name) || "SUM".equals(name);
            }

            @Override
            public Object call(String name, Object[] args) {
                if ("TWICE".equals(name)) {
                    return Integer.valueOf(((Double) args[0]).intValue() * 2);
                }
                if ("COUNTCELLS".equals(name)) {
                    return Double.valueOf(((Object[][]) args[0]).length);
                }
                return "hijacked";
            }
        });
        assertEquals(Double.valueOf(4), s.getCellValue(0, 1));
        assertEquals(Double.valueOf(2), s.getCellValue(1, 1));
        assertEquals(Double.valueOf(7), s.getCellValue(2, 1));
    }
}
