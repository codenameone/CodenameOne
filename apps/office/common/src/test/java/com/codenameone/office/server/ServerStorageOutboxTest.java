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

import com.codename1.io.Storage;
import com.codename1.testing.junit.CodenameOneTest;
import com.codename1.ui.Display;
import com.codenameone.office.e2ee.DeviceIdentity;
import com.codenameone.office.e2ee.NeverAnsweringSecureStorage;
import com.codenameone.office.model.OfficeFile;
import com.codenameone.office.model.PartKind;
import com.codenameone.office.storage.FileEntry;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/// A new document saved before this device's end-to-end keys exist. Making them is the
/// first sign-in's work and a keychain may be asking the person; a save waited for them
/// with no end, so a new file could not be closed while they were slow, or never came.
@CodenameOneTest
class ServerStorageOutboxTest {
    private interface EdtWork {
        void run() throws IOException;
    }

    // on the EDT, rethrowing; false when it did not finish within five seconds
    private static boolean onEdt(final EdtWork w) {
        final boolean[] done = new boolean[1];
        final Throwable[] err = new Throwable[1];
        Display.getInstance().callSeriallyAndWait(() -> {
            try {
                w.run();
            } catch (Throwable t) {
                err[0] = t;
            }
            done[0] = true;
        }, 5000);
        if (err[0] instanceof Error) {
            throw (Error) err[0];
        }
        if (err[0] != null) {
            throw new IllegalStateException(err[0]);
        }
        return done[0];
    }

    private static byte[] file(String title, String text) throws IOException {
        OfficeFile f = new OfficeFile(PartKind.DOCUMENT, title);
        f.setPartData(f.getRoot().getId(), text.getBytes("UTF-8"));
        return f.toBytes();
    }

    @Test
    void aNewDocumentIsKeptOnTheDeviceAndSentSealedWhenTheKeysCome() throws Exception {
        final String user = "outbox-" + System.nanoTime() + "@example.com";
        final OfficeTestServer server = new OfficeTestServer();
        final NeverAnsweringSecureStorage keychain = new NeverAnsweringSecureStorage();
        final ServerStorageProvider[] p = new ServerStorageProvider[1];
        final String[] kept = new String[2];
        final byte[] first = file("Plan", "first draft");
        final byte[] second = file("Plan", "second draft");
        assertTrue(onEdt(() -> DeviceIdentity.useStorage(keychain)));
        try {
            assertTrue(onEdt(() -> {
                p[0] = server.keysPending(user);
                kept[0] = p[0].save(null, "Plan", first);
                kept[1] = p[0].save(kept[0], "Plan", second);
            }), "the save waited for the keys");
            assertTrue(onEdt(() -> {
                assertTrue(p[0].keysPending(), "the keychain has not answered");
                assertNotNull(kept[0]);
                assertEquals(kept[0], kept[1], "saved again under the id it was given");
                assertTrue(p[0].isKept(kept[0]));
                assertNull(p[0].serverIdOf(kept[0]), "nothing of it is on the server yet");
                assertTrue(p[0].isEndToEnd(kept[0]), "held as sealed: none of it goes to a cloud model");
                assertTrue(p[0].isOwner(kept[0]));
                assertEquals(0, server.documents(), "nothing reached the server before it could be sealed");
                FileEntry listed = null;
                for (FileEntry e : p[0].list()) {
                    if (e.getId().equals(kept[0])) {
                        listed = e;
                    }
                }
                assertNotNull(listed, "the file list shows it");
                assertEquals("Plan", listed.getTitle());
                assertArrayEquals(second, p[0].load(kept[0]), "it opens from the device");

                // one made and thrown away before the keys came never reaches the server
                String gone = p[0].save(null, "Scratch", first);
                p[0].delete(gone);
                assertFalse(Storage.getInstance().exists(gone));
            }));
        } finally {
            keychain.release();
        }
        long end = System.currentTimeMillis() + 20000;
        final boolean[] sent = new boolean[1];
        while (!sent[0] && System.currentTimeMillis() < end) {
            Thread.sleep(50);
            onEdt(() -> sent[0] = !p[0].keysPending());
        }
        assertTrue(sent[0], "the keys never came");
        assertTrue(onEdt(() -> {
            assertEquals(1, server.documents(), "sent once, the thrown-away one not at all");
            assertTrue(server.allSealed(), "and sealed, title and content");
            String id = server.onlyId();
            assertEquals(id, p[0].serverIdOf(kept[0]));
            assertFalse(p[0].isKept(kept[0]));
            assertFalse(Storage.getInstance().exists(kept[0]), "nothing is left on the device");
            assertArrayEquals(second, p[0].load(id), "the newest save is what was sent");
            assertArrayEquals(second, p[0].load(kept[0]), "the open file still reads under its first id");
            // and a later save of the open file updates that document, not a second one
            byte[] third = file("Plan", "third draft");
            assertEquals(id, p[0].save(kept[0], "Plan", third));
            assertEquals(1, server.documents());
            assertArrayEquals(third, p[0].load(id));
            boolean listedOnce = false;
            for (FileEntry e : p[0].list()) {
                assertFalse(e.getId().equals(kept[0]), "listed under its server id only");
                listedOnce |= e.getId().equals(id) && "Plan".equals(e.getTitle());
            }
            assertTrue(listedOnce, "the sealed title opens");
            DeviceIdentity.useStorage(null);
        }));
    }

