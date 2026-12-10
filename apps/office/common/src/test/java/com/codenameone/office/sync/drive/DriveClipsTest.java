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
package com.codenameone.office.sync.drive;

import com.codename1.collab.CollabDocument;
import com.codename1.io.FileSystemStorage;
import com.codename1.presentation.Presentation;
import com.codename1.presentation.PresentationModel;
import com.codename1.testing.junit.CodenameOneTest;
import com.codename1.wordprocessing.Picture;
import com.codenameone.office.e2ee.DeviceIdentity;
import com.codenameone.office.sync.ClipBlobs;
import com.codenameone.office.sync.ClipBlobsTest;
import com.codenameone.office.sync.DeckSync;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/// An encrypted Drive session over a deck with a clip: the owner's deck moves its clip into
/// the session's clip folder before the first snapshot, a joiner plays it from there, and
/// the folder holds nothing a reader without the key could use.
@CodenameOneTest
public class DriveClipsTest {
    private static final DriveSession.Access NO_SHARING = new DriveSession.Access() {
        @Override
        public void share(String folderId, String email) {
        }

        @Override
        public void unshare(String folderId, String email) {
        }
    };

    private static boolean contains(byte[] hay, byte[] needle) {
        outer:
        for (int i = 0; i + needle.length <= hay.length; i++) {
            for (int j = 0; j < needle.length; j++) {
                if (hay[i + j] != needle[j]) {
                    continue outer;
                }
            }
            return true;
        }
        return false;
    }

    @Test
    public void aJoinerPlaysTheOwnersClipFromTheSealedClipFolder() throws Exception {
        DriveRelayTest.MemoryFolder folder = new DriveRelayTest.MemoryFolder();
        DriveRelayTest.MemoryFolder clips = new DriveRelayTest.MemoryFolder();
        Presentation deck = ClipBlobsTest.streamedDeck("driveclips.pptx");
        CollabDocument aliceDoc = new CollabDocument("ra");
        final DeckSync aliceDeck = new DeckSync(new PresentationModel(deck), aliceDoc, "root/");
        aliceDeck.seed();
        DriveSession alice = new DriveSession(folder, NO_SHARING, "fold", DeviceIdentity.generate("alice@example.com"),
                aliceDoc, true, null, false, clips, aliceDeck::shareClips);
        alice.invite("bob@example.com");

        CollabDocument bobDoc = new CollabDocument("rb");
        DriveSession bob = new DriveSession(folder, NO_SHARING, "fold", DeviceIdentity.generate("bob@example.com"),
                bobDoc, false, null, false, clips, null);
        alice.poll();
        bob.poll();
        assertTrue(bob.hasContent());

        // nothing in either folder holds the clip's bytes: the snapshot carries a reference
        byte[] probe = new byte[64];
        System.arraycopy(ClipBlobsTest.clip(), 4096, probe, 0, probe.length);
        assertFalse(clips.files.isEmpty());
        for (Map.Entry<String, byte[]> e : clips.files.entrySet()) {
            assertTrue(e.getKey().startsWith("clip-"), e.getKey());
            assertFalse(contains(e.getValue(), probe), "plain clip bytes in " + e.getKey());
        }
        for (byte[] b : folder.files.values()) {
            assertFalse(contains(b, probe), "plain clip bytes in the session folder");
        }

        PresentationModel joined = new PresentationModel(new Presentation());
        DeckSync bobDeck = new DeckSync(joined, bobDoc, "root/");
        ClipBlobs bobClips = bob.getClipBlobs();
        assertNotNull(bobClips);
        bobDeck.setClipBlobs(bobClips);
        bobDeck.load();
        Picture got = ClipBlobsTest.onlyClip(joined.getPresentation());
        assertNotNull(got);
        assertTrue(got.isStreamed());
        assertArrayEquals(ClipBlobsTest.clip(), got.data());
        String cached = got.streamFile();
        FileSystemStorage fs = FileSystemStorage.getInstance();
        assertTrue(fs.exists(cached));
        // closing the session takes the fetched clip off the device
        bobClips.close();
        assertFalse(fs.exists(cached));
    }

    @Test
    public void aTamperedClipBlobIsRefusedByTheSessionKey() throws Exception {
        DriveRelayTest.MemoryFolder folder = new DriveRelayTest.MemoryFolder();
        DriveRelayTest.MemoryFolder clips = new DriveRelayTest.MemoryFolder();
        Presentation deck = ClipBlobsTest.streamedDeck("driveclips-tamper.pptx");
        CollabDocument aliceDoc = new CollabDocument("ra");
        DeckSync aliceDeck = new DeckSync(new PresentationModel(deck), aliceDoc, "root/");
        aliceDeck.seed();
        DriveSession alice = new DriveSession(folder, NO_SHARING, "fold", DeviceIdentity.generate("alice@example.com"),
                aliceDoc, true, null, false, clips, aliceDeck::shareClips);
        alice.invite("bob@example.com");
        CollabDocument bobDoc = new CollabDocument("rb");
        DriveSession bob = new DriveSession(folder, NO_SHARING, "fold", DeviceIdentity.generate("bob@example.com"),
                bobDoc, false, null, false, clips, null);
        alice.poll();
        bob.poll();
        for (Map.Entry<String, byte[]> e : clips.files.entrySet()) {
            if (e.getKey().endsWith(".0")) {
                byte[] b = e.getValue();
                b[b.length / 2] = (byte) (b[b.length / 2] == 'A' ? 'B' : 'A');
            }
        }
        ClipBlobs.sweepCache();
        PresentationModel joined = new PresentationModel(new Presentation());
        DeckSync bobDeck = new DeckSync(joined, bobDoc, "root/");
        bobDeck.setClipBlobs(bob.getClipBlobs());
        bobDeck.load();
        Picture got = ClipBlobsTest.onlyClip(joined.getPresentation());
        assertNotNull(got);
        assertThrows(IOException.class, () -> got.openStream().close());
    }
}
