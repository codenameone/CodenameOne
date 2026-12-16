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

import com.codename1.testing.junit.CodenameOneTest;
import com.codename1.ui.CN;
import com.codename1.ui.Component;
import com.codename1.ui.Container;
import com.codename1.ui.Display;
import com.codename1.ui.Form;
import com.codename1.ui.Image;
import com.codename1.ui.Label;
import com.codename1.ui.plaf.UIManager;
import com.codename1.ui.util.Resources;
import com.codenameone.office.storage.CloudAccounts;
import com.codenameone.office.storage.SignInException;
import java.awt.image.BufferedImage;
import java.io.File;
import java.util.ArrayList;
import java.util.List;
import javax.imageio.ImageIO;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/// Every Connect Drive screen, on the screens people have: the sheet fits the window,
/// the button bar never covers the screen above it, and a screen that fits is shown
/// whole. Each is painted, light and dark, into `journey.out` for review.
@CodenameOneTest
public class ConnectDriveLayoutTest {
    // device pixels wide, high, and the density
    private static final double[][] SCREENS = {
        {800, 600, 1}, {1280, 800, 2}, {1920, 1200, 1}, {2560, 1440, 2}, {2560, 1440, 1}, {390, 844, 1}
    };

    private interface Screen {
        void build(ConnectDrive c);
    }

    private static final String[] NAMES = {"install", "looking", "found", "intro", "step0", "step1", "paste",
        "waiting", "success", "failure", "browser", "safari", "firefox", "browser-safari", "browser-firefox", "pair"};

    private static final Screen[] BUILDERS = {
        c -> c.install(), c -> c.looking(false), c -> c.found(), c -> c.intro(), c -> c.step(0), c -> c.step(1),
        c -> c.paste(), c -> c.waiting(), c -> c.success("pat@example.com"),
        c -> c.failure(SignInException.Kind.OFFLINE, "no route"),
        c -> c.chooseBrowser(), c -> c.safari(), c -> c.firefox(),
        // the way a person gets there: the browser choice first, then the browser's steps
        // on the same sheet, which has to grow to them
        c -> {
            c.chooseBrowser();
            measure(c);
            c.safari();
        },
        c -> {
            c.chooseBrowser();
            measure(c);
            c.firefox();
        },
        c -> c.compareCode("482 913", true)
    };

    // the sheet sized and laid out for the screen it shows, as the dialog does
    private static void measure(ConnectDrive c) {
        Container root = c.root();
        root.setShouldCalcPreferredSize(true);
        root.setWidth(root.getPreferredW());
        root.setHeight(root.getPreferredH());
        root.layoutContainer();
    }

    @BeforeEach
    public void setUp() {
        CN.callSeriallyAndWait(() -> {
            try {
                Resources nat = Resources.open("/AndroidMaterialTheme.res");
                UIManager.getInstance().setThemeProps(nat.getTheme(nat.getThemeResourceNames()[0]));
                Resources app = Resources.open("/theme.res");
                UIManager.getInstance().addThemeProps(app.getTheme(app.getThemeResourceNames()[0]));
            } catch (java.io.IOException ex) {
                throw new IllegalStateException(ex);
            }
        });
        CN.setProperty("office.os", "mac");
    }

    @AfterEach
    public void tearDown() {
        ConnectDrive.setTestArea(0, 0);
        // the browser screens open the pairing window, which starts listening
        com.codenameone.office.storage.ExtensionTransport.get().stopPairing();
        com.codenameone.office.storage.ExtensionTransport.get().stop();
        CN.setProperty("office.os", "");
        CN.callSeriallyAndWait(() -> Appearance.setMode(Appearance.LIGHT));
    }

    // this display's pixels for a length in CSS pixels
    private static int px(double cssPx) {
        double perMm = Display.getInstance().convertToPixels(1000) / 1000.0;
        return (int) Math.round(cssPx * 25.4 / 96 * perMm);
    }

    private static CloudAccounts accountFor(String screen) {
        return screen.startsWith("install") || screen.startsWith("looking") || screen.startsWith("found")
                || screen.startsWith("browser") || screen.startsWith("pair") || screen.startsWith("safari") || screen.startsWith("firefox")
                ? CloudAccounts.google() : CloudAccounts.microsoft();
    }

