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

import com.codename1.io.FileSystemStorage;
import com.codename1.testing.junit.CodenameOneTest;
import com.codename1.ui.Component;
import com.codename1.ui.Container;
import com.codename1.ui.Form;
import com.codename1.ui.Label;
import com.codename1.ui.layouts.BorderLayout;
import com.codenameone.office.model.PartKind;
import com.codenameone.office.storage.FileEntry;
import com.codenameone.office.storage.LocalStorageProvider;
import java.io.File;
import java.io.OutputStream;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/// Two real files of one name, opened from the device, as the Recent row shows them: told
/// apart by extension and folder, and dated by when they were really changed, never
/// "Edited just now" for having been opened.
@CodenameOneTest
public class RecentCardsJourneyTest {
    private static final long DAY = 24L * 3600 * 1000;

    @Test
    public void sameNameFilesAreDistinctAndOpeningIsNotAnEdit() throws Exception {
        FileSystemStorage fs = FileSystemStorage.getInstance();
        // real files in a real folder, as File > Open hands them over
        File root = File.createTempFile("recent-cards", "");
        assertTrue(root.delete() && new File(root, "Talks").mkdirs());
        String docs = "file://" + root.getAbsolutePath() + "/Talks/";
        String home = fs.getAppHomePath() + "recent-cards-test/";
        fs.mkdir(home);
        long threeDaysAgo = System.currentTimeMillis() - 3 * DAY - 60000;
        String key = docs + "Journey key.key";
        String pptx = docs + "Journey key.pptx";
        for (String p : new String[] {key, pptx}) {
            File real = new File(p.substring("file://".length()));
            OutputStream out = new java.io.FileOutputStream(real);
            out.write(new byte[] {'P', 'K', 3, 4});
            out.close();
            assertTrue(real.setLastModified(threeDaysAgo), p);
        }
        LocalStorageProvider provider = new LocalStorageProvider(home + "store/");
        // opening both, as File > Open does
        provider.remember(key);
        provider.remember(pptx);

        List<FileEntry> files = new ArrayList<FileEntry>();
        for (FileEntry fe : provider.list()) {
            if (fe.getId().startsWith(docs)) {
                files.add(fe);
            }
        }
        assertEquals(2, files.size());

        Form f = new Form("Office", new BorderLayout());
        HomeScreen.build(f, new NoHost(), new ArrayList<HomeScreen.Place>(), "device", "On My Mac", files, null);
        List<String> texts = new ArrayList<String>();
        collect(f.getContentPane(), texts);
        assertTrue(texts.contains("Journey key.key"), texts.toString());
        assertTrue(texts.contains("Journey key.pptx"), texts.toString());
        assertFalse(texts.contains("Journey key"), "a bare, ambiguous title: " + texts);
        assertTrue(texts.contains("Edited 3 days ago - in Talks"), texts.toString());
        for (String t : texts) {
            assertFalse(t.startsWith("Edited just now"), "opening read as an edit: " + texts);
        }
    }

    @Test
    public void aPlatformWithNoModificationTimeSaysOpened() {
        long now = 100 * DAY;
        FileEntry fe = new FileEntry("file:///a/Talks/Deck.key", "Deck", 0L).opened(now - 1000);
        assertEquals("Opened just now", HomeScreen.cardMeta(fe, now, false));
        // neither time known (an iOS file saved before the provider kept its own): no date,
        // never "Edited Jan 1, 1970"
        assertEquals("", HomeScreen.cardMeta(new FileEntry("x", "Deck", 0), now, false));
        assertEquals("Edited 2 days ago",
                HomeScreen.cardMeta(new FileEntry("x", "Deck", now - 2 * DAY), now, false));
    }

    private static void collect(Container c, List<String> out) {
        for (int i = 0; i < c.getComponentCount(); i++) {
            Component k = c.getComponentAt(i);
            if (k instanceof Label && ((Label) k).getText() != null) {
                out.add(((Label) k).getText());
            }
            if (k instanceof Container) {
                collect((Container) k, out);
            }
        }
    }

    private static final class NoHost implements HomeScreen.Host {
        public void create(PartKind kind) {
        }

        public void open(FileEntry entry) {
        }

        public void useStorage(String key) {
        }

        public void openFile() {
        }

        public void delete(FileEntry entry) {
        }

        public boolean hasTrash() {
            return false;
        }

        public void showTrash() {
        }
    }
}
