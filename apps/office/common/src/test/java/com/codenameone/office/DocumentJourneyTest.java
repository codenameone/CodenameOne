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
package com.codenameone.office;

import com.codename1.io.filechooser.FileDialogResult;
import com.codename1.io.filechooser.SaveFileRequest;
import com.codename1.testing.junit.CodenameOneTest;
import com.codename1.ui.Button;
import com.codename1.ui.Component;
import com.codename1.ui.Container;
import com.codename1.ui.Dialog;
import com.codename1.ui.Display;
import com.codename1.ui.Form;
import com.codename1.ui.Image;
import com.codename1.ui.Label;
import com.codename1.ui.TextArea;
import com.codename1.ui.TextField;
import com.codenameone.office.edit.PartEditors;
import com.codenameone.office.edit.SaveTarget;
import com.codenameone.office.model.OfficeFile;
import com.codenameone.office.model.PartKind;
import com.codenameone.office.storage.FileEntry;
import com.codenameone.office.ui.AppMenus;
import com.codenameone.office.ui.OfficeScreensTest;
import java.io.File;
import java.io.FileOutputStream;
import java.io.OutputStream;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/// A file's whole life in every format, as a person lives it: opened from the disk, edited,
/// saved, exported to another format, renamed, looked at in Get Info, closed and opened again
/// from Recent. Every step's screen is read as text (`-Djourney.out=<dir>` also keeps a picture
/// and that text per step), and what each step should say is asserted.
@CodenameOneTest
public class DocumentJourneyTest {
    private static OfficeApp app;
    private static final List<SaveFileRequest> EXPORTS = new ArrayList<SaveFileRequest>();

    @BeforeAll
    public static void start() throws Exception {
        OfficeScreensTest.installTheme();
        // this journey answers real dialogs: an answerer another class left installed in this
        // JVM answered the .key Save As name with null, which read "Cannot save / Not saved"
        com.codenameone.office.commands.Ask.setAnswers(null);
        // every run starts from an empty folder, so no name is taken by an earlier run
        deleteTree(new File("target/journey-docs"));
        OfficeApp.saveDialogs = (req, done) -> {
            // the person picks the folder the file came from and keeps the suggested name
            EXPORTS.add(req);
            // exports go to a folder of their own: a read-only source (a Keynote file) is saved
            // as "<name>.pptx" beside itself and then renamed, which took an export of the
            // same name in the same folder with it -- the "export opens" step failed whenever
            // that happened, and leftovers of an earlier run changed which name was free
            File out = new File("target/journey-docs/exports/" + req.getSuggestedName()).getAbsoluteFile();
            out.getParentFile().mkdirs();
            FileDialogResult r = new FileDialogResult(req, new String[]{"file://" + out.getAbsolutePath()}, 0, null);
            try {
                OutputStream o = new FileOutputStream(out);
                try {
                    req.writeContent(r, o);
                } finally {
                    o.close();
                }
            } catch (java.io.IOException ex) {
                throw new IllegalStateException(ex);
            }
            done.onSucess(r);
        };
        UserInput.onEdt(() -> {
            app = new OfficeApp();
            app.init(null);
            app.start();
        });
        UserInput.settle();
    }

    @AfterAll
    public static void restore() throws Exception {
        UserInput.onEdt(() -> com.codename1.ui.Toolbar.setGlobalToolbar(false));
        OfficeScreensTest.restoreMode();
    }

    private static String write(String name, PartKind kind, String ext) throws Exception {
        final byte[][] data = new byte[1][];
        UserInput.onEdt(() -> {
            try {
                data[0] = SaveTarget.write(PartEditors.open(new OfficeFile(kind, name)), ext);
            } catch (java.io.IOException ex) {
                throw new IllegalStateException(ex);
            }
        });
        File f = new File("target/journey-docs/" + name + "." + ext).getAbsoluteFile();
        f.getParentFile().mkdirs();
        FileOutputStream o = new FileOutputStream(f);
        o.write(data[0]);
        o.close();
        return "file://" + f.getAbsolutePath();
    }

