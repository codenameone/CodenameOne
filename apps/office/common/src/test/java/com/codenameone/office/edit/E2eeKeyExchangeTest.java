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

import com.codename1.testing.junit.CodenameOneTest;
import com.codenameone.office.e2ee.AccountChain;
import com.codenameone.office.e2ee.DeviceIdentity;
import com.codenameone.office.e2ee.DocumentCrypto;
import com.codenameone.office.e2ee.E2eeClient;
import com.codenameone.office.e2ee.FakeKeyRows;
import com.codenameone.office.e2ee.KeyPins;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/// The key exchange end to end, against an in-memory server that enforces what
/// the backend's KeyService does: members only, own wraps only.
@CodenameOneTest
public class E2eeKeyExchangeTest {
    private static final String DOC = "d1";

    static final class Server {
        final FakeKeyRows keys = new FakeKeyRows();
        final Set<String> members = new HashSet<String>();
        // recipient, wrap line, document id
        final List<String[]> wraps = new ArrayList<String[]>();

        E2eeClient.Exchange as(final String user) {
            return new E2eeClient.Exchange() {
                public void publish(String k) {
                    keys.publish(user, k);
                }

                public void forgetDevice(String deviceId) {
                    keys.forget(user, deviceId);
                }

                public List<String> members(String id) throws IOException {
                    require(user);
                    List<String> out = new ArrayList<String>();
                    for (String m : members) {
                        if (keys.has(m)) {
                            out.add(keys.bundle(m));
                        }
                    }
                    return out;
                }

                public List<String> wraps(String id) throws IOException {
                    require(user);
                    List<String> out = new ArrayList<String>();
                    for (String[] w : wraps) {
                        if (w[0].equals(user) && w[2].equals(id)) {
                            out.add(w[1]);
                        }
                    }
                    return out;
                }

                public String own() {
                    return keys.bundle(user);
                }

                public void store(String id, int epoch, List<String> lines) {
                    for (String l : lines) {
                        int a = l.indexOf('\t', l.indexOf('\t', l.indexOf('\t') + 1) + 1);
                        wraps.add(new String[] {l.substring(a + 1, l.indexOf('\t', a + 1)), l, id});
                    }
                }
            };
        }

        void require(String user) throws IOException {
            if (!members.contains(user)) {
                throw new IOException("404");
            }
        }
    }

    /// The list of readers is the document's, kept in the owner's own wrap: a name the
    /// server adds to its member list is never handed a key, and an owner who opens the
    /// document again still wraps the next key for the people they shared with.
    @Test
    public void aMemberTheServerAddedIsNeverGivenTheKey() throws Exception {
        Server s = new Server();
        DeviceIdentity alice = DeviceIdentity.generate("alice");
        DeviceIdentity bob = DeviceIdentity.generate("bob");
        DeviceIdentity mallory = DeviceIdentity.generate("mallory");
        KeyPins alicePins = new KeyPins();
        E2eeClient a = new E2eeClient(alice, s.as("alice"), alicePins);
        E2eeClient b = new E2eeClient(bob, s.as("bob"), new KeyPins());
        E2eeClient m = new E2eeClient(mallory, s.as("mallory"), new KeyPins());
        a.publish();
        b.publish();
        m.publish();
        s.members.add("alice");
        DocumentCrypto ac = a.create(DOC);
        s.members.add("bob");
        assertTrue(a.share(ac, DOC, "bob"));
        assertTrue(ac.isReader("bob"));

        // the server lists an account of its own; alice never shared with it
        s.members.add("mallory");
        assertNull(m.open(DOC), "no key was wrapped for it");

        // alice opens the document again, as after a restart, and the key moves on
        DocumentCrypto again = new E2eeClient(alice, s.as("alice"), alicePins).open(DOC);
        assertNotNull(again);
        assertTrue(again.isReader("bob"), "the roster came back with the owner's own wrap");
        assertFalse(again.isReader("mallory"));
        a.unshare(again, DOC, "nobody");
        assertEquals(2, again.getEpoch());
        String sealed = again.seal(DocumentCrypto.SNAPSHOT, "ra", "minutes".getBytes());
        DocumentCrypto bc = b.open(DOC);
        assertNotNull(bc);
        assertEquals("minutes", new String(bc.open(sealed, DocumentCrypto.SNAPSHOT)), "bob still reads");
        assertNull(m.open(DOC), "and the new key was not wrapped for the server's member either");
    }

