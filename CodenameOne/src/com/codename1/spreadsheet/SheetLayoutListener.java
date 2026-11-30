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

/// Told when the layout of a sheet changes: a column given a width, set back to the default
/// width, or restored by undo, cells merged or split, and the sheets of the workbook added, removed,
/// renamed or moved, and rows or columns hidden or shown. Loading a workbook tells nothing. Columns that move because
/// columns were inserted or removed keep their widths and are not reported one by one: a
/// `WorkbookListener` hears of the insert or removal.
public interface SheetLayoutListener {
    /// The width of a column of `sheet` changed; `Sheet.getColumnWidth` has the new one.
    ///
    /// #### Parameters
    ///
    /// - `sheet`: the sheet
    ///
    /// - `column`: the column
    void columnWidthChanged(Sheet sheet, int column);

    /// The merged regions of `sheet` changed: cells were merged or split, by an edit or by
    /// undo. A merge that moves because rows or columns were inserted is not reported.
    ///
    /// #### Parameters
    ///
    /// - `sheet`: the sheet
    void mergesChanged(Sheet sheet);

    /// The workbook's sheets changed: one was added, removed, renamed or moved.
    ///
    /// #### Parameters
    ///
    /// - `workbook`: the workbook
    void sheetsChanged(Workbook workbook);

    /// Rows or columns of `sheet` were hidden or shown, or a row was given another height, by
    /// an edit or by undo. Rows and columns that move because others were inserted or removed stay hidden and are not
    /// reported.
    ///
    /// #### Parameters
    ///
    /// - `sheet`: the sheet
    void visibilityChanged(Sheet sheet);
}
