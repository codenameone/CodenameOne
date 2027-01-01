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
package com.codename1.pdf;

import java.util.ArrayList;
import java.util.List;

/// A table for [PdfLayout]. A column with the weight 0 is as wide as its longest
/// line, which is what numbers need, and the others share the rest of the width in
/// proportion to their weights. They keep a fifth of the width at least: where the columns
/// with the weight 0 need more than the rest, they shrink in proportion and their text wraps.
/// When all weights are 0 the columns fill the width in proportion to their longest lines. Cells fill the rows left to right and wrap
/// their text, also inside a word that is wider than its column. A row that does not
/// fit continues on the next page, and the header rows are repeated at the top of every
/// page the table spans, never alone at the end of one. With
/// [#setKeepRowsTogether(boolean)] a row is not split between two pages, and with
/// [#setKeepTogether(boolean)] the table is not, as for the sums of an invoice.
///
/// ```java
/// PdfDocument doc = new PdfDocument();
/// PdfLayout layout = new PdfLayout(doc, PdfPageSize.A4, 54);
/// PdfTable t = new PdfTable(1, 0, 0).setHeaderRows(1).setKeepRowsTogether(true);
/// t.addCell(new PdfParagraph("Item", PdfFont.HELVETICA_BOLD, 10), 1, 0xeeeeee);
/// t.addCell(new PdfParagraph("Qty", PdfFont.HELVETICA_BOLD, 10), 1, 0xeeeeee);
/// t.addCell(new PdfParagraph("Price", PdfFont.HELVETICA_BOLD, 10), 1, 0xeeeeee);
/// t.addCell("Consulting").addCell("12").addCell(new PdfParagraph("$1,200.00", PdfFont.HELVETICA, 10)
///         .setAlignment(PdfParagraph.ALIGN_RIGHT));
/// layout.add(t);
/// ```
@com.codename1.impl.SharedWithBackend
public final class PdfTable {
    final float[] weights;
    final List<Cell> cells = new ArrayList<Cell>();
    int headerRows;
    boolean rowsTogether;
    boolean together;
    float padding = 4;
    float borderWidth = 0.5f;
    int borderColor = 0x999999;
    PdfFont font = PdfFont.HELVETICA;
    float fontSize = 10;
    float spaceAfter = 8;

    /// A table with one column per weight. A column with the weight 0 is as wide as its
    /// longest line; the others share the rest, a fifth of the width at least, for which the columns
    /// with the weight 0 shrink. When all weights are 0 the columns fill the width.
    public PdfTable(float... columnWeights) {
        if (columnWeights == null || columnWeights.length == 0) {
            throw new IllegalArgumentException("A table needs at least one column");
        }
        weights = new float[columnWeights.length];
        for (int i = 0; i < weights.length; i++) {
            // A negative or NaN weight would place every column at NaN.
            if (!(columnWeights[i] >= 0) || columnWeights[i] == Float.POSITIVE_INFINITY) { // NOPMD LogicInversion - also rejects NaN, which every comparison fails
                throw new IllegalArgumentException("Column weights must be finite and not negative");
            }
            weights[i] = columnWeights[i];
        }
    }

    /// The number of leading rows that form the header; 0 by default.
    public PdfTable setHeaderRows(int rows) {
        this.headerRows = rows;
        return this;
    }

    /// Whether a row that does not fit on the page moves to the next one whole,
    /// instead of being split between the two. Only a row higher than a page,
    /// less the header above it, is split then. False by default.
    public PdfTable setKeepRowsTogether(boolean keep) {
        this.rowsTogether = keep;
        return this;
    }

    /// Whether the table moves to the next page whole when it does not fit on this
    /// one. Only a table higher than a page is split then. False by default.
    public PdfTable setKeepTogether(boolean keep) {
        this.together = keep;
        return this;
    }

    /// The space between a cell's border and its text; 4 points by default.
    public PdfTable setCellPadding(float points) {
        this.padding = points;
        return this;
    }

    /// The width and color of the cell borders; a width of 0 draws none.
    public PdfTable setBorder(float width, int rgb) {
        this.borderWidth = width;
        this.borderColor = rgb;
        return this;
    }

