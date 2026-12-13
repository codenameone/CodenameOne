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
package com.codenameone.office.edit;

import com.codename1.spreadsheet.Sheet;
import com.codename1.spreadsheet.SheetSparkline;
import com.codename1.ui.FontImage;
import com.codename1.ui.Graphics;
import com.codename1.ui.table.DataGrid;
import com.codenameone.office.commands.Ask;
import com.codenameone.office.commands.CommandSet;
import com.codenameone.office.commands.OfficeCommand;

import java.util.List;

/// Sparklines in Sheets: the Insert > Sparkline commands, which put a small chart of a row or
/// column of values into the selected cell, and the drawing of each inside its cell.
final class SheetSparklines {
    private static final String[] IDS = {"sparkline.line", "sparkline.column", "sparkline.winLoss"};
    private static final String[] NAMES = {"Line sparkline", "Column sparkline", "Win/loss sparkline"};
    private static final char[] ICONS = {FontImage.MATERIAL_SHOW_CHART, FontImage.MATERIAL_BAR_CHART,
        FontImage.MATERIAL_EXPOSURE};

    private final ChartGrid grid;

    private SheetSparklines(ChartGrid grid) {
        this.grid = grid;
    }

    static void register(CommandSet set, DataGrid grid) {
        if (grid instanceof ChartGrid) {
            new SheetSparklines((ChartGrid) grid).add(set);
        }
    }

    private void add(CommandSet set) {
        OfficeCommand.Check cell = () -> SheetData.selectedRow(grid) >= 0 && grid.getSelectedColumn() >= 0;
        for (int i = 0; i < IDS.length; i++) {
            final int type = i;
            // the argument is the values, "A1:D1"; without one the user is asked, offered the
            // numbers left of the cell
            set.add(new OfficeCommand(IDS[i], "Insert", "Sparkline", NAMES[i], ICONS[i], a -> told(insert(type, null)))
                    .arg("Values: A1:D1", spec -> insert(type, spec)).enabledWhen(cell, "Select the cell to draw the sparkline in"));
        }
        set.add(new OfficeCommand("sparkline.remove", "Insert", "Sparkline", "Remove sparkline",
                FontImage.MATERIAL_DELETE, a -> remove()).enabledWhen(() -> at() >= 0,
                "Select a cell with a sparkline"));
    }

    // the index of the sparkline in the selected cell; -1 for none
    private int at() {
        int row = SheetData.selectedRow(grid);
        int column = grid.getSelectedColumn();
        List<SheetSparkline> all = grid.getSheet().getSparklines();
        for (int i = 0; i < all.size(); i++) {
            if (all.get(i).getRow() == row && all.get(i).getColumn() == column) {
                return i;
            }
        }
        return -1;
    }

    private static void told(String why) {
        if (why != null) {
            Ask.tell("Sparkline", why);
        }
    }

    // null when it was put in, otherwise why not
    String insert(int type, String arg) {
        int row = SheetData.selectedRow(grid);
        int column = grid.getSelectedColumn();
        if (row < 0 || column < 0) {
            return "Select the cell to draw the sparkline in";
        }
        Sheet sheet = grid.getSheet();
        String spec = arg;
        if (spec == null || spec.trim().length() == 0) {
            spec = Ask.value("Sparkline", "Values (such as A1:D1)", suggestion(sheet, row, column));
            if (spec == null) {
                return null;
            }
        }
        int[] block = block(spec.trim());
        if (block.length == 0) {
            return "Not a block of cells: " + spec;
        }
        SheetSparkline made = new SheetSparkline(type, row, column, block[0], block[1], block[2], block[3]);
        List<SheetSparkline> all = sheet.getSparklines();
        int old = at();
        if (old >= 0) {
            all.set(old, made);
        } else {
            all.add(made);
        }
        sheet.setSparklines(all);
        grid.repaint();
        return null;
    }

    private void remove() {
        int i = at();
        if (i >= 0) {
            List<SheetSparkline> all = grid.getSheet().getSparklines();
            all.remove(i);
            grid.getSheet().setSparklines(all);
            grid.repaint();
        }
    }

