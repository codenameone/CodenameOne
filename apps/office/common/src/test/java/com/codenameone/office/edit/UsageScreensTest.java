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

import com.codename1.testing.junit.CodenameOneTest;
import com.codename1.ui.CN;
import com.codename1.ui.Component;
import com.codename1.ui.Form;
import com.codename1.ui.Graphics;
import com.codename1.ui.Image;
import com.codename1.ui.animations.CommonTransitions;
import com.codename1.ui.geom.Dimension;
import com.codename1.ui.geom.Rectangle;
import com.codename1.ui.layouts.BorderLayout;
import com.codenameone.office.commands.CommandBar;
import com.codenameone.office.commands.UsageDocs;
import com.codenameone.office.model.PartKind;
import com.codenameone.office.ui.Appearance;
import com.codenameone.office.ui.EditorShell;
import com.codenameone.office.ui.OfficeScreensTest;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import java.awt.image.BufferedImage;
import java.io.File;
import java.util.ArrayList;
import java.util.List;
import javax.imageio.ImageIO;

import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.fail;

/// The guide's screenshot step: every scene in `UsageDocs.scenes()`, painted without a window in
/// the four variants -- light and dark, on a phone-sized and a desktop-sized screen -- into
/// `target/usage-guide/shots/<scene>-<variant>.png`. A declared scene this class cannot build
/// fails, so a page never names a picture nobody takes.
@CodenameOneTest
public class UsageScreensTest {
    private static final File OUT = new File("target/usage-guide");
    private static final int[] PHONE = {390, 844};
    private static final int[] DESKTOP = {1280, 800};

    @BeforeAll
    public static void theme() throws Exception {
        OfficeScreensTest.installTheme();
    }

    @AfterAll
    public static void restore() throws Exception {
        OfficeScreensTest.restoreMode();
    }

    private static Form editorForm(PartKind kind, String menu) {
        try {
            PartEditor ed = PartEditors.open(kind, kind == PartKind.SHEET ? budget() : kind.empty());
            ToolStrips s = new ToolStrips(ed);
            List<String> log = new ArrayList<String>();
            List<Component> built = s.build(ed::undo, ed::redo, i -> log.add(i.name()));
            // the frame the app puts round an editor: the file's name as the title, the way
            // home, the save state -- a bare form titled "Office" showed none of them
            Form f = new Form(new BorderLayout());
            CommandBar bar = null;
            for (Component c : built) {
                if (c instanceof CommandBar) {
                    bar = (CommandBar) c;
                }
            }
            new EditorShell(f, kind, fileName(kind), ed.getComponent(), built, EditorShell.embedded(() -> { }));
            Appearance.decorate(ed.getComponent());
            if (menu != null) {
                if (bar == null) {
                    throw new IllegalStateException("no command bar for the " + menu + " menu");
                }
                f.putClientProperty("usage.menu", bar);
            }
            return f;
        } catch (java.io.IOException ex) {
            throw new IllegalStateException(ex);
        }
    }

    // a name a person would give each kind of file
    private static String fileName(PartKind kind) {
        switch (kind) {
            case SHEET:
                return "Team budget";
            case DECK:
                return "Launch plan";
            case DRAWING:
                return "Floor plan";
            default:
                return "Quarterly report";
        }
    }

    // a workbook with figures in it and a second sheet, so the sheet tabs show
    private static byte[] budget() throws java.io.IOException {
        com.codename1.spreadsheet.Workbook book = new com.codename1.spreadsheet.Workbook();
        com.codename1.spreadsheet.Sheet s = book.addSheet("Budget");
        s.addRow("Item", "Q1", "Q2", "Q3");
        s.addRow("Rent", Double.valueOf(3000), Double.valueOf(3000), Double.valueOf(3100));
        s.addRow("Travel", Double.valueOf(850), Double.valueOf(1200), Double.valueOf(640));
        s.addRow("Equipment", Double.valueOf(400), Double.valueOf(150), Double.valueOf(900));
        s.addRow("Total");
        s.setCellFormula("B5", "SUM(B2:B4)");
        s.setCellFormula("C5", "SUM(C2:C4)");
        s.setCellFormula("D5", "SUM(D2:D4)");
        book.addSheet("Forecast").addRow("Month", "Revenue");
        java.io.ByteArrayOutputStream out = new java.io.ByteArrayOutputStream();
        book.write(out, com.codename1.spreadsheet.Workbook.Format.XLSX);
        return out.toByteArray();
    }

    private static Form scene(String name) {
        if ("doc-editor".equals(name)) {
            return editorForm(PartKind.DOCUMENT, null);
        }
        if ("doc-insert-menu".equals(name)) {
            return editorForm(PartKind.DOCUMENT, "Insert");
        }
        if ("sheet-editor".equals(name)) {
            return editorForm(PartKind.SHEET, null);
        }
        if ("deck-editor".equals(name)) {
            return editorForm(PartKind.DECK, null);
        }
        if ("drawing-editor".equals(name)) {
            return editorForm(PartKind.DRAWING, null);
        }
        return null;
    }

