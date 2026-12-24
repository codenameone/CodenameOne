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

import com.codename1.backend.annotations.Autowired;
import com.codename1.backend.test.BackendTest;
import com.codenameone.office.server.account.Accounts;
import com.codenameone.office.server.documents.Documents;
import com.codenameone.office.server.keys.KeyService;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.fail;

/// Key exchange authorization: members read keys and only their own wraps, only
/// the owner moves the key to a new epoch or wraps it for another account, epochs
/// advance one at a time, and an unshared member loses access to both. Each device
/// of an account keeps keys and wraps of its own.
@BackendTest
class KeyExchangeTest {
    // the device ids of the KEM keys "AAAA", "CCCC" and "EEEE": the hex SHA-256 of the
    // decoded key, as MemberKeys.deviceId() computes it on the client (E2eeDeviceIdTest)
    static final String DEV_A = "709e80c88487a2411e1ee4dfb9f22a861492d20c4765150c0c794abd70f8147c";
    static final String DEV_C = "167fde551ceb2526f04cf9d1d7c73209329c879f5dae478d2f4f4ffc79cd7002";
    static final String DEV_E = "fbca5009dfa90ca29bd8edbd650bc24ecee274b3fe1eb2bc0b4d9e09e25f48d5";

    @Autowired
    private Documents documents;
    @Autowired
    private KeyService keys;
    @Autowired
    private Accounts accounts;

    @Test
    void onlyMembersFetchAndOnlyTheOwnerRotates() throws Exception {
        String alice = Http.account(accounts, "alice-keyx");
        String bob = Http.account(accounts, "bob-keyx");
        keys.publish(alice, alice + "\t2\tAAAA\tBBBB");
        keys.publish(bob, bob + "\t2\tCCCC\tDDDD");
        refused(() -> keys.publish(alice, bob + "\t2\tEEEE\tFFFF"));
        String id = documents.create(alice, "Secret", "", true).id();
        keys.rotate(alice, id, 1, "W1\t1\t" + alice + "\t" + alice + "\t2\tx\ty");
        refused(() -> keys.wraps(bob, id));
        refused(() -> keys.rotate(alice, id, 1, "W1\t1\t" + alice + "\t" + bob + "\t2\tx\ty"));
        documents.share(alice, id, bob, Documents.EDITOR);
        keys.rotate(alice, id, 1, "W1\t1\t" + alice + "\t" + bob + "\t2\tx\ty");
        assertEquals(2, keys.members(bob, id).size());
        assertEquals(1, keys.wraps(bob, id).size());
        assertEquals(bob, keys.wraps(bob, id).get(0).recipient());
        refused(() -> keys.rotate(bob, id, 2, "W1\t2\t" + bob + "\t" + bob + "\t2\tx\ty"));
        refused(() -> keys.rotate(alice, id, 3, "W1\t3\t" + alice + "\t" + alice + "\t2\tx\ty"));
        documents.unshare(alice, id, bob);
        keys.forget(id, bob);
        keys.rotate(alice, id, 2, "W1\t2\t" + alice + "\t" + alice + "\t2\tx\ty");
        assertEquals(2, keys.epoch(id));
        refused(() -> keys.wraps(bob, id));
        refused(() -> keys.members(bob, id));
    }

    /// Fifty devices' certificates, about 7K each, are far past one MySQL TEXT
    /// column; they come back whole and in order, and a stale write that lacks
    /// some of them drops nothing.
    @Test
    void longChainsSurviveAndStaleWritesDropNothing() throws Exception {
        String carol = Http.account(accounts, "carol-chain");
        StringBuilder pad = new StringBuilder();
        for (int i = 0; i < 7000; i++) {
            pad.append((char) ('A' + i % 26));
        }
        StringBuilder bundle = new StringBuilder(carol + "\t2\tAAAA\tBBBB");
        for (int d = 0; d < 50; d++) {
            bundle.append("\nD1\tDEV\t").append(carol).append('\t').append(d).append('\t').append(pad);
        }
        String full = bundle.toString();
        assertTrue(full.length() > 300 * 1024);
        keys.publish(carol, full);
        assertEquals(full, keys.own(carol).keys());
        keys.publish(carol, carol + "\t2\tAAAA\tBBBB\nD1\tREV\t" + carol + "\t3\tx");
        assertEquals(full + "\nD1\tREV\t" + carol + "\t3\tx", keys.own(carol).keys());
    }

    private static String wrap(int epoch, String from, String to, String device) {
        return "W1\t" + epoch + "\t" + from + "\t" + to + "\t2\tx\ty\t" + device;
    }

