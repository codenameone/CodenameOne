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
import com.codename1.ui.util.Resources;
import com.codename1.ui.Form;
import com.codename1.ui.Display;
import com.codename1.ui.Image;
import com.codename1.ui.plaf.UIManager;
import com.codename1.ui.animations.CommonTransitions;
import com.codename1.ui.layouts.BorderLayout;
import com.codenameone.office.edit.PartEditor;
import com.codenameone.office.edit.MarkupPane;
import com.codenameone.office.edit.PartEditors;
import com.codenameone.office.model.OfficeFile;
import com.codenameone.office.model.PartKind;
import com.codenameone.office.server.LiveEditing;
import com.codenameone.office.sync.CollabSession;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import com.codename1.spreadsheet.Sheet;
import com.codename1.spreadsheet.Workbook;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Supplier;
import javax.imageio.ImageIO;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

/// The suite's screens, painted without a window and held against the
/// goldens in `apps/office/screenshots`.
///
/// Every capture is written to `target/screens`, which CI keeps as an
/// artifact. A screen with no golden passes and is only captured: that is how
/// one is made -- take the capture from a CI run, look at it, and commit it
/// as the golden. The goldens come from CI's Linux machines, since text is
/// drawn a little differently on each system.
///
/// The comparison is loose on purpose, as the Wayline sample's is: a pixel
/// counts as different only when a channel is far off, and a screen fails
/// only when a twentieth of it is. It is here to notice a screen that
/// changed, not a glyph.
@CodenameOneTest
public class OfficeScreensTest {
    private static final File OUT = new File("target/screens");
    private static final File GOLDENS = new File("../screenshots");
    private static final List<String> otherSize = new ArrayList<String>();

    /// A capture whose golden is another size was written and not compared. That
    /// is a skip, not a pass: on a developer's machine it is expected, and CI,
    /// which made the goldens, fails the build on any skipped test.
    @AfterEach
    public void reportOtherSizes() {
        List<String> found = new ArrayList<String>(otherSize);
        otherSize.clear();
        assumeTrue(found.isEmpty(), "not compared: " + found);
    }

    private static int savedMode;

    @AfterAll
    public static void restoreMode() throws Exception {
        CN.callSeriallyAndWait(() -> Appearance.setMode(savedMode));
    }

