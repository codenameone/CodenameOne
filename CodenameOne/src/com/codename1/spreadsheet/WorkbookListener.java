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

/// Told about every edit to a workbook's cells and rows, as it happens, so a caller
/// can mirror the workbook elsewhere: a collaborative replica, an autosave, an audit log.
/// Loading a workbook fires nothing, nor does recalculation: only edits.
public interface WorkbookListener {
    /// A cell's value or formula was set or cleared.
    ///
    /// #### Parameters
    ///
    /// - `sheet`: the sheet
    ///
    /// - `row`: the cell's row
    ///
    /// - `column`: the cell's column
    void cellEdited(Sheet sheet, int row, int column);

    /// Rows or columns were inserted or removed.
    ///
    /// #### Parameters
    ///
    /// - `sheet`: the sheet
    ///
    /// - `rows`: true for rows, false for columns
    ///
    /// - `at`: the first row or column affected
    ///
    /// - `delta`: how many were inserted, negative for how many were removed
    void structureChanged(Sheet sheet, boolean rows, int at, int delta);
}