    /// A second device's keys go beside the first's, never over them; a device that
    /// moves to a new signing key keeps its row, and a line that retires a device's keys
    /// takes that device's row away.
    @Test
    void eachDeviceKeepsItsOwnKeys() throws Exception {
        String dana = Http.account(accounts, "dana-devices");
        keys.publish(dana, dana + "\t2\tBBBB\tAAAA\nD1\tROOT\tx");
        keys.publish(dana, dana + "\t2\tDDDD\tCCCC");
        assertEquals(dana + "\t2\tBBBB\tAAAA\n" + dana + "\t2\tDDDD\tCCCC\nD1\tROOT\tx", keys.own(dana).keys());
        // the first device on a new signing key: the same KEM key, so its own row
        keys.publish(dana, dana + "\t2\tBBBC\tAAAA");
        assertEquals(dana + "\t2\tBBBC\tAAAA\n" + dana + "\t2\tDDDD\tCCCC\nD1\tROOT\tx", keys.own(dana).keys());
        // the second replaced: its successor carries the old keys, retired
        keys.publish(dana, dana + "\t2\tFFFF\tEEEE\t2\tDDDD\tCCCC\tsig");
        assertEquals(dana + "\t2\tBBBC\tAAAA\n" + dana + "\t2\tFFFF\tEEEE\t2\tDDDD\tCCCC\tsig\nD1\tROOT\tx",
                keys.own(dana).keys());
        refused(() -> keys.publish(dana, dana + "\t2\tBBBB"));
        refused(() -> keys.publish(dana, dana + "\t2\tBBBB\t!!!!"));
        String erin = Http.account(accounts, "erin-devices");
        String id = documents.create(dana, "Ledger", "", true).id();
        documents.share(dana, id, erin, Documents.EDITOR);
        // another account's device with the same KEM key is a row of that account
        keys.publish(erin, erin + "\t2\tBBBB\tAAAA");
        assertEquals(2, keys.members(erin, id).size());
        assertEquals(keys.own(dana).keys(), keys.members(erin, id).get(0).keys());
        assertEquals(erin + "\t2\tBBBB\tAAAA", keys.own(erin).keys());
    }

    /// One wrap per device of an epoch, each kept; a member who is not the owner may
    /// hand their own devices the key of an epoch that exists, and nothing more.
    @Test
    void wrapsAreKeptPerDeviceAndMembersHandTheirOwnDevicesTheKey() throws Exception {
        String dana = Http.account(accounts, "dana-wraps");
        String erin = Http.account(accounts, "erin-wraps");
        String id = documents.create(dana, "Ledger", "", true).id();
        documents.share(dana, id, erin, Documents.EDITOR);
        keys.rotate(dana, id, 1, wrap(1, dana, dana, DEV_A) + "\n" + wrap(1, dana, dana, DEV_C));
        assertEquals(2, keys.wraps(dana, id).size());
        // the same device and epoch again replaces its wrap
        keys.rotate(dana, id, 1, wrap(1, dana, dana, DEV_A));
        assertEquals(2, keys.wraps(dana, id).size());
        refused(() -> keys.rotate(dana, id, 1, wrap(1, dana, dana, "../" + DEV_A.substring(3))));
        keys.rotate(dana, id, 1, wrap(1, dana, erin, DEV_A));
        keys.rotate(erin, id, 1, wrap(1, erin, erin, DEV_C));
        assertEquals(2, keys.wraps(erin, id).size());
        // nobody else's devices, and no new epoch
        refused(() -> keys.rotate(erin, id, 1, wrap(1, erin, dana, DEV_E)));
        refused(() -> keys.rotate(erin, id, 2, wrap(2, erin, erin, DEV_E)));
        // a batch with one refused line stores none of it
        refused(() -> keys.rotate(erin, id, 1, wrap(1, erin, erin, DEV_E) + "\n" + wrap(1, erin, dana, DEV_E)));
        assertEquals(2, keys.wraps(erin, id).size());
        // the owner hands a device approved later the key of an earlier epoch
        keys.rotate(dana, id, 2, wrap(2, dana, dana, DEV_A));
        keys.rotate(dana, id, 1, wrap(1, dana, dana, DEV_E));
        assertEquals(2, keys.epoch(id));
        assertEquals(4, keys.wraps(dana, id).size());
    }

    /// A request turned down and a device revoked leave the account's other keys; a
    /// deleted account leaves none.
    @Test
    void forgettingADeviceKeepsTheOthers() throws Exception {
        String fay = Http.account(accounts, "fay-forget");
        keys.publish(fay, fay + "\t2\tBBBB\tAAAA");
        keys.publish(fay, fay + "\t2\tDDDD\tCCCC");
        assertEquals(fay + "\t2\tBBBB\tAAAA", keys.forgetDevice(fay, DEV_C).keys());
        assertEquals(fay + "\t2\tBBBB\tAAAA", keys.forgetDevice(fay, DEV_C).keys());
        refused(() -> keys.forgetDevice(fay, "../" + DEV_A.substring(3)));
        String hal = Http.account(accounts, "hal-forget");
        keys.publish(hal, hal + "\t2\tBBBB\tAAAA");
        // another account's device of the same key is its own row
        keys.forgetDevice(hal, DEV_A);
        assertNull(keys.own(hal).keys());
        assertEquals(fay + "\t2\tBBBB\tAAAA", keys.own(fay).keys());
        keys.publish(fay, fay + "\t2\tDDDD\tCCCC");
        keys.forgetAccount(fay);
        assertNull(keys.own(fay).keys());
    }

    interface Call {
        void run() throws Exception;
    }

    private static void refused(Call c) {
        try {
            c.run();
            fail("expected a refusal");
        } catch (Exception expected) {
            assertTrue(expected.getMessage() != null);
        }
    }
}
