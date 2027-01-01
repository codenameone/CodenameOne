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

/// What a sheet stores for one cell.
final class Cell {
    static final byte CLEAN = 0;
    static final byte DIRTY = 1;
    /// On the recalculation stack, waiting for the cells it reads.
    static final byte VISITING = 2;

    /// A Double, String, Boolean or CellError, or null for an empty cell. For a formula this
    /// is its last result: the one the file stored, until the formula is calculated here.
    Object value;
    /// The parsed formula, null for a plain value and for a formula that could not be parsed.
    Node formula;
    /// The formula as text in the Excel dialect without the equals sign. Kept verbatim for a
    /// formula that could not be parsed, so that it is written back as it was read.
    String formulaText;
    /// Index into the workbook's number formats, 0 being General.
    int format;
    /// Index into the workbook's cell styles, 0 being the plain style.
    int style;
    byte state;
    /// For a formula that could not be read: whether its text is OpenDocument syntax.
    boolean odsSyntax;
    /// The formula reads cells its text does not name (INDIRECT, OFFSET) or changes by itself
    /// (NOW, RAND), so it is calculated again after every edit.
    boolean alwaysDirty;
    /// Written in the file as an array formula: evaluated without implicit intersection.
    boolean arrayFormula;
    /// A formula an XLSX file stored without the array mark: Excel opens it with an @ where a
    /// function wanting one value is given a range, so the range is met at the cell's row.
    boolean implicit;
    /// The last calculation took an array where one value is wanted; written as an array
    /// formula so Excel calculates it the same way.
    boolean spreads;
    /// Whether spreads has been worked out: a formula read from a file keeps its cached value
    /// and is not calculated until something it reads changes.
    boolean spreadsKnown;
    /// The rows and columns an array formula fills, on the cell that holds it; 1 by 1 for a
    /// formula of one cell.
    // a note on the cell and where the cell links to; both move with the cell
    String comment;
    // the comment thread and the legacy text it was folded into; the thread is live only while
    // comment still equals that text
    ThreadedComment[] thread;
    String threadText;
    String link;
    // a link's tooltip and display text as read, name and value pairs, or a link with no
    // target that only shows them; dropped when the link changes
    String[] linkAttributes;
    // the comment as the XLSX source wrote it: its text element with the formatting runs, the
    // plain text that was read from it and its author; used while comment still equals it
    String commentRich;
    String commentRichText;
    String commentAuthor;
    // the source comment's markup after its text (its box), kept with the unchanged text
    String commentTail;
    // the whole `si` element of the rich shared string (runs, phonetic guides) this cell was
    // read with; it belongs to this cell alone, is dropped when a value is stored into it and
    // is used only while value still equals richText
    String rich;
    String richText;
    int arrayRows = 1;
    int arrayCols = 1;
    /// On the other cells an array formula fills: the cell that holds it. Their values are
    /// the elements of its result.
    Cell arrayAnchor;
    /// On a formula that is not an array formula: its result is an array, spilled into the
    /// `arrayRows` by `arrayCols` cells from this one, as Excel's dynamic arrays spill.
    boolean dynamic;
    /// On a cell a spill filled: there was none before, so it goes when the spill does.
    boolean filler;

    /// Whether this cell is one an array formula of several cells fills, other than its own.
    boolean isArrayMember() {
        Cell a = arrayAnchor;
        if (a == null || a.formula == null || !a.arrayFormula && !a.dynamic || a.sheet != sheet) { //NOPMD CompareObjectsWithEquals - a sheet is an identity
            return false;
        }
        int dr = row - a.row;
        int dc = col - a.col;
        return dr >= 0 && dc >= 0 && dr < a.arrayRows && dc < a.arrayCols && (dr > 0 || dc > 0);
    }
    // the format came from a typed formula such as =TODAY(), and goes when the formula does
    boolean autoFormat;
    // calls a function this package does not have: the value its file stored stands until
    // something it reads changes
    boolean keepsCached;
    // found to read itself, directly or through others, while it was being calculated
    boolean circular;
    /// The references the formula names, found when first needed.
    Ref[] refs;

    // where a formula cell is; kept up to date when rows and columns move
    Sheet sheet;
    int row;
    int col;

    Cell(Sheet sheet, int row, int col) {
        this.sheet = sheet;
        this.row = row;
        this.col = col;
    }

    boolean isFormula() {
        return formulaText != null;
    }

    // the live comment thread, or null when the cell has none or its comment was changed since
    ThreadedComment[] liveThread() {
        return thread != null && comment != null && comment.equals(threadText) ? thread : null;
    }
}