    // every string the person can read on the shown form or dialog, in tree order
    private static String screen() {
        final StringBuilder b = new StringBuilder();
        UserInput.onEdt(() -> {
            Form f = Display.getInstance().getCurrent();
            b.append('[').append(f.getClass().getSimpleName()).append("] ").append(f.getTitle()).append('\n');
            collect(f, b);
        });
        return b.toString();
    }

    private static void collect(Container c, StringBuilder b) {
        for (int i = 0; i < c.getComponentCount(); i++) {
            Component k = c.getComponentAt(i);
            if (!k.isVisible() || k.getWidth() <= 0 || k.getHeight() <= 0) {
                continue;
            }
            String t = null;
            if (k instanceof Label) {
                t = ((Label) k).getText();
            } else if (k instanceof TextArea) {
                t = ((TextArea) k).getText();
            }
            if (t != null && t.length() > 0) {
                b.append(k.getUIID()).append(": ").append(t).append('\n');
            }
            if (k instanceof Container) {
                collect((Container) k, b);
            }
        }
    }

    private static String shot(String name) throws Exception {
        String text = screen();
        String dir = System.getProperty("journey.out");
        if (dir == null) {
            return text;
        }
        new File(dir).mkdirs();
        final int[][] px = new int[1][];
        final int[] wh = new int[2];
        UserInput.onEdt(() -> {
            Form f = Display.getInstance().getCurrent();
            wh[0] = Math.max(1, f.getWidth());
            wh[1] = Math.max(1, f.getHeight());
            Image img = Image.createImage(wh[0], wh[1], 0xff000000);
            f.paintComponent(img.getGraphics(), true);
            px[0] = img.getRGB();
        });
        java.awt.image.BufferedImage bi = new java.awt.image.BufferedImage(wh[0], wh[1],
                java.awt.image.BufferedImage.TYPE_INT_ARGB);
        bi.setRGB(0, 0, wh[0], wh[1], px[0], 0, wh[0]);
        javax.imageio.ImageIO.write(bi, "png", new File(dir, name + ".png"));
        FileOutputStream o = new FileOutputStream(new File(dir, name + ".txt"));
        o.write(text.getBytes("UTF-8"));
        o.close();
        return text;
    }

    private static Form current() {
        final Form[] f = new Form[1];
        UserInput.onEdt(() -> f[0] = Display.getInstance().getCurrent());
        return f[0];
    }

    private static List<Component> all(Container c, List<Component> out) {
        for (int i = 0; i < c.getComponentCount(); i++) {
            Component k = c.getComponentAt(i);
            out.add(k);
            if (k instanceof Container) {
                all((Container) k, out);
            }
        }
        return out;
    }

    private static boolean press(String text) {
        Form f = current();
        if (!(f instanceof Dialog)) {
            return false;
        }
        for (Component c : all(f, new ArrayList<Component>())) {
            if (c instanceof Button && text.equals(((Button) c).getText()) && c.getWidth() > 0) {
                int[] p = UserInput.centre(c);
                UserInput.click(p[0], p[1]);
                return true;
            }
        }
        return false;
    }

    // answers what a step asks, keeping a picture of each question
    private static void answer(String step, String... choices) throws Exception {
        if (current() instanceof Dialog) {
            String q = screen();
            assertFalse(q.contains("saved versions"), step + ": a file opened from the disk has no versions to lose: " + q);
            assertTrue(!q.startsWith("[Dialog] Save as\n") || q.contains("cannot be saved in its own format"),
                    step + ": asking for a new name says why: " + q);
        }
        for (int round = 0; round < 4 && current() instanceof Dialog; round++) {
            shot(step + "-ask" + round);
            boolean pressed = false;
            for (String c : choices) {
                if (press(c)) {
                    pressed = true;
                    break;
                }
            }
            assertTrue(pressed, step + ": nothing to answer in " + screen());
            UserInput.settle();
        }
    }

    private static void menu(String path) {
        AppMenus m = AppMenus.of(current());
        assertNotNull(m, "the editor has menus");
        assertTrue(m.invoke(path), path + " runs; menus are " + m.paths());
        UserInput.settle();
    }

    private static String exportPath(String ext) {
        AppMenus m = AppMenus.of(current());
        for (String p : m.paths()) {
            if (p.startsWith("File/Export To/") && !p.endsWith("PDF...") && !p.endsWith("Images...")
                    && !p.endsWith("Movie...")
                    && !p.endsWith("/" + OfficeApp.exportTitle(ext))) {
                return p;
            }
        }
        return null;
    }

