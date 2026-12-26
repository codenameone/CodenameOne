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
package com.codenameone.office.ui;

import com.codename1.settings.SettingsPanel;
import com.codename1.testing.junit.CodenameOneTest;
import com.codename1.ui.Button;
import com.codename1.ui.CN;
import com.codename1.ui.Component;
import com.codename1.ui.Container;
import com.codename1.ui.Dialog;
import com.codename1.ui.Display;
import com.codename1.ui.Form;
import com.codename1.ui.Image;
import com.codename1.ui.layouts.BorderLayout;
import com.codename1.ui.plaf.UIManager;
import com.codename1.ui.util.Resources;
import java.awt.image.BufferedImage;
import java.io.File;
import java.util.ArrayList;
import java.util.List;
import javax.imageio.ImageIO;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

/// The Settings window is sized by its content and by the screen it is on, never by a
/// number chosen to look right on one machine.
///
/// The test machine has one display, so the screens are emulated: each is a size in
/// device pixels and a density, which is a size in CSS pixels (1/96 inch) and so in
/// millimetres, converted to this display's pixels and handed to the panel as its fit
/// area. A 2560x1440 screen at 2x and a 1280x720 one at 1x are therefore the same
/// physical room, as they are on a real desk. Each is painted, light and dark, into
/// `journey.out` for review.
@CodenameOneTest
public class SettingsWindowSizingTest {
    // device pixels wide, high, and the density
    private static final double[][] SCREENS = {
        {800, 600, 1}, {1280, 800, 1}, {1280, 800, 2}, {1920, 1200, 1}, {1920, 1200, 2},
        {2560, 1440, 1}, {2560, 1440, 2}, {1170, 2532, 3}, {390, 844, 1}
    };

    private static int savedMode;

    @BeforeAll
    public static void installTheme() throws Exception {
        savedMode = Appearance.getMode();
        CN.callSeriallyAndWait(() -> {
            try {
                Resources nat = Resources.open("/AndroidMaterialTheme.res");
                UIManager.getInstance().setThemeProps(nat.getTheme(nat.getThemeResourceNames()[0]));
                Resources app = Resources.open("/theme.res");
                UIManager.getInstance().addThemeProps(app.getTheme(app.getThemeResourceNames()[0]));
            } catch (java.io.IOException ex) {
                throw new IllegalStateException(ex);
            }
            OfficePreferences.install();
        });
    }

    @AfterAll
    public static void restoreMode() throws Exception {
        CN.callSeriallyAndWait(() -> Appearance.setMode(savedMode));
    }

    private static SettingsPanel panelOf(Dialog d) {
        Component c = ((BorderLayout) d.getContentPane().getLayout()).getCenter();
        return (SettingsPanel) c;
    }

    // this display's pixels for a length in CSS pixels
    private static int px(double cssPx) {
        double perMm = Display.getInstance().convertToPixels(1000) / 1000.0;
        return (int) Math.round(cssPx * 25.4 / 96 * perMm);
    }

    /// The window is as tall as the section it shows: General and Editing differ, and
    /// switching tabs changes the size. The old window was a fixed 130 by 110mm.
    @Test
    public void heightFollowsTheSection() throws Exception {
        int[] heights = new int[2];
        int[] widths = new int[2];
        CN.callSeriallyAndWait(() -> {
            Dialog d = OfficePreferences.buildWindow();
            SettingsPanel p = panelOf(d);
            p.setFitArea(px(2560), px(1440));
            p.setSection(OfficePreferences.GENERAL);
            heights[0] = p.getPreferredH();
            widths[0] = p.getPreferredW();
            p.setSection(OfficePreferences.EDITING);
            heights[1] = p.getPreferredH();
            widths[1] = p.getPreferredW();
        });
        assertNotEquals(heights[0], heights[1], "General and Editing are the same height: a fixed size");
        assertEquals(widths[0], widths[1], "the width is the widest section's, the same on every tab");
        assertTrue(heights[0] < px(1440) * 3 / 4 && heights[1] < px(1440) * 3 / 4,
                "a large screen holds either section whole");
    }

