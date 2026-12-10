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
package com.codenameone.office.sync;

import com.codename1.collab.CollabDocument;
import com.codename1.io.FileSystemStorage;
import com.codename1.presentation.PictureElement;
import com.codename1.presentation.Presentation;
import com.codename1.presentation.PresentationModel;
import com.codename1.presentation.Slide;
import com.codename1.presentation.SlideElement;
import com.codename1.testing.junit.CodenameOneTest;
import com.codename1.wordprocessing.Picture;
import org.junit.jupiter.api.Test;

import java.io.OutputStream;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

/// A shared deck's streamed clips travel as content-addressed blobs beside the snapshot:
/// the snapshot stays small, a joiner gets the deck and plays the clip, fetched from the
/// blobs into a cache file, and in an encrypted session no blob holds a plain clip piece.
@CodenameOneTest
public class ClipBlobsTest {
    private static final byte[] PNG = {(byte) 0x89, 'P', 'N', 'G', 13, 10, 26, 10, 0, 0, 0, 13, 'I', 'H', 'D',
        'R', 0, 0, 0, 1, 0, 0, 0, 1, 8, 6, 0, 0, 0, 31, 21, (byte) 0xc4, (byte) 0x89, 0, 0, 0, 10, 'I', 'D', 'A',
        'T', 120, (byte) 0x9c, 99, 0, 1, 0, 0, 5, 0, 1, 13, 10, 45, (byte) 0xb4, 0, 0, 0, 0, 'I', 'E', 'N', 'D',
        (byte) 0xae, 'B', 96, (byte) 0x82};

    public static byte[] clip() {
        byte[] b = new byte[600000];
        b[3] = 24;
        b[4] = 'f';
        b[5] = 't';
        b[6] = 'y';
        b[7] = 'p';
        for (int i = 8; i < b.length; i++) {
            b[i] = (byte) (i * 31 + 7 + (i >> 9));
        }
        return b;
    }

    /// A store that records the blobs and the largest one.
    static final class Memory implements ClipBlobs.Store {
        final Map<String, byte[]> blobs = new HashMap<String, byte[]>();
        int largest;
        int puts;

        @Override
        public void put(String name, byte[] data) {
            blobs.put(name, data.clone());
            largest = Math.max(largest, data.length);
            puts++;
        }

        @Override
        public byte[] get(String name) {
            byte[] b = blobs.get(name);
            return b == null ? new byte[0] : b;
        }
    }

    /// A stand-in for the session key: a keyed XOR and a keyed name.
    static final class Xor implements ClipBlobs.Sealer {
        @Override
        public byte[] seal(byte[] plain) {
            byte[] b = new byte[plain.length + 1];
            b[0] = 42;
            for (int i = 0; i < plain.length; i++) {
                b[i + 1] = (byte) (plain[i] ^ 0x5a ^ i);
            }
            return b;
        }

        @Override
        public byte[] open(byte[] sealed) {
            if (sealed.length == 0 || sealed[0] != 42) {
                return null;
            }
            byte[] b = new byte[sealed.length - 1];
            for (int i = 0; i < b.length; i++) {
                b[i] = (byte) (sealed[i + 1] ^ 0x5a ^ i);
            }
            return b;
        }

        @Override
        public String name(String hash) {
            return "k" + new StringBuilder(hash).reverse();
        }
    }

    public static Presentation streamedDeck(String name) throws Exception {
        FileSystemStorage fs = FileSystemStorage.getInstance();
        List<SlideElement> els = new ArrayList<SlideElement>();
        els.add(new PictureElement("p1", new Picture("i1", PNG, "image/png", 160, 90, null), 100, 100, 320, 180)
                .withMedia(new Picture("v1", clip(), "video/mp4", 160, 90, null)));
        Presentation p = new Presentation().withSlides(Collections.singletonList(new Slide("s1").withElements(els)));
        String path = fs.getAppHomePath() + name;
        OutputStream out = fs.openOutputStream(path);
        try {
            p.write(out, Presentation.Format.PPTX);
        } finally {
            out.close();
        }
        return Presentation.read(path, Presentation.Format.PPTX);
    }

