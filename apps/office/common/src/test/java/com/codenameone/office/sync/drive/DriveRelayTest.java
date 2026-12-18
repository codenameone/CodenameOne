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
import com.codename1.testing.junit.CodenameOneTest;
import com.codenameone.office.e2ee.DeviceIdentity;
import com.codenameone.office.e2ee.DocumentCrypto;
import com.codenameone.office.e2ee.MemberKeys;
import com.codenameone.office.storage.BlobFolder;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/// Encrypted shared editing through an in-memory stand-in for a cloud drive folder:
/// replicas converge, catch up after being offline, join from a snapshot, and the
/// folder never holds plain text or accepts a tampered file.
@CodenameOneTest
public class DriveRelayTest {
    private static final String DOC = "drive-doc";
    private static final String MARKER = "ZebraPlaintextMarker";

    /// A folder in memory, like a drive: names map to bytes, ids are generated.
    static final class MemoryFolder implements BlobFolder {
        final Map<String, byte[]> files = new LinkedHashMap<String, byte[]>();

        @Override
        public List<Blob> list() {
            List<Blob> out = new ArrayList<Blob>();
            for (String n : files.keySet()) {
                out.add(new Blob("id-" + n, n));
            }
            // a service lists in its own order
            Collections.reverse(out);
            return out;
        }

        @Override
        public byte[] read(Blob blob) throws IOException {
            byte[] b = files.get(blob.getName());
            if (b == null) {
                throw new IOException("404");
            }
            return b.clone();
        }

        @Override
        public void put(String name, byte[] data) {
            files.put(name, data.clone());
        }

        @Override
        public void delete(Blob blob) {
            files.remove(blob.getName());
        }

        boolean containsText(String s) throws IOException {
            for (byte[] b : files.values()) {
                if (new String(b, "UTF-8").indexOf(s) >= 0) {
                    return true;
                }
            }
            return false;
        }
    }

    private static final DriveRelay.Trust ALL = new DriveRelay.Trust() {
        @Override
        public boolean accept(MemberKeys keys) {
            return true;
        }
    };

    private static final class Client {
        final DeviceIdentity id;
        final DocumentCrypto crypto;
        final CollabDocument doc;
        final DriveRelay relay;

        Client(MemoryFolder f, DeviceIdentity id, String replica) throws IOException {
            this.id = id;
            crypto = new DocumentCrypto(DOC, id);
            crypto.addMember(id.publicKeys());
            doc = new CollabDocument(replica);
            relay = new DriveRelay(f, crypto, id.getMember(), doc, ALL);
            relay.publishKeys(id.publicKeys());
        }

        String text() {
            return doc.getText("body").toString();
        }
    }

    private static Client[] team(MemoryFolder f) throws IOException {
        Client a = new Client(f, DeviceIdentity.generate("alice"), "ra");
        Client b = new Client(f, DeviceIdentity.generate("bob"), "rb");
        a.relay.pull();
        // alice invited bob: a key file in the folder alone makes nobody a reader
        a.crypto.addReader(b.id.getMember(), null);
        a.relay.writeWraps(a.crypto.createFirstEpoch());
        b.relay.pull();
        return new Client[] {a, b};
    }

    @Test
    public void concurrentEditsConvergeAndTheFolderHoldsOnlyCiphertext() throws IOException {
        MemoryFolder f = new MemoryFolder();
        Client[] c = team(f);
        c[0].doc.getText("body").insert(0, "Hello " + MARKER);
        c[0].relay.push();
        c[1].relay.pull();
        assertEquals("Hello " + MARKER, c[1].text());

        // both edit at once, neither has seen the other's change
        c[0].doc.getText("body").insert(0, "A:");
        c[1].doc.getText("body").insert(c[1].text().length(), " :B");
        c[0].relay.push();
        c[1].relay.push();
        c[0].relay.pull();
        c[1].relay.pull();
        assertEquals(c[0].text(), c[1].text());
        assertTrue(c[0].text().startsWith("A:") && c[0].text().endsWith(" :B"));
        assertEquals(c[0].doc.snapshot(), c[1].doc.snapshot());
        assertFalse(f.containsText(MARKER));
    }

    @Test
    public void anOfflineClientCatchesUpAndAThirdJoinsFromASnapshot() throws IOException {
        MemoryFolder f = new MemoryFolder();
        Client[] c = team(f);
        for (int i = 0; i < 5; i++) {
            c[0].doc.getText("body").insert(c[0].text().length(), "a" + i);
            c[0].relay.push();
        }
        // bob was offline and edited meanwhile
        c[1].doc.getText("body").insert(0, "bob ");
        c[1].relay.push();
        c[1].relay.pull();
        c[0].relay.pull();
        assertEquals(c[0].text(), c[1].text());

        c[0].relay.compact();
        int batches = 0;
        for (String n : f.files.keySet()) {
            if (n.startsWith(DriveRelay.OPS)) {
                batches++;
            }
        }
        assertEquals(0, batches);

        Client carol = new Client(f, DeviceIdentity.generate("carol"), "rc");
        c[0].relay.pull();
        c[0].crypto.addMember(carol.id.publicKeys());
        c[0].crypto.addReader(carol.id.getMember(), null);
        c[0].relay.writeWraps(c[0].crypto.shareHistory(carol.id.publicKeys()));
        carol.relay.pull();
        assertEquals(c[0].text(), carol.text());
    }

    @Test
    public void aTamperedBatchIsNotApplied() throws IOException {
        MemoryFolder f = new MemoryFolder();
        Client[] c = team(f);
        c[0].doc.getText("body").insert(0, "secret");
        c[0].relay.push();
        for (Map.Entry<String, byte[]> e : f.files.entrySet()) {
            if (e.getKey().startsWith(DriveRelay.OPS)) {
                byte[] b = e.getValue();
                int i = b.length - 10;
                b[i] = (byte) (b[i] == 'A' ? 'B' : 'A');
            }
        }
        assertEquals(0, c[1].relay.pull());
        assertEquals("", c[1].text());
    }

    @Test
    public void aRevokedMemberCannotReadWhatIsWrittenAfter() throws IOException {
        MemoryFolder f = new MemoryFolder();
        Client[] c = team(f);
        c[0].doc.getText("body").insert(0, "before");
        c[0].relay.push();
        c[1].relay.pull();
        c[0].relay.revoke(Collections.singleton("bob"));
        c[0].doc.getText("body").insert(0, "after ");
        c[0].relay.push();
        c[1].relay.pull();
        assertEquals("before", c[1].text());
    }

    @Test
    public void presenceIsEncryptedAndDelivered() throws IOException {
        MemoryFolder f = new MemoryFolder();
        Client[] c = team(f);
        c[0].relay.publishPresence("cursor=3 " + MARKER);
        c[1].relay.pull();
        assertEquals("cursor=3 " + MARKER, c[1].relay.getPresence().get("ra"));
        assertFalse(f.containsText(MARKER));
    }
}