    private static void edit(PartKind kind) {
        Component target;
        if (kind == PartKind.DOCUMENT) {
            target = UserInput.byType(com.codename1.wordprocessing.DocumentView.class);
        } else if (kind == PartKind.SHEET) {
            target = UserInput.byType(com.codename1.ui.table.DataGrid.class);
        } else {
            target = UserInput.byType(com.codename1.presentation.SlideView.class);
        }
        assertNotNull(target, "the editor is shown");
        int[] p = UserInput.centre(target);
        UserInput.click(p[0], p[1]);
        if (kind == PartKind.DECK) {
            // a blank slide has no text to type into: the edit is a new slide
            menu("Slide/New Slide");
            return;
        }
        if (kind == PartKind.SHEET) {
            // Return opens the selected cell
            UserInput.key(Display.getInstance().getKeyCode(Display.GAME_FIRE));
        }
        UserInput.key('H');
        UserInput.key('i');
        if (kind == PartKind.SHEET) {
            // a click on another cell keeps what was typed
            UserInput.click(p[0], p[1] + 120);
        }
        UserInput.settle();
    }

    private static boolean recent(String path) {
        final boolean[] r = new boolean[1];
        UserInput.onEdt(() -> {
            try {
                for (FileEntry e : app.deviceStorage().list()) {
                    if (e.getId().equals(path)) {
                        r[0] = true;
                    }
                }
            } catch (java.io.IOException ex) {
                throw new IllegalStateException(ex);
            }
        });
        return r[0];
    }