    private static void capture(String name, boolean dark, int[] size) throws Exception {
        Form[] shown = new Form[1];
        CN.callSeriallyAndWait(() -> {
            Appearance.setMode(dark ? Appearance.DARK : Appearance.LIGHT);
            // what a user sees by default: Dark Page While Dark is off, so the page stays white
            // inside the dark desk. Set here rather than read from stored preferences: a run that
            // left it on captured the desk pre-inverted with the page white -- the inversion's
            // input, never what a screen shows -- and with it on, an empty page inverts to black.
            Appearance.setInvertEditing(false);
            Form f = scene(name);
            if (f == null) {
                return;
            }
            f.setTransitionInAnimator(CommonTransitions.createEmpty());
            f.setTransitionOutAnimator(CommonTransitions.createEmpty());
            f.show();
            f.setSize(new Dimension(size[0], size[1]));
            f.setShouldCalcPreferredSize(true);
            f.layoutContainer();
            shown[0] = f;
        });
        if (shown[0] == null) {
            fail("no builder for the declared scene " + name);
        }
        settle(shown[0], size);
        CN.callSeriallyAndWait(() -> {
            Object bar = shown[0].getClientProperty("usage.menu");
            if (bar instanceof CommandBar) {
                // the context menu, opened at the caret as a right click on the page does; only
                // now, once the form has its final size, so the menu's layer is measured
                ((CommandBar) bar).showMenu(new Rectangle(size[0] / 3, size[1] / 3, 1, 20), "Insert");
            }
        });
        settle(shown[0], size);
        int[] rgb = paint(shown[0], size);
        int first = rgb[rgb.length / 2];
        boolean varied = false;
        for (int i = 0; i < rgb.length && !varied; i += 97) {
            varied = rgb[i] != first;
        }
        assertTrue(varied, name + " painted a blank screen");
        BufferedImage out = new BufferedImage(size[0], size[1], BufferedImage.TYPE_INT_ARGB);
        out.setRGB(0, 0, size[0], size[1], rgb, 0, size[0]);
        File f = new File(OUT, UsageDocs.shotPath(name, dark, size == PHONE));
        assertTrue(f.getParentFile().isDirectory() || f.getParentFile().mkdirs(), "cannot write " + f);
        ImageIO.write(out, "png", f);
    }

    private static void settle(Form f, int[] size) throws Exception {
        for (int pass = 0; pass < 5; pass++) {
            Thread.sleep(100);
            CN.callSeriallyAndWait(() -> {
                f.setSize(new Dimension(size[0], size[1]));
                f.revalidate();
            });
        }
    }

    /// The form as the screen shows it. `Form.paintComponent` paints the layered panes (the
    /// popover menus live there) and then the glass pane, exactly once each; painting a layer
    /// again on top drew the menu twice, a header offset over its own copy.
    private static int[] paint(Form f, int[] size) throws Exception {
        Image[] captured = new Image[1];
        CN.callSeriallyAndWait(() -> {
            Image img = Image.createImage(size[0], size[1], 0xff000000);
            f.paintComponent(img.getGraphics(), true);
            captured[0] = img;
        });
        return captured[0].getRGB();
    }

    /// The pixels of a scene in a theme, at desktop size.
    private static int[] pixels(String name, boolean dark) throws Exception {
        capture(name, dark, DESKTOP);
        BufferedImage img = ImageIO.read(new File(OUT, UsageDocs.shotPath(name, dark, false)));
        return img.getRGB(0, 0, DESKTOP[0], DESKTOP[1], null, 0, DESKTOP[0]);
    }

    /// The context menu must be in its picture: the region where it opens differs from the
    /// same scene without it. And a dark page must show the page, not a black rectangle.
    @Test
    void theMenuIsInItsPictureAndTheDarkPageIsPainted() throws Exception {
        int[] plain = pixels("doc-editor", false);
        int[] menu = pixels("doc-insert-menu", false);
        int x0 = DESKTOP[0] / 3;
        int y0 = DESKTOP[1] / 3;
        // the menu is light on a white page, so compare its whole extent, not one corner
        int differ = 0;
        for (int y = y0; y < DESKTOP[1]; y++) {
            for (int x = x0; x < x0 + 400; x++) {
                if (plain[y * DESKTOP[0] + x] != menu[y * DESKTOP[0] + x]) {
                    differ++;
                }
            }
        }
        assertTrue(differ > 1500, "the menu region matches the scene without a menu (" + differ + " px differ)");
        int[] dark = pixels("doc-editor", true);
        // the page itself, below its top margin: a dark capture may darken the desk and the
        // bars, never turn the page the user writes on into a black rectangle. Count the
        // near-black pixels of the page area in both variants; the dark one may not have many
        // more than the light one (an inverted or double-inverted page fails this).
        int blackLight = 0;
        int blackDark = 0;
        int total = 0;
        for (int y = 260; y < DESKTOP[1] - 40; y += 2) {
            for (int x = 60; x < DESKTOP[0] * 3 / 4; x += 3) {
                total++;
                blackLight += luminance(plain[y * DESKTOP[0] + x]) < 40 ? 1 : 0;
                blackDark += luminance(dark[y * DESKTOP[0] + x]) < 40 ? 1 : 0;
            }
        }
        assertTrue(blackDark - blackLight < total / 10, "the dark page area is mostly black ("
                + blackDark + " of " + total + " samples, light variant " + blackLight + ")");
    }

    private static int luminance(int argb) {
        return (((argb >> 16) & 0xff) * 299 + ((argb >> 8) & 0xff) * 587 + (argb & 0xff) * 114) / 1000;
    }

    @Test
    void everySceneIsCapturedInFourVariants() throws Exception {
        for (String name : UsageDocs.scenes()) {
            capture(name, false, DESKTOP);
            capture(name, true, DESKTOP);
            capture(name, false, PHONE);
            capture(name, true, PHONE);
            for (String v : UsageDocs.variants()) {
                File f = new File(OUT, "shots/" + name + "-" + v + ".png");
                assertTrue(f.isFile(), "missing " + f);
            }
        }
    }
}
