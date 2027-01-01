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

import com.codename1.ui.CodeEditor;
import com.codename1.ui.Component;
import com.codename1.ui.Font;
import com.codename1.ui.Graphics;
import com.codename1.ui.Transform;
import com.codename1.ui.plaf.Style;
import com.codename1.ui.table.DataGrid;
import com.codename1.ui.table.DefaultGridCellEditor;
import com.codename1.ui.table.DefaultGridCellRenderer;
import com.codename1.ui.table.GridCell;
import com.codename1.ui.table.GridCellStyler;
import com.codename1.ui.table.GridColumn;

/// How a grid shows and edits the cells of a sheet. A column of a grid has one formatter,
/// and a column of a sheet has a format for each cell: the total under a column of counts
/// is money. These read the cell itself.
final class SheetCells {
    private static final String SHOWN = "cn1.spreadsheet.shown";

    private SheetCells() {
    }

    /// The sheet row a cell of the grid shows, or -1 for a group row, a tree, or a grid
    /// that shows some other model with these columns.
    static int sheetRow(Sheet sheet, GridCell cell) {
        return cell.isGroupRow() ? -1 : sheetRow(sheet, cell.getGrid(), cell.getRow());
    }

    static int sheetRow(Sheet sheet, DataGrid grid, int viewRow) {
        if (grid == null || grid.getTableModel() != sheet) { //NOPMD CompareObjectsWithEquals - the same model, not an equal one
            return -1;
        }
        int row = grid.getModelRow(viewRow);
        return row < 0 ? -1 : row + sheet.headerRows();
    }

    /// The text a grid paints for a row it shows, or null where the column's formatter
    /// decides.
    static String text(Sheet sheet, DataGrid grid, int viewRow, GridColumn column) {
        int row = sheetRow(sheet, grid, viewRow);
        return row < 0 ? null : sheet.getCellText(row, column.getModelColumn());
    }

    /// Paints each cell in its own number format, text size and borders.
    static final class Renderer extends DefaultGridCellRenderer {
        // the size the theme's font stands for: a cell of 22 points paints twice as large
        private static final int THEME_POINTS = 11;
        private final Sheet sheet;

        Renderer(Sheet sheet) {
            this.sheet = sheet;
        }

        private CellStyle look(GridCell cell) {
            int row = cell.isGroupRow() ? -1 : sheetRow(sheet, cell);
            return row < 0 ? CellStyle.DEFAULT : sheet.getEffectiveCellStyle(row, cell.getColumn().getModelColumn());
        }

        // A size is drawn relative to the theme's font, which stands for the workbook's
        // default, so a sheet reads at the size the theme chose and larger text stays in
        // proportion. The font's name is kept and saved; a cell is painted in the theme's face,
        // since a device has no font of every name a file may carry.
        @Override
        protected Font font(GridCell cell) {
            Font f = super.font(cell);
            int points = look(cell).getFontSize();
            if (points <= 0 || points == THEME_POINTS || !f.isTTFNativeFont()) {
                return f;
            }
            float px = f.getPixelSize() > 0 ? f.getPixelSize() : f.getHeight();
            return f.derive(Math.max(4f, px * points / THEME_POINTS), f.getStyle());
        }

        @Override
        public void paint(Graphics g, GridCell cell, int x, int y, int width, int height) {
            CellStyle look = look(cell);
            if (!cell.isGroupRow() && shownFormula(cell) != null
                    && cell.getColumn().resolveKind(cell.getValue()) == GridColumn.Kind.BOOLEAN) {
                // the grid paints such a cell as a check box without asking for its text
                paintFormula(g, cell, look, x, y, width, height);
            } else if (look.getRotation() == 0 || cell.isGroupRow() || !paintTurned(g, cell, look, x, y, width, height)) {
                super.paint(g, cell, x, y, width, height);
            }
            int sides = look.getBorders();
            if (sides == 0) {
                return;
            }
            // automatic borders in the text colour of the theme, so they read in light and dark
            int color = g.getColor();
            g.setColor(cell.getStyle().getFgColor());
            if ((sides & CellStyle.BORDER_TOP) != 0) {
                g.drawLine(x, y, x + width - 1, y);
            }
            if ((sides & CellStyle.BORDER_BOTTOM) != 0) {
                g.drawLine(x, y + height - 1, x + width - 1, y + height - 1);
            }
            if ((sides & CellStyle.BORDER_LEFT) != 0) {
                g.drawLine(x, y, x, y + height - 1);
            }
            if ((sides & CellStyle.BORDER_RIGHT) != 0) {
                g.drawLine(x + width - 1, y, x + width - 1, y + height - 1);
            }
            g.setColor(color);
        }

