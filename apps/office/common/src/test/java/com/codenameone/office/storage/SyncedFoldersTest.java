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
package com.codenameone.office.storage;

import com.codename1.io.FileSystemStorage;
import com.codename1.testing.junit.CodenameOneTest;
import com.codename1.ui.CN;
import com.codenameone.office.model.PartKind;
import com.codenameone.office.ui.CloudLocations;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import java.io.OutputStream;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.fail;

/// The folders the cloud services' desktop apps keep in sync are found by name, with no
/// sign-in, and open and save like any folder; a Google Docs shortcut explains itself.
@CodenameOneTest
public class SyncedFoldersTest {
    private static String home(String name) {
        FileSystemStorage fs = FileSystemStorage.getInstance();
        String h = fs.getAppHomePath() + name + "/";
        delete(h);
        fs.mkdir(h);
        return h;
    }

    private static void delete(String path) {
        FileSystemStorage fs = FileSystemStorage.getInstance();
        if (!fs.exists(path)) {
            return;
        }
        if (fs.isDirectory(path)) {
            for (String n : SyncedFolders.deviceProbe().list(path.endsWith("/") ? path : path + "/")) {
                delete((path.endsWith("/") ? path : path + "/") + n);
            }
        }
        fs.delete(path);
    }

    private static void mkdirs(String path) {
        FileSystemStorage fs = FileSystemStorage.getInstance();
        String[] parts = path.split("/");
        StringBuilder sb = new StringBuilder();
        for (String p : parts) {
            sb.append(p).append('/');
            String d = sb.toString();
            if (d.length() > 8 && !fs.exists(d)) {
                fs.mkdir(d);
            }
        }
    }

    private static void write(String path, String text) throws Exception {
        try (OutputStream out = FileSystemStorage.getInstance().openOutputStream(path)) {
            out.write(text.getBytes("UTF-8"));
        }
    }

    @AfterEach
    public void tearDown() {
        CN.setProperty("office.home", "");
    }

    @Test
    public void macCloudStorageFoldersAreFoundWithTheirAccounts() {
        String h = home("synced-mac");
        mkdirs(h + "Library/CloudStorage/GoogleDrive-pat@example.com/My Drive");
        mkdirs(h + "Library/CloudStorage/GoogleDrive-pat@example.com/Shared drives");
        mkdirs(h + "Library/CloudStorage/OneDrive-Personal");
        mkdirs(h + "Library/CloudStorage/Dropbox");
        mkdirs(h + "Library/CloudStorage/Box-Box");
        mkdirs(h + "Library/Mobile Documents/com~apple~CloudDocs");
        List<SyncedFolders.Folder> all = SyncedFolders.detect(h, SyncedFolders.deviceProbe());
        assertEquals(6, all.size(), String.valueOf(all.size()));
        assertEquals("google", all.get(0).getService());
        assertEquals("pat@example.com", all.get(0).getAccount());
        assertTrue(all.get(0).getPath().endsWith("GoogleDrive-pat@example.com/My Drive/"), all.get(0).getPath());
        assertEquals("Google Drive (pat@example.com)", all.get(0).getLabel());
        assertEquals("Shared drives (pat@example.com)", all.get(1).getLabel());
        assertEquals("OneDrive (Personal)", all.get(2).getLabel());
        assertEquals("Dropbox", all.get(3).getLabel());
        assertNull(all.get(3).getAccount());
        assertEquals("iCloud Drive", all.get(4).getLabel());
        assertEquals("box", all.get(5).getService());

        // detect() reads the home the app is told about
        CN.setProperty("office.home", h);
        assertEquals(6, SyncedFolders.detect().size());

        // the sidebar: every folder, and no sign-in entry for a service already synced
        List<com.codenameone.office.ui.HomeScreen.Place> places = CloudLocations.places(false, all);
        StringBuilder keys = new StringBuilder();
        for (com.codenameone.office.ui.HomeScreen.Place p : places) {
            keys.append(p.getKey()).append('\n');
        }
        assertFalse(keys.toString().contains("\ngoogle\n") || keys.toString().startsWith("google\n"), keys.toString());
        assertTrue(keys.toString().contains(SyncedFolders.KEY_PREFIX + all.get(0).getPath()), keys.toString());
    }

