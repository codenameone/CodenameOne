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
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.fail;

/// Key exchange authorization: members read keys and only their own wraps,
/// only the owner stores wraps, epochs advance one at a time, and an unshared
/// member loses access to both.
@BackendTest
class KeyExchangeTest {
    @Autowired
    private Documents documents;
    @Autowired
    private KeyService keys;
    @Autowired
    private Accounts accounts;

    @Test
    void onlyMembersFetchAndOnlyTheOwnerRotates() throws Exception {
        String alice = Http.account(accounts, "alice-keys");
        String bob = Http.account(accounts, "bob-keys");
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