    @Test
    public void everyScreenFitsEveryWindow() throws Exception {
        String dir = System.getProperty("journey.out", "target/screens");
        File out = new File(dir);
        assertTrue(out.isDirectory() || out.mkdirs(), "cannot write " + out);
        List<String> problems = new ArrayList<String>();
        for (double[] s : SCREENS) {
            final int aw = px(s[0] / s[2]);
            final int ah = px(s[1] / s[2]);
            // a window this tall holds every screen whole
            final boolean roomy = s[1] / s[2] >= 1000;
            for (int i = 0; i < NAMES.length; i++) {
                final Screen b = BUILDERS[i];
                final String name = "connect-" + NAMES[i] + "-" + (int) s[0] + "x" + (int) s[1] + "@" + (int) s[2];
                for (boolean dark : new boolean[] {false, true}) {
                    final Image[] img = new Image[1];
                    CN.callSeriallyAndWait(() -> {
                        Appearance.setMode(dark ? Appearance.DARK : Appearance.LIGHT);
                        ConnectDrive.setTestArea(aw, ah);
                        ConnectDrive c = ConnectDrive.create(accountFor(name.substring(8)));
                        b.build(c);
                        Container root = c.root();
                        int w;
                        int h;
                        if (c.window() instanceof com.codename1.ui.Dialog) {
                            w = root.getPreferredW();
                            h = root.getPreferredH();
                        } else {
                            // a phone: the whole window below the title bar
                            w = aw;
                            h = ah - Display.getInstance().convertToPixels(12);
                        }
                        root.setX(0);
                        root.setY(0);
                        root.setWidth(w);
                        root.setHeight(h);
                        root.layoutContainer();
                        img[0] = paint(root, aw, ah, dark);
                        check(name + (dark ? "-dark" : "-light"), c, aw, ah, roomy, problems);
                        com.codenameone.office.storage.ExtensionTransport.get().stopPairing();
                    });
                    write(img[0], new File(out, name + (dark ? "-dark" : "-light") + ".png"));
                }
            }
        }
        assertTrue(problems.isEmpty(), String.join("\n", problems));
    }

    private static void check(String name, ConnectDrive c, int aw, int ah, boolean roomy, List<String> problems) {
        Container root = c.root();
        Component stepper = find(root, "Connect-stepper");
        Component footer = find(root, "Connect-footer");
        Container body = (Container) ((com.codename1.ui.layouts.BorderLayout) root.getLayout()).getCenter();
        if (root.getWidth() > aw || root.getHeight() > ah) {
            problems.add(name + ": the sheet " + root.getWidth() + "x" + root.getHeight() + " is bigger than the window "
                    + aw + "x" + ah);
        }
        if (!stepper.isHidden() && stepper.getY() + stepper.getHeight() > body.getY()) {
            problems.add(name + ": the stepper overlaps the screen");
        }
        if (body.getY() + body.getHeight() > footer.getY()) {
            problems.add(name + ": the screen runs under the button bar");
        }
        Container f = (Container) footer;
        for (int i = 0; i < f.getComponentCount(); i++) {
            Component k = f.getComponentAt(i);
            if (k.getX() < 0 || k.getX() + k.getWidth() > f.getWidth() || k.getY() < 0
                    || k.getY() + k.getHeight() > f.getHeight()) {
                problems.add(name + ": button " + k.getName() + " is cut off by the button bar");
            }
        }
        // every numbered ring of a browser picture is in view, whole, before any scrolling:
        // inside the picture, inside the screen's visible part, and clear of the buttons
        Component pic = find(root, "Connect-safari-picture");
        if (pic == null) {
            pic = find(root, "Connect-firefox-picture");
        }
        if (pic != null) {
            java.util.List<int[]> rings = ((BrowserIllustration) pic).markers();
            if (rings.size() < 2) {
                problems.add(name + ": the picture drew " + rings.size() + " rings");
            }
            int bodyTop = body.getAbsoluteY() - root.getAbsoluteY();
            int visibleBottom = Math.min(bodyTop + body.getHeight(), footer.getY());
            for (int i = 0; i < rings.size(); i++) {
                int[] r = rings.get(i);
                int top = pic.getAbsoluteY() - root.getAbsoluteY() + r[1];
                int left = pic.getAbsoluteX() - root.getAbsoluteX() + r[0];
                if (r[0] < 0 || r[1] < 0 || r[0] + r[2] > pic.getWidth() || r[1] + r[3] > pic.getHeight()) {
                    problems.add(name + ": ring " + (i + 1) + " runs out of the picture");
                }
                if (top < bodyTop || top + r[3] > visibleBottom || left < 0 || left + r[2] > root.getWidth()) {
                    problems.add(name + ": ring " + (i + 1) + " is not fully visible (" + top + ".." + (top + r[3])
                            + " of " + bodyTop + ".." + visibleBottom + ")");
                }
            }
        }
        int content = body.getScrollDimension().getHeight();
        if (roomy && content > body.getHeight()) {
            problems.add(name + ": the screen is cut off (" + content + " of " + body.getHeight()
                    + ") in a window with room for it");
        }
    }

