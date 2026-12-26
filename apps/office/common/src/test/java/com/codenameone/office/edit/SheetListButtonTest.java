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
import com.codename1.ui.CN;
import com.codename1.ui.Display;
import com.codename1.ui.Form;
import com.codename1.ui.Image;
import com.codename1.ui.animations.CommonTransitions;
import com.codename1.ui.layouts.BorderLayout;
import com.codenameone.office.commands.Ask;
import com.codenameone.office.commands.CommandSet;
import com.codenameone.office.model.PartKind;
import com.codenameone.office.ui.Appearance;
import com.codenameone.office.ui.OfficeScreensTest;
import java.awt.image.BufferedImage;
import java.io.File;
import java.util.ArrayList;
import java.util.List;
import javax.imageio.ImageIO;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/// The drop-down button of a list-validated cell, used the way a person uses it: a click on
/// the chevron opens the choices, a choice is written to the cell, a value outside the list
/// is refused and the cell keeps what it had. Captured in the light and the dark look
/// (`target/screens/sheet-list-button-*.png`) and checked for a visible chevron in each.
@CodenameOneTest
public class SheetListButtonTest {
    private static final List<String> ASKED = new ArrayList<String>();
    private static final List<String> TOLD = new ArrayList<String>();
    private static String pick;

    @BeforeAll
    public static void theme() throws Exception {
        OfficeScreensTest.installTheme();
    }

    @AfterAll
    public static void restore() throws Exception {
        OfficeScreensTest.restoreMode();
    }

    @AfterEach
    public void reset() {
        Ask.setAnswers(null);
    }

    @Test
    public void lightLook() throws Throwable {
        run(false);
    }

    @Test
    public void darkLook() throws Throwable {
        run(true);
    }

