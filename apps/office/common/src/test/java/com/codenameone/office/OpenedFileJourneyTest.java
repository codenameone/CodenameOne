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

import com.codename1.io.FileSystemStorage;
import com.codename1.testing.junit.CodenameOneTest;
import com.codename1.ui.Component;
import com.codename1.ui.Display;
import com.codename1.ui.Form;
import com.codename1.ui.Label;
import com.codenameone.office.edit.PartEditors;
import com.codenameone.office.edit.SaveTarget;
import com.codenameone.office.model.OfficeFile;
import com.codenameone.office.model.PartKind;
import com.codenameone.office.storage.FileEntry;
import com.codenameone.office.ui.OfficeScreensTest;
import java.io.ByteArrayInputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/// A file opened from the disk, in every format, as the Open dialog, Finder, a launch argument
/// and Open Recent all hand it over (each goes through `openPath`): its title names nothing
/// after the file's name until it is edited, as Keynote and Pages show it, and the file is on
/// the home screen's Recent list with its picture.
@CodenameOneTest
public class OpenedFileJourneyTest {
    private static OfficeApp app;

    @BeforeAll
    public static void start() throws Exception {
        OfficeScreensTest.installTheme();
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
        return KeyFixture.write(name + "." + ext, data[0]);
    }

    // a .key package: the zip's entries as a folder, as Keynote saves one by default
    private static String keyPackage(String name) throws Exception {
        File dir = new File("target/journey/" + name + ".key").getAbsoluteFile();
        dir.mkdirs();
        ZipInputStream zin = new ZipInputStream(new ByteArrayInputStream(KeyFixture.deck(name)));
        ZipEntry e;
        while ((e = zin.getNextEntry()) != null) {
            File f = new File(dir, e.getName());
            if (e.isDirectory()) {
                f.mkdirs();
                continue;
            }
            f.getParentFile().mkdirs();
            FileOutputStream out = new FileOutputStream(f);
            try {
                byte[] buf = new byte[8192];
                int n;
                while ((n = zin.read(buf)) > 0) {
                    out.write(buf, 0, n);
                }
            } finally {
                out.close();
            }
        }
        zin.close();
        return "file://" + dir.getAbsolutePath();
    }

    private static java.util.List<FileEntry> listed() {
        try {
            return app.deviceStorage().list();
        } catch (java.io.IOException ex) {
            throw new IllegalStateException(ex);
        }
    }

    // the label is in the tree even when empty and so laid out at no size
    private static Component find(Component c, String uiid) {
        if (uiid.equals(c.getUIID())) {
            return c;
        }
        if (c instanceof com.codename1.ui.Container) {
            com.codename1.ui.Container k = (com.codename1.ui.Container) c;
            for (int i = 0; i < k.getComponentCount(); i++) {
                Component r = find(k.getComponentAt(i), uiid);
                if (r != null) {
                    return r;
                }
            }
        }
        return null;
    }

    private static String status() {
        Component c = find(Display.getInstance().getCurrent(), "SaveStatus");
        assertNotNull(c, "the title shows its save state");
        return ((Label) c).getText();
    }

    private void opensCleanAndIsRecent(String path, String title) {
        final String[] problem = new String[1];
        UserInput.onEdt(() -> problem[0] = app.openPath(path));
        UserInput.settle();
        assertNull(problem[0], "it opens: " + path);
        assertEquals("", status(), "a file opened from disk is not 'not saved yet': " + path);
        String p = path.endsWith("/") ? path.substring(0, path.length() - 1) : path;
        assertTrue(app.deviceStorage().recentPaths().contains(p), "it is on the recent list: " + p);
        final boolean[] listed = new boolean[1];
        final boolean[] pictured = new boolean[1];
        UserInput.onEdt(() -> {
            for (FileEntry e : listed()) {
                if (e.getId().equals(p)) {
                    listed[0] = true;
                }
            }
        });
        assertTrue(listed[0], "and on the home screen's Recent: " + p);
        // closing takes the card's picture
        Form f = Display.getInstance().getCurrent();
        assertTrue(com.codenameone.office.ui.AppMenus.of(f).invoke("File/Close"), "File > Close runs");
        UserInput.settle();
        UserInput.onEdt(() -> {
            for (FileEntry e : listed()) {
                if (e.getId().equals(p) && e.getThumbnail() != null && e.getThumbnail().length > 0) {
                    pictured[0] = true;
                }
            }
        });
        assertTrue(pictured[0], "its card has the file's picture: " + p);
        assertTrue(FileSystemStorage.getInstance().exists(p), title);
    }

    @Test
    public void everyFormatOpensWithNoSaveStateAndIsRecent() throws Exception {
        opensCleanAndIsRecent(write("Open docx", PartKind.DOCUMENT, "docx"), "docx");
        opensCleanAndIsRecent(write("Open xlsx", PartKind.SHEET, "xlsx"), "xlsx");
        opensCleanAndIsRecent(write("Open pptx", PartKind.DECK, "pptx"), "pptx");
        opensCleanAndIsRecent(write("Open odp", PartKind.DECK, "odp"), "odp");
        opensCleanAndIsRecent(KeyFixture.write("Open zip.key", "Open zip"), "key zip");
        opensCleanAndIsRecent(keyPackage("Open package"), "key package");
        opensCleanAndIsRecent(keyPackage("Open slash") + "/", "key package with its separator");
        // a bare path, as a command line hands it over, opens the same file
        String bare = write("Open bare", PartKind.DOCUMENT, "docx").substring("file://".length());
        final String[] problem = new String[1];
        UserInput.onEdt(() -> problem[0] = app.openPath(bare));
        UserInput.settle();
        assertNull(problem[0], "a bare path opens: " + bare);
        assertTrue(app.deviceStorage().recentPaths().contains("file://" + bare), "and is recent as its URL");
    }

    @Test
    public void anEditSaysEdited() throws Exception {
        String path = write("Edit me", PartKind.DOCUMENT, "docx");
        UserInput.onEdt(() -> assertNull(app.openPath(path)));
        UserInput.settle();
        assertEquals("", status());
        Component page = UserInput.byType(com.codename1.wordprocessing.DocumentView.class);
        assertNotNull(page, "the page is shown");
        UserInput.click(UserInput.centre(page)[0], UserInput.centre(page)[1]);
        UserInput.key('H');
        UserInput.settle();
        assertEquals("\u2014 Edited", status(), "an edit says so");
    }
}
