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
import com.codename1.testing.junit.CodenameOneTest;
import com.codename1.ui.Form;
import com.codename1.ui.layouts.BorderLayout;
import com.codename1.ui.table.DataGrid;
import com.codenameone.office.commands.Ask;
import com.codenameone.office.commands.CommandSet;
import com.codenameone.office.commands.OfficeCommand;
import com.codenameone.office.model.PartKind;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.fail;

/// Runs every spreadsheet command against a sheet with a selected, filled cell, and fails on
/// one that throws, or that changes nothing and says nothing. Registration alone
/// (PartParityTest) says a command exists, not that it works.
@CodenameOneTest
public class SheetCommandSweepTest {
    /// The clipboard commands (on the JavaSE port the clipboard is the machine's own, which a
    /// test must not overwrite), the file choosers, and the windows that wait for a person.
    private static final Set<String> SKIPPED = new HashSet<String>(Arrays.asList(
            // print to the machine's real printer on the JavaSE port: a test never prints
            "file.print", "file.printMarkup",
            // open the device camera; the words they read are tested in PageLayoutTest
            "insert.photoTable", "insert.receipt",
            "edit.cut", "edit.copy", "edit.paste", "edit.pasteText", "edit.pasteMerge", "edit.pasteFormat",
            "edit.pasteValues",
            "tools.search",
            // asks to confirm, which the sweep answers no; SheetEditTest deletes a sheet
            "sheet.delete",
            // starts a formula in the bar, not in the sheet; SheetEditTest reads the bar
            "cell.insertFunction",
            // opens the file chooser; SheetPicturesTest runs it with a storage name
            "insert.image"));

    private final List<String> told = new ArrayList<String>();

    /// The parts the insert commands handed to the shell, which embeds them.
    private static final List<Object> INSERTED = new ArrayList<Object>();

    @AfterEach
    public void reset() {
        Ask.setAnswers(null);
    }

    private static final class Fixture {
        PartEditors.SheetEditor ed;
        CommandSet set;
        Sheet sheet;
        DataGrid grid;
    }

    private static Fixture fixture(Form f) throws Exception {
        Fixture x = new Fixture();
        x.ed = (PartEditors.SheetEditor) PartEditors.open(PartKind.SHEET, PartKind.SHEET.empty());
        ToolStrips s = new ToolStrips(x.ed);
        s.build(x.ed::undo, x.ed::redo, INSERTED::add);
        x.set = s.getCommands();
        x.sheet = x.ed.getWorkbook().getSheet(0);
        x.grid = x.ed.getGrid();
        f.removeAll();
        f.add(BorderLayout.CENTER, x.ed.getComponent());
        f.revalidate();
        x.sheet.setCellValue(0, 0, "Item");
        x.sheet.setCellValue(0, 1, "Cost");
        x.sheet.setCellValue(1, 0, "Pens");
        x.sheet.setCellValue(1, 1, "4");
        x.sheet.setCellValue(2, 0, "Ink");
        x.sheet.setCellValue(2, 1, "12");
        // the grid has no call that picks a column; a tap picks the cell
        int[] b = new int[4];
        x.grid.getCellBounds(2, 1, b);
        int px = x.grid.getAbsoluteX() + b[0] + b[2] / 2;
        int py = x.grid.getAbsoluteY() + b[1] + b[3] / 2;
        x.grid.pointerPressed(px, py);
        x.grid.pointerReleased(px, py);
        if (x.grid.getSelectedRow() != 2 || x.grid.getSelectedColumn() != 1) {
            throw new IllegalStateException("the tap selected " + x.grid.getSelectedRow() + ":"
                    + x.grid.getSelectedColumn());
        }
        return x;
    }

    /// What a command needs first so that running it can show: something to redo, something
    /// frozen, and a cell that is not already what a command sets it to (the first number
    /// format and bottom alignment are a new cell's own).
    // the charts with the options their toString leaves out
    private static String charts(Fixture x) {
        StringBuilder b = new StringBuilder();
        for (com.codename1.spreadsheet.SheetChart c : x.sheet.getCharts()) {
            b.append(c).append(c.isSecondaryAxis() ? "+2nd" : "").append(';');
        }
        return b.toString();
    }