        private Font turnedFont(GridCell cell, CellStyle look) {
            return styledFont(font(cell), (look.isBold() ? GridCellStyler.BOLD : 0) | (look.isItalic() ? GridCellStyler.ITALIC : 0));
        }

        private static int textColor(GridCell cell) {
            GridCellStyler styler = cell.getColumn().getStyler();
            int c = styler == null ? -1 : styler.getTextColor(cell.getGrid(), cell.getRow(), cell.getColumn());
            return c < 0 ? cell.getStyle().getFgColor() : c;
        }

        // text with the lines under and through it, where the grid puts them on level text
        private static void drawLined(Graphics g, Font f, CellStyle look, String text, int x, int y) {
            g.drawString(text, x, y);
            int w = f.stringWidth(text);
            if (look.isUnderline()) {
                int uy = y + f.getAscent() + 1;
                g.drawLine(x, uy, x + w, uy);
            }
            if (look.isStrikethrough()) {
                int sy = y + f.getAscent() * 2 / 3;
                g.drawLine(x, sy, x + w, sy);
            }
        }

        private void paintFormula(Graphics g, GridCell cell, CellStyle look, int x, int y, int width, int height) {
            Font f = turnedFont(cell, look);
            int oldColor = g.getColor();
            int[] clip = g.getClip();
            g.clipRect(x, y, width, height);
            g.setFont(f);
            g.setColor(textColor(cell));
            drawLined(g, f, look, shownFormula(cell), x + cell.getStyle().getPaddingLeftNoRTL(), y + (height - f.getHeight()) / 2);
            g.setClip(clip);
            g.setColor(oldColor);
        }

        // the formula the cell shows in the formula view, or null for a cell that shows its value
        private String shownFormula(GridCell cell) {
            int row = sheet.isFormulasShown() && !cell.isGroupRow() ? sheetRow(sheet, cell) : -1;
            return row < 0 ? null : sheet.getCellFormula(row, cell.getColumn().getModelColumn());
        }

        // Turned or stacked text, centred in the cell. Answers false where the device cannot
        // turn what it draws, so the text is painted level rather than not at all.
        private boolean paintTurned(Graphics g, GridCell cell, CellStyle look, int x, int y, int width, int height) {
            String text = text(cell);
            if (text == null || text.length() == 0) {
                return true;
            }
            Font f = turnedFont(cell, look);
            int color = textColor(cell);
            int oldColor = g.getColor();
            g.setFont(f);
            g.setColor(color);
            int lineH = f.getHeight();
            if (look.getRotation() == CellStyle.ROTATION_STACKED) {
                int lines = Math.max(1, Math.min(text.length(), height / Math.max(1, lineH)));
                int ty = y + (height - lines * lineH) / 2;
                for (int i = 0; i < lines; i++) {
                    String ch = text.substring(i, i + 1);
                    drawLined(g, f, look, ch, x + (width - f.stringWidth(ch)) / 2, ty + i * lineH);
                }
                g.setColor(oldColor);
                return true;
            }
            if (!g.isTransformSupported()) {
                g.setColor(oldColor);
                return false;
            }
            Transform saved = g.getTransform();
            Transform t = saved.copy();
            float cx = x + width / 2f;
            float cy = y + height / 2f;
            // positive angles turn counter-clockwise, which is negative on a y-down screen
            t.rotate((float) (-look.getRotation() * Math.PI / 180), cx, cy);
            g.setTransform(t);
            drawLined(g, f, look, text, (int) (cx - f.stringWidth(text) / 2f), (int) (cy - lineH / 2f));
            g.setTransform(saved);
            g.setColor(oldColor);
            return true;
        }

        @Override
        protected String text(GridCell cell) {
            String f = shownFormula(cell);
            if (f != null) {
                return f;
            }
            String text = cell.isGroupRow() ? null : SheetCells.text(sheet, cell.getGrid(), cell.getRow(), cell.getColumn());
            return text == null ? super.text(cell) : text;
        }
    }

    // Grey or black text on a cell with no fill, as a spreadsheet saved with an explicit black
    // default font has on every cell, turns into the theme's own text colour when it would barely
    // show on the theme's background: black on a dark sheet reads as the theme's light text, as
    // Numbers shows it. A colour with a hue (a link's blue, a red total) is the author's and kept.
    // Plain black is automatic in every theme: files name it for text nobody gave a colour.
    static int legibleOnTheme(int color, int background) {
        if (color <= 0) {
            return -1;
        }
        int r = (color >> 16) & 0xff;
        int g = (color >> 8) & 0xff;
        int b = color & 0xff;
        int max = Math.max(r, Math.max(g, b));
        int min = Math.min(r, Math.min(g, b));
        if (max - min > 40) {
            return color;
        }
        int luma = r * 299 + g * 587 + b * 114;
        int bg = ((background >> 16) & 0xff) * 299 + ((background >> 8) & 0xff) * 587 + (background & 0xff) * 114;
        return Math.abs(luma - bg) < 100000 ? -1 : color;
    }