    /// A Mac with only Dropbox, mounted by the File Provider as plain `Dropbox` (no
    /// account suffix) beside Finder's `.DS_Store`, reached the way the app finds the home:
    /// through `office.home`-less detection of a `/Users/<name>/` home.
    @Test
    public void aBareDropboxFolderInCloudStorageIsFound() {
        String h = home("synced-dropbox-only");
        mkdirs(h + "Library/CloudStorage/Dropbox/Apps");
        FileSystemStorage fs = FileSystemStorage.getInstance();
        try {
            java.io.OutputStream o = fs.openOutputStream(h + "Library/CloudStorage/.DS_Store");
            o.write(1);
            o.close();
        } catch (java.io.IOException ex) {
            throw new IllegalStateException(ex);
        }
        List<SyncedFolders.Folder> all = SyncedFolders.detect(h, SyncedFolders.deviceProbe());
        assertEquals(1, all.size(), String.valueOf(all.size()));
        assertEquals(SyncedFolders.DROPBOX, all.get(0).getService());
        assertEquals("Dropbox", all.get(0).getLabel());
        assertNull(all.get(0).getAccount());
        assertTrue(all.get(0).getPath().endsWith("Library/CloudStorage/Dropbox/"), all.get(0).getPath());
        // the home the app derives from its own folder, as on a Mac
        assertEquals("file:///Users/shai/", SyncedFolders.homeOf("file:///Users/shai/.cn1/QuantumOffice/"));
        CN.setProperty("office.home", h);
        assertEquals(1, SyncedFolders.of(SyncedFolders.detect(), SyncedFolders.DROPBOX).size());
    }

    @Test
    public void olderAndWindowsLayoutsAndNoneAtAll() {
        String h = home("synced-legacy");
        assertTrue(SyncedFolders.detect(h, SyncedFolders.deviceProbe()).isEmpty(), "an empty home has none");
        mkdirs(h + "Google Drive");
        mkdirs(h + "OneDrive - Contoso");
        mkdirs(h + "Dropbox");
        List<SyncedFolders.Folder> all = SyncedFolders.detect(h, SyncedFolders.deviceProbe());
        assertEquals(3, all.size());
        assertEquals("Google Drive", all.get(0).getLabel());
        assertEquals("OneDrive (Contoso)", all.get(1).getLabel());
        // with no synced Google folder the sidebar keeps the entry that sets one up
        assertEquals("google", CloudLocations.places(false,
                SyncedFolders.detect(home("synced-none"), SyncedFolders.deviceProbe())).get(0).getKey());

        assertEquals("file:///Users/pat/", SyncedFolders.homeOf("file:///Users/pat/.cn1/Office/"));
        assertEquals("file:///home/pat/", SyncedFolders.homeOf("file:///home/pat/.quantum/"));
        assertEquals("file:///C:/Users/pat/", SyncedFolders.homeOf("file:///C:\\Users\\pat\\AppData\\x\\"));
        assertNull(SyncedFolders.homeOf("file:///data/app/"));
        assertTrue(SyncedFolders.isWindows("file:///C:/Users/pat/"));
        assertFalse(SyncedFolders.isWindows("file:///Users/pat/"));
    }