    /// On every screen the window fits, and what does not fit scrolls: nothing is cut off.
    @Test
    public void fitsEveryScreen() throws Exception {
        List<String> problems = new ArrayList<String>();
        for (double[] s : SCREENS) {
            for (String section : new String[] {OfficePreferences.GENERAL, OfficePreferences.APPEARANCE,
                OfficePreferences.EDITING}) {
                final int w = px(s[0] / s[2]);
                final int h = px(s[1] / s[2]);
                final String name = (int) s[0] + "x" + (int) s[1] + "@" + (int) s[2] + "x-" + section;
                for (boolean dark : new boolean[] {false, true}) {
                    CN.callSeriallyAndWait(() -> {
                        Appearance.setMode(dark ? Appearance.DARK : Appearance.LIGHT);
                        Dialog d = OfficePreferences.buildWindow();
                        SettingsPanel p = panelOf(d);
                        p.setFitArea(w, h);
                        p.setSection(section);
                        Container win = d.getDialogComponent();
                        d.getContentPane().setShouldCalcPreferredSize(true);
                        int ww = Math.min(win.getPreferredW(), w);
                        int wh = Math.min(win.getPreferredH(), h);
                        if (win.getPreferredH() > h) {
                            problems.add(name + ": window " + win.getPreferredH() + " taller than the screen " + h);
                        }
                        if (win.getPreferredW() > w) {
                            problems.add(name + ": window " + win.getPreferredW() + " wider than the screen " + w);
                        }
                        Image img = Image.createImage(w, h, dark ? 0xff0e1014 : 0xffd8dbe0);
                        // the emulated screen: the window's own form takes its size, or painting
                        // is clipped to the test display
                        d.setX(0);
                        d.setY(0);
                        d.setWidth(w);
                        d.setHeight(h);
                        d.getContentPane().getParent().setWidth(w);
                        d.getContentPane().getParent().setHeight(h);
                        win.setX((w - ww) / 2);
                        win.setY((h - wh) / 2);
                        win.setWidth(ww);
                        win.setHeight(wh);
                        win.layoutContainer();
                        Container list = (Container) ((BorderLayout) p.getLayout()).getCenter();
                        int content = list.getScrollDimension().getHeight();
                        if (content > list.getHeight() + 1 && !list.isScrollableY()) {
                            problems.add(name + ": rows cut off and the section does not scroll");
                        }
                        if (!dark) {
                            for (Component row : rows(list)) {
                                if (row.getWidth() > list.getWidth()) {
                                    problems.add(name + ": a row is wider than the window");
                                }
                            }
                        }
                        win.paintComponent(img.getGraphics(), true);
                        save("settings-" + name + (dark ? "-dark" : "-light"), img);
                    });
                }
            }
        }
        assertTrue(problems.isEmpty(), problems.toString());
    }

    private static List<Component> rows(Container list) {
        List<Component> out = new ArrayList<Component>();
        for (Component c : list) {
            out.add(c);
        }
        return out;
    }

