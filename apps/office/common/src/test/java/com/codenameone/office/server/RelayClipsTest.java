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
package com.codenameone.office.server;

import com.codename1.collab.CollabDocument;
import com.codename1.presentation.Presentation;
import com.codename1.presentation.PresentationModel;
import com.codename1.testing.junit.CodenameOneTest;
import com.codename1.util.Base64;
import com.codename1.wordprocessing.Picture;
import com.codenameone.office.e2ee.DeviceIdentity;
import com.codenameone.office.e2ee.DocumentCrypto;
import com.codenameone.office.sync.ClipBlobs;
import com.codenameone.office.sync.ClipBlobsTest;
import com.codenameone.office.sync.DeckSync;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/// A server document's live session over a deck with a clip: the owner's clip goes to the
/// relay's blob store through the document API, a joiner plays it from there, and in an
/// end-to-end encrypted document the server holds ciphertext only.
@CodenameOneTest
public class RelayClipsTest {
    private static String newDoc(ServerStorageEndToEndTest.Server s) {
        ServerStorageEndToEndTest.Doc d = new ServerStorageEndToEndTest.Doc("alice");
        d.shared.add("bob");
        s.docs.put("d1", d);
        return "d1";
    }

    private static boolean holds(String base64, byte[] probe) {
        byte[] b = Base64.decode(base64.getBytes(StandardCharsets.UTF_8));
        outer:
        for (int i = 0; i + probe.length <= b.length; i++) {
            for (int j = 0; j < probe.length; j++) {
                if (b[i + j] != probe[j]) {
                    continue outer;
                }
            }
            return true;
        }
        return false;
    }

    private static void session(ClipBlobs.Sealer ownerSealer, ClipBlobs.Sealer joinerSealer, String file)
            throws Exception {
        ServerStorageEndToEndTest.Server s = new ServerStorageEndToEndTest.Server();
        String id = newDoc(s);
        CollabDocument a = new CollabDocument("ra");
        DeckSync owner = new DeckSync(new PresentationModel(ClipBlobsTest.streamedDeck(file)), a, "root/");
        owner.setClipBlobs(new ClipBlobs(new RelayClipStore(ServerStorageEndToEndTest.docs(s, "alice"), id),
                ownerSealer));
        owner.seed();
        String snapshot = a.snapshot();
        assertTrue(snapshot.length() < 20000, "snapshot of " + snapshot.length());
        assertFalse(s.blobs.isEmpty());

        PresentationModel joined = new PresentationModel(new Presentation());
        DeckSync joiner = new DeckSync(joined, CollabDocument.fromSnapshot("rb", snapshot), "root/");
        joiner.setClipBlobs(new ClipBlobs(new RelayClipStore(ServerStorageEndToEndTest.docs(s, "bob"), id),
                joinerSealer));
        ClipBlobs.sweepCache();
        joiner.load();
        Picture got = ClipBlobsTest.onlyClip(joined.getPresentation());
        assertNotNull(got);
        assertArrayEquals(ClipBlobsTest.clip(), got.data());
        if (ownerSealer != null) {
            byte[] probe = new byte[64];
            System.arraycopy(ClipBlobsTest.clip(), 4096, probe, 0, probe.length);
            for (Map.Entry<String, String> e : s.blobs.entrySet()) {
                assertFalse(holds(e.getValue(), probe), "plain clip bytes in " + e.getKey());
            }
        }
    }

    @Test
    public void aJoinerPlaysTheOwnersClipFromTheRelay() throws Exception {
        session(null, null, "relayclips-plain.pptx");
    }

    @Test
    public void anEncryptedDocumentsRelayHoldsCiphertextOnly() throws Exception {
        DeviceIdentity aliceId = DeviceIdentity.generate("alice@example.com");
        DeviceIdentity bobId = DeviceIdentity.generate("bob@example.com");
        DocumentCrypto alice = new DocumentCrypto("d1", aliceId);
        alice.addMember(aliceId.publicKeys());
        alice.addMember(bobId.publicKeys());
        alice.addReader(bobId.getMember(), null);
        DocumentCrypto bob = new DocumentCrypto("d1", bobId);
        bob.addMember(aliceId.publicKeys());
        bob.addMember(bobId.publicKeys());
        List<String> wraps = alice.createFirstEpoch();
        for (String w : wraps) {
            bob.acceptWrap(w);
        }
        session(alice.clipSealer("ra"), bob.clipSealer("rb"), "relayclips-sealed.pptx");
    }

    @Test
    public void aTamperedRelayBlobIsRefused() throws Exception {
        ServerStorageEndToEndTest.Server s = new ServerStorageEndToEndTest.Server();
        String id = newDoc(s);
        ClipBlobs mine = new ClipBlobs(new RelayClipStore(ServerStorageEndToEndTest.docs(s, "alice"), id), null);
        Picture ref = mine.reference(ClipBlobsTest.onlyClip(ClipBlobsTest.streamedDeck("relayclips-tamper.pptx")));
        for (Map.Entry<String, String> e : s.blobs.entrySet()) {
            if (e.getKey().endsWith(".0")) {
                byte[] b = Base64.decode(e.getValue().getBytes(StandardCharsets.UTF_8));
                b[100] ^= 1;
                e.setValue(Base64.encodeNoNewline(b));
            }
        }
        ClipBlobs.sweepCache();
        Picture p = new ClipBlobs(new RelayClipStore(ServerStorageEndToEndTest.docs(s, "bob"), id), null).resolve(ref);
        assertThrows(IOException.class, () -> p.openStream().close());
    }

    @Test
    public void theRelaysQuotaRefusesAClipThatDoesNotFit() throws Exception {
        ServerStorageEndToEndTest.Server s = new ServerStorageEndToEndTest.Server();
        String id = newDoc(s);
        s.blobQuota = 1000;
        ClipBlobs mine = new ClipBlobs(new RelayClipStore(ServerStorageEndToEndTest.docs(s, "alice"), id), null);
        Picture clip = ClipBlobsTest.onlyClip(ClipBlobsTest.streamedDeck("relayclips-quota.pptx"));
        assertThrows(IOException.class, () -> mine.reference(clip));
    }
}
