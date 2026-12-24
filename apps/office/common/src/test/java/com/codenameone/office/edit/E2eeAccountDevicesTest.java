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
import com.codenameone.office.e2ee.MemberKeys;
import com.codenameone.office.e2ee.RecoveryKey;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/// Account-level device attestation: a device's keys count for other members only
/// with a certificate chain to the account root they pinned.
@CodenameOneTest
public class E2eeAccountDevicesTest {
    /// A row of keys per device, as the backend keeps them; every account is a member, and
    /// every wrap is kept and handed to the account it names, for its own document.
    static final class Server {
        final FakeKeyRows keys = new FakeKeyRows();
        // document id, wrap line
        final List<String[]> wraps = new ArrayList<String[]>();

        E2eeClient.Exchange as(final String user) {
            return new E2eeClient.Exchange() {
                public void publish(String k) {
                    keys.publish(user, k);
                }

                public void forgetDevice(String deviceId) {
                    keys.forget(user, deviceId);
                }

                public List<String> members(String id) {
                    List<String> out = new ArrayList<String>();
                    for (String u : keys.accounts()) {
                        out.add(keys.bundle(u));
                    }
                    return out;
                }

                public List<String> wraps(String id) {
                    List<String> out = new ArrayList<String>();
                    for (String[] w : wraps) {
                        if (w[0].equals(id) && user.equals(DocumentCrypto.wrapRecipient(w[1]))) {
                            out.add(w[1]);
                        }
                    }
                    return out;
                }

                public void store(String id, int epoch, List<String> lines) {
                    for (String l : lines) {
                        wraps.add(new String[] {id, l});
                    }
                }

                public String own() {
                    return keys.bundle(user);
                }
            };
        }
    }

    private static E2eeClient client(Server s, DeviceIdentity id) {
        return new E2eeClient(id, s.as(id.getMember()), new KeyPins());
    }

    private static int docs;

    // bob shares a new document with alice: its id, or null when he could not
    private static String bobShares(E2eeClient bob) throws Exception {
        String doc = "d" + (++docs);
        return bob.share(bob.create(doc), doc, "alice") ? doc : null;
    }

    private static boolean opens(E2eeClient device, String doc) throws Exception {
        return doc != null && device.open(doc) != null;
    }

    private static void noWrapNames(Server s, DeviceIdentity device) {
        for (String[] w : s.wraps) {
            assertNotEquals(device.publicKeys().deviceId(), DocumentCrypto.wrapDevice(w[1]), w[1]);
        }
    }

    /// A device waiting for approval is not a keys change: a share goes to the account's
    /// approved device, and the waiting one is given nothing.
    @Test
    public void aDeviceNobodyApprovedGetsNoKey() throws Exception {
        Server s = new Server();
        E2eeClient alice1 = client(s, DeviceIdentity.generate("alice"));
        alice1.publish();
        DeviceIdentity alice2Id = DeviceIdentity.generate("alice");
        E2eeClient alice2 = client(s, alice2Id);
        alice2.publish();
        DeviceIdentity bobId = DeviceIdentity.generate("bob");
        E2eeClient bob = client(s, bobId);
        bob.publish();
        String doc = bobShares(bob);
        assertNotNull(doc);
        assertTrue(bob.getChangedMembers().isEmpty(), bob.getChangedMembers().toString());
        assertTrue(opens(alice1, doc));
        assertFalse(opens(alice2, doc));
        noWrapNames(s, alice2Id);
    }

    @Test
    public void vouchedDeviceIsAcceptedAndRevokingRemovesIt() throws Exception {
        Server s = new Server();
        DeviceIdentity alice1Id = DeviceIdentity.generate("alice");
        E2eeClient alice1 = client(s, alice1Id);
        alice1.publish();
        DeviceIdentity bobId = DeviceIdentity.generate("bob");
        E2eeClient bob = client(s, bobId);
        bob.publish();
        String before = bobShares(bob);
        assertTrue(opens(alice1, before));

        DeviceIdentity alice2Id = DeviceIdentity.generate("alice");
        E2eeClient alice2 = client(s, alice2Id);
        alice2.publish();
        MemberKeys pending = alice1.pendingDevice();
        assertNotNull(pending);
        assertEquals(AccountChain.approvalCode(alice2Id.publicKeys()), AccountChain.approvalCode(pending));
        alice1.approve(pending);
        assertNull(alice1.pendingDevice());
        String after = bobShares(bob);
        assertNotNull(after);
        assertTrue(bob.getChangedMembers().isEmpty());
        // both of alice's devices were given the key
        assertTrue(opens(alice2, after));
        assertTrue(opens(alice1, after));
        // what bob shared before alice2 was approved reaches it from alice1, the next time
        // alice1 opens it
        assertFalse(opens(alice2, before));
        assertTrue(opens(alice1, before));
        assertTrue(opens(alice2, before));

        alice1.revoke(alice2Id.publicKeys());
        assertFalse(alice1.getTrust().accepts(alice2Id.publicKeys()));
        assertTrue(alice1.getTrust().accepts(alice1Id.publicKeys()));
        // the revoked device's keys left the server with the revocation
        assertFalse(s.keys.bundle("alice").contains(alice2Id.publicKeys().serialize()));
        // it writes them back, beside alice1's: only alice1 is given the next key
        alice2.publish();
        String revoked = bobShares(bob);
        assertNotNull(revoked);
        assertTrue(bob.getChangedMembers().isEmpty());
        assertTrue(opens(alice1, revoked));
        assertFalse(opens(alice2, revoked));
        // the server relays the revoked device's keys alone, with the current chain: refused
        s.keys.replace("alice", AccountChain.bundle(alice2Id.publicKeys(), AccountChain.parse("alice", alice1.getChainText())));
        assertNull(bobShares(bob));
        assertTrue(bob.getChangedMembers().contains("alice"));
    }