    /// The sheet the person really sees: the browser choice, then a browser's steps on the
    /// same dialog, which grows to them, with every numbered ring of the picture in view.
    @Test
    public void theRealSheetGrowsToTheBrowserSteps() throws Exception {
        CN.callSerially(() -> {
            Appearance.setMode(Appearance.LIGHT);
            new Form("Quantum Office").show();
            ConnectDrive.showBrowser(null);
        });
        Thread.sleep(800);
        List<String> problems = new ArrayList<String>();
        for (String browser : new String[] {"Connect-safari", "Connect-firefox"}) {
            CN.callSeriallyAndWait(() -> {
                Form f = Display.getInstance().getCurrent();
                com.codename1.ui.Button b = (com.codename1.ui.Button) find(f, browser);
                assertNotNull(b, browser);
                b.pressed();
                b.released();
            });
            Thread.sleep(800);
            CN.callSeriallyAndWait(() -> {
                Form f = Display.getInstance().getCurrent();
                Component pic = find(f, browser + "-picture");
                assertNotNull(pic, browser + "-picture");
                // a paint fills in the rings where they are now
                Image im = Image.createImage(f.getWidth(), f.getHeight(), 0);
                f.paintComponent(im.getGraphics(), true);
                Container body = (Container) find(f, "Connect-safari".equals(browser) ? "Connect-safari"
                        : "Connect-firefox");
                Component footer = find(f, "Connect-footer");
                int visibleBottom = Math.min(body.getAbsoluteY() + body.getHeight(), footer.getAbsoluteY());
                for (int[] r : ((BrowserIllustration) pic).markers()) {
                    int top = pic.getAbsoluteY() + r[1];
                    if (top < body.getAbsoluteY() || top + r[3] > visibleBottom) {
                        problems.add(browser + ": a ring at " + top + ".." + (top + r[3]) + " is outside "
                                + body.getAbsoluteY() + ".." + visibleBottom + " (window " + f.getWidth() + "x"
                                + f.getHeight() + ", display " + Display.getInstance().getDisplayHeight()
                                + ", content " + body.getScrollDimension().getHeight() + ")");
                    }
                }
                // a screen that scrolls must have had no more room: the sheet then reaches to
                // within a few millimetres of the window's top and bottom
                int free = f.getContentPane().getStyle().getMarginTop() + f.getContentPane().getStyle()
                        .getMarginBottom();
                int slack = Display.getInstance().convertToPixels(20);
                if (body.getScrollDimension().getHeight() > body.getHeight() && free > slack) {
                    problems.add(browser + ": the screen scrolls (" + body.getScrollDimension().getHeight() + " of "
                            + body.getHeight() + ") with " + free + "px of the window left free");
                }
                if (body.getScrollY() != 0) {
                    problems.add(browser + ": opened scrolled");
                }
                if (f.getHeight() >= Display.getInstance().convertToPixels(200)
                        && body.getScrollDimension().getHeight() > body.getHeight()) {
                    problems.add(browser + ": cut off (" + body.getScrollDimension().getHeight() + " of "
                            + body.getHeight() + ") in a window with room");
                }
                com.codename1.ui.Button back = (com.codename1.ui.Button) find(f, "Connect-back");
                back.pressed();
                back.released();
            });
            Thread.sleep(500);
        }
        CN.callSeriallyAndWait(() -> ((com.codename1.ui.Dialog) Display.getInstance().getCurrent()).dispose());
        com.codenameone.office.storage.ExtensionTransport.get().stopPairing();
        assertTrue(problems.isEmpty(), String.join("\n", problems));
    }