    private static final Set<String> CHART_OPTIONS = new HashSet<String>(Arrays.asList("chart.type",
            "chart.grouping", "chart.trendline", "chart.dataLabels", "chart.secondaryAxis", "chart.legend",
            "chart.title"));

    private static void prepare(Fixture x, String id) {
        if ("cell.pickFromList".equals(id)) {
            x.set.run("cell.validation", "list Alpha,Beta");
        }
        if ("edit.repeat".equals(id)) {
            x.set.run("cell.bold", null);
        }
        if ("edit.redo".equals(id)) {
            x.sheet.setCellValue(3, 0, "x");
            x.ed.undo();
        } else if ("view.zoom100".equals(id) || "view.zoom".equals(id)) {
            // Actual Size and the menu's Fit return a zoomed sheet to 100%
            x.set.run("view.zoomIn", null);
        } else if ("view.unfreeze".equals(id)) {
            x.set.run("view.freezeColumns", null);
        } else if ("cell.format.0".equals(id)) {
            x.set.run("cell.currency", null);
        } else if ("row.insertBelow".equals(id)) {
            // under the last filled row an inserted row changes nothing anyone can see,
            // as in any spreadsheet: give it a row to push down
            x.sheet.setCellValue(3, 0, "Paper");
        } else if ("column.insertRight".equals(id)) {
            // the same right of the last filled column; its old pass was the selection a
            // workbook-wide change used to drop
            x.sheet.setCellValue(0, 2, "Tax");
        } else if ("row.unhide".equals(id)) {
            x.set.run("row.hide", null);
        } else if ("column.unhide".equals(id)) {
            x.set.run("column.hide", null);
        } else if ("data.splitText".equals(id)) {
            // the sweep picks the last choice, "Other character", and answers "2"
            x.sheet.setCellValue(SheetData.selectedRow(x.grid), x.grid.getSelectedColumn(), "a2b");
        } else if ("data.sortDesc".equals(id)) {
            x.set.run("data.sortAsc", null);
        } else if ("data.clearFilter".equals(id)) {
            x.set.run("data.filter", null);
        } else if ("sparkline.remove".equals(id)) {
            x.set.run("sparkline.line", "A1:D1");
        } else if (id.startsWith("chart.") && CHART_OPTIONS.contains(id)) {
            // a chart's options need a chart selected; two series, so one can take the second axis
            x.sheet.setCellValue(1, 2, "5");
            x.sheet.setCellValue(2, 2, "7");
            x.grid.selectCells(1, 1, 2, 2);
            x.set.run("chart.line", null);
            ((ChartGrid) x.grid).selectChart(0);
        } else if (id.startsWith("comment.") && !com.codenameone.office.ui.CommentCommands.INSERT.equals(id)) {
            // replying, resolving and deleting need a thread at the selection
            CommentStores.of(x.ed).add("Check this number");
        } else if ("chart.edit".equals(id)) {
            x.set.run("chart.column", null);
        } else if ("chart.column".equals(id)) {
            // a column chart of the selected cell is new; turning one into a column chart is not
            x.set.run("chart.line", null);
            ((ChartGrid) x.grid).selectChart(0);
        } else if ("edit.fillDown".equals(id) || "edit.fillRight".equals(id)) {
            x.sheet.setCellValue(0, 0, "fill");
            x.grid.selectCells(0, 0, 1, 1);
        } else if ("edit.find".equals(id)) {
            // the answer is "2": a cell away from the selection holds it
            x.sheet.setCellValue(5, 2, "row 2");
        } else if ("edit.clearFormat".equals(id)) {
            x.set.run("cell.bold", null);
        } else if ("cell.decimalLess".equals(id)) {
            x.set.run("cell.decimalMore", null);
        } else if ("cell.merge".equals(id)) {
            x.grid.selectCells(0, 0, 1, 1);
        } else if ("cell.unmerge".equals(id)) {
            x.grid.selectCells(0, 0, 1, 1);
            x.set.run("cell.merge", null);
        } else if ("sheet.move".equals(id)) {
            x.ed.getWorkbook().addSheet("Other");
        } else if ("sheet.moveLeft".equals(id)) {
            x.ed.getWorkbook().addSheet("Other");
            x.ed.showSheet(1);
        } else if ("cell.alignBottom".equals(id)) {
            x.set.run("cell.alignTop", null);
        }
    }