    @Test
    public void staleCopyCannotUndoARevocation() throws Exception {
        Server s = new Server();
        E2eeClient alice1 = client(s, DeviceIdentity.generate("alice"));
        alice1.publish();
        DeviceIdentity alice2Id = DeviceIdentity.generate("alice");
        E2eeClient alice2 = client(s, alice2Id);
        alice2.publish();
        alice1.approve(alice1.pendingDevice());
        alice2.publish();
        alice1.revoke(alice2Id.publicKeys());
        // alice2 still holds the chain from before the revocation and writes again
        alice2.publish();
        AccountChain.Trust t = AccountChain.parse("alice", AccountChain.chainText(s.keys.bundle("alice"))).verify();
        assertFalse(t.accepts(alice2Id.publicKeys()));
    }

    @Test
    public void serverInjectedDeviceIsRefused() throws Exception {
        Server s = new Server();
        E2eeClient alice = client(s, DeviceIdentity.generate("alice"));
        alice.publish();
        DeviceIdentity bobId = DeviceIdentity.generate("bob");
        E2eeClient bob = client(s, bobId);
        bob.publish();
        assertNotNull(bobShares(bob));
        DeviceIdentity injected = DeviceIdentity.generate("alice");
        // beside alice's real device: passed over, and the real device alone is given the key
        s.keys.publish("alice", AccountChain.bundle(injected.publicKeys(), AccountChain.parse("alice", alice.getChainText())));
        String doc = bobShares(bob);
        assertNotNull(doc);
        assertTrue(opens(alice, doc));
        noWrapNames(s, injected);
        // in place of it: refused, and a keys change for bob to look at
        s.keys.replace("alice", AccountChain.bundle(injected.publicKeys(), AccountChain.parse("alice", alice.getChainText())));
        assertNull(bobShares(bob));
        assertTrue(bob.getChangedMembers().contains("alice"));
        noWrapNames(s, injected);
    }

    @Test
    public void recoveryKeyVouches() throws Exception {
        Server s = new Server();
        E2eeClient alice1 = client(s, DeviceIdentity.generate("alice"));
        alice1.publish();
        RecoveryKey key = alice1.createRecoveryKey();
        RecoveryKey typed = RecoveryKey.parse(key.text());
        assertNotNull(typed);
        assertEquals(key.text(), typed.text());

        DeviceIdentity bobId = DeviceIdentity.generate("bob");
        E2eeClient bob = client(s, bobId);
        bob.publish();
        DeviceIdentity alice3Id = DeviceIdentity.generate("alice");
        E2eeClient alice3 = client(s, alice3Id);
        alice3.publish();
        assertFalse(opens(alice3, bobShares(bob)));
        alice3.approveWithRecovery(alice3Id.publicKeys(), typed);
        assertTrue(opens(alice3, bobShares(bob)));
        // a recovery key the root never certified vouches for nothing
        DeviceIdentity alice4Id = DeviceIdentity.generate("alice");
        E2eeClient alice4 = client(s, alice4Id);
        alice4.publish();
        alice4.approveWithRecovery(alice4Id.publicKeys(), RecoveryKey.generate());
        String later = bobShares(bob);
        assertTrue(opens(alice1, later));
        assertFalse(opens(alice4, later));
        noWrapNames(s, alice4Id);
    }

