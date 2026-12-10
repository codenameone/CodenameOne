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

import com.codename1.io.Preferences;
import com.codename1.testing.junit.CodenameOneTest;
import com.codename1.ui.CN;
import com.codename1.ui.Container;
import com.codename1.ui.Form;
import com.codename1.ui.layouts.BorderLayout;
import com.codenameone.office.commands.CommandSet;
import com.codenameone.office.commands.OfficeCommand;
import com.codenameone.office.model.OfficeFile;
import com.codenameone.office.model.PartKind;
import com.codenameone.office.storage.LocalStorageProvider;
import com.codenameone.office.ui.DocumentWindow;
import com.codenameone.office.ui.TopBarCommands;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/// File > Get Info's values, the top bar commands kept in Preferences, and the window
/// being told the open file's path and unsaved state on open, save and rename.
@CodenameOneTest
public class FileInfoTest {
    @AfterEach
    public void reset() {
        Preferences.set("office.topbar.DOCUMENT", "");
    }

    private static String storageDir() {
        return com.codename1.io.FileSystemStorage.getInstance().getAppHomePath() + "file-info/";
    }

    @Test
    public void docInfoCountsWordsAndShowsTheFile() throws Exception {
        OfficeFile file = new OfficeFile(PartKind.DOCUMENT, "Report");
        PartEditors.DocEditor ed = (PartEditors.DocEditor) PartEditors.open(PartKind.DOCUMENT,
                file.getRoot().getData(), file.getMarkup());
        EditorTools.appendParagraphs(ed.getModel(), "one two three");
        LocalStorageProvider storage = new LocalStorageProvider(storageDir());
        String id = storage.save(null, "Report", new byte[2048]);
        String path = storage.localPath(id);
        FileInfo info = FileInfo.of(file, ed, path, storage.getName());
        assertEquals("Report", info.get(FileInfo.NAME));
        assertEquals("Document", info.get(FileInfo.KIND));
        assertEquals(path.startsWith("file://") ? path.substring(7) : path, info.get(FileInfo.WHERE),
                "a local file's place is its full path, without the URL scheme");
        assertTrue(!info.get(FileInfo.WHERE).startsWith("file:"), "no scheme shows");
        assertEquals("2.0 KB", info.get(FileInfo.SIZE));
        assertEquals(null, info.get("Location"), "said once, as Where");
        assertEquals(null, info.get("Path"));
        assertFalse("Unknown".equals(info.get(FileInfo.MODIFIED)));
        assertEquals("3", info.get("Words"));
        assertEquals("13", info.get("Characters"));
        assertEquals("11", info.get("Characters (no spaces)"));
        assertEquals("1", info.get("Pages"));
        assertNull(info.get("Slides"));
    }

    @Test
    public void deckInfoCountsSlides() throws Exception {
        OfficeFile file = new OfficeFile(PartKind.DECK, "Pitch");
        PartEditors.DeckEditor ed = (PartEditors.DeckEditor) PartEditors.open(PartKind.DECK,
                file.getRoot().getData(), file.getMarkup());
        int before = ed.getModel().getSlideCount();
        ed.getModel().addSlide(before);
        ed.getModel().addSlide(before + 1);
        FileInfo info = FileInfo.of(file, ed, null, "Google Drive");
        assertEquals("Presentation", info.get(FileInfo.KIND));
        assertEquals(String.valueOf(before + 2), info.get("Slides"));
        assertEquals("Google Drive", info.get(FileInfo.WHERE));
        assertEquals(null, info.get(FileInfo.SIZE), "no size row for a file not on disk");
        assertEquals(null, info.get(FileInfo.MODIFIED), "no Unknown dates");
        for (String[] r : info.getRows()) {
            assertFalse("Unknown".equals(r[1]), "no row prints Unknown: " + r[0]);
        }
        assertNull(info.get("Words"));
    }

    /// A document's own commands and Get Info share one set; the older statistics dialog
    /// once held the id file.info too, and opening any document threw.
    @Test
    public void getInfoFitsBesideTheDocumentCommands() throws Exception {
        CommandSet set = new CommandSet();
        CN.callSeriallyAndWait(() -> new DocExtras(new com.codename1.wordprocessing.DocumentView(
                new com.codename1.wordprocessing.DocumentModel())).register(set));
        set.add(new OfficeCommand("file.info", "File", "File", "Get Info", 'a', a -> { }));
        assertEquals("Get Info", set.get("file.info").getLabel());
    }

    @Test
    public void topBarChoiceRoundTripsThroughPreferences() throws Exception {
        assertTrue(TopBarCommands.ids("DOCUMENT").isEmpty());
        TopBarCommands.save("DOCUMENT", Arrays.asList("file.info", "file.print", "file.share"));
        assertEquals(Arrays.asList("file.info", "file.print", "file.share"), TopBarCommands.ids("DOCUMENT"));
        List<String> order = new ArrayList<String>(TopBarCommands.ids("DOCUMENT"));
        // the customize dialog's move-right then move-left, as the arrows do
        TopBarCommands.move(order, 0, 1);
        assertEquals(Arrays.asList("file.print", "file.info", "file.share"), order);
        TopBarCommands.save("DOCUMENT", order);
        CommandSet set = new CommandSet();
        set.add(new OfficeCommand("file.info", "File", "File", "Get Info", 'a', a -> { }));
        set.add(new OfficeCommand("file.share", "File", "File", "Share", 'b', a -> { }));
        List<OfficeCommand> shown = TopBarCommands.commands("DOCUMENT", set);
        // an id the editor does not have is skipped, and the order is kept
        assertEquals(2, shown.size());
        assertEquals("file.info", shown.get(0).getId());
        assertEquals("file.share", shown.get(1).getId());
        final Container slot = new Container();
        CN.callSeriallyAndWait(() -> TopBarCommands.fill(slot, "DOCUMENT", set));
        assertEquals(2, slot.getComponentCount());
        assertEquals("topbar:file.info", slot.getComponentAt(0).getName());
    }

    @Test
    public void windowIsToldTheFileOnOpenSaveAndRename() throws Exception {
        final Form f = new Form("Doc", new BorderLayout());
        DocumentWindow.opened(f, null);
        assertNull(f.getDocumentFile());
        assertFalse(f.isDocumentModified());
        DocumentWindow.edited(f);
        assertTrue(f.isDocumentModified());
        LocalStorageProvider storage = new LocalStorageProvider(storageDir());
        String id = storage.save(null, "Doc", new byte[1]);
        DocumentWindow.saved(f, storage.localPath(id));
        assertEquals(storageDir() + id, f.getDocumentFile());
        assertFalse(f.isDocumentModified());
        DocumentWindow.renamed(f, "/tmp/renamed.cn1office");
        assertEquals("/tmp/renamed.cn1office", f.getDocumentFile());
        DocumentWindow.opened(f, "/tmp/other.cn1office");
        assertEquals("/tmp/other.cn1office", f.getDocumentFile());
        DocumentWindow.closed(f);
        assertNull(f.getDocumentFile());
    }
}