    // which inspector pane is open
    private static String panes(Fixture x) {
        StringBuilder b = new StringBuilder();
        for (String pane : new String[] {"view.format", "view.organize", "view.sheet"}) {
            b.append(x.set.get(pane) != null && x.set.get(pane).isOn());
        }
        return b.toString();
    }

    private static String fingerprint(Fixture x) throws Exception {
        return (com.codenameone.office.ui.FindBar.current() == null ? "-" : "find") + Arrays.hashCode(x.ed.save()) + "|" + x.grid.getSelectedRow() + ":" + x.grid.getSelectedColumn()
                + "|" + x.grid.getSelectedRowCount() + "|" + charts(x)
                + "|" + ((ChartGrid) x.grid).getSelectedChart() + "|" + x.grid.getZoom() + "|" + panes(x);
    }

    // A command that opens a modal window waits for a person, and inside a serial call nothing
    // can close it; the bound turns that hang into a named failure. Skip such a command above.
    @Test
    @org.junit.jupiter.api.Timeout(value = 120, threadMode = org.junit.jupiter.api.Timeout.ThreadMode.SEPARATE_THREAD)
    public void everyCommandDoesSomething() throws Throwable {
        DocCommandsTest.onEdt(this::sweep);
    }

    private void sweep() throws Exception {
        Ask.setAnswers(new Ask.Answers() {
            @Override
            public String value(String title) {
                return "2";
            }

            @Override
            public int choice(String title, String[] labels) {
                return labels.length - 1;
            }

            @Override
            public void told(String title, String text) {
                told.add(title + ": " + text);
            }
        });
        Form f = new Form("sheet", new BorderLayout());
        f.show();
        List<String> ids = new ArrayList<String>();
        for (OfficeCommand c : fixture(f).set.all()) {
            ids.add(c.getId());
        }
        List<String> dead = new ArrayList<String>();
        for (String id : ids) {
            if (SKIPPED.contains(id)) {
                continue;
            }
            Fixture x = fixture(f);
            prepare(x, id);
            OfficeCommand cmd = x.set.get(id);
            if (!cmd.isEnabled()) {
                if (cmd.getDisabledReason() == null) {
                    dead.add(id + " is disabled with no reason");
                } else {
                    dead.add(id + " is disabled on a selected, filled cell: " + cmd.getDisabledReason());
                }
                continue;
            }
            // the last one printed names a command that hung the sweep
            System.out.println("sweep " + id);
if (com.codenameone.office.ui.FindBar.current() != null) {
                com.codenameone.office.ui.FindBar.current().close();
            }
            String before = fingerprint(x);
            boolean wasOn = cmd.isOn();
            boolean paneWas = x.set.get(com.codenameone.office.ui.CommentCommands.VIEW).isOn();
            told.clear();
            INSERTED.clear();
            String err;
            try {
                err = x.set.run(id, null);
            } catch (RuntimeException e) {
                dead.add(id + " threw " + e);
                continue;
            }
            if (before.equals(fingerprint(x)) && told.isEmpty() && INSERTED.isEmpty() && wasOn == cmd.isOn()
                    && paneWas == x.set.get(com.codenameone.office.ui.CommentCommands.VIEW).isOn()) {
                dead.add(id + " did nothing" + (err == null ? "" : ": " + err));
            }
        }
        assertTrue(ids.size() > 30, "swept " + ids.size());
        System.out.println("swept " + ids.size() + " spreadsheet commands");
        if (!dead.isEmpty()) {
            fail(dead.size() + " commands:\n" + String.join("\n", dead));
        }
    }
}