    @Test
    public void filesOpenAndSaveInPlaceAndGoogleShortcutsExplainThemselves() throws Exception {
        String h = home("synced-files");
        String drive = h + "Library/CloudStorage/GoogleDrive-pat@example.com/My Drive/";
        mkdirs(drive + "Work");
        write(drive + "Plan.docx", "docx bytes");
        write(drive + "Work/Budget.xlsx", "xlsx bytes");
        write(drive + "notes.bin", "not an office file");
        write(drive + ".hidden.docx", "hidden");
        write(drive + "Roadmap.gdoc", "{\"\":\"WARNING!\",\"doc_id\":\"1AbC_dEf\",\"email\":\"pat@example.com\"}");
        write(drive + "Deck.gslides", "{\"url\":\"https://docs.google.com/presentation/d/9Xy/edit\"}");
        SyncedFolders.Folder g = SyncedFolders.detect(h, SyncedFolders.deviceProbe()).get(0);
        SyncedFolderProvider p = new SyncedFolderProvider(g);
        assertEquals("Google Drive (pat@example.com)", p.getName());
        List<FileEntry> files = p.list();
        StringBuilder names = new StringBuilder();
        for (FileEntry e : files) {
            names.append(e.getTitle()).append('.').append(e.getFormat()).append('\n');
        }
        assertEquals(4, files.size(), names.toString());
        assertTrue(names.toString().contains("Budget.xlsx"), "subfolders are listed: " + names);
        FileEntry roadmap = null;
        for (FileEntry e : files) {
            if ("Roadmap".equals(e.getTitle())) {
                roadmap = e;
            }
        }
        assertNotNull(roadmap);
        assertEquals(PartKind.DOCUMENT, roadmap.getKind());
        assertEquals("Google", roadmap.getNativeSuite());

        // a real file opens and saves where it is
        assertEquals("docx bytes", new String(p.load(drive + "Plan.docx"), "UTF-8"));
        p.save(drive + "Plan.docx", "Plan", "changed".getBytes("UTF-8"));
        assertEquals("changed", new String(p.load(drive + "Plan.docx"), "UTF-8"));
        String created = p.save(null, "New: doc", "x".getBytes("UTF-8"));
        assertEquals(drive + "New- doc.cn1office", created);

        // a change another app made shows in the signature the list is watched by
        String before = p.signature();
        write(drive + "Added.pptx", "pptx");
        assertFalse(before.equals(p.signature()));

        // a Google shortcut never opens as garbage: it says what it is and where it lives
        try {
            p.load(drive + "Roadmap.gdoc");
            fail("a shortcut has no document in it");
        } catch (SyncedFolderProvider.GoogleNativeFile e) {
            assertEquals("1AbC_dEf", e.getDocId());
            assertEquals("https://docs.google.com/document/d/1AbC_dEf/edit", e.getUrl());
            assertTrue(e.getMessage().contains("Google Docs"), e.getMessage());
        }
        try {
            p.load(drive + "Deck.gslides");
            fail("a shortcut has no document in it");
        } catch (SyncedFolderProvider.GoogleNativeFile e) {
            assertEquals("9Xy", e.getDocId());
            assertEquals("https://docs.google.com/presentation/d/9Xy/edit", e.getUrl());
        }
    }

    // a sandboxed Mac finds nothing by itself: the folders the person connected are the list,
    // each named after its service from the path the folder panel answered
    @Test
    public void connectedFoldersAreNamedByTheirPathAndListedWhenSandboxed() {
        CN.setProperty("office.sandboxed", "true");
        try {
            com.codename1.io.Preferences.delete("office.syncedFolders");
            SyncedFolders.Folder g = SyncedFolders.remember(
                    "/Users/pat/Library/CloudStorage/GoogleDrive-pat@example.com/My Drive");
            assertEquals(SyncedFolders.GOOGLE, g.getService());
            assertEquals("pat@example.com", g.getAccount());
            assertEquals("file:///Users/pat/Library/CloudStorage/GoogleDrive-pat@example.com/My Drive/", g.getPath());
            assertEquals(SyncedFolders.DROPBOX,
                    SyncedFolders.remember("/Users/pat/Library/CloudStorage/Dropbox/").getService());
            assertEquals(SyncedFolders.ICLOUD, SyncedFolders.remember(
                    "file:///Users/pat/Library/Mobile Documents/com~apple~CloudDocs/Work").getService());
            SyncedFolders.Folder other = SyncedFolders.remember("/Volumes/Share/Team");
            assertEquals(SyncedFolders.FOLDER, other.getService());
            assertEquals("Team", other.getLabel());
            // connecting the same folder again keeps one entry
            SyncedFolders.remember("/Users/pat/Library/CloudStorage/Dropbox");
            List<SyncedFolders.Folder> all = SyncedFolders.detect();
            assertEquals(4, all.size());
            assertTrue(SyncedFolders.needsGrant());
            SyncedFolders.disconnect("/Volumes/Share/Team/");
            assertEquals(3, SyncedFolders.detect().size());
            assertEquals("file:///Users/pat/Library/CloudStorage/",
                    SyncedFolders.startFolder("file:///Users/pat/", SyncedFolders.BOX));
            // the sidebar offers the guided connection instead of a list that cannot fill itself
            boolean offered = false;
            for (com.codenameone.office.ui.HomeScreen.Place p : CloudLocations.places(false, all)) {
                offered |= CloudLocations.CONNECT_FOLDER.equals(p.getKey());
            }
            assertTrue(offered);
        } finally {
            com.codename1.io.Preferences.delete("office.syncedFolders");
            CN.setProperty("office.sandboxed", "false");
        }
    }
}