    @Test
    public void rootChangeIsFlagged() throws Exception {
        Server s = new Server();
        E2eeClient alice = client(s, DeviceIdentity.generate("alice"));
        alice.publish();
        DeviceIdentity bobId = DeviceIdentity.generate("bob");
        E2eeClient bob = client(s, bobId);
        bob.publish();
        assertNotNull(bobShares(bob));
        String before = bob.accountSafetyNumber("alice");
        assertNotNull(before);

        // the server drops the account's chain and roots a new one of its own
        DeviceIdentity fake = DeviceIdentity.generate("alice");
        s.keys.replace("alice", AccountChain.bundle(fake.publicKeys(),
                AccountChain.root(fake.publicKeys(), fake.getSigner())));
        assertNull(bobShares(bob));
        assertTrue(bob.getChangedMembers().contains("alice"));
        KeyPins restored = KeyPins.parse(bob.getPins().serialize());
        AccountChain.Trust t = AccountChain.parse("alice", AccountChain.chainText(s.keys.bundle("alice"))).verify();
        assertEquals(KeyPins.CHANGED, restored.checkRoot("alice", t.getRoot()));
        assertNotEquals(before, KeyPins.safetyNumber(t.getRoot(), alice.getTrust().getRoot()));
    }

    /// A device the user accepted by hand stays without a key once the account has a
    /// chain, and above all once that chain revokes it.
    @Test
    public void revocationOverridesHandAcceptance() throws Exception {
        Server s = new Server();
        E2eeClient alice1 = client(s, DeviceIdentity.generate("alice"));
        alice1.publish();
        DeviceIdentity bobId = DeviceIdentity.generate("bob");
        E2eeClient bob = client(s, bobId);
        bob.publish();
        assertNotNull(bobShares(bob));
        DeviceIdentity alice2Id = DeviceIdentity.generate("alice");
        E2eeClient alice2 = client(s, alice2Id);
        alice2.publish();
        assertFalse(opens(alice2, bobShares(bob)));
        bob.accept(alice2Id.publicKeys());
        assertFalse(opens(alice2, bobShares(bob)));
        alice1.approve(alice1.pendingDevice());
        assertTrue(opens(alice2, bobShares(bob)));
        alice1.revoke(alice2Id.publicKeys());
        alice2.publish();
        bob.accept(alice2Id.publicKeys());
        String doc = bobShares(bob);
        assertNotNull(doc);
        assertTrue(opens(alice1, doc));
        assertFalse(opens(alice2, doc));
    }

    /// A revoked root vouches for nobody; the recovery key hands the root to a new
    /// device, which peers then see as a keys change to confirm.
    @Test
    public void revokedRootIsReplacedThroughTheRecoveryKey() throws Exception {
        Server s = new Server();
        DeviceIdentity alice1Id = DeviceIdentity.generate("alice");
        E2eeClient alice1 = client(s, alice1Id);
        alice1.publish();
        RecoveryKey rk = alice1.createRecoveryKey();
        DeviceIdentity bobId = DeviceIdentity.generate("bob");
        E2eeClient bob = client(s, bobId);
        bob.publish();
        assertNotNull(bobShares(bob));
        String oldRoot = alice1.getTrust().getRoot();

        DeviceIdentity alice3Id = DeviceIdentity.generate("alice");
        E2eeClient alice3 = client(s, alice3Id);
        alice3.publish();
        alice3.revokeWithRecovery(alice1Id.publicKeys(), rk);
        assertFalse(alice3.getTrust().accepts(alice1Id.publicKeys()));
        alice1.publish();
        assertNull(bobShares(bob));
        alice1.approve(alice3Id.publicKeys());
        assertNull(bobShares(bob));

        alice3.takeRootWithRecovery(rk);
        assertNotEquals(oldRoot, alice3.getTrust().getRoot());
        assertTrue(alice3.getTrust().accepts(alice3Id.publicKeys()));
        assertNull(bobShares(bob));
        assertTrue(bob.getChangedMembers().contains("alice"));
        bob.accept(alice3Id.publicKeys());
        String doc = bobShares(bob);
        assertNotNull(doc);
        assertTrue(opens(alice3, doc));
    }

    /// The root can hand itself over before it is revoked; after its revocation an
    /// RR it signs counts for nothing.
    @Test
    public void rootHandsOverOnlyBeforeItsRevocation() throws Exception {
        Server s = new Server();
        DeviceIdentity a1 = DeviceIdentity.generate("alice");
        AccountChain c = AccountChain.root(a1.publicKeys(), a1.getSigner());
        RecoveryKey rk = RecoveryKey.generate();
        c.addRecovery(rk, a1.getSigner());
        DeviceIdentity a2 = DeviceIdentity.generate("alice");
        AccountChain late = AccountChain.parse("alice", c.serialize());
        c.rotateRoot(a2.publicKeys(), a1.getSigner());
        assertTrue(c.verify().accepts(a2.publicKeys()));
        assertFalse(c.verify().getRoot().equals(late.verify().getRoot()));
        late.revoke(a1.publicKeys(), rk.signer());
        Thread.sleep(2);
        late.rotateRoot(a2.publicKeys(), a1.getSigner());
        assertFalse(late.verify().accepts(a2.publicKeys()));
        assertFalse(late.verify().accepts(a1.publicKeys()));
    }
}