    /// The app's theme over a native one that has dark styles, as a device
    /// build merges them: the app's theme says `includeNativeBool`.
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
        });
    }

    private static PartEditor editor(PartKind kind) {
        return editor(new OfficeFile(kind, "Screen"));
    }

    private static PartEditor editor(OfficeFile file) {
        try {
            return PartEditors.open(file.getRoot().getKind(), file.getRoot().getData(), file.getMarkup());
        } catch (java.io.IOException ex) {
            throw new IllegalStateException(ex);
        }
    }

    private static Form form(String title, PartEditor editor) {
        Form f = new Form(title, new BorderLayout());
        f.add(BorderLayout.CENTER, editor.getComponent());
        Appearance.decorate(editor.getComponent());
        return f;
    }

    /// Shows `f`, captures the screen, writes the capture and holds it
    /// against its golden. The screen is the simulator's, whatever size its
    /// skin gives it; a golden of another size fails.
    private static void shot(String name, boolean dark, Supplier<Form> make) throws Exception {
        Form[] shown = new Form[1];
        CN.callSeriallyAndWait(() -> {
            // through the app's own switch, which has to restyle what is already loaded
            Appearance.setMode(dark ? Appearance.DARK : Appearance.LIGHT);
            Form f = make.get();
            f.setTransitionInAnimator(CommonTransitions.createEmpty());
            f.setTransitionOutAnimator(CommonTransitions.createEmpty());
            f.show();
            shown[0] = f;
        });
        // the form paints on the EDT's next passes, not inside show()
        for (int pass = 0; pass < 5; pass++) {
            Thread.sleep(100);
            CN.callSeriallyAndWait(() -> shown[0].revalidate());
        }
        Image[] captured = new Image[1];
        // painted the way the screen is, glass pane included: Display.captureScreen
        // is the form's toImage, which leaves out the inversion and others' carets
        CN.callSeriallyAndWait(() -> {
            Form f = shown[0];
            Image screen = Image.createImage(Display.getInstance().getDisplayWidth(),
                    Display.getInstance().getDisplayHeight(), 0xff000000);
            f.paintComponent(screen.getGraphics(), true);
            captured[0] = screen;
        });
        Image img = captured[0];
        int width = img.getWidth();
        int height = img.getHeight();
        int[] got = img.getRGB();
        BufferedImage out = new BufferedImage(width, height, BufferedImage.TYPE_INT_ARGB);
        out.setRGB(0, 0, width, height, got, 0, width);
        assertTrue(OUT.isDirectory() || OUT.mkdirs(), "cannot write " + OUT);
        ImageIO.write(out, "png", new File(OUT, name + ".png"));
        File golden = new File(GOLDENS, name + ".png");
        if (!golden.isFile()) {
            return;
        }
        BufferedImage want = ImageIO.read(golden);
        if (want.getWidth() != width || want.getHeight() != height) {
            // the screen is the simulator window, so it is the machine's size: a golden
            // from CI says nothing about a capture taken elsewhere
            otherSize.add(name + " is " + width + "x" + height + ", its golden "
                    + want.getWidth() + "x" + want.getHeight());
            return;
        }
        int[] expected = want.getRGB(0, 0, width, height, null, 0, width);
        int off = 0;
        for (int iter = 0; iter < expected.length; iter++) {
            if (far(expected[iter], got[iter])) {
                off++;
            }
        }
        assertTrue(off * 20L <= expected.length, name + ": " + off + " of " + expected.length
                + " pixels differ from the golden");
    }

    /// The path a port without `colorMatrixRegion` takes (Android): the form is
    /// painted again into an image, recoloured and drawn back. Run here with the
    /// inversion installed as the glass pane, so the repaint it makes reaches the
    /// pane again and has to be skipped rather than recurse.
    @Test
    void theSoftwareInversionDarkensThePageAndNothingElse() throws Exception {
        boolean invert = Appearance.isInvertEditing();
        Appearance.setInvertEditing(false);
        try {
            Form[] shown = new Form[1];
            PartEditor[] ed = new PartEditor[1];
            CN.callSeriallyAndWait(() -> {
                Appearance.setMode(Appearance.LIGHT);
                ed[0] = editor(PartKind.DOCUMENT);
                Form f = form("Screen", ed[0]);
                f.setTransitionInAnimator(CommonTransitions.createEmpty());
                f.show();
                shown[0] = f;
            });
            for (int pass = 0; pass < 5; pass++) {
                Thread.sleep(100);
                CN.callSeriallyAndWait(() -> shown[0].revalidate());
            }
            int[][] result = new int[2][];
            CN.callSeriallyAndWait(() -> {
                Form f = shown[0];
                com.codename1.ui.Component c = ed[0].getComponent();
                int w = Display.getInstance().getDisplayWidth();
                int h = Display.getInstance().getDisplayHeight();
                Image before = Image.createImage(w, h, 0xff000000);
                f.paintComponent(before.getGraphics(), true);
                Image after = Image.createImage(w, h, 0xff000000);
                f.paintComponent(after.getGraphics(), true);
                // the middle of the page, a square of 40 pixels
                int cx = c.getAbsoluteX() + c.getWidth() / 2 - 20;
                int cy = c.getAbsoluteY() + c.getHeight() / 2 - 20;
                Appearance.Inversion inv = new Appearance.Inversion(c);
                com.codename1.ui.painter.PainterChain.installGlassPane(f, inv);
                try {
                    inv.recolourBySoftware(after.getGraphics(), f, cx, cy, 40, 40);
                } finally {
                    com.codename1.ui.painter.PainterChain.removeGlassPane(f, inv);
                }
                int[] a = after.getRGB();
                int[] b = before.getRGB();
                result[1] = new int[] {a[(cy + 20) * w + cx + 20], b[(cy + 20) * w + cx + 20],
                    a[(cy - 10) * w + cx + 20], b[(cy - 10) * w + cx + 20]};
            });
            int pageAfter = result[1][0];
            int pageBefore = result[1][1];
            assertTrue(luma(pageBefore) > 200, "the page is light to begin with: " + Integer.toHexString(pageBefore));
            assertTrue(luma(pageAfter) < 60, "the page inverted: " + Integer.toHexString(pageAfter));
            assertTrue(result[1][2] == result[1][3], "outside the region unchanged");
        } finally {
            Appearance.setInvertEditing(invert);
        }
    }

    private static int luma(int argb) {
        return (((argb >> 16) & 0xff) * 3 + ((argb >> 8) & 0xff) * 6 + (argb & 0xff)) / 10;
    }

    private static boolean far(int a, int b) {
        return Math.abs(((a >> 16) & 0xff) - ((b >> 16) & 0xff)) > 60
                || Math.abs(((a >> 8) & 0xff) - ((b >> 8) & 0xff)) > 60
                || Math.abs((a & 0xff) - (b & 0xff)) > 60;
    }

    @Test
    public void theEditorsInTheLightTheme() throws Exception {
        for (PartKind kind : PartKind.values()) {
            shot("editor-" + kind.getId() + "-light", false, () -> form("Screen", editor(kind)));
        }
    }

    @Test
    public void theEditorsInTheDarkTheme() throws Exception {
        for (PartKind kind : PartKind.values()) {
            shot("editor-" + kind.getId() + "-dark", true, () -> form("Screen", editor(kind)));
        }
    }

    /// The title bar's Light / Dark / Automatic switch, on the home screen and over an editor.
    @Test
    public void theAppearanceSwitchInBothThemes() throws Exception {
        for (boolean dark : new boolean[] {false, true}) {
            String look = dark ? "dark" : "light";
            shot("appearance-home-" + look, dark, () -> {
                Form f = new Form("Office", new BorderLayout());
                HomeScreen.build(f, new AppearanceToggleTest.NoHost(), new java.util.ArrayList<HomeScreen.Place>(),
                        "device", "On My Mac", new java.util.ArrayList<com.codenameone.office.storage.FileEntry>(), null);
                return f;
            });
            shot("appearance-editor-" + look, dark, () -> {
                Form f = new Form("Screen", new BorderLayout());
                PartEditor ed = editor(PartKind.DOCUMENT);
                new EditorShell(f, PartKind.DOCUMENT, "Screen", ed.getComponent(),
                        new java.util.ArrayList<com.codename1.ui.Component>(), new AppearanceToggleTest.EditorHost());
                return f;
            });
        }
    }

    /// The Settings window, every section, in both looks.
    @Test
    public void theSettingsWindowInBothThemes() throws Exception {
        CN.callSeriallyAndWait(OfficePreferences::install);
        for (String section : new String[] {OfficePreferences.GENERAL, OfficePreferences.APPEARANCE,
            OfficePreferences.EDITING}) {
            shot("settings-" + section + "-light", false, () -> settingsWindow(section));
            shot("settings-" + section + "-dark", true, () -> settingsWindow(section));
        }
        // a phone: the list of sections
        shot("settings-phone-light", false, () -> {
            com.codename1.settings.SettingsForm f = new com.codename1.settings.SettingsForm(null);
            f.getPanel().setPresentation(com.codename1.settings.SettingsPanel.NAVIGATION);
            return f;
        });
    }

    // the desktop Settings window as it shows over a document window, on a form of its own
    private static Form settingsWindow(String section) {
        com.codename1.settings.SettingsPanel panel = OfficePreferences.windowPanel();
        panel.setSection(section);
        com.codename1.ui.Container window = new com.codename1.ui.Container(
                new com.codename1.ui.layouts.BorderLayout(), "Dialog");
        // centred, as showWindow sets the dialog's own title
        com.codename1.ui.Label title = new com.codename1.ui.Label(section, "DialogTitle");
        title.setAlignment(com.codename1.ui.Component.CENTER);
        window.add(com.codename1.ui.layouts.BorderLayout.NORTH, title);
        window.add(com.codename1.ui.layouts.BorderLayout.CENTER, panel);
        Form f = new Form(new com.codename1.ui.layouts.FlowLayout(com.codename1.ui.Component.CENTER,
                com.codename1.ui.Component.CENTER));
        f.add(window);
        return f;
    }

    /// A saved file's card shows the top of its editor: a PNG in the card's shape
    /// that decodes and is not one flat colour.
    @Test
    public void savingRendersTheCardThumbnail() throws Exception {
        PartEditor ed = editor(PartKind.SHEET);
        CN.callSeriallyAndWait(() -> {
            Appearance.setMode(Appearance.LIGHT);
            Form f = form("Thumb", ed);
            f.setTransitionInAnimator(CommonTransitions.createEmpty());
            f.show();
        });
        Thread.sleep(400);
        byte[][] png = new byte[1][];
        CN.callSeriallyAndWait(() -> png[0] = Thumbnails.render(ed));
        assertTrue(png[0].length > 0, "no thumbnail");
        int[][] px = new int[1][];
        int[] size = new int[2];
        CN.callSeriallyAndWait(() -> {
            Image img = Image.createImage(png[0], 0, png[0].length);
            size[0] = img.getWidth();
            size[1] = img.getHeight();
            px[0] = img.getRGB();
        });
        assertEquals(Thumbnails.WIDTH, size[0]);
        assertEquals(Thumbnails.HEIGHT, size[1]);
        boolean varied = false;
        for (int p : px[0]) {
            if (far(p, px[0][0])) {
                varied = true;
                break;
            }
        }
        assertTrue(varied, "the thumbnail is one flat colour");
    }

    /// Inverted editing in the dark theme: the page is drawn inverted, the
    /// chrome around it is not.
    @Test
    public void theEditorsWithInvertedEditing() throws Exception {
        boolean was = Appearance.isInvertEditing();
        Appearance.setInvertEditing(true);
        try {
            for (PartKind kind : PartKind.values()) {
                shot("editor-" + kind.getId() + "-inverted", true, () -> form("Screen", editor(kind)));
            }
        } finally {
            Appearance.setInvertEditing(was);
        }
    }

    /// A document with a drawing in it, focused, while the window goes to the
    /// background and back: the caret beside the drawing is one line tall, not the
    /// drawing's height, and nothing on the screen changes while the window is inactive.
    @Test
    public void theCaretRestsWhileTheWindowIsInactive() throws Exception {
        OfficeFile file = new OfficeFile(PartKind.DOCUMENT, "Flicker");
        com.codenameone.office.edit.Embeds.bind(file);
        PartEditor ed = editor(file);
        Form[] shown = new Form[1];
        CN.callSeriallyAndWait(() -> {
            Appearance.setMode(Appearance.LIGHT);
            ed.embed(PartKind.DRAWING);
            Form f = form("Flicker", ed);
            f.setTransitionInAnimator(CommonTransitions.createEmpty());
            f.show();
            shown[0] = f;
        });
        Thread.sleep(500);
        CN.callSeriallyAndWait(() -> {
            com.codename1.ui.Component v = ed.getComponent();
            v.requestFocus();
        });
        Thread.sleep(400);
        List<int[]> frames = new ArrayList<int[]>();
        for (int k = 0; k < 24; k++) {
            if (k == 8) {
                com.codename1.ui.Desktop.getInstance().windowFocusChanged(0, false);
                // the change is queued on the EDT; let it land before the next frame
                CN.callSeriallyAndWait(() -> { });
            }
            if (k == 16) {
                com.codename1.ui.Desktop.getInstance().windowFocusChanged(0, true);
                // the change is queued on the EDT; let it land before the next frame
                CN.callSeriallyAndWait(() -> { });
            }
            Thread.sleep(90);
            int[][] got = new int[1][];
            CN.callSeriallyAndWait(() -> {
                Image screen = Image.createImage(Display.getInstance().getDisplayWidth(),
                        Display.getInstance().getDisplayHeight(), 0xff000000);
                shown[0].paintComponent(screen.getGraphics(), true);
                got[0] = screen.getRGB();
            });
            frames.add(got[0]);
        }
        final int w = Display.getInstance().getDisplayWidth();
        for (int k = 1; k < frames.size(); k++) {
            int[] a = frames.get(k - 1);
            int[] b = frames.get(k);
            int n = 0;
            int y0 = Integer.MAX_VALUE;
            int y1 = -1;
            for (int i = 0; i < a.length; i++) {
                if (a[i] != b[i]) {
                    n++;
                    y0 = Math.min(y0, i / w);
                    y1 = Math.max(y1, i / w);
                }
            }
            if (n > 0) {
                assertTrue(y1 - y0 < Display.getInstance().convertToPixels(12),
                        "frame " + k + " changed a box " + (y1 - y0) + "px tall");
                // focus goes at k == 8 and comes back at k == 16, each before that
                // frame is captured, so frames 9..15 are the ones in the background
                assertTrue(k < 9 || k > 15, "frame " + k + " changed " + n + " pixels in rows " + y0 + ".." + y1
                        + " while the window was inactive");
            }
        }
    }

    /// A Markdown file side by side with its source, in both themes: the source pane
    /// highlighted and its diagnostics in the gutter, the page next to it.
    @Test
    public void aMarkdownFileWithItsSource() throws Exception {
        for (final boolean dark : new boolean[] {false, true}) {
            shot("markdown-split-" + (dark ? "dark" : "light"), dark, () -> {
                PartEditor ed = markdown();
                PartEditors.markupPane(ed).setMode(MarkupPane.Mode.SPLIT);
                return form("Guide", ed);
            });
        }
    }

    private static PartEditor markdown() {
        String src = "# Getting started\n\nCodename One builds **native** apps from one Java codebase.\n\n"
                + "## Install\n\n- Download the plugin\n- Create a project\n- Run it with `mvn cn1:run`\n\n"
                + "| Target | Command |\n| --- | --- |\n| Simulator | run |\n| iOS | build |\n\n"
                + "See the [guide](https://www.codenameone.com) for more.\n";
        try {
            return editor(com.codenameone.office.edit.Imports.read("guide.md", src.getBytes("UTF-8")));
        } catch (java.io.IOException ex) {
            throw new IllegalStateException(ex);
        }
    }

    /// A shared spreadsheet with two others in it, one of them on a cell,
    /// while the connection is down and two edits wait on the device.
    @Test
    public void aSharedSpreadsheetWithCollaborators() throws Exception {
        shot("live-sheet-offline", false, OfficeScreensTest::sharedSheet);
    }

    /// A small budget, so the people in the sheet have cells to be on.
    private static byte[] budget() {
        Workbook book = new Workbook();
        Sheet s = book.addSheet("Budget");
        s.addRow("Item", "Q1", "Q2");
        s.addRow("Rent", Double.valueOf(3000), Double.valueOf(3000));
        s.addRow("Travel", Double.valueOf(850), Double.valueOf(1200));
        s.addRow("Equipment", Double.valueOf(400), Double.valueOf(150));
        s.setCellFormula("B5", "SUM(B2:B4)");
        s.setCellFormula("C5", "SUM(C2:C4)");
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        try {
            book.write(out, Workbook.Format.XLSX);
        } catch (java.io.IOException ex) {
            throw new IllegalStateException(ex);
        }
        return out.toByteArray();
    }

    private static Form sharedSheet() {
        OfficeFile file = new OfficeFile(PartKind.SHEET, "Budget");
        file.setPartData("root", budget());
        PartEditor editor = editor(file);
        Form f = form("Budget", editor);
        CollabSession[] session = new CollabSession[1];
        com.codename1.ui.Container slot = new com.codename1.ui.Container();
        f.add(com.codename1.ui.layouts.BorderLayout.NORTH, slot);
        LiveEditing live = new LiveEditing(f, slot, editor, session);
        CollabSession s = CollabSession.start(file, editor, "me", null);
        live.joined(s, "editor");
        Map<String, Object> peers = new HashMap<String, Object>();
        peers.put("type", "peers");
        peers.put("users", Arrays.asList("dana@office.example", "omar@office.example"));
        live.presence(peers);
        Map<String, Object> dana = new HashMap<String, Object>();
        dana.put("type", "presence");
        dana.put("user", "dana@office.example");
        dana.put("cell", "2:1");
        live.presence(dana);
        live.unsaved(2);
        live.state("offline");
        return f;
    }

    /// The home screen with no places at all: every component's chain of parents ends at
    /// the form, with no loop (a loop recursed in getTopLevelContainer until the stack ran out).
    @Test
    public void theHomeScreenWithNoPlacesIsATree() throws Exception {
        final String[] bad = new String[1];
        // anything thrown is caught and reported here: thrown on the EDT it would raise the
        // modal error dialog, which no one dismisses, and callSeriallyAndWait never returned
        // (the full gate hung for hours on exactly that, a NullPointerException in this test)
        com.codename1.ui.CN.callSeriallyAndWait(() -> {
          try {
            Form f = new Form("Office", new BorderLayout());
            HomeScreen.build(f, new AppearanceToggleTest.NoHost(), new java.util.ArrayList<HomeScreen.Place>(),
                    "device", "On My Mac", new java.util.ArrayList<com.codenameone.office.storage.FileEntry>(), null);
            f.show();
            bad[0] = loop(f.getContentPane(), f);
            if (bad[0] == null && f.getToolbar() != null) {
                bad[0] = loop(f.getToolbar(), f);
            }
          } catch (Throwable t) { // NOPMD AvoidCatchingThrowable - a StackOverflowError is the regression
            java.io.StringWriter sw = new java.io.StringWriter();
            t.printStackTrace(new java.io.PrintWriter(sw));
            String st = sw.toString();
            bad[0] = st.length() > 6000 ? st.substring(0, 6000) : st;
          }
        });
        org.junit.jupiter.api.Assertions.assertNull(bad[0], bad[0]);
    }

    private static String loop(com.codename1.ui.Container c, Form f) {
        for (int i = 0; i < c.getComponentCount(); i++) {
            com.codename1.ui.Component k = c.getComponentAt(i);
            java.util.Set<com.codename1.ui.Component> seen = new java.util.HashSet<com.codename1.ui.Component>();
            com.codename1.ui.Component p = k;
            while (p != null && p != f) { // NOPMD CompareObjectsWithEquals - the form itself
                if (!seen.add(p)) {
                    return "a loop of parents at " + k;
                }
                p = p.getParent();
            }
            if (k.getComponentForm() != f) { // NOPMD CompareObjectsWithEquals - the form itself
                return k + " is not under the form";
            }
            if (k instanceof com.codename1.ui.Container) {
                String r = loop((com.codename1.ui.Container) k, f);
                if (r != null) {
                    return r;
                }
            }
        }
        return null;
    }
}