    private void journey(String name, PartKind kind, String ext, String path) throws Exception {
        String s = name.replace(' ', '-');
        final String[] problem = new String[1];
        UserInput.onEdt(() -> problem[0] = app.openPath(path));
        UserInput.settle();
        assertNull(problem[0], "it opens: " + path);
        String t = shot(s + "-01-opened");
        assertTrue(t.contains(name), "the title names the file: " + t);

        edit(kind);
        t = shot(s + "-02-edited");
        assertTrue(t.contains("Edited"), "an edit says so: " + t);

        // View > Appearance reaches the look from every editor's menus, synced with Settings
        int look = com.codenameone.office.ui.Appearance.getMode();
        menu("View/Appearance/Dark");
        assertEquals(com.codenameone.office.ui.Appearance.DARK, com.codenameone.office.ui.Appearance.getMode());
        menu("View/Appearance/Light");
        assertEquals(com.codenameone.office.ui.Appearance.LIGHT, com.codenameone.office.ui.Appearance.getMode());
        UserInput.onEdt(() -> com.codenameone.office.ui.Appearance.setMode(look));

        menu("File/Save");
        answer(s + "-03-save", "Save", "Continue", ".pptx", ".docx", ".xlsx", "OK");
        t = shot(s + "-03-saved");
        assertFalse(t.contains("Edited"), "a saved file is not 'Edited': " + t);

        String exp = exportPath(ext);
        assertNotNull(exp, "there is another format to export to");
        int before = EXPORTS.size();
        menu(exp);
        // a deck's Export To opens the export dialog first; its Next writes the file
        answer(s + "-04-export", "Next...", "Export", "Save", "OK", "Continue");
        t = shot(s + "-04-exported");
        assertFalse(t.contains("Edited"), "an export leaves the file as it was saved: " + t);
        assertTrue(EXPORTS.size() > before, exp + " asked where to write");
        String exported = EXPORTS.get(EXPORTS.size() - 1).getSuggestedName();
        assertTrue(exported.startsWith(name + "."), "the export is named after the file: " + exported);

        menu("File/Rename...");
        shot(s + "-05-rename");
        // rename is a popover anchored on the title, on the editor's own form -- never a dialog
        final boolean[] showing = new boolean[1];
        UserInput.onEdt(() -> showing[0] = com.codenameone.office.ui.RenamePopover.isShowing(
                Display.getInstance().getCurrent()));
        assertTrue(showing[0], "Rename asks for the name");
        final Component found = UserInput.byUiid("RenameField");
        UserInput.onEdt(() -> {
            assertTrue(found instanceof TextField, "the popover has a name field");
            TextField field = (TextField) found;
            field.setText(name + " renamed");
            // Return in the field, as the platform's editor reports it
            field.fireDoneEvent();
        });
        UserInput.settle();
        answer(s + "-05-renaming", "Save", ".pptx", ".docx", ".xlsx", "OK");
        t = shot(s + "-05-renamed");
        assertTrue(t.contains(name + " renamed"), "the title shows the new name: " + t);
        assertFalse(t.contains("Edited"), "a renamed file is saved: " + t);

        menu("File/Get Info");
        t = shot(s + "-06-info");
        assertTrue(t.contains(name + " renamed"), "Get Info names the file as it is now: " + t);
        assertFalse(t.contains("file://"), "Get Info writes a path, not a URL: " + t);
        UserInput.onEdt(() -> {
            Form f = Display.getInstance().getCurrent();
            if (f instanceof Dialog) {
                ((Dialog) f).dispose();
            }
        });
        UserInput.settle();

        menu("File/Close");
        answer(s + "-07-close", "Save", "OK");
        t = shot(s + "-07-home");
        String dir = path.substring(0, path.lastIndexOf('/') + 1);
        String renamed = dir + name + " renamed" + path.substring(path.lastIndexOf('.'));
        List<String> rec = app.deviceStorage().recentPaths();
        assertTrue(t.contains(name + " renamed"), "home's Recent shows the new name: " + t);
        assertFalse(rec.contains(path) && !new File(path.substring(7)).exists(),
                "Recent does not keep a path that no longer exists: " + rec);

        String again = null;
        for (String r : rec) {
            if (r.startsWith(dir + name + " renamed")) {
                again = r;
            }
        }
        assertNotNull(again, "the renamed file is recent: " + rec + " (expected near " + renamed + ")");
        final String reopen = again;
        UserInput.onEdt(() -> problem[0] = app.openPath(reopen));
        UserInput.settle();
        assertNull(problem[0], "it reopens: " + reopen);
        t = shot(s + "-08-reopened");
        assertTrue(t.contains(name + " renamed"), "reopened under its new name: " + t);
        assertFalse(t.contains("Edited"), "a reopened file is not edited: " + t);
        menu("File/Close");
        answer(s + "-08-close", "Don't save", "OK");

        final String other = "file://" + new File("target/journey-docs/exports/" + exported).getAbsolutePath();
        UserInput.onEdt(() -> problem[0] = app.openPath(other));
        UserInput.settle();
        assertNull(problem[0], "the export opens: " + other);
        t = shot(s + "-09-export-opened");
        assertTrue(t.contains(name), "the export is titled after the file: " + t);
        menu("File/Close");
        answer(s + "-09-close", "Don't save", "OK");
        t = shot(s + "-10-home");
        assertTrue(recent(other), "the opened export is on Recent: " + other);
        assertTrue(recent(reopen), "and so is the renamed file: " + reopen);
    }

    @Test
    public void docx() throws Exception {
        journey("Journey docx", PartKind.DOCUMENT, "docx", write("Journey docx", PartKind.DOCUMENT, "docx"));
    }

    @Test
    public void xlsx() throws Exception {
        journey("Journey xlsx", PartKind.SHEET, "xlsx", write("Journey xlsx", PartKind.SHEET, "xlsx"));
    }

    @Test
    public void pptx() throws Exception {
        journey("Journey pptx", PartKind.DECK, "pptx", write("Journey pptx", PartKind.DECK, "pptx"));
    }

    @Test
    public void odp() throws Exception {
        journey("Journey odp", PartKind.DECK, "odp", write("Journey odp", PartKind.DECK, "odp"));
    }

    @Test
    public void key() throws Exception {
        journey("Journey key", PartKind.DECK, "key", KeyFixture.write("Journey key.key", "Journey key"));
    }