    /// A choice opens a menu in a rounded popup with room around its items and a check on
    /// the current one -- not a picker wheel in a square box.
    @Test
    public void aChoiceOpensACheckedMenu() throws Exception {
        assumeTrue(Display.getInstance().isDesktop(), "the popup menu is the desktop's");
        for (boolean dark : new boolean[] {false, true}) {
            final Dialog[] win = new Dialog[1];
            CN.callSeriallyAndWait(() -> {
                Appearance.setMode(dark ? Appearance.DARK : Appearance.LIGHT);
                Form under = new Form("Under", new BorderLayout());
                under.show();
                win[0] = OfficePreferences.buildWindow();
                panelOf(win[0]).setSection(OfficePreferences.GENERAL);
            });
            CN.callSerially(() -> win[0].showPacked(BorderLayout.CENTER, false));
            Thread.sleep(500);
            final Button[] value = new Button[1];
            CN.callSeriallyAndWait(() -> value[0] = (Button) find(win[0], "settingsChoice." + OfficePreferences.DEFAULT_KIND_KEY));
            assertNotNull(value[0], "the New document type row has a popup button");
            CN.callSerially(() -> {
                value[0].pressed();
                value[0].released();
            });
            Thread.sleep(800);
            final String[] problem = new String[1];
            CN.callSeriallyAndWait(() -> {
                Form cur = Display.getInstance().getCurrent();
                if (!(cur instanceof Dialog) || cur == win[0]) {
                    problem[0] = "no menu opened";
                    return;
                }
                Dialog menu = (Dialog) cur;
                String pane = menu.getContentPane().getUIID();
                com.codename1.ui.plaf.Style ps = menu.getContentPane().getStyle();
                com.codename1.ui.plaf.Border pb = ps.getBorder();
                // a border that draws: a line of some thickness, or an image or rounded frame
                if (pb != null && !pb.isEmptyBorder() && (pb.isBackgroundPainter() || pb.getThickness() > 0)) {
                    problem[0] = pane + " draws a border inside the popup: " + pb.getClass().getName()
                            + " thickness " + pb.getThickness();
                }
                if (menu.getDialogStyle().getPaddingTop() == 0 && ps.getPaddingTop() == 0) {
                    problem[0] = "the menu's items touch its edge";
                }
                // an NSPopUpButton's menu: over the button, the checked item on its value,
                // right edges flush, inside the window
                Component cur0 = find(menu, "settingsChoiceItem." + OfficePreferences.DEFAULT_KIND_KEY + "."
                        + com.codename1.io.Preferences.get(OfficePreferences.DEFAULT_KIND_KEY, com.codenameone.office.model.PartKind.DOCUMENT.getId()));
                Button v = value[0];
                int vMid = v.getAbsoluteY() + v.getHeight() / 2;
                if (cur0 == null) {
                    problem[0] = "no item for the current value";
                } else if (Math.abs(cur0.getAbsoluteY() + cur0.getHeight() / 2 - vMid) > v.getHeight() / 2) {
                    problem[0] = "the current item is " + (cur0.getAbsoluteY() + cur0.getHeight() / 2 - vMid)
                            + "px off the button's middle";
                }
                Container mp = menu.getContentPane();
                int menuRight = mp.getAbsoluteX() + mp.getWidth() + menu.getDialogStyle().getPaddingRight(false);
                if (Math.abs(menuRight - (v.getAbsoluteX() + v.getWidth())) > px(8)) {
                    problem[0] = "the menu's right edge " + menuRight + " is not the button's "
                            + (v.getAbsoluteX() + v.getWidth());
                }
                if (mp.getAbsoluteY() < 0 || mp.getAbsoluteY() + mp.getHeight() > Display.getInstance().getDisplayHeight()) {
                    problem[0] = "the menu leaves the window";
                }
                Image screen = Image.createImage(Display.getInstance().getDisplayWidth(),
                        Display.getInstance().getDisplayHeight(), 0xff000000);
                cur.paintComponent(screen.getGraphics(), true);
                save("settings-choice-menu" + (dark ? "-dark" : "-light"), screen);
                menu.dispose();
            });
            Thread.sleep(300);
            CN.callSeriallyAndWait(() -> win[0].dispose());
            Thread.sleep(300);
            assertTrue(problem[0] == null, String.valueOf(problem[0]));
        }
    }

