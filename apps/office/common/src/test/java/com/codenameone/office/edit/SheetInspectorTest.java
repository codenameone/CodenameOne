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

import com.codename1.io.Preferences;
import com.codename1.spreadsheet.Sheet;
import com.codename1.testing.junit.CodenameOneTest;
import com.codename1.ui.Button;
import com.codename1.ui.Component;
import com.codename1.ui.Container;
import com.codename1.ui.Display;
import com.codename1.ui.Form;
import com.codename1.ui.Image;
import com.codename1.ui.TextField;
import com.codename1.ui.layouts.BorderLayout;
import com.codename1.ui.table.DataGrid;
import com.codenameone.office.commands.CommandBar;
import com.codenameone.office.commands.CommandSet;
import com.codenameone.office.model.PartKind;
import com.codenameone.office.ui.EditorShell;
import com.codenameone.office.ui.InspectorPane;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/// The sheet's Numbers-style inspector: it follows the selected cell, its controls run the
/// sheet's commands as single steps of undo, and Ctrl+Alt+I toggles its Format pane.
@CodenameOneTest
public class SheetInspectorTest {
    private PartEditors.SheetEditor ed;
    private CommandSet set;
    private Form form;

    private void open() throws Exception {
        com.codenameone.office.ui.OfficeScreensTest.installTheme();
        Preferences.set("office.sheet.inspector", "");
        ed = (PartEditors.SheetEditor) PartEditors.open(PartKind.SHEET, PartKind.SHEET.empty());
        ToolStrips s = new ToolStrips(ed);
        List<Component> bar = s.build(ed::undo, ed::redo, k -> { });
        set = s.getCommands();
        form = new Form("sheet", new BorderLayout());
        new EditorShell(form, PartKind.SHEET, "Sheet", ed.getComponent(), bar, EditorShell.embedded(() -> { }));
        assertTrue(bar.get(0) instanceof CommandBar);
        form.setWidth(1400);
        form.setHeight(900);
        Display.getInstance().callSeriallyAndWait(form::show);
        settle();
    }

    private static void settle() {
        Display.getInstance().callSeriallyAndWait(() -> { });
    }

    private Component named(String name) {
        return find(form, name);
    }

    private static Component find(Container c, String name) {
        for (Component k : c) {
            if (name.equals(k.getName()) && k.isVisible()) {
                return k;
            }
            if (k instanceof Container) {
                Component f = find((Container) k, name);
                if (f != null) {
                    return f;
                }
            }
        }
        return null;
    }

    private SheetInspector inspector() {
        Component c = named("sheet.inspector");
        return c instanceof SheetInspector ? (SheetInspector) c : null;
    }

    private static void click(Component c) {
        Button b = (Button) c;
        b.pressed();
        b.released();
    }

    /// The pane commands are on the sheet's set, the shortcut toggles Format, and the three
    /// panes open with their tabs.
    // Everything that changes the sheet or its grid runs on the EDT, in steps between
    // settles: the test thread rebuilding a shown grid while the EDT painted it left an
    // internal-error dialog over the next test's form.
    @Test
    public void thePanesAreCommandsAndTheShortcutTogglesFormat() throws Exception {
        open();
        onEdt(() -> {
            assertNotNull(set.get("view.format"));
            assertNotNull(set.get("view.organize"));
            assertNotNull(set.get("view.sheet"));
            assertEquals(InspectorPane.TOGGLE_FORMAT, set.chordFor("view.format"));
            assertNull(inspector(), "closed until asked for");
            assertNull(set.run("view.format", null));
        });
        settle();
        onEdt(() -> {
            assertEquals(SheetInspector.FORMAT, inspector().getPane());
            assertEquals(SheetInspector.CELL, inspector().getTab());
            assertTrue(set.get("view.format").isOn());
            set.run("view.organize", null);
        });
        settle();
        onEdt(() -> {
            assertNotNull(named("organize.sortAsc"));
            set.run("view.sheet", null);
        });
        settle();
        onEdt(() -> {
            assertEquals(ed.getWorkbook().getSheet(0).getName(), ((TextField) named("sheet.name")).getText());
            set.run("view.sheet", null);
        });
        settle();
        onEdt(() -> assertNull(inspector(), "the same command closes it"));
    }