    /// Gives each cell of a grid the look of its sheet cell's style.
    static final class Styler implements GridCellStyler {
        private final Sheet sheet;

        Styler(Sheet sheet) {
            this.sheet = sheet;
        }

        private CellStyle look(DataGrid grid, int viewRow, GridColumn column) {
            int row = sheetRow(sheet, grid, viewRow);
            return row < 0 ? CellStyle.DEFAULT : sheet.getEffectiveCellStyle(row, column.getModelColumn());
        }

        @Override
        public int getTextStyle(DataGrid grid, int row, GridColumn column) {
            CellStyle s = look(grid, row, column);
            return (s.isBold() ? BOLD : 0) | (s.isItalic() ? ITALIC : 0) | (s.isUnderline() ? UNDERLINE : 0)
                    | (s.isStrikethrough() ? STRIKETHROUGH : 0) | (s.isWrap() ? WRAP : 0);
        }

        @Override
        public int getTextColor(DataGrid grid, int row, GridColumn column) {
            CellStyle look = look(grid, row, column);
            int sheetRow = sheetRow(sheet, grid, row);
            // a colour the number format names, the red of a negative, wins over the font's
            int formatColor = sheetRow < 0 ? -1 : sheet.formatColor(sheetRow, column.getModelColumn());
            int color = formatColor >= 0 ? formatColor : look.getTextColor();
            int fill = look.getFillColor();
            if (color < 0 && fill >= 0) {
                // automatic text on a filled cell reads against the fill, not
                // the theme: dark on a light fill even in a dark theme
                int r = (fill >> 16) & 0xff;
                int g = (fill >> 8) & 0xff;
                int b = fill & 0xff;
                return r * 299 + g * 587 + b * 114 > 128000 ? 0x1f2328 : 0xffffff;
            }
            if (fill < 0) {
                return legibleOnTheme(color, grid.getUnselectedStyle().getBgColor());
            }
            return color;
        }

        @Override
        public int getFillColor(DataGrid grid, int row, GridColumn column) {
            return look(grid, row, column).getFillColor();
        }

        @Override
        public int getAlignment(DataGrid grid, int row, GridColumn column) {
            switch (look(grid, row, column).getAlignment()) {
                case CellStyle.ALIGN_LEFT:
                    return Component.LEFT;
                case CellStyle.ALIGN_CENTER:
                    return Component.CENTER;
                case CellStyle.ALIGN_RIGHT:
                    return Component.RIGHT;
                default:
                    return -1;
            }
        }

        @Override
        public int getVerticalAlignment(DataGrid grid, int row, GridColumn column) {
            switch (look(grid, row, column).getVerticalAlignment()) {
                case CellStyle.VALIGN_TOP:
                    return Component.TOP;
                case CellStyle.VALIGN_MIDDLE:
                    return Component.CENTER;
                default:
                    // bottom is every cell's default; in a row one line high the grid's own
                    // centring reads the same and keeps unstyled sheets as they were
                    return grid.getRowHeightMM(row) > 0 || mergedSize(sheet, grid, row, column)[0] > 1 ? Component.BOTTOM : -1;
            }
        }
    }

    // the rows and columns of the merged cell at a view cell, {1, 1} for one on its own
    private static int[] mergedSize(Sheet sheet, DataGrid grid, int viewRow, GridColumn column) {
        int row = column == null ? -1 : sheetRow(sheet, grid, viewRow);
        int m = row < 0 ? -1 : sheet.findMergedRegion(row, column.getModelColumn());
        if (m < 0) {
            return new int[] {1, 1};
        }
        int[] r = sheet.getMergedRegion(m);
        return new int[] {r[2] - r[0] + 1, r[3] - r[1] + 1};
    }

    /// Edits what a spreadsheet edits: the formula of a cell that has one, and otherwise the
    /// whole value and not its formatted text, which may have fewer digits. A field left as
    /// it was opened writes nothing.
    static final class Editor extends DefaultGridCellEditor {
        private final Sheet sheet;

        Editor(Sheet sheet) {
            this.sheet = sheet;
        }