    /// The server answers the owner's own name with keys of its making. They must not
    /// replace the owner's: a wrap "from the owner" signed by them would carry a roster
    /// the server wrote.
    @Test
    public void keysTheServerListsUnderTheOwnersOwnNameAreNotBelieved() throws Exception {
        Server s = new Server();
        DeviceIdentity alice = DeviceIdentity.generate("alice");
        DeviceIdentity forged = DeviceIdentity.generate("alice");
        DeviceIdentity mallory = DeviceIdentity.generate("mallory");
        KeyPins pins = new KeyPins();
        E2eeClient a = new E2eeClient(alice, s.as("alice"), pins);
        a.publish();
        new E2eeClient(mallory, s.as("mallory"), new KeyPins()).publish();
        s.members.add("alice");
        DocumentCrypto ac = a.create(DOC);

        // the server swaps alice's listed keys and plants a newer own wrap naming mallory
        s.keys.replace("alice", forged.publicKeys().serialize());
        s.members.add("mallory");
        DocumentCrypto planted = new DocumentCrypto(DOC, forged);
        planted.addMember(mallory.publicKeys());
        planted.addReader("mallory", null);
        for (String w : planted.createFirstEpoch()) {
            if (w.split("\t")[3].equals("alice")) {
                // addressed to alice's real device, so that only the signature can refuse it
                String toAlice = w.substring(0, w.lastIndexOf('\t') + 1) + alice.publicKeys().deviceId();
                s.wraps.add(new String[] {"alice", toAlice.replace("W1\t1\t", "W1\t2\t"), DOC});
            }
        }
        DocumentCrypto again = new E2eeClient(alice, s.as("alice"), pins).open(DOC);
        assertNotNull(again);
        assertEquals(ac.getEpoch(), again.getEpoch(), "a wrap the server made was accepted as the owner's");
        assertFalse(again.isReader("mallory"), "the server wrote itself onto the roster");
    }

    @Test
    public void shareConvergeUnshareRotateAndKeyChange() throws Exception {
        Server s = new Server();
        DeviceIdentity alice = DeviceIdentity.generate("alice");
        DeviceIdentity bob = DeviceIdentity.generate("bob");
        E2eeClient a = new E2eeClient(alice, s.as("alice"), new KeyPins());
        E2eeClient b = new E2eeClient(bob, s.as("bob"), new KeyPins());
        a.publish();
        b.publish();
        s.members.add("alice");
        DocumentCrypto ac = a.create(DOC);
        s.members.add("bob");
        assertTrue(a.share(ac, DOC, "bob"));
        DocumentCrypto bc = b.open(DOC);
        assertNotNull(bc);
        String line = ac.seal(DocumentCrypto.SNAPSHOT, "ra", "hello".getBytes());
        assertEquals("hello", new String(bc.open(line, DocumentCrypto.SNAPSHOT)));

        // safety numbers agree on both sides
        assertEquals(KeyPins.safetyNumber(alice.publicKeys(), bob.publicKeys()),
                KeyPins.safetyNumber(bob.publicKeys(), alice.publicKeys()));
        assertEquals(71, KeyPins.safetyNumber(alice.publicKeys(), bob.publicKeys()).length());

        // unshare: the server drops bob, alice rotates; bob cannot fetch or read
        s.members.remove("bob");
        a.unshare(ac, DOC, "bob");
        assertEquals(2, ac.getEpoch());
        String after = ac.seal(DocumentCrypto.SNAPSHOT, "ra", "secret".getBytes());
        assertNull(bc.open(after, DocumentCrypto.SNAPSHOT));
        boolean refused = false;
        try {
            b.open(DOC);
        } catch (IOException expected) {
            refused = true;
        }
        assertTrue(refused);

        // a device of bob's that nobody approved, published beside his: passed over
        s.members.add("bob");
        DeviceIdentity bob2 = DeviceIdentity.generate("bob");
        new E2eeClient(bob2, s.as("bob"), new KeyPins()).publish();
        assertTrue(a.share(ac, DOC, "bob"));
        assertTrue(a.getChangedMembers().isEmpty());
        for (String[] w : s.wraps) {
            assertNotEquals(bob2.publicKeys().deviceId(), DocumentCrypto.wrapDevice(w[1]), w[1]);
        }

        // bob's published keys swapped for those, the server's doing: detected, not shared to
        s.keys.replace("bob", AccountChain.bundle(bob2.publicKeys(),
                AccountChain.parse("bob", AccountChain.chainText(s.keys.bundle("bob")))));
        assertFalse(a.share(ac, DOC, "bob"));
        assertEquals(1, a.getChangedMembers().size());
        KeyPins restored = KeyPins.parse(a.getPins().serialize());
        assertEquals(KeyPins.CHANGED, restored.check(bob2.publicKeys()));
        assertEquals(KeyPins.SAME, restored.check(alice.publicKeys()));
    }
}
