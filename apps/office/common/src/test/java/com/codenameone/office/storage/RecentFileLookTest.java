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
import com.codenameone.office.model.PartKind;
import org.junit.jupiter.api.Test;

import java.io.OutputStream;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;

/// A file opened from elsewhere on the device shows on its card as what it is -- a deck as a
/// deck, with a picture of it -- not as the same blank document every time.
@CodenameOneTest
public class RecentFileLookTest {
    @Test
    public void aRememberedFileShowsItsKindAndPicture() throws Exception {
        FileSystemStorage fs = FileSystemStorage.getInstance();
        String dir = fs.getAppHomePath() + "recent-look-test/";
        String elsewhere = fs.getAppHomePath() + "recent-look-files/";
        fs.mkdir(dir);
        fs.mkdir(elsewhere);
        String deck = elsewhere + "talk.pptx";
        String sheet = elsewhere + "budget.xlsx";
        String doc = elsewhere + "notes.md";
        for (String p : new String[] {deck, sheet, doc}) {
            try (OutputStream out = fs.openOutputStream(p)) {
                out.write(1);
            }
        }
        LocalStorageProvider device = new LocalStorageProvider(dir);
        device.remember(deck);
        device.remember(sheet);
        device.remember(doc);
        byte[] png = {(byte) 0x89, 'P', 'N', 'G', 1, 2, 3};
        device.rememberLook(deck, PartKind.DECK, png);

        // read back by a fresh provider, as the next launch does
        List<FileEntry> listed = new LocalStorageProvider(dir).list();
        FileEntry d = find(listed, deck);
        assertEquals(PartKind.DECK, d.getKind(), "the deck is a deck");
        assertArrayEquals(png, d.getThumbnail(), "with the picture taken of it");
        assertEquals(PartKind.SHEET, find(listed, sheet).getKind(), "a workbook by its extension");
        assertEquals(PartKind.DOCUMENT, find(listed, doc).getKind(), "and a document by its");
    }

    private static FileEntry find(List<FileEntry> all, String id) {
        for (FileEntry e : all) {
            if (id.equals(e.getId())) {
                return e;
            }
        }
        assertNotNull(null, "listed: " + id);
        return null;
    }
}