    // the run of numbers left of the cell, as Excel offers it; else the run above it
    static String suggestion(Sheet sheet, int row, int column) {
        int c = column - 1;
        while (c >= 0 && sheet.getCellValue(row, c) instanceof Number) {
            c--;
        }
        if (c < column - 2) {
            return MacroRecorder.address(row, c + 1) + ":" + MacroRecorder.address(row, column - 1);
        }
        int r = row - 1;
        while (r >= 0 && sheet.getCellValue(r, column) instanceof Number) {
            r--;
        }
        if (r < row - 2) {
            return MacroRecorder.address(r + 1, column) + ":" + MacroRecorder.address(row - 1, column);
        }
        return "";
    }

    // "A1:D1" or "A1" as first row, first column, last row, last column; empty for anything else
    static int[] block(String spec) {
        int colon = spec.indexOf(':');
        int[] a = Sheet.parseAddress(colon < 0 ? spec : spec.substring(0, colon));
        int[] b = colon < 0 ? a : Sheet.parseAddress(spec.substring(colon + 1));
        if (a.length < 2 || b.length < 2) {
            return new int[0];
        }
        return new int[] {Math.min(a[0], b[0]), Math.min(a[1], b[1]), Math.max(a[0], b[0]), Math.max(a[1], b[1])};
    }

    /// Draws `values` as a sparkline of `type` into the rectangle; NaN values are gaps.
    static void draw(Graphics g, int type, int color, boolean markers, double[] values, int x, int y, int w,
            int h) {
        int n = values.length;
        if (n == 0 || w < 6 || h < 4) {
            return;
        }
        int pad = Math.max(2, h / 8);
        int left = x + pad;
        int top = y + pad;
        int width = w - 2 * pad;
        int height = h - 2 * pad;
        double min = Double.POSITIVE_INFINITY;
        double max = Double.NEGATIVE_INFINITY;
        for (double v : values) {
            if (!Double.isNaN(v)) {
                min = Math.min(min, v);
                max = Math.max(max, v);
            }
        }
        if (min > max) {
            return;
        }
        int keep = g.getColor();
        boolean aa = g.isAntiAliased();
        g.setAntiAliased(true);
        g.setColor(color);
        if (type == SheetSparkline.LINE) {
            double span = max == min ? 1 : max - min;
            int px = -1;
            int py = -1;
            for (int i = 0; i < n; i++) {
                if (Double.isNaN(values[i])) {
                    px = -1;
                    continue;
                }
                int cx = left + (n == 1 ? width / 2 : (int) ((long) width * i / (n - 1)));
                int cy = top + height - (int) Math.round((values[i] - min) / span * height);
                if (px >= 0) {
                    g.drawLine(px, py, cx, cy);
                    g.drawLine(px, py + 1, cx, cy + 1);
                }
                if (markers) {
                    g.fillArc(cx - 2, cy - 2, 5, 5, 0, 360);
                }
                px = cx;
                py = cy;
            }
        } else {
            boolean winLoss = type == SheetSparkline.WIN_LOSS;
            double lo = Math.min(0, min);
            double hi = Math.max(0, max);
            double span = hi == lo ? 1 : hi - lo;
            int zero = winLoss ? top + height / 2 : top + (int) Math.round(hi / span * height);
            int slot = Math.max(1, width / n);
            int bar = Math.max(1, slot * 3 / 4);
            for (int i = 0; i < n; i++) {
                double v = values[i];
                if (Double.isNaN(v) || winLoss && v == 0) {
                    continue;
                }
                int bx = left + i * slot + (slot - bar) / 2;
                int end = winLoss ? (v > 0 ? top : top + height) : top + (int) Math.round((hi - v) / span * height);
                g.setColor(v < 0 ? 0xd00000 : color);
                g.fillRect(bx, Math.min(zero, end), bar, Math.max(1, Math.abs(end - zero)));
            }
        }
        g.setAntiAliased(aa);
        g.setColor(keep);
    }
}
