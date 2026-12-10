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
        // what the app does when it starts: removes temporary files a crash left, and the
        // plain copies older versions kept beside a protected deck
        SealedSpool.sweep();
        before = existing();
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
            // the open deck plays its clip decrypted on demand from the protected file itself
            Picture playing = onlyClip(ed.getModel().getPresentation());
            assertTrue(playing.isStreamed());
            assertEquals(path, playing.streamFile());
            assertArrayEquals(clip(), playing.data(), "round " + round);
            assertNoPlainDeck(d);
        }
        // reopened lazily with the password, the clip still decrypts from the file
        Presentation lazy = Presentation.read(path, Presentation.Format.PPTX, "s3cret");
        assertTrue(onlyClip(lazy).isStreamed());
        assertArrayEquals(clip(), onlyClip(lazy).data());
        // and the app opens the unlocked package as a deck with its clip
        OfficeFile reopened = Imports.read("deck.pptx",
                com.codename1.impl.office.PackageCrypto.unlock(readAll(path), "s3cret"));
        assertNotNull(reopened);
        assertNoPlainDeck(d);
        // a wrong password does not open it
        boolean refused = false;
        try {
            Presentation.read(path, Presentation.Format.PPTX, "wrong");
        } catch (java.io.IOException e) {
            refused = true;
        }
        assertTrue(refused);
    }

    // the files other tests left in the shared home before this one started
    private static java.util.Set<String> before = new java.util.HashSet<String>();

    private static java.util.Set<String> existing() throws Exception {
        FileSystemStorage fs = FileSystemStorage.getInstance();
        java.util.Set<String> out = new java.util.HashSet<String>();
        String[] dirs = {fs.getAppHomePath(), SealedSpool.tempDir()};
        for (String dir : dirs) {
            String[] names = fs.listFiles(dir);
            for (int i = 0; names != null && i < names.length; i++) {
                out.add(dir + names[i]);
            }
        }
        return out;
    }

    // no file this test's saves and opens wrote, in the document folder, the app's home or its
    // temporary directory, is a plain presentation package: a ZIP holding ppt/ entries
    private static void assertNoPlainDeck(String docs) throws Exception {
        FileSystemStorage fs = FileSystemStorage.getInstance();
        String[] dirs = {docs, fs.getAppHomePath(), SealedSpool.tempDir()};
        for (String dir : dirs) {
            String[] names = fs.listFiles(dir);
            for (int i = 0; names != null && i < names.length; i++) {
                String n = dir + names[i];
                if (before.contains(n) || fs.isDirectory(n) || fs.getLength(n) < 4) {
                    continue;
                }
                byte[] b = readAll(n);
                boolean zip = b[0] == 'P' && b[1] == 'K' && b[2] == 3 && b[3] == 4;
                assertFalse(zip && new String(b, "ISO-8859-1").indexOf("ppt/") >= 0, "plain deck left at " + n);
            }
        }
    }

    @Test
    public void passwordSaveAsOdpStreamsEncryptsEachEntryAndKeepsTheClipPlaying() throws Exception {
        SealedSpool.sweep();
        before = existing();
        String d = dir("lazy-locked-odp");
        FileSystemStorage fs = FileSystemStorage.getInstance();
        // a run of an older version may have left a plain deck in this folder
        String[] stale = fs.exists(d) ? fs.listFiles(d) : null;
        for (int i = 0; stale != null && i < stale.length; i++) {
            fs.delete(d + stale[i]);
        }
        String pptx = deckFile(d, "source.pptx");
        String path = d + "deck.odp";
        OutputStream plainOut = fs.openOutputStream(path);
        try {
            Presentation.read(pptx, Presentation.Format.PPTX).write(plainOut, Presentation.Format.ODP);
        } finally {
            plainOut.close();
        }
        fs.delete(pptx);
        OfficeFile f = Imports.readDeck(path);
        PartEditors.DeckEditor ed = (PartEditors.DeckEditor) PartEditors.open(f);
        assertTrue(onlyClip(ed.getModel().getPresentation()).isStreamed());
        SaveTarget t = new SaveTarget(new LocalStorageProvider(d), path, PartKind.DECK, "odp");
        // round 1 encrypts from the plain file, round 2 from the encrypted file it replaced
        for (int round = 1; round <= 2; round++) {
            edit(ed, "Locked " + round);
            t.save(ed, "deck", "s3cret");
            assertFalse(fs.exists(d + ".deck.odp.saving"));
            assertFalse(fs.exists(d + ".deck.odp.replaced"));
            byte[] saved = readAll(path);
            java.util.Map<String, byte[]> parts = com.codename1.impl.office.ZipParts.read(
                    new java.io.ByteArrayInputStream(saved), "OpenDocument package");
            assertTrue(new String(parts.get("META-INF/manifest.xml"), "UTF-8").indexOf("encryption-data") >= 0);
            assertFalse(plainContent(parts.get("content.xml")), "content.xml is encrypted, round " + round);
            // the existing whole-package reader opens it
            Presentation back = Presentation.read(
                    com.codename1.impl.office.PackageCrypto.unlock(saved, "s3cret"));
            assertArrayEquals(clip(), onlyClip(back).data(), "saved round " + round);
            assertEquals(round, back.getSlides().get(0).elements.size() - 1);
            // the open deck plays its clip decrypted on demand from the protected file itself
            Picture playing = onlyClip(ed.getModel().getPresentation());
            assertTrue(playing.isStreamed());
            assertEquals(path, playing.streamFile());
            assertArrayEquals(clip(), playing.data(), "round " + round);
            assertNoPlainOdp(d);
        }
        // reopened lazily with the password, the clip still decrypts from the file
        Presentation lazy = Presentation.read(path, Presentation.Format.ODP, "s3cret");
        assertTrue(onlyClip(lazy).isStreamed());
        assertEquals(path, onlyClip(lazy).streamFile());
        assertArrayEquals(clip(), onlyClip(lazy).data());
        assertNoPlainOdp(d);
        boolean refused = false;
        try {
            Presentation.read(path, Presentation.Format.ODP, "wrong");
        } catch (java.io.IOException e) {
            refused = true;
        }
        assertTrue(refused);
    }

    // no file this test wrote, in the document folder, the app's home or its temporary
    // directory, holds the deck in the clear: a ZIP whose content.xml is readable XML or that
    // carries the clip, or any file with a run of the clip's bytes
    private static void assertNoPlainOdp(String docs) throws Exception {
        FileSystemStorage fs = FileSystemStorage.getInstance();
        byte[] c = clip();
        String window = new String(c, 2000, 256, "ISO-8859-1");
        String[] dirs = {docs, fs.getAppHomePath(), SealedSpool.tempDir()};
        for (String dir : dirs) {
            String[] names = fs.listFiles(dir);
            for (int i = 0; names != null && i < names.length; i++) {
                String n = dir + names[i];
                if (before.contains(n) || fs.isDirectory(n) || fs.getLength(n) < 4) {
                    continue;
                }
                byte[] b = readAll(n);
                assertFalse(new String(b, "ISO-8859-1").indexOf(window) >= 0, "clip in the clear at " + n);
                if (b[0] != 'P' || b[1] != 'K') {
                    continue;
                }
                java.util.Map<String, byte[]> parts;
                try {
                    parts = com.codename1.impl.office.ZipParts.read(new java.io.ByteArrayInputStream(b), "package");
                } catch (java.io.IOException notZip) {
                    continue;
                }
                byte[] content = parts.get("content.xml");
                assertFalse(plainContent(content), "plain deck left at " + n);
                for (byte[] part : parts.values()) {
                    assertFalse(java.util.Arrays.equals(part, c), "plain clip left at " + n);
                }
            }
        }
    }

    private static byte[] readAll(String path) throws Exception {
        java.io.InputStream in = FileSystemStorage.getInstance().openInputStream(path);
        try {
            return com.codename1.io.Util.readInputStream(in);
        } finally {
            in.close();
        }
    }

    /// Whether a content.xml part is readable XML. Its first byte is not the test: an
    /// encrypted part is random bytes, and one save in 256 starts with '<'. The root element's
    /// name surviving in the ciphertext is out of reach of chance.
    private static boolean plainContent(byte[] content) throws java.io.UnsupportedEncodingException {
        return content != null && new String(content, "ISO-8859-1").indexOf("office:document-content") >= 0;
    }
}
