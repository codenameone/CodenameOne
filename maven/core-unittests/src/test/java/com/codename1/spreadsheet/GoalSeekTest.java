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
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;

/// Goal seek against answers worked out by hand.
class GoalSeekTest {
    @Test
    void findsTheInputOfALinearFormula() {
        Sheet s = new Workbook().addSheet("S");
        s.setCellValue(0, 0, Double.valueOf(5));
        s.setCellFormula(1, 0, "A1*3+4");
        Double x = GoalSeek.seek(s, 1, 0, 40, 0, 0);
        assertNotNull(x);
        assertEquals(12, x.doubleValue(), 1e-6);
        assertEquals(40, ((Double) s.getCellValue(1, 0)).doubleValue(), 1e-6);
    }

    @Test
    void findsTheRateOfALoan() {
        Sheet s = new Workbook().addSheet("S");
        s.setCellValue(0, 1, Double.valueOf(0.01));
        s.setCellFormula(2, 1, "PMT(B1/12,360,100000)");
        Double rate = GoalSeek.seek(s, 2, 1, -599.55, 0, 1);
        assertNotNull(rate);
        assertEquals(0.06, rate.doubleValue(), 1e-4);
    }

    @Test
    void anUnreachableTargetLeavesTheCell() {
        Sheet s = new Workbook().addSheet("S");
        s.setCellValue(0, 0, Double.valueOf(2));
        s.setCellFormula(1, 0, "A1*A1");
        assertNull(GoalSeek.seek(s, 1, 0, -4, 0, 0));
        assertEquals(Double.valueOf(2), s.getCellValue(0, 0));
    }
}
