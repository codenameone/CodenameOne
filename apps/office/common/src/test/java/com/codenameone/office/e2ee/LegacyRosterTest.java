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
package com.codenameone.office.e2ee;

import com.codename1.testing.junit.CodenameOneTest;
import org.junit.jupiter.api.Test;

import java.util.Collections;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/// A document shared before its readers were written into the owner's key record
/// keeps the readers it has when its key moves on.
@CodenameOneTest
public class LegacyRosterTest {
    private static String to(List<String> wraps, String member) {
        for (String w : wraps) {
            if (w.split("\t")[3].equals(member)) {
                return w;
            }
        }
        return null;
    }

    @Test
    public void removingOneReaderOfAnOlderDocumentKeepsTheOthers() {
        DeviceIdentity alice = DeviceIdentity.generate("alice");
        DeviceIdentity bob = DeviceIdentity.generate("bob");
        DeviceIdentity carol = DeviceIdentity.generate("carol");
        DocumentCrypto then = new DocumentCrypto("doc-legacy", alice);
        then.writeRoster = false;
        then.addMember(bob.publicKeys());
        then.addMember(carol.publicKeys());
        then.addReader("bob", null);
        then.addReader("carol", null);
        List<String> first = then.createFirstEpoch();

        // today's build opens it: the members the server lists, and the old own wrap
        DocumentCrypto now = new DocumentCrypto("doc-legacy", alice);
        now.addMember(bob.publicKeys());
        now.addMember(carol.publicKeys());
        assertTrue(now.acceptWrap(to(first, "alice")));
        assertTrue(now.isReader("bob"), "a reader of an older document is not one any more");

        List<String> second = now.rotate(Collections.singletonList("carol"));
        String forBob = to(second, "bob");
        assertTrue(forBob != null, "removing carol locked bob out as well");
        assertTrue(to(second, "carol") == null);
        DocumentCrypto bobs = new DocumentCrypto("doc-legacy", bob);
        bobs.addMember(alice.publicKeys());
        assertTrue(bobs.acceptWrap(to(first, "bob")));
        assertTrue(bobs.acceptWrap(forBob));
        assertEquals(2, bobs.getEpoch());
        // and from here on the list is written down: carol is not a reader
        assertFalse(now.isReader("carol"));
    }

    /// At the stricter level the members of an older document who become its readers
    /// are only the ones the rule accepts: the server listing somebody is not enough.
    @Test
    public void onlyAcceptedMembersOfAnOlderDocumentBecomeReaders() {
        DeviceIdentity alice = DeviceIdentity.generate("alice");
        DeviceIdentity bob = DeviceIdentity.generate("bob");
        DeviceIdentity mallory = DeviceIdentity.generate("mallory");
        DocumentCrypto then = new DocumentCrypto("doc-strict", alice);
        then.writeRoster = false;
        then.addMember(bob.publicKeys());
        then.addReader("bob", null);
        List<String> first = then.createFirstEpoch();

        DocumentCrypto now = new DocumentCrypto("doc-strict", alice);
        now.setLegacyReaders(k -> "bob".equals(k.getMember()));
        now.addMember(bob.publicKeys());
        now.addMember(mallory.publicKeys());
        assertTrue(now.acceptWrap(to(first, "alice")));
        List<String> second = now.rotate(Collections.<String>emptyList());
        assertTrue(to(second, "bob") != null, "the compared reader lost the document");
        assertTrue(to(second, "mallory") == null, "a member nobody compared got the key");
    }
}