    public static Picture onlyClip(Presentation p) {
        for (Slide s : p.getSlides()) {
            for (SlideElement e : s.elements) {
                if (e instanceof PictureElement && ((PictureElement) e).media != null) {
                    return ((PictureElement) e).media;
                }
            }
        }
        return null;
    }

    private static void share(ClipBlobs.Sealer sealer, String file) throws Exception {
        Presentation deck = streamedDeck(file);
        Picture original = onlyClip(deck);
        assertTrue(original.isStreamed());
        Memory store = new Memory();
        ClipBlobs mine = new ClipBlobs(store, sealer);
        mine.setChunk(256 * 1024);
        CollabDocument a = new CollabDocument("a");
        DeckSync sa = new DeckSync(new PresentationModel(deck), a, "root/");
        sa.setClipBlobs(mine);
        sa.seed();
        String snapshot = a.snapshot();
        assertTrue(snapshot.length() < 20000, "snapshot of " + snapshot.length() + " chars");
        assertTrue(store.largest <= 256 * 1024 + 1, "largest blob " + store.largest);
        assertEquals(4, store.blobs.size(), store.blobs.keySet().toString()); // 3 pieces and a manifest

        // the joiner gets the deck and plays the clip from the blobs
        PresentationModel joined = new PresentationModel(new Presentation());
        DeckSync sb = new DeckSync(joined, CollabDocument.fromSnapshot("b", snapshot), "root/");
        sb.setClipBlobs(new ClipBlobs(store, sealer));
        sb.load();
        Picture got = onlyClip(joined.getPresentation());
        assertNotNull(got);
        assertTrue(got.isStreamed(), "fetched only when played");
        assertEquals("video/mp4", got.mimeType);
        assertArrayEquals(clip(), got.data());
        assertTrue(got.streamFile().indexOf("clip-cache/") >= 0, got.streamFile());

        // sharing the same clip again stores nothing more, and the sharer reads its own clip back
        int puts = store.puts;
        assertSame(original, mine.resolve(mine.reference(original)));
        assertEquals(puts, store.puts);
        if (sealer != null) {
            byte[] firstPiece = new byte[256 * 1024];
            System.arraycopy(clip(), 0, firstPiece, 0, firstPiece.length);
            for (byte[] b : store.blobs.values()) {
                assertFalse(java.util.Arrays.equals(firstPiece, b), "a blob holds a plain piece");
            }
        }
    }

    @Test
    public void joinerPlaysAClipSentAsBlobsAndTheSnapshotStaysSmall() throws Exception {
        share(null, "clipblobs-plain.pptx");
    }

    @Test
    public void encryptedSessionSealsEveryBlob() throws Exception {
        share(new Xor(), "clipblobs-sealed.pptx");
    }

    @Test
    public void aTamperedPieceFailsThePlayNotTheDeck() throws Exception {
        Presentation deck = streamedDeck("clipblobs-tamper.pptx");
        Memory store = new Memory();
        ClipBlobs mine = new ClipBlobs(store, null);
        Picture ref = mine.reference(onlyClip(deck));
        for (Map.Entry<String, byte[]> e : store.blobs.entrySet()) {
            if (e.getKey().endsWith(".0")) {
                e.getValue()[100] ^= 1;
            }
        }
        FileSystemStorage fs = FileSystemStorage.getInstance();
        String cached = fs.getAppHomePath() + "clip-cache/"
                + new String(ref.data(), "UTF-8").substring(0, 64);
        if (fs.exists(cached)) {
            fs.delete(cached);
        }
        Picture p = new ClipBlobs(store, null).resolve(ref);
        boolean failed = false;
        try {
            p.openStream().close();
        } catch (java.io.IOException expected) {
            failed = true;
        }
        assertTrue(failed);
    }
}
