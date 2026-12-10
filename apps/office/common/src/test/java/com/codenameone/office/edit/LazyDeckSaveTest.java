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

import com.codename1.io.FileSystemStorage;
import com.codename1.presentation.PictureElement;
import com.codename1.presentation.Presentation;
import com.codename1.presentation.ShapeElement;
import com.codename1.presentation.Slide;
import com.codename1.presentation.SlideElement;
import com.codename1.presentation.TextFrame;
import com.codename1.testing.junit.CodenameOneTest;
import com.codename1.wordprocessing.Picture;
import com.codenameone.office.model.OfficeFile;
import com.codenameone.office.model.PartKind;
import com.codenameone.office.storage.LocalStorageProvider;
import java.io.OutputStream;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/// A deck opened from a file leaves its clips in that file, and saving it replaces the file
/// by renaming a finished copy over it, so the file is never corrupted and the clips still
/// play after any number of saves.
@CodenameOneTest
public class LazyDeckSaveTest {
    private static final byte[] PNG = {(byte) 0x89, 'P', 'N', 'G', 13, 10, 26, 10, 0, 0, 0, 13, 'I', 'H', 'D',
        'R', 0, 0, 0, 1, 0, 0, 0, 1, 8, 6, 0, 0, 0, 31, 21, (byte) 0xc4, (byte) 0x89, 0, 0, 0, 10, 'I', 'D', 'A',
        'T', 120, (byte) 0x9c, 99, 0, 1, 0, 0, 5, 0, 1, 13, 10, 45, (byte) 0xb4, 0, 0, 0, 0, 'I', 'E', 'N', 'D',
        (byte) 0xae, 'B', 96, (byte) 0x82};

    private static byte[] clip() {
        byte[] b = new byte[40000];
        b[3] = 24;
        b[4] = 'f';
        b[5] = 't';
        b[6] = 'y';
        b[7] = 'p';
        for (int i = 8; i < b.length; i++) {
            b[i] = (byte) (i * 31 + 7);
        }
        return b;
    }

    private static String deckFile(String dir, String name) throws Exception {
        FileSystemStorage fs = FileSystemStorage.getInstance();
        fs.mkdir(dir);
        List<SlideElement> els = new ArrayList<SlideElement>();
        els.add(new PictureElement("p1", new Picture("i1", PNG, "image/png", 160, 90, null), 100, 100, 320, 180)
                .withMedia(new Picture("v1", clip(), "video/mp4", 160, 90, null)));
        Presentation p = new Presentation().withSlides(Collections.singletonList(new Slide("s1").withElements(els)));
        String path = dir + name;
        OutputStream out = fs.openOutputStream(path);
        try {
            p.write(out, Presentation.Format.PPTX);
        } finally {
            out.close();
        }
        return path;
    }

    private static Picture onlyClip(Presentation p) {
        Picture found = null;
        for (Slide s : p.getSlides()) {
            for (SlideElement e : s.elements) {
                if (e instanceof PictureElement && ((PictureElement) e).media != null) {
                    assertTrue(found == null, "one clip");
                    found = ((PictureElement) e).media;
                }
            }
        }
        return found;
    }

    private static void edit(PartEditors.DeckEditor ed, String text) {
        ed.getModel().addElement(0, ShapeElement.textBox(ed.getModel().newId('t'), 10, 10, 200, 40,
                TextFrame.of("t", text, null, null)));
    }

    private static String dir(String name) {
        return FileSystemStorage.getInstance().getAppHomePath() + name + "/";
    }

    @Test
    public void openByPathKeepsClipsInTheFile() throws Exception {
        String path = deckFile(dir("lazy-open"), "deck.pptx");
        OfficeFile f = Imports.readDeck(path);
        assertNotNull(f);
        PartEditors.DeckEditor ed = (PartEditors.DeckEditor) PartEditors.open(f);
        Picture clip = onlyClip(ed.getModel().getPresentation());
        assertTrue(clip.isStreamed(), "the clip stays in the file");
        assertTrue(PartEditors.streamsClips(ed));
        // search, previews and thumbnails read the part data, which carries no clip
        assertEquals(null, onlyClip(Presentation.read(f.getRoot().getData())));
        assertEquals(null, onlyClip(Presentation.read(ed.save())));
        assertArrayEquals(clip(), clip.data(), "and plays from it");
    }

