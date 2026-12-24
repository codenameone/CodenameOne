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
import com.codenameone.office.e2ee.DeviceIdentity;
import com.codenameone.office.e2ee.DocumentCrypto;
import com.codenameone.office.e2ee.E2eeClient;
import com.codenameone.office.e2ee.KeyPins;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/// A member replacing a device: what the old device signed keeps verifying through
/// the signed key history, and the retired key cannot sign anything new.
@CodenameOneTest
public class E2eeDeviceReplacementTest {
    private static final String DOC = "d1";

    @Test
    public void oldSnapshotOpensAfterDeviceSwitchAndRetiredKeyCannotForge() throws Exception {
        E2eeKeyExchangeTest.Server s = new E2eeKeyExchangeTest.Server();
        DeviceIdentity bob = DeviceIdentity.generate("bob");
        DeviceIdentity alice1 = DeviceIdentity.generate("alice");
        E2eeClient b = new E2eeClient(bob, s.as("bob"), new KeyPins());
        E2eeClient a1 = new E2eeClient(alice1, s.as("alice"), new KeyPins());
        b.publish();
        a1.publish();
        s.members.add("bob");
        DocumentCrypto bc = b.create(DOC);
        s.members.add("alice");
        assertTrue(b.share(bc, DOC, "alice"));
        DocumentCrypto ac1 = a1.open(DOC);
        assertNotNull(ac1);
        String snapshot = ac1.seal(DocumentCrypto.SNAPSHOT, "ra", "old".getBytes("UTF-8"));

        // alice moves to a new device, its key signed by the old one; the history survives storage
        DeviceIdentity alice2 = DeviceIdentity.generate("alice");
        alice2.succeed(alice1);
        DeviceIdentity restored = DeviceIdentity.parse(alice2.serialize());
        assertNotNull(restored);
        assertEquals(alice2.publicKeys().serialize(), restored.publicKeys().serialize());
        E2eeClient a2 = new E2eeClient(restored, s.as("alice"), new KeyPins());
        // the old device vouches for its successor in the account's chain -- a device the
        // chain does not vouch for is never given a key -- and the successor's keys,
        // which retire the old ones, take the old device's place on the server
        a1.approve(restored.publicKeys());
        a2.publish();
        assertTrue(a2.isTrusted());

        // bob's pin follows the signed change; sharing hands over every epoch and rotates
        assertTrue(b.share(bc, DOC, "alice"));
        assertTrue(b.getChangedMembers().isEmpty());
        assertEquals(2, bc.getEpoch());

        // a fresh bob client opens the old snapshot signed by the retired key
        E2eeClient bFresh = new E2eeClient(bob, s.as("bob"), b.getPins());
        DocumentCrypto bc2 = bFresh.open(DOC);
        assertNotNull(bc2);
        assertEquals("old", new String(bc2.open(snapshot, DocumentCrypto.SNAPSHOT), "UTF-8"));

        // so does alice on the new device, and her new content verifies
        DocumentCrypto ac2 = a2.open(DOC);
        assertNotNull(ac2);
        assertEquals("old", new String(ac2.open(snapshot, DocumentCrypto.SNAPSHOT), "UTF-8"));
        String fresh = ac2.seal(DocumentCrypto.SNAPSHOT, "rb", "new".getBytes("UTF-8"));
        assertEquals("new", new String(bc2.open(fresh, DocumentCrypto.SNAPSHOT), "UTF-8"));

        // the retired key, even holding the current epoch key, cannot sign new content
        DocumentCrypto leak = bFresh.open(DOC);
        assertTrue(ac1.acceptWrap(leak.share(alice1.publicKeys())));
        assertEquals(2, ac1.getEpoch());
        String forged = ac1.seal(DocumentCrypto.SNAPSHOT, "rx", "forged".getBytes("UTF-8"));
        assertNull(bc2.open(forged, DocumentCrypto.SNAPSHOT));
    }

    @Test
    public void historyNotSignedByTheOldKeyIsNotTrusted() throws Exception {
        DeviceIdentity alice1 = DeviceIdentity.generate("alice");
        DeviceIdentity alice2 = DeviceIdentity.generate("alice");
        DeviceIdentity mallory = DeviceIdentity.generate("alice");
        alice2.succeed(mallory);
        KeyPins pins = new KeyPins();
        pins.check(alice1.publicKeys());
        assertEquals(KeyPins.CHANGED, pins.check(alice2.publicKeys()));
        assertTrue(!pins.continues(alice2.publicKeys()));
    }
}