    /// The selected cell's style shows in the Format pane; a control changes the model as one
    /// step of undo, and the control follows the undo.
    @Test
    public void theCellTabFollowsTheSelectionAndWritesThroughUndo() throws Exception {
        open();
        final Sheet sheet = ed.getWorkbook().getSheet(0);
        final DataGrid grid = ed.getGrid();
        onEdt(() -> {
            sheet.setCellStyle(1, 1, sheet.getCellStyle(1, 1).withBold(true).withFontSize(18));
            sheet.setCellFormat(1, 1, "0.00%");
            grid.setSelectedCell(0, 0);
            set.run("view.format", null);
        });
        settle();
        onEdt(() -> {
            assertFalse(set.get("cell.bold").isOn(), "A1 is not bold");
            assertEquals("Automatic", ((Button) named("cell.numberFormat")).getText());
            grid.setSelectedCell(1, 1);
        });
        settle();
        onEdt(() -> {
            assertEquals("18", ((TextField) named("cell.fontSize")).getText(), "bound to the cell's size");
            assertEquals("Percent", ((Button) named("cell.numberFormat")).getText(), "and its number format");
            assertTrue(set.get("cell.bold").isOn());
            TextField size = (TextField) named("cell.fontSize");
            size.setText("24");
            size.fireDoneEvent();
        });
        settle();
        onEdt(() -> {
            assertEquals(24, sheet.getCellStyle(1, 1).getFontSize(), "the field changed the model");
            click(named("cell.wrapText"));
        });
        settle();
        onEdt(() -> {
            assertTrue(sheet.getCellStyle(1, 1).isWrap(), "the check ran cell.wrap");
            ed.getWorkbook().getHistory().undo();
        });
        settle();
        onEdt(() -> {
            assertFalse(sheet.getCellStyle(1, 1).isWrap(), "one undo takes the wrap back");
            assertEquals(24, sheet.getCellStyle(1, 1).getFontSize(), "and only the wrap");
            ed.getWorkbook().getHistory().undo();
        });
        settle();
        onEdt(() -> {
            assertEquals(18, sheet.getCellStyle(1, 1).getFontSize(), "a second undo takes the size back");
            assertEquals("18", ((TextField) named("cell.fontSize")).getText(), "the field follows the undo");
        });
        shotBoth("insp-sheets-");
    }

    /// A column chart over a block of data opens the Chart tab of Format, shot in both modes.
    @Test
    public void theChartTabShowsTheSelectedChart() throws Exception {
        open();
        final Sheet sheet = ed.getWorkbook().getSheet(0);
        onEdt(() -> {
            String[] months = {"Jan", "Feb", "Mar", "Apr", "May"};
            sheet.setCellValue(0, 1, "North");
            sheet.setCellValue(0, 2, "South");
            for (int i = 0; i < months.length; i++) {
                sheet.setCellValue(i + 1, 0, months[i]);
                sheet.setCellValue(i + 1, 1, Double.valueOf(10 + i * 4));
                sheet.setCellValue(i + 1, 2, Double.valueOf(18 - i * 2));
            }
            ed.getGrid().setSelectedCell(2, 1);
        });
        settle();
        onEdt(() -> assertNull(set.run("chart.column", null)));
        settle();
        onEdt(() -> {
            // placed as Numbers places one: wholly in the grid's view, never running past its edge
            final int[] r = new int[4];
            final ChartGrid g = (ChartGrid) ed.getGrid();
            assertTrue(g.getChartBounds(sheet.getCharts().get(0), r), "the chart is placed");
            assertTrue(r[0] >= 0 && r[1] >= 0 && r[0] + r[2] <= g.getWidth() && r[1] + r[3] <= g.getHeight(),
                    "the new chart is in view: " + java.util.Arrays.toString(r) + " in " + g.getWidth() + "x"
                    + g.getHeight());
            set.run("view.format", null);
        });
        settle();
        onEdt(() -> {
            Component tab = named("inspector.tab:Chart");
            if (tab != null) {
                click(tab);
            }
        });
        settle();
        onEdt(() -> assertNotNull(named("chart.type"), "the chart section shows"));
        shotBoth("insp-chart-sheets-");
    }

    private static void onEdt(Runnable r) {
        com.codenameone.office.UserInput.onEdt(r);
    }

    private void shotBoth(String prefix) throws Exception {
        for (final boolean dark : new boolean[] {false, true}) {
            Display.getInstance().callSeriallyAndWait(() -> {
                com.codenameone.office.ui.Appearance.setMode(dark
                        ? com.codenameone.office.ui.Appearance.DARK : com.codenameone.office.ui.Appearance.LIGHT);
                form.revalidate();
            });
            settle();
            shot(prefix + (dark ? "dark" : "light"));
        }
        Display.getInstance().callSeriallyAndWait(() ->
                com.codenameone.office.ui.Appearance.setMode(com.codenameone.office.ui.Appearance.LIGHT));
    }

    private void shot(String name) throws Exception {
        String dir = System.getProperty("journey.out");
        if (dir == null) {
            return;
        }
        int w = form.getWidth();
        int h = form.getHeight();
        final Image img = Image.createImage(w, h, 0xffffffff);
        Display.getInstance().callSeriallyAndWait(() -> form.paintComponent(img.getGraphics(), true));
        int[] px = img.getRGB();
        java.awt.image.BufferedImage b = new java.awt.image.BufferedImage(w, h,
                java.awt.image.BufferedImage.TYPE_INT_ARGB);
        b.setRGB(0, 0, w, h, px, 0, w);
        javax.imageio.ImageIO.write(b, "png", new java.io.File(dir, name + ".png"));
    }
}
