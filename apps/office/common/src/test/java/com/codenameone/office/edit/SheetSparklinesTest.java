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
import com.codename1.testing.junit.CodenameOneTest;
import com.codename1.ui.Form;
import com.codename1.ui.Image;
import com.codename1.ui.layouts.BorderLayout;
import com.codenameone.office.commands.Ask;
import com.codenameone.office.commands.CommandSet;
import com.codenameone.office.model.PartKind;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/// Insert > Sparkline: a sparkline put into the selected cell, drawn there, removed and undone.
@CodenameOneTest
public class SheetSparklinesTest {
    @AfterEach
    public void reset() {
        Ask.setAnswers(null);
    }

    @Test
    public void insertDrawRemoveAndUndo() throws Throwable {
        DocCommandsTest.onEdt(this::run);
    }

    private void run() throws Exception {
        Ask.setAnswers(new Ask.Answers() {
            @Override
            public String value(String title) {
                return null;
            }

            @Override
            public int choice(String title, String[] labels) {
                return -1;
            }

            @Override
            public void told(String title, String text) {
            }
        });
        PartEditors.SheetEditor ed = (PartEditors.SheetEditor) PartEditors.open(PartKind.SHEET, PartKind.SHEET.empty());
        ToolStrips s = new ToolStrips(ed);
        s.build(ed::undo, ed::redo, k -> { });
        CommandSet set = s.getCommands();
        Sheet sheet = ed.getWorkbook().getSheet(0);
        ChartGrid grid = (ChartGrid) ed.getGrid();
        double[] v = {3, -1, 4, 1, 5};
        for (int c = 0; c < v.length; c++) {
            sheet.setCellValue(0, c, Double.valueOf(v[c]));
            sheet.setCellValue(c, 0, Double.valueOf(v[c]));
        }
        assertEquals("A1:E1", SheetSparklines.suggestion(sheet, 0, 5), "the numbers left of the cell");
        assertEquals("A1:A5", SheetSparklines.suggestion(sheet, 5, 0), "else the numbers above it");
        Form f = new Form("sheet", new BorderLayout());
        f.add(BorderLayout.CENTER, ed.getComponent());
        f.show();
        f.revalidate();
        int[] c = new int[4];
        grid.getCellBounds(SheetData.viewRow(grid, 1), 1, c);
        grid.pointerPressed(grid.getAbsoluteX() + c[0] + c[2] / 2, grid.getAbsoluteY() + c[1] + c[3] / 2);
        grid.pointerReleased(grid.getAbsoluteX() + c[0] + c[2] / 2, grid.getAbsoluteY() + c[1] + c[3] / 2);
        assertEquals(null, set.run("sparkline.column", "A1:A5"));
        assertEquals(1, sheet.getSparklines().size());
        SheetSparkline p = sheet.getSparklines().get(0);
        assertEquals(SheetSparkline.COLUMN, p.getType());
        assertEquals("1,1 0,0 4,0", p.getRow() + "," + p.getColumn() + " " + p.getFirstRow() + ","
                + p.getFirstColumn() + " " + p.getLastRow() + "," + p.getLastColumn());

        // drawn inside its cell: the cell's pixels take the sparkline's colours
        Image img = Image.createImage(Math.max(800, grid.getWidth()), Math.max(400, grid.getHeight()), 0xffffffff);
        grid.paintComponent(img.getGraphics(), true);
        int[] b = new int[4];
        grid.getCellBounds(SheetData.viewRow(grid, 1), 1, b);
        b[0] += grid.getAbsoluteX();
        b[1] += grid.getAbsoluteY();
        String dir = System.getProperty("journey.out");
        if (dir != null) {
            try (java.io.OutputStream out = new java.io.FileOutputStream(dir + "/sparkline-cell.png")) {
                com.codename1.ui.util.ImageIO.getImageIO().save(img, out, com.codename1.ui.util.ImageIO.FORMAT_PNG, 1);
            }
        }
        assertTrue(colored(img, b, 0x376092), "a positive column in the series colour " + java.util.Arrays.toString(b));
        assertTrue(colored(img, b, 0xd00000), "a negative one in red");

        set.run("sparkline.line", "A1:A5");
        assertEquals(1, sheet.getSparklines().size(), "a second one in the cell replaces the first");
        assertEquals(SheetSparkline.LINE, sheet.getSparklines().get(0).getType());
        set.run("sparkline.remove", null);
        assertTrue(sheet.getSparklines().isEmpty());
        ed.undo();
        assertEquals(1, sheet.getSparklines().size(), "undo puts it back");
    }

    @Test
    public void winLossDrawsUpAndDown() {
        Image img = Image.createImage(60, 20, 0xffffffff);
        SheetSparklines.draw(img.getGraphics(), SheetSparkline.WIN_LOSS, 0x00ff00, false,
                new double[] {5, -2, Double.NaN, 1}, 0, 0, 60, 20);
        int[] rgb = img.getRGB();
        int green = 0;
        int red = 0;
        for (int i : rgb) {
            green += (i & 0xffffff) == 0x00ff00 ? 1 : 0;
            red += (i & 0xffffff) == 0xd00000 ? 1 : 0;
        }
        assertTrue(green > 0 && red > 0, green + " " + red);
        assertTrue(SheetSparklines.block("B2:A1")[2] == 1 && SheetSparklines.block("nonsense").length == 0);
    }

    private static boolean near(int a, int b) {
        for (int shift = 0; shift <= 16; shift += 8) {
            if (Math.abs((a >> shift & 255) - (b >> shift & 255)) > 40) {
                return false;
            }
        }
        return true;
    }

    private static boolean colored(Image img, int[] b, int color) {
        int[] rgb = img.getRGB();
        int w = img.getWidth();
        for (int y = b[1]; y < b[1] + b[3] && y < img.getHeight(); y++) {
            for (int x = b[0]; x < b[0] + b[2] && x < w; x++) {
                // near the colour: the selected cell's tint lies over it
                if (near(rgb[y * w + x], color)) {
                    return true;
                }
            }
        }
        return false;
    }
}