    @Test
    public void saveInPlaceTwiceKeepsTheFileValidAndTheClipPlaying() throws Exception {
        String d = dir("lazy-save");
        String path = deckFile(d, "deck.pptx");
        LocalStorageProvider device = new LocalStorageProvider(d);
        OfficeFile f = Imports.readDeck(path);
        PartEditors.DeckEditor ed = (PartEditors.DeckEditor) PartEditors.open(f);
        SaveTarget t = new SaveTarget(device, path, PartKind.DECK, "pptx");
        for (int round = 1; round <= 2; round++) {
            edit(ed, "Round " + round);
            assertTrue(t.prepare(f, ed, "deck", false));
            t.save(ed, "deck", null);
            assertEquals(path, t.getLocalPath());
            assertFalse(FileSystemStorage.getInstance().exists(d + ".deck.pptx.saving"));
            assertFalse(FileSystemStorage.getInstance().exists(d + ".deck.pptx.replaced"));
            // the open deck still plays its clip from the replaced file
            assertArrayEquals(clip(), onlyClip(ed.getModel().getPresentation()).data(), "round " + round);
            Presentation back = Presentation.read(path, Presentation.Format.PPTX);
            assertTrue(onlyClip(back).isStreamed());
            assertArrayEquals(clip(), onlyClip(back).data(), "saved round " + round);
            assertEquals(round, back.getSlides().get(0).elements.size() - 1);
        }
        // undo reaches a deck sharing the clip, which still plays too
        assertTrue(ed.getModel().undo());
        assertArrayEquals(clip(), onlyClip(ed.getModel().getPresentation()).data());
    }

    @Test
    public void saveUnderANewNameKeepsTheFileTheClipsPlayFrom() throws Exception {
        String d = dir("lazy-saveas");
        String path = deckFile(d, "deck.pptx");
        long before = FileSystemStorage.getInstance().getLength(path);
        LocalStorageProvider device = new LocalStorageProvider(d);
        OfficeFile f = Imports.readDeck(path);
        PartEditors.DeckEditor ed = (PartEditors.DeckEditor) PartEditors.open(f);
        edit(ed, "Renamed");
        SaveTarget t = new SaveTarget(device, path, PartKind.DECK, "pptx");
        t.save(ed, "other", null);
        assertEquals(d + "other.pptx", t.getLocalPath());
        assertEquals(before, FileSystemStorage.getInstance().getLength(path), "the source is untouched");
        Presentation back = Presentation.read(d + "other.pptx", Presentation.Format.PPTX);
        assertArrayEquals(clip(), onlyClip(back).data());
        // saved again in place: the clips stream from deck.pptx, so other.pptx is only replaced
        t.save(ed, "other", null);
        assertArrayEquals(clip(), onlyClip(ed.getModel().getPresentation()).data());
        assertArrayEquals(clip(), onlyClip(Presentation.read(d + "other.pptx", Presentation.Format.PPTX)).data());
    }

    @Test
    public void passwordSaveStreamsEncryptsAndKeepsTheClipPlaying() throws Exception {
        String d = dir("lazy-locked");
        String path = deckFile(d, "deck.pptx");
        LocalStorageProvider device = new LocalStorageProvider(d);
        OfficeFile f = Imports.readDeck(path);
        PartEditors.DeckEditor ed = (PartEditors.DeckEditor) PartEditors.open(f);
        SaveTarget t = new SaveTarget(device, path, PartKind.DECK, "pptx");
        FileSystemStorage fs = FileSystemStorage.getInstance();
        for (int round = 1; round <= 2; round++) {
            edit(ed, "Locked " + round);
            t.save(ed, "deck", "s3cret");
            assertFalse(fs.exists(d + ".deck.pptx.saving"));
            assertFalse(fs.exists(d + ".deck.pptx.replaced"));
            java.io.InputStream in = fs.openInputStream(path);
            byte[] saved;
            try {
                saved = com.codename1.io.Util.readInputStream(in);
            } finally {
                in.close();
            }
            assertTrue(com.codename1.impl.office.PackageCrypto.isEncryptedOoxml(saved), "round " + round);
            Presentation back = Presentation.read(com.codename1.impl.office.PackageCrypto.unlock(saved, "s3cret"));
            assertArrayEquals(clip(), onlyClip(back).data(), "saved round " + round);
            assertEquals(round, back.getSlides().get(0).elements.size() - 1);
            // the open deck plays its clip from the plain copy, not the encrypted file
            Picture playing = onlyClip(ed.getModel().getPresentation());
            assertTrue(playing.isStreamed());
            assertFalse(path.equals(playing.streamFile()));
            assertArrayEquals(clip(), playing.data(), "round " + round);
        }
        // and the app opens the unlocked package as a deck with its clip
        OfficeFile reopened = Imports.read("deck.pptx",
                com.codename1.impl.office.PackageCrypto.unlock(readAll(path), "s3cret"));
        assertNotNull(reopened);
    }

    @Test
    public void passwordSaveAsOdpIsStillRefused() throws Exception {
        String d = dir("lazy-locked-odp");
        String path = deckFile(d, "deck.pptx");
        OfficeFile f = Imports.readDeck(path);
        PartEditors.DeckEditor ed = (PartEditors.DeckEditor) PartEditors.open(f);
        SaveTarget t = new SaveTarget(new LocalStorageProvider(d), null, PartKind.DECK, "odp");
        boolean refused = false;
        try {
            t.save(ed, "copy", "pw");
        } catch (java.io.IOException e) {
            refused = e.getMessage().indexOf(".pptx") >= 0;
        }
        assertTrue(refused);
    }

    private static byte[] readAll(String path) throws Exception {
        java.io.InputStream in = FileSystemStorage.getInstance().openInputStream(path);
        try {
            return com.codename1.io.Util.readInputStream(in);
        } finally {
            in.close();
        }
    }
}