        @Override
        public Component createEditor(DataGrid grid, GridCell cell) {
            int row = sheetRow(sheet, cell);
            if (row < 0) {
                return super.createEditor(grid, cell);
            }
            int column = cell.getColumn().getModelColumn();
            GridColumn.Kind kind = cell.getColumn().resolveKind(cell.getValue());
            boolean picks = kind == GridColumn.Kind.DATE || kind == GridColumn.Kind.BOOLEAN
                    || kind == GridColumn.Kind.CHOICE;
            if (picks && sheet.getCellFormula(row, column) == null) {
                return super.createEditor(grid, cell);
            }
            String text = sheet.editText(row, column);
            FormulaEditing.CellEditor ed = new FormulaEditing.CellEditor();
            // the theme's cell editor look, as every other cell editor of the grid has,
            // rather than the code editor's own light one. Its spacing stays: a text field's
            // padding is taller than a row of the grid, and left the text no room
            Style spacing = new Style(ed.getUnselectedStyle());
            ed.setUIID("DataGridEditor");
            ed.getAllStyles().setPaddingUnit(Style.UNIT_TYPE_PIXELS);
            ed.getAllStyles().setPadding(spacing.getPaddingTop(), spacing.getPaddingBottom(),
                    spacing.getPaddingLeftNoRTL(), spacing.getPaddingRightNoRTL());
            ed.getAllStyles().setMarginUnit(Style.UNIT_TYPE_PIXELS);
            ed.getAllStyles().setMargin(spacing.getMarginTop(), spacing.getMarginBottom(),
                    spacing.getMarginLeftNoRTL(), spacing.getMarginRightNoRTL());
            // a screen reader reads the field typed into by the cell it edits
            StringBuilder address = new StringBuilder();
            FormulaParser.appendColumn(address, column);
            ed.setAccessibilityText(address.append(row + 1).toString());
            ed.setText(text);
            ed.setCursorPosition(text.length());
            ed.putClientProperty(SHOWN, text);
            int[] size = mergedSize(sheet, grid, cell.getRow(), cell.getColumn());
            FormulaEditing editing = new FormulaEditing(sheet, grid, ed, text, new Commit(size, grid, ed, true), new Commit(size, grid, ed, false));
            editing.enterWithArrows();
            ed.setEditing(editing);
            return ed;
        }

        @Override
        public Object getEditorValue(Component editor, GridCell cell) {
            Object shown = editor.getClientProperty(SHOWN);
            if (!(shown instanceof String) || !(editor instanceof FormulaEditing.CellEditor)) {
                return super.getEditorValue(editor, cell);
            }
            String text = ((FormulaEditing.CellEditor) editor).currentText();
            // the value the cell has is the answer that writes nothing
            return shown.equals(text) ? cell.getValue() : text;
        }
    }

    /// Ends a cell's edit. Entered with Enter or Down it goes on to the cell below, with Up to
    /// the one above, with Tab to the next one and with Shift+Tab back, as a spreadsheet does: the grid only entered the text, and
    /// the next value typed replaced the one just entered in the same cell. The grid ignores a
    /// cell outside it, so the last row and column stay where they are.
    private static final class Commit implements Runnable {
        private final DataGrid grid;
        private final FormulaEditing.CellEditor editor;
        private final boolean commit;
        // the cell edited is this many rows and columns
        private final int[] size;

        Commit(int[] size, DataGrid grid, FormulaEditing.CellEditor editor, boolean commit) {
            this.size = size;
            this.grid = grid;
            this.editor = editor;
            this.commit = commit;
        }

        @Override
        public void run() {
            if (!commit) {
                grid.cancelEdit();
                return;
            }
            int row = grid.getSelectedRow();
            int column = grid.getSelectedColumn();
            FormulaEditing editing = editor.getEditing();
            int key = editing == null ? 0 : editing.committedBy();
            grid.commitEdit();
            if (grid.isEditing() || row < 0) {
                return;
            }
            if (key == CodeEditor.KEY_ENTER || key == CodeEditor.KEY_DOWN) {
                // past the cells under a merge, each of which selects the merge again
                for (int i = 1; i <= size[0] && grid.getSelectedRow() == row; i++) {
                    grid.setSelectedCell(row + i, column);
                }
            } else if (key == CodeEditor.KEY_UP) {
                grid.setSelectedCell(row - 1, column);
            } else if (key == CodeEditor.KEY_TAB) {
                for (int i = 1; i <= size[1] && grid.getSelectedColumn() == column; i++) {
                    grid.setSelectedCell(row, column + i);
                }
            } else if (key == CodeEditor.KEY_BACK_TAB) {
                grid.setSelectedCell(row, column - 1);
            }
        }
    }
}