    /// Cmd+W (Ctrl+W off a Mac) closes the Settings window, as Window > Close does any
    /// desktop window.
    @Test
    public void commandWClosesTheWindow() throws Exception {
        assumeTrue(Display.getInstance().isDesktop(), "the shortcut is the desktop's");
        final Dialog[] win = new Dialog[1];
        CN.callSeriallyAndWait(() -> {
            new Form("Under", new BorderLayout()).show();
            win[0] = OfficePreferences.buildWindow();
        });
        CN.callSerially(() -> win[0].showPacked(BorderLayout.CENTER, false));
        Thread.sleep(500);
        com.codenameone.office.UserInput.onEdt(() -> assertTrue(Display.getInstance().getCurrent() == win[0], "the window is up"));
        // the port reads the modifiers from the last AWT input event
        java.lang.reflect.Field f = com.codename1.impl.javase.JavaSEPort.class.getDeclaredField("lastInputEvent");
        f.setAccessible(true);
        java.awt.Canvas src = new java.awt.Canvas();
        int mod = OfficePreferences.isMac() ? java.awt.event.InputEvent.META_DOWN_MASK
                : java.awt.event.InputEvent.CTRL_DOWN_MASK;
        f.set(com.codename1.impl.javase.JavaSEPort.instance, new java.awt.event.KeyEvent(src,
                java.awt.event.KeyEvent.KEY_PRESSED, 0, mod, java.awt.event.KeyEvent.VK_W, 'w'));
        try {
            CN.callSeriallyAndWait(() -> win[0].keyPressed('w'));
            Thread.sleep(500);
            com.codenameone.office.UserInput.onEdt(() -> assertTrue(Display.getInstance().getCurrent() != win[0],
                    "Cmd+W left the Settings window open"));
        } finally {
            f.set(com.codename1.impl.javase.JavaSEPort.instance, null);
            CN.callSeriallyAndWait(() -> {
                if (win[0].isVisible()) {
                    win[0].dispose();
                }
            });
        }
    }

    /// The whole numbers are steppers on a desktop: a field with arrows, no picker.
    @Test
    public void numbersAreSteppers() throws Exception {
        assumeTrue(Display.getInstance().isDesktop(), "the stepper is the desktop's");
        for (boolean dark : new boolean[] {false, true}) {
            final Dialog[] win = new Dialog[1];
            CN.callSeriallyAndWait(() -> {
                Appearance.setMode(dark ? Appearance.DARK : Appearance.LIGHT);
                new Form("Under", new BorderLayout()).show();
                win[0] = OfficePreferences.buildWindow();
                panelOf(win[0]).setSection(OfficePreferences.GENERAL);
            });
            CN.callSerially(() -> win[0].showPacked(BorderLayout.CENTER, false));
            Thread.sleep(500);
            final String[] problem = new String[1];
            CN.callSeriallyAndWait(() -> {
                String k = "settingsStepper." + OfficePreferences.RECENT_COUNT_KEY;
                if (find(win[0], k + ".field") == null || find(win[0], k + ".up") == null
                        || find(win[0], k + ".down") == null) {
                    problem[0] = "Recent files to list has no stepper";
                }
                Image screen = Image.createImage(Display.getInstance().getDisplayWidth(),
                        Display.getInstance().getDisplayHeight(), 0xff000000);
                win[0].paintComponent(screen.getGraphics(), true);
                save("settings-stepper" + (dark ? "-dark" : "-light"), screen);
                win[0].dispose();
            });
            Thread.sleep(300);
            assertTrue(problem[0] == null, String.valueOf(problem[0]));
        }
    }

    private static Component find(Container c, String name) {
        for (Component k : c) {
            if (name.equals(k.getName())) {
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

    private static void save(String name, Image img) {
        try {
            File out = new File(System.getProperty("journey.out", "target/screens"), "settings-sizing");
            out.mkdirs();
            int w = img.getWidth();
            int h = img.getHeight();
            BufferedImage bi = new BufferedImage(w, h, BufferedImage.TYPE_INT_ARGB);
            bi.setRGB(0, 0, w, h, img.getRGB(), 0, w);
            ImageIO.write(bi, "png", new File(out, name + ".png"));
        } catch (java.io.IOException e) {
            throw new IllegalStateException(e);
        }
    }
}