    // a .key has no format of its own: Save asks a name and a format. A Cancel there is the
    // person's choice, never "Cannot save / Not saved"; the file stays open and edited, and
    // the next Save asks again and writes it
    @Test
    public void keySaveAsCancelledKeepsEditing() throws Exception {
        String name = "Journey key cancel";
        String path = KeyFixture.write(name + ".key", name);
        final String[] problem = new String[1];
        UserInput.onEdt(() -> problem[0] = app.openPath(path));
        UserInput.settle();
        assertNull(problem[0], "it opens: " + path);
        edit(PartKind.DECK);
        menu("File/Save");
        assertTrue(current() instanceof Dialog, "Save asks for a name: " + screen());
        assertTrue(screen().contains("cannot be saved in its own format"), screen());
        assertTrue(press("Cancel"), "the name question can be cancelled: " + screen());
        UserInput.settle();
        String t = screen();
        assertFalse(current() instanceof Dialog, "a Cancel is not answered with an error: " + t);
        assertTrue(t.contains("Edited"), "the file is still edited: " + t);

        menu("File/Save");
        answer("Journey-key-cancel-resave", "Continue", ".pptx", "Save", "OK");
        t = shot("Journey-key-cancel-saved");
        assertFalse(t.contains("Cannot save"), t);
        assertFalse(t.contains("Edited"), "the second Save writes it: " + t);
    }

    private static void deleteTree(File f) {
        File[] kids = f.listFiles();
        if (kids != null) {
            for (File k : kids) {
                deleteTree(k);
            }
        }
        if (f.exists() && !f.delete()) {
            throw new IllegalStateException("cannot delete " + f);
        }
    }

    // the order the native run took: rename first, then edit, Save and Get Info, close, reopen
    private void renameFirst(String name, PartKind kind, String ext, String path) throws Exception {
        String s = name.replace(' ', '-');
        final String[] problem = new String[1];
        UserInput.onEdt(() -> problem[0] = app.openPath(path));
        UserInput.settle();
        assertNull(problem[0], "it opens: " + path);
        menu("File/Rename...");
        UserInput.onEdt(() -> {
            TextField field = null;
            for (Component c : all(Display.getInstance().getCurrent(), new ArrayList<Component>())) {
                if (c instanceof TextField) {
                    field = (TextField) c;
                }
            }
            assertNotNull(field, "the popover has a name field");
            field.setText(name + " moved");
            field.fireDoneEvent();
        });
        UserInput.settle();
        answer(s + "-r1-renaming", "Save", "Continue", ".pptx", "OK");
        String t = shot(s + "-r1-renamed");
        assertTrue(t.contains(name + " moved"), "renamed: " + t);
        edit(kind);
        menu("File/Save");
        answer(s + "-r2-save", "Save", "Continue", ".pptx", "OK");
        menu("File/Get Info");
        t = shot(s + "-r3-info");
        assertTrue(t.contains(name + " moved"), "Get Info names the new name: " + t);
        UserInput.onEdt(() -> {
            Form f = Display.getInstance().getCurrent();
            if (f instanceof Dialog) {
                ((Dialog) f).dispose();
            }
        });
        UserInput.settle();
        menu("File/Close");
        answer(s + "-r4-close", "Save", "OK");
        String moved = path.substring(0, path.lastIndexOf('/') + 1) + name + " moved" + path.substring(path.lastIndexOf('.'));
        assertTrue(new File(moved.substring(7)).exists(), "the file is under its new name: " + moved);
        assertFalse(new File(path.substring(7)).exists(), "and not under the old one: " + path);
        UserInput.onEdt(() -> problem[0] = app.openPath(moved));
        UserInput.settle();
        assertNull(problem[0], "it reopens: " + moved);
        t = shot(s + "-r5-reopened");
        assertTrue(t.contains(name + " moved"), "reopened under its new name: " + t);
        menu("File/Close");
        answer(s + "-r5-close", "Don't save", "OK");
    }

    @Test
    public void renameFirstDocx() throws Exception {
        renameFirst("First docx", PartKind.DOCUMENT, "docx", write("First docx", PartKind.DOCUMENT, "docx"));
    }

    @Test
    public void renameFirstPptx() throws Exception {
        renameFirst("First pptx", PartKind.DECK, "pptx", write("First pptx", PartKind.DECK, "pptx"));
    }

    @Test
    public void renameFirstXlsx() throws Exception {
        renameFirst("First xlsx", PartKind.SHEET, "xlsx", write("First xlsx", PartKind.SHEET, "xlsx"));
    }
}