    /// The font of cells added as plain strings.
    public PdfTable setFont(PdfFont font, float size) {
        this.font = font;
        this.fontSize = size;
        return this;
    }

    /// The space below the table; 8 points by default.
    public PdfTable setSpaceAfter(float points) {
        this.spaceAfter = points;
        return this;
    }

    /// Adds a cell of plain text in the table's font.
    public PdfTable addCell(String text) {
        return addCell(new PdfParagraph(text, font, fontSize), 1, -1);
    }

    /// Adds a cell holding `paragraph`.
    public PdfTable addCell(PdfParagraph paragraph) {
        return addCell(paragraph, 1, -1);
    }

    /// Adds a cell spanning `colspan` columns, filled with `backgroundRgb`,
    /// or transparent when it is negative.
    public PdfTable addCell(PdfParagraph paragraph, int colspan, int backgroundRgb) {
        cells.add(new Cell(paragraph, Math.max(1, Math.min(colspan, weights.length)), backgroundRgb));
        return this;
    }

    static final class Cell {
        final PdfParagraph paragraph;
        final int colspan;
        final int background;

        Cell(PdfParagraph paragraph, int colspan, int background) {
            this.paragraph = paragraph;
            this.colspan = colspan;
            this.background = background;
        }
    }

    /// The left edges of the columns from `left` on, and the right edge of the last one.
    float[] columnEdges(float left, float width) {
        float[] widths = new float[weights.length];
        float total = 0;
        float fixed = 0;
        for (List<Cell> row : rows()) {
            int col = 0;
            for (Cell c : row) {
                if (c.colspan == 1 && weights[col] == 0) {
                    widths[col] = Math.max(widths[col], c.paragraph.longestLine() + 2 * padding);
                }
                col += c.colspan;
            }
        }
        widenForSpans(widths);
        for (int i = 0; i < weights.length; i++) {
            total += weights[i];
            fixed += widths[i];
        }
        // The text of the other columns keeps a fifth of the width at least. Without others the
        // columns fill the table in proportion to what is in them.
        float room = total > 0 ? width * 0.8f : width;
        float scale = fixed > 0 && (fixed > room || total == 0) ? room / fixed : 1;
        float rest = width - fixed * scale;
        float[] edges = new float[weights.length + 1];
        edges[0] = left;
        for (int i = 0; i < weights.length; i++) {
            float w = weights[i] > 0 ? rest * weights[i] / total
                    : fixed > 0 || total > 0 ? widths[i] * scale : width / weights.length;
            edges[i + 1] = edges[i] + w;
        }
        return edges;
    }

    /// Gives columns of the weight 0 what a cell over several of them needs beyond the widths they
    /// have from the cells of one column. A span with a column that has a weight takes it from that one.
    private void widenForSpans(float[] widths) {
        for (List<Cell> row : rows()) {
            int col = 0;
            for (Cell c : row) {
                float have = 0;
                boolean measured = c.colspan > 1;
                for (int i = col; i < col + c.colspan; i++) {
                    have += widths[i];
                    measured &= weights[i] == 0;
                }
                float missing = measured ? c.paragraph.longestLine() + 2 * padding - have : 0;
                if (missing > 0) {
                    for (int i = col; i < col + c.colspan; i++) {
                        widths[i] += missing / c.colspan;
                    }
                }
                col += c.colspan;
            }
        }
    }

    /// The cells grouped into rows.
    List<List<Cell>> rows() {
        List<List<Cell>> rows = new ArrayList<List<Cell>>();
        List<Cell> row = new ArrayList<Cell>();
        int used = 0;
        for (int i = 0; i < cells.size(); i++) { // NOPMD ForLoopCanBeForeach - indexed like the surrounding decoder loops
            Cell c = cells.get(i);
            if (used + c.colspan > weights.length) {
                rows.add(row);
                row = new ArrayList<Cell>();
                used = 0;
            }
            row.add(c);
            used += c.colspan;
            if (used == weights.length) {
                rows.add(row);
                row = new ArrayList<Cell>();
                used = 0;
            }
        }
        if (!row.isEmpty()) {
            rows.add(row);
        }
        return rows;
    }
}
