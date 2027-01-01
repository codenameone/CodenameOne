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

/// Goal seek, as a spreadsheet's Data menu has it: finds the number for one cell that makes
/// a formula in another answer a target value.
///
/// It tries values with the secant method from the cell's current number, and once two
/// tries lie on either side of the target, halves that interval; a formula that does not
/// move with the cell, or never reaches the target, leaves the cell as it was.
///
/// ```java
/// com.codename1.spreadsheet.Sheet sheet = new Workbook().addSheet("Loan");
/// // the rate in B1 that makes the payment in B3 equal -500
/// Double rate = GoalSeek.seek(sheet, 2, 1, -500, 0, 1);
/// ```
public final class GoalSeek {
    private static final int MAX_TRIES = 200;

    private GoalSeek() {
    }

    /// Changes the number in one cell until the formula in another answers `target`.
    ///
    /// #### Parameters
    ///
    /// - `sheet`: the sheet of both cells
    ///
    /// - `row`: the row of the formula's cell
    ///
    /// - `column`: its column
    ///
    /// - `target`: the value the formula should answer
    ///
    /// - `changeRow`: the row of the cell to change, which holds a number or nothing
    ///
    /// - `changeColumn`: its column
    ///
    /// #### Returns
    ///
    /// the number the changed cell now holds, or null when none was found; the cell is
    /// then left as it was
    public static Double seek(Sheet sheet, int row, int column, double target, int changeRow, int changeColumn) {
        // one step to undo, however many numbers are tried
        WorkbookHistory history = sheet.getWorkbook().history;
        if (history != null) {
            history.beginGroup();
        }
        try {
            return search(sheet, row, column, target, changeRow, changeColumn);
        } finally {
            if (history != null) {
                history.endGroup();
            }
        }
    }

    private static Double search(Sheet sheet, int row, int column, double target, int changeRow, int changeColumn) {
        if (sheet.getCellFormula(row, column) == null || sheet.getCellFormula(changeRow, changeColumn) != null) {
            return null;
        }
        Object original = sheet.getCellValue(changeRow, changeColumn);
        if (original != null && !(original instanceof Double)) {
            return null;
        }
        double tolerance = Math.max(1, Math.abs(target)) * 1e-7;
        double x0 = original == null ? 0 : ((Double) original).doubleValue();
        double f0 = miss(sheet, row, column, target, changeRow, changeColumn, x0);
        if (!Double.isNaN(f0) && Math.abs(f0) <= tolerance) {
            return Double.valueOf(x0);
        }
        double x1 = x0 == 0 ? 1 : x0 * 1.01;
        double f1 = miss(sheet, row, column, target, changeRow, changeColumn, x1);
        // the ends of an interval the target lies in, once one is known
        double lo = Double.NaN;
        double hi = Double.NaN;
        double flo = 0;
        for (int i = 0; i < MAX_TRIES; i++) {
            if (Double.isNaN(f1)) {
                break;
            }
            if (Math.abs(f1) <= tolerance) {
                return Double.valueOf(x1);
            }
            if (Double.isNaN(lo) && !Double.isNaN(f0) && (f0 < 0) != (f1 < 0)) {
                lo = x0;
                flo = f0;
                hi = x1;
            }
            double next;
            if (!Double.isNaN(lo)) {
                next = (lo + hi) / 2;
            } else if (!Double.isNaN(f0) && f1 != f0) {
                next = x1 - f1 * (x1 - x0) / (f1 - f0);
            } else {
                // the formula did not move: step further out
                next = x1 == 0 ? 1 : x1 * 2;
            }
            if (Double.isNaN(next) || Double.isInfinite(next)) {
                break;
            }
            double fn = miss(sheet, row, column, target, changeRow, changeColumn, next);
            if (!Double.isNaN(lo) && !Double.isNaN(fn)) {
                if (Math.abs(fn) <= tolerance) {
                    return Double.valueOf(next);
                }
                if ((fn < 0) == (flo < 0)) {
                    lo = next;
                    flo = fn;
                } else {
                    hi = next;
                }
                if (Math.abs(hi - lo) <= Math.max(1e-12, Math.abs(next) * 1e-15)) {
                    // a step of the formula lies here, and the target between its two sides
                    break;
                }
                continue;
            }
            x0 = x1;
            f0 = f1;
            x1 = next;
            f1 = fn;
        }
        sheet.setCellValue(changeRow, changeColumn, original);
        return null;
    }

    // how far the formula is from the target with x in the changed cell; NaN for no number
    private static double miss(Sheet sheet, int row, int column, double target, int changeRow, int changeColumn,
            double x) {
        sheet.setCellValue(changeRow, changeColumn, Double.valueOf(x));
        Object v = sheet.getCellValue(row, column);
        if (!(v instanceof Double)) {
            return Double.NaN;
        }
        return ((Double) v).doubleValue() - target;
    }
}