    /// The accent on the stepper and the picture follows the appearance while the sheet is open.
    @Test
    public void theAccentFollowsAnAppearanceSwitch() throws Exception {
        CN.callSeriallyAndWait(() -> {
            Appearance.setMode(Appearance.LIGHT);
            new Form("Quantum Office").show();
            ConnectDrive.show(CloudAccounts.google(), null);
        });
        Thread.sleep(400);
        final int[] got = new int[4];
        CN.callSeriallyAndWait(() -> {
            Appearance.setMode(Appearance.DARK);
            Form f = Display.getInstance().getCurrent();
            Label badge = (Label) find(f, "Connect-illustration");
            Label dot = (Label) find(f, "Connect-dot-0");
            assertNotNull(badge);
            assertNotNull(dot);
            got[0] = UIManager.getInstance().getComponentStyle("RaisedButton").getBgColor();
            got[1] = badge.getUnselectedStyle().getFgColor();
            Image im = Image.createImage(dot.getWidth(), dot.getHeight(), 0);
            com.codename1.ui.Graphics g = im.getGraphics();
            g.translate(-dot.getAbsoluteX(), -dot.getAbsoluteY());
            dot.paintComponent(g, true);
            // left of the digit, inside the filled circle
            got[2] = im.getRGB()[dot.getHeight() / 2 * dot.getWidth() + dot.getWidth() / 2 - dot.getHeight() / 4]
                    & 0xffffff;
            ((com.codename1.ui.Dialog) f).dispose();
        });
        assertEquals(Integer.toHexString(got[0]), Integer.toHexString(got[1]), "the picture keeps the old accent");
        assertTrue(close(got[0], got[2]), "the current step is drawn in " + Integer.toHexString(got[2])
                + ", not the accent " + Integer.toHexString(got[0]));
    }

    private static boolean close(int a, int b) {
        for (int sh = 0; sh <= 16; sh += 8) {
            if (Math.abs(((a >> sh) & 0xff) - ((b >> sh) & 0xff)) > 24) {
                return false;
            }
        }
        return true;
    }

    private static Component find(Container c, String name) {
        for (int i = 0; i < c.getComponentCount(); i++) {
            Component k = c.getComponentAt(i);
            if (name.equals(k.getName())) {
                return k;
            }
            if (k instanceof Container) {
                Component r = find((Container) k, name);
                if (r != null) {
                    return r;
                }
            }
        }
        return null;
    }

    // the window dimmed, the sheet centred on it in the dialog's colour
    private static Image paint(Container root, int aw, int ah, boolean dark) {
        Image screen = Image.createImage(aw, ah, dark ? 0xff0b0c10 : 0xff7a7a80);
        com.codename1.ui.Graphics g = screen.getGraphics();
        int x = (aw - root.getWidth()) / 2;
        int y = (ah - root.getHeight()) / 2;
        // the sheet is painted into an image of its own size and then placed: painted
        // through a translated screen graphics, its clip landed off by the translation and
        // the capture cut the button bar and shifted the background
        Image sheet = Image.createImage(Math.max(1, root.getWidth()), Math.max(1, root.getHeight()),
                0xff000000 | UIManager.getInstance().getComponentStyle("Dialog").getBgColor());
        com.codename1.ui.Graphics sg = sheet.getGraphics();
        sg.setClip(0, 0, sheet.getWidth(), sheet.getHeight());
        root.paintComponent(sg, true);
        g.drawImage(sheet, x, y);
        return screen;
    }

    private static void write(Image img, File f) throws java.io.IOException {
        int w = img.getWidth();
        int h = img.getHeight();
        BufferedImage bi = new BufferedImage(w, h, BufferedImage.TYPE_INT_ARGB);
        bi.setRGB(0, 0, w, h, img.getRGB(), 0, w);
        ImageIO.write(bi, "png", f);
    }
}
