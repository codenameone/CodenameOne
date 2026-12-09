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
import com.codenameone.office.storage.BlobFolder.Blob;
import com.codenameone.office.storage.IncrementalFolder;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/// Encrypted sessions on a drive folder: the owner lets invited devices in, removing a
/// person revokes the drive's access before the key rotates and locks them out of new
/// edits, and a folder with a change feed is polled without listing it.
@CodenameOneTest
public class DriveSessionTest {
    private static final String FOLDER = "fold";

    /// The drive's sharing, recording each call with the owner's key epoch at the time.
    private static final class Sharing implements DriveSession.Access {
        final List<String> calls = new ArrayList<String>();
        DriveSession owner;

        @Override
        public void share(String folderId, String email) {
            calls.add("share " + folderId + " " + email);
        }

        @Override
        public void unshare(String folderId, String email) {
            calls.add("unshare " + folderId + " " + email + " at " + owner.getEpoch());
        }
    }

    /// A folder with a change feed: names in `held` stay out of the feed until released,
    /// as a service may report a later file before an earlier one.
    static final class FeedFolder implements IncrementalFolder {
        final DriveRelayTest.MemoryFolder files = new DriveRelayTest.MemoryFolder();
        final Set<String> held = new HashSet<String>();
        int listings;

        @Override
        public void update(Map<String, Blob> view) {
            view.keySet().retainAll(files.files.keySet());
            for (String n : files.files.keySet()) {
                if (!held.contains(n) && !view.containsKey(n)) {
                    view.put(n, new Blob("id-" + n, n));
                }
            }
        }

        @Override
        public List<Blob> list() {
            listings++;
            return files.list();
        }

        @Override
        public byte[] read(Blob blob) throws IOException {
            return files.read(blob);
        }

        @Override
        public void put(String name, byte[] data) {
            files.put(name, data);
        }

        @Override
        public void delete(Blob blob) {
            files.delete(blob);
        }
    }

    private static String text(CollabDocument d) {
        return d.getText("body").toString();
    }

    @Test
    public void anInvitedDeviceIsLetInAndARemovedOneCannotReadNewEdits() throws IOException {
        DriveRelayTest.MemoryFolder f = new DriveRelayTest.MemoryFolder();
        Sharing sharing = new Sharing();
        CollabDocument aliceDoc = new CollabDocument("ra");
        aliceDoc.getText("body").insert(0, "Plan");
        DriveSession alice = new DriveSession(f, sharing, FOLDER, DeviceIdentity.generate("alice@example.com"),
                aliceDoc, true);
        sharing.owner = alice;
        assertEquals(DriveSession.LIVE, alice.getState());

        // an uninvited device publishes its keys but is never let in
        CollabDocument eveDoc = new CollabDocument("re");
        DriveSession eve = new DriveSession(f, sharing, FOLDER, DeviceIdentity.generate("eve@example.com"),
                eveDoc, false);
        alice.invite("Bob@Example.com");
        assertEquals("share fold Bob@Example.com", sharing.calls.get(0));
        CollabDocument bobDoc = new CollabDocument("rb");
        DriveSession bob = new DriveSession(f, sharing, FOLDER, DeviceIdentity.generate("bob@example.com"),
                bobDoc, false);
        assertEquals(DriveSession.WAITING, bob.getState());
        alice.poll();
        bob.poll();
        eve.poll();
        assertTrue(alice.isLetIn("bob@example.com"));
        assertEquals(DriveSession.LIVE, bob.getState());
        assertEquals("Plan", text(bobDoc));
        assertEquals(DriveSession.WAITING, eve.getState());
        assertEquals("", text(eveDoc));
        assertThrows(IOException.class, () -> bob.invite("mallory@example.com"));

        bobDoc.getText("body").insert(4, " B");
        bob.poll();
        alice.poll();
        assertEquals("Plan B", text(aliceDoc));

        int before = alice.getEpoch();
        alice.remove("bob@example.com");
        // access went first, while the old key was still the current one
        assertEquals("unshare fold bob@example.com at " + before, sharing.calls.get(1));
        assertTrue(alice.getEpoch() > before);
        assertFalse(alice.getInvited().contains("bob@example.com"));

        aliceDoc.getText("body").insert(0, "Secret ");
        alice.poll();
        bob.poll();
        assertEquals("Plan B", text(bobDoc));
    }

    @Test
    public void aFeedFolderIsPolledWithoutListingAndAnEarlyBatchWaitsForItsPredecessor() throws IOException {
        FeedFolder f = new FeedFolder();
        Sharing sharing = new Sharing();
        CollabDocument aliceDoc = new CollabDocument("ra");
        DriveSession alice = new DriveSession(f, sharing, FOLDER, DeviceIdentity.generate("alice@example.com"),
                aliceDoc, true);
        sharing.owner = alice;
        alice.invite("bob@example.com");
        CollabDocument bobDoc = new CollabDocument("rb");
        DriveSession bob = new DriveSession(f, sharing, FOLDER, DeviceIdentity.generate("bob@example.com"),
                bobDoc, false);
        alice.poll();
        bob.poll();
        assertEquals(DriveSession.LIVE, bob.getState());

        aliceDoc.getText("body").insert(0, "one ");
        alice.poll();
        String first = null;
        for (String n : f.files.files.keySet()) {
            if (n.startsWith(DriveRelay.OPS)) {
                first = n;
            }
        }
        f.held.add(first);
        aliceDoc.getText("body").insert(4, "two");
        alice.poll();
        int listed = f.listings;
        // the feed reports the second batch first: it waits rather than being refused
        bob.poll();
        assertEquals("", text(bobDoc));
        f.held.clear();
        bob.poll();
        assertEquals("one two", text(bobDoc));
        assertEquals(listed, f.listings);
    }
}