    /// A file list asked for while the keys were still being made, and answered after they
    /// came and the kept document went up. The server read its documents before that one got
    /// there and the device keeps it no more, so it was in neither half of the list and
    /// vanished from the files until the next refresh.
    @Test
    void aDocumentSentWhileTheListIsOnItsWayStaysListed() throws Exception {
        final String user = "outbox-list-" + System.nanoTime() + "@example.com";
        final OfficeTestServer server = new OfficeTestServer();
        final NeverAnsweringSecureStorage keychain = new NeverAnsweringSecureStorage();
        final ServerStorageProvider[] p = new ServerStorageProvider[1];
        final String[] kept = new String[1];
        final Object[] out = new Object[2];
        assertTrue(onEdt(() -> DeviceIdentity.useStorage(keychain)));
        try {
            assertTrue(onEdt(() -> {
                p[0] = server.keysPending(user);
                kept[0] = p[0].save(null, "Plan", file("Plan", "first draft"));
                server.holdLists();
            }));
            Display.getInstance().callSerially(() -> {
                try {
                    out[0] = p[0].list();
                } catch (Throwable t) {
                    out[1] = t;
                }
            });
            long end = System.currentTimeMillis() + 5000;
            while (server.heldLists() == 0 && System.currentTimeMillis() < end) {
                Thread.sleep(20);
            }
            assertEquals(1, server.heldLists(), "the list request went out");
            keychain.release();
            end = System.currentTimeMillis() + 20000;
            final boolean[] sent = new boolean[1];
            while (!sent[0] && System.currentTimeMillis() < end) {
                Thread.sleep(50);
                onEdt(() -> sent[0] = !p[0].keysPending());
            }
            assertTrue(sent[0], "the keys never came");
            assertTrue(onEdt(() -> {
                assertEquals(1, server.documents(), "the kept document went up while the list was on its way");
                server.releaseLists();
            }));
            end = System.currentTimeMillis() + 5000;
            while (out[0] == null && out[1] == null && System.currentTimeMillis() < end) {
                Thread.sleep(20);
            }
            assertNull(out[1], String.valueOf(out[1]));
            assertNotNull(out[0], "the list never answered");
            assertTrue(onEdt(() -> {
                String id = p[0].serverIdOf(kept[0]);
                assertNotNull(id);
                boolean listed = false;
                for (Object o : (List<?>) out[0]) {
                    FileEntry e = (FileEntry) o;
                    assertFalse(e.getId().equals(kept[0]), "listed under its server id only");
                    listed |= e.getId().equals(id) && "Plan".equals(e.getTitle());
                }
                assertTrue(listed, "the document sent meanwhile is in the list");
            }));
        } finally {
            keychain.release();
            onEdt(() -> DeviceIdentity.useStorage(null));
        }
    }

    /// Letting the server process a document made while the keys were loading. It was kept
    /// under an outbox entry, and the conversion was sent for that entry, which the server
    /// had never heard of: "The server answered 404". It is sent now, in the clear as asked,
    /// and the keys arriving later do not send it a second time.
    @Test
    void processingADocumentStillKeptSendsItInTheClearOnce() throws Exception {
        final String user = "outbox-process-" + System.nanoTime() + "@example.com";
        final OfficeTestServer server = new OfficeTestServer();
        final NeverAnsweringSecureStorage keychain = new NeverAnsweringSecureStorage();
        final ServerStorageProvider[] p = new ServerStorageProvider[1];
        final String[] kept = new String[1];
        final byte[] data = file("Notes", "for everyone");
        assertTrue(onEdt(() -> DeviceIdentity.useStorage(keychain)));
        try {
            assertTrue(onEdt(() -> {
                p[0] = server.keysPending(user);
                kept[0] = p[0].save(null, "Notes", data);
                assertTrue(p[0].isKept(kept[0]));
                p[0].setServerProcessing(kept[0], "Notes", true, data);
                assertEquals(1, server.documents(), "sent at once: it needs no keys");
                assertFalse(server.allSealed(), "in the clear, as the owner allowed");
                assertEquals(server.onlyId(), p[0].serverIdOf(kept[0]));
                assertFalse(p[0].isKept(kept[0]));
                assertFalse(p[0].isEndToEnd(kept[0]));
            }));
        } finally {
            keychain.release();
        }
        long end = System.currentTimeMillis() + 20000;
        final boolean[] ready = new boolean[1];
        while (!ready[0] && System.currentTimeMillis() < end) {
            Thread.sleep(50);
            onEdt(() -> ready[0] = !p[0].keysPending());
        }
        assertTrue(ready[0], "the keys never came");
        assertTrue(onEdt(() -> {
            assertEquals(1, server.documents(), "the keys arriving did not send it again");
            assertArrayEquals(data, p[0].load(kept[0]));
            DeviceIdentity.useStorage(null);
        }));
    }
}