    private void run(boolean dark) throws Throwable {
        ASKED.clear();
        TOLD.clear();
        Ask.setAnswers(new Ask.Answers() {
            @Override
            public String value(String title) {
                return null;
            }

            @Override
            public int choice(String title, String[] labels) {
                StringBuilder b = new StringBuilder(title).append(':');
                int at = -1;
                for (int i = 0; i < labels.length; i++) {
                    b.append(labels[i]).append('|');
                    if (labels[i].equals(pick)) {
                        at = i;
                    }
                }
                ASKED.add(b.toString());
                return at;
            }

            @Override
            public void told(String title, String text) {
                TOLD.add(title + ": " + text);
            }
        });
        final PartEditors.SheetEditor[] ed = new PartEditors.SheetEditor[1];
        final CommandSet[] set = new CommandSet[1];
        final Form[] shown = new Form[1];
        CN.callSeriallyAndWait(() -> {
            Appearance.setMode(dark ? Appearance.DARK : Appearance.LIGHT);
            try {
                ed[0] = (PartEditors.SheetEditor) PartEditors.open(PartKind.SHEET, PartKind.SHEET.empty());
            } catch (java.io.IOException ex) {
                throw new IllegalStateException(ex);
            }
            ToolStrips s = new ToolStrips(ed[0]);
            s.build(ed[0]::undo, ed[0]::redo, o -> { });
            set[0] = s.getCommands();
            Form f = new Form("List", new BorderLayout());
            f.add(BorderLayout.CENTER, ed[0].getComponent());
            Appearance.decorate(ed[0].getComponent());
            f.setTransitionInAnimator(CommonTransitions.createEmpty());
            f.show();
            shown[0] = f;
        });
        settle(shown[0]);
        final ChartGrid grid = (ChartGrid) ed[0].getGrid();
        final Sheet sheet = ed[0].getWorkbook().getSheet(0);
        final int[] b = new int[4];
        com.codenameone.office.UserInput.onEdt(() -> {
            sheet.setCellValue(0, 0, "Status");
            tap(grid, 1, 0);
            assertFalse(grid.getListButtonBounds(b), "a cell with no list has no button");
            set[0].run("cell.validation", "list Open,Closed,Blocked");
            assertTrue(grid.getListButtonBounds(b), "the list-validated cell shows its button");
            int[] cell = new int[4];
            grid.getCellBounds(grid.getSelectedRow(), grid.getSelectedColumn(), cell);
            assertTrue(b[0] >= cell[0] + cell[2] || b[0] + b[2] <= cell[0],
                    "the button sits beside the cell, never over its value");
            assertEquals(b[2], b[3], "the button is a square box");
        });
        settle(shown[0]);

        // the chevron is drawn in the button, in a colour that stands off the cell
        final Image[] img = new Image[1];
        CN.callSeriallyAndWait(() -> {
            Image screen = Image.createImage(Display.getInstance().getDisplayWidth(),
                    Display.getInstance().getDisplayHeight(), 0xff000000);
            shown[0].paintComponent(screen.getGraphics(), true);
            img[0] = screen;
        });
        int w = img[0].getWidth();
        int[] px = img[0].getRGB();
        BufferedImage out = new BufferedImage(w, img[0].getHeight(), BufferedImage.TYPE_INT_ARGB);
        out.setRGB(0, 0, w, img[0].getHeight(), px, 0, w);
        File dir = new File("target/screens");
        assertTrue(dir.isDirectory() || dir.mkdirs());
        ImageIO.write(out, "png", new File(dir, "sheet-list-button-" + (dark ? "dark" : "light") + ".png"));
        int ax = grid.getAbsoluteX() + b[0];
        int ay = grid.getAbsoluteY() + b[1];
        int bg = px[(ay + b[3] / 2) * w + ax + 2];
        // the chevron's strongest pixel inside the box, against the box's own fill
        int centre = bg;
        for (int yy = ay + 2; yy < ay + b[3] - 2; yy++) {
            for (int xx = ax + 3; xx < ax + b[2] - 3; xx++) {
                if (contrast(bg, px[yy * w + xx]) > contrast(bg, centre)) {
                    centre = px[yy * w + xx];
                }
            }
        }
        assertTrue(contrast(bg, centre) > 60, (dark ? "dark" : "light") + ": the chevron stands off the cell: "
                + Integer.toHexString(bg) + " vs " + Integer.toHexString(centre));

        // a click on the chevron opens the choices; picking one writes it
        pick = "Closed";
        CN.callSeriallyAndWait(() -> {
            int x = grid.getAbsoluteX() + b[0] + b[2] / 2;
            int y = grid.getAbsoluteY() + b[1] + b[3] / 2;
            grid.pointerPressed(x, y);
            grid.pointerReleased(x, y);
        });
        assertEquals(1, ASKED.size(), "one click opens the list once: " + ASKED);
        assertEquals("Pick from list:Open|Closed|Blocked|", ASKED.get(0));
        assertEquals("Closed", sheet.getCellText(1, 0));
        assertTrue(TOLD.isEmpty(), "a choice from the list is accepted: " + TOLD);

        // a value outside the list is refused, said, and the cell keeps its value
        final String[] why = new String[1];
        CN.callSeriallyAndWait(() -> why[0] = set[0].run("cell.pickFromList", "Maybe"));
        assertEquals("Closed", sheet.getCellText(1, 0), "the refused value is not written");
        assertTrue(why[0] != null && why[0].length() > 0, "the refusal says why");

        // a click elsewhere in the cell selects, it does not open the list
        ASKED.clear();
        CN.callSeriallyAndWait(() -> tap(grid, 1, 0));
        assertTrue(ASKED.isEmpty(), "only the button opens the list: " + ASKED);
    }

    private static void tap(ChartGrid grid, int row, int column) {
        int[] c = new int[4];
        grid.getCellBounds(row, column, c);
        int x = grid.getAbsoluteX() + c[0] + 4;
        int y = grid.getAbsoluteY() + c[1] + c[3] / 2;
        grid.pointerPressed(x, y);
        grid.pointerReleased(x, y);
        assertEquals(row, grid.getSelectedRow());
        assertEquals(column, grid.getSelectedColumn());
    }

    private static void settle(Form f) throws Exception {
        for (int pass = 0; pass < 4; pass++) {
            Thread.sleep(100);
            CN.callSeriallyAndWait(f::revalidate);
        }
    }

    private static int contrast(int a, int b) {
        return Math.abs(luma(a) - luma(b));
    }

    private static int luma(int argb) {
        return (((argb >> 16) & 0xff) * 299 + ((argb >> 8) & 0xff) * 587 + (argb & 0xff) * 114) / 1000;
    }
}
