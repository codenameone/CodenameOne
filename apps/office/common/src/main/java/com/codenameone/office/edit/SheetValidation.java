/*
 * Copyright (c) 2012, Codename One and/or its affiliates. All rights reserved.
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

import com.codename1.spreadsheet.DataValidation;
import com.codename1.spreadsheet.Sheet;
import com.codename1.ui.Component;
import com.codename1.ui.FontImage;
import com.codename1.ui.table.DataGrid;
import com.codenameone.office.commands.Ask;
import com.codenameone.office.commands.CommandSet;
import com.codenameone.office.commands.OfficeCommand;
import java.util.ArrayList;
import java.util.List;

/// Data validation on a sheet: limit what may be typed into the selected cells to a list of
/// choices, a range of numbers or a length of text, and pick a cell's value from its list.
final class SheetValidation {
    private static final String[] KINDS = {"Clear rules", "List of choices", "Whole number", "Decimal number",
        "Text length"};
    private static final String HINT = "list A,B,C or list $F$1:$F$9, whole MIN MAX, decimal MIN MAX, "
            + "length MIN MAX, or clear";
    private final DataGrid grid;

    private SheetValidation(DataGrid grid) {
        this.grid = grid;
    }

    /// Adds the commands to a set.
    ///
    /// #### Parameters
    ///
    /// - `set`: the editor's commands
    /// - `grid`: the sheet's grid
    static void register(CommandSet set, DataGrid grid) {
        final SheetValidation v = new SheetValidation(grid);
        v.add(set);
        if (grid instanceof ChartGrid) {
            // a cell with a list of choices shows a drop-down button that opens them
            ((ChartGrid) grid).setListPicker(() -> v.pick(grid));
        }
    }

    private void add(CommandSet set) {
        OfficeCommand.Check cell = () -> SheetData.selection(grid).length >= 4;
        set.add(new OfficeCommand("cell.validation", "Data", "Data tools", "Data validation",
                FontImage.MATERIAL_FACT_CHECK, a -> choose(a)).arg(HINT, this::apply)
                .keywords("allowed values dropdown list restrict input").enabledWhen(cell, "Select the cells first"));
        set.add(new OfficeCommand("cell.pickFromList", "Data", "Data tools", "Pick from list",
                FontImage.MATERIAL_ARROW_DROP_DOWN_CIRCLE, a -> pick(a)).arg("one of the cell's choices", this::put)
                .keywords("dropdown choices").enabledWhen(() -> !choices().isEmpty(),
                        "The cell has no list of choices"));
    }

    private Sheet sheet() {
        return SheetData.sheetOf(grid);
    }

    private void choose(Component anchor) {
        Runnable[] acts = new Runnable[KINDS.length];
        final String[] verbs = {"clear", "list", "whole", "decimal", "length"};
        final String[] asks = {"", "The choices, separated by commas, or a range such as $F$1:$F$9",
            "The least and the most, such as 1 100", "The least and the most, such as 0 9.5",
            "The fewest and the most characters, such as 1 20"};
        for (int i = 0; i < KINDS.length; i++) {
            final int k = i;
            acts[i] = k == 0 ? () -> told(apply("clear")) : () -> {
                String v = Ask.value(KINDS[k], asks[k], "");
                if (v != null) {
                    told(apply(verbs[k] + " " + v));
                }
            };
        }
        Ask.choose(anchor, "Data validation", KINDS, -1, acts);
    }

    private static void told(String problem) {
        if (problem != null) {
            Ask.tell("Data validation", problem);
        }
    }

    // null when applied, otherwise why not
    private String apply(String v) {
        int[] r = SheetData.selection(grid);
        Sheet sh = sheet();
        if (r.length < 4 || sh == null) {
            return "Select the cells first";
        }
        String t = v == null ? "" : v.trim();
        int space = t.indexOf(' ');
        String kind = space < 0 ? t : t.substring(0, space);
        String rest = space < 0 ? "" : t.substring(space + 1).trim();
        List<DataValidation> keep = new ArrayList<DataValidation>();
        for (DataValidation d : sh.getDataValidations()) {
            if (d.getLastRow() < r[0] || d.getFirstRow() > r[2] || d.getLastColumn() < r[1]
                    || d.getFirstColumn() > r[3]) {
                keep.add(d);
            }
        }
        DataValidation rule;
        if ("clear".equalsIgnoreCase(kind)) {
            rule = null;
        } else if ("list".equalsIgnoreCase(kind)) {
            if (rest.length() == 0) {
                return "List which choices?";
            }
            rule = DataValidation.list(r[0], r[1], r[2], r[3], rest);
        } else {
            int type = "whole".equalsIgnoreCase(kind) ? DataValidation.WHOLE
                    : "decimal".equalsIgnoreCase(kind) ? DataValidation.DECIMAL
                    : "length".equalsIgnoreCase(kind) ? DataValidation.TEXT_LENGTH : -1;
            if (type < 0) {
                return "Give " + HINT;
            }
            String[] parts = Words.of(rest);
            if (parts.length != 1 && parts.length != 2) {
                return "Give the least and the most";
            }
            try {
                // one number is the most, from zero
                double lo = parts.length == 1 ? 0 : Double.parseDouble(parts[0]);
                rule = DataValidation.between(type, r[0], r[1], r[2], r[3], lo,
                        Double.parseDouble(parts[parts.length - 1]));
            } catch (NumberFormatException bad) {
                return "Not a number: " + rest;
            }
        }
        if (rule != null) {
            keep.add(rule);
        }
        sh.setDataValidations(keep);
        grid.repaint();
        return null;
    }

    private List<String> choices() {
        int[] r = SheetData.selection(grid);
        Sheet sh = sheet();
        return r.length < 4 || sh == null ? new ArrayList<String>() : sh.getValidationChoices(r[0], r[1]);
    }

    private void pick(Component anchor) {
        List<String> c = choices();
        final String[] labels = c.toArray(new String[c.size()]);
        Runnable[] acts = new Runnable[labels.length];
        for (int i = 0; i < labels.length; i++) {
            final String v = labels[i];
            acts[i] = () -> told(put(v));
        }
        Ask.choose(anchor, "Pick from list", labels, -1, acts);
    }

    // null when written, otherwise why not
    private String put(String v) {
        int[] r = SheetData.selection(grid);
        Sheet sh = sheet();
        if (r.length < 4 || sh == null) {
            return "Select a cell first";
        }
        String why = sh.refusal(r[0], r[1], v);
        if (why != null) {
            return why;
        }
        sh.setCellInput(r[0], r[1], v);
        grid.repaint();
        return null;
    }
}
