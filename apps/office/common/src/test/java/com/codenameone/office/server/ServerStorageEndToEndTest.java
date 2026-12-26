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

import com.codename1.io.rest.Response;
import com.codename1.io.rest.TestResponses;
import com.codename1.testing.junit.CodenameOneTest;
import com.codename1.util.Base64;
import com.codename1.util.OnComplete;
import com.codenameone.office.api.ContentDto;
import com.codenameone.office.api.DocumentApi;
import com.codenameone.office.api.DocumentDto;
import com.codenameone.office.api.KeyApi;
import com.codenameone.office.api.KeyDto;
import com.codenameone.office.api.NewDocumentDto;
import com.codenameone.office.api.RotateDto;
import com.codenameone.office.api.ShareDto;
import com.codenameone.office.api.TicketDto;
import com.codenameone.office.api.WrapDto;
import com.codenameone.office.e2ee.AccountChain;
import com.codenameone.office.e2ee.DeviceIdentity;
import com.codenameone.office.e2ee.DocumentCrypto;
import com.codenameone.office.e2ee.E2eeClient;
import com.codenameone.office.e2ee.FakeKeyRows;
import com.codenameone.office.e2ee.KeyPins;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import com.codenameone.office.storage.FileEntry;
import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.fail;

/// End-to-end encryption through [ServerStorageProvider] and [KeyApiExchange], against
/// an in-memory server that answers the REST contracts the way the backend does: it
/// keeps what it is sent, checks membership, and never sees a key.
@CodenameOneTest
public class ServerStorageEndToEndTest {
    static final class Doc {
        String title;
        String data;
        boolean endToEnd;
        final String owner;
        final Set<String> shared = new HashSet<String>();

        Doc(String owner) {
            this.owner = owner;
        }
    }

    static final class Server {
        final Map<String, Doc> docs = new HashMap<String, Doc>();
        final Map<String, Doc> trashed = new HashMap<String, Doc>();
        final FakeKeyRows keys = new FakeKeyRows();
        final List<String[]> wraps = new ArrayList<String[]>();
        final List<String> bodies = new ArrayList<String>();
        // the live sessions' blobs, by document and name, and the quota of each document
        final Map<String, String> blobs = new HashMap<String, String>();
        long blobQuota = Long.MAX_VALUE;
        int next;

        boolean member(String user, String id) {
            Doc d = docs.get(id);
            return d != null && (d.owner.equals(user) || d.shared.contains(user));
        }

        int epoch(String id) {
            int max = 0;
            for (String[] w : wraps) {
                if (w[0].equals(id)) {
                    max = Math.max(max, Integer.parseInt(w[1]));
                }
            }
            return max;
        }

        DocumentDto describe(String id, String user) {
            Doc d = docs.get(id);
            return new DocumentDto(id, d.title, d.owner, d.owner.equals(user) ? "owner" : "editor", 0L, 0L,
                    d.endToEnd);
        }
    }

    static <T> void answer(OnComplete<Response<T>> c, boolean ok, T body) {
        c.completed(TestResponses.of(ok ? 200 : 403, body));
    }

    static String field(String line, int n) {
        int at = 0;
        for (int i = 0; i < n; i++) {
            at = line.indexOf('\t', at) + 1;
        }
        int end = line.indexOf('\t', at);
        return line.substring(at, end < 0 ? line.length() : end);
    }

    static DocumentApi docs(final Server s, final String user) {
        return new DocumentApi() {
            public void list(OnComplete<Response<List<DocumentDto>>> c) {
                List<DocumentDto> out = new ArrayList<DocumentDto>();
                for (String id : s.docs.keySet()) {
                    if (s.member(user, id)) {
                        out.add(s.describe(id, user));
                    }
                }
                answer(c, true, out);
            }

            public void create(NewDocumentDto d, OnComplete<Response<DocumentDto>> c) {
                String id = "doc" + (++s.next);
                Doc doc = new Doc(user);
                doc.title = d.title();
                doc.data = d.data();
                doc.endToEnd = d.endToEnd();
                s.bodies.add(d.data());
                s.docs.put(id, doc);
                answer(c, true, s.describe(id, user));
            }

            public void content(String id, OnComplete<Response<ContentDto>> c) {
                boolean ok = s.member(user, id);
                answer(c, ok, ok ? new ContentDto(s.docs.get(id).title, s.docs.get(id).data) : null);
            }

            public void save(String id, ContentDto d, OnComplete<Response<DocumentDto>> c) {
                boolean ok = s.member(user, id);
                if (ok) {
                    // as the backend: a title replaces the stored one, no data renames
                    if (d.title() != null && d.title().length() > 0) {
                        s.docs.get(id).title = d.title();
                    }
                    if (d.data() != null) {
                        s.docs.get(id).data = d.data();
                        s.bodies.add(d.data());
                    }
                }
                answer(c, ok, ok ? s.describe(id, user) : null);
            }

            public void delete(String id, OnComplete<Response<DocumentDto>> c) {
                Doc gone = s.docs.remove(id);
                if (gone != null) {
                    s.trashed.put(id, gone);
                }
                answer(c, gone != null, null);
            }

            public void trash(OnComplete<Response<List<DocumentDto>>> c) {
                List<DocumentDto> out = new ArrayList<DocumentDto>();
                for (Map.Entry<String, Doc> e : s.trashed.entrySet()) {
                    if (e.getValue().owner.equals(user)) {
                        out.add(new DocumentDto(e.getKey(), e.getValue().title, user, "owner", 0L, 0L, false));
                    }
                }
                answer(c, true, out);
            }

            public void restore(String id, OnComplete<Response<DocumentDto>> c) {
                Doc d = s.trashed.get(id);
                boolean ok = d != null && d.owner.equals(user);
                if (ok) {
                    s.docs.put(id, s.trashed.remove(id));
                }
                answer(c, ok, ok ? s.describe(id, user) : null);
            }

            public void shares(String id, OnComplete<Response<List<ShareDto>>> c) {
                List<ShareDto> out = new ArrayList<ShareDto>();
                for (String u : s.docs.get(id).shared) {
                    out.add(new ShareDto(u, "editor"));
                }
                answer(c, s.member(user, id), out);
            }

            public void share(String id, ShareDto d, OnComplete<Response<List<ShareDto>>> c) {
                s.docs.get(id).shared.add(d.username());
                answer(c, true, new ArrayList<ShareDto>());
            }

            public void unshare(String id, ShareDto d, OnComplete<Response<List<ShareDto>>> c) {
                s.docs.get(id).shared.remove(d.username());
                for (int i = s.wraps.size() - 1; i >= 0; i--) {
                    if (s.wraps.get(i)[0].equals(id) && s.wraps.get(i)[2].equals(d.username())) {
                        s.wraps.remove(i);
                    }
                }
                answer(c, true, new ArrayList<ShareDto>());
            }

            public void ticket(String id, OnComplete<Response<TicketDto>> c) {
                answer(c, false, null);
            }

            public void putBlob(String id, String name, com.codenameone.office.api.BlobDto b,
                    OnComplete<Response<com.codenameone.office.api.BlobDto>> c) {
                long used = b.data().length();
                for (Map.Entry<String, String> e : s.blobs.entrySet()) {
                    if (e.getKey().startsWith(id + "/") && !e.getKey().equals(id + "/" + name)) {
                        used += e.getValue().length();
                    }
                }
                int code = !s.member(user, id) ? 404 : used > s.blobQuota ? 413 : 200;
                if (code == 200) {
                    s.blobs.put(id + "/" + name, b.data());
                }
                c.completed(TestResponses.of(code, b));
            }

            public void blob(String id, String name, OnComplete<Response<com.codenameone.office.api.BlobDto>> c) {
                String v = s.member(user, id) ? s.blobs.get(id + "/" + name) : null;
                c.completed(TestResponses.of(v == null ? 404 : 200, v == null ? null : new com.codenameone.office.api.BlobDto(v)));
            }

            public void links(String id, OnComplete<Response<List<com.codenameone.office.api.LinkDto>>> c) {
                answer(c, true, new ArrayList<com.codenameone.office.api.LinkDto>());
            }

            public void createLink(String id, com.codenameone.office.api.NewLinkDto l,
                    OnComplete<Response<com.codenameone.office.api.LinkDto>> c) {
                answer(c, false, null);
            }

            public void revokeLink(String id, String link,
                    OnComplete<Response<List<com.codenameone.office.api.LinkDto>>> c) {
                answer(c, false, null);
            }

            public void convert(String id, NewDocumentDto d, OnComplete<Response<DocumentDto>> c) {
                Doc doc = s.docs.get(id);
                boolean ok = doc.owner.equals(user);
                if (ok) {
                    doc.title = d.title() != null && d.title().length() > 0 ? d.title() : doc.title;
                    doc.endToEnd = d.endToEnd();
                    doc.data = d.data();
                    s.bodies.add(d.data());
                    for (int i = s.wraps.size() - 1; i >= 0; i--) {
                        if (s.wraps.get(i)[0].equals(id)) {
                            s.wraps.remove(i);
                        }
                    }
                }
                answer(c, ok, ok ? s.describe(id, user) : null);
            }
        };
    }

    static KeyApi keys(final Server s, final String user) {
        return new KeyApi() {
            public void publish(KeyDto k, OnComplete<Response<KeyDto>> c) {
                boolean ok = user.equals(k.username());
                if (ok) {
                    s.keys.publish(user, k.keys());
                }
                answer(c, ok, k);
            }

            public void own(OnComplete<Response<KeyDto>> c) {
                String k = s.keys.bundle(user);
                answer(c, true, k == null ? null : new KeyDto(user, k));
            }

            public void forgetDevice(String device, OnComplete<Response<KeyDto>> c) {
                s.keys.forget(user, device);
                answer(c, true, new KeyDto(user, s.keys.bundle(user)));
            }

            public void members(String id, OnComplete<Response<List<KeyDto>>> c) {
                List<KeyDto> out = new ArrayList<KeyDto>();
                Doc d = s.docs.get(id);
                if (s.member(user, id)) {
                    List<String> all = new ArrayList<String>(d.shared);
                    all.add(d.owner);
                    for (String m : all) {
                        if (s.keys.has(m)) {
                            out.add(new KeyDto(m, s.keys.bundle(m)));
                        }
                    }
                }
                answer(c, s.member(user, id), out);
            }

            public void wraps(String id, OnComplete<Response<List<WrapDto>>> c) {
                List<WrapDto> out = new ArrayList<WrapDto>();
                for (String[] w : s.wraps) {
                    if (w[0].equals(id) && w[2].equals(user)) {
                        out.add(new WrapDto(Integer.parseInt(w[1]), w[2], w[3]));
                    }
                }
                answer(c, s.member(user, id), out);
            }

            public void rotate(String id, RotateDto r, OnComplete<Response<List<WrapDto>>> c) {
                // as KeyService: the owner up to the next epoch, another member only for their
                // own account and only at an epoch that exists; a wrap replaces the one stored
                // for the same epoch, account and device
                int cur = s.epoch(id);
                boolean owner = s.docs.get(id).owner.equals(user);
                boolean ok = s.member(user, id) && r.epoch() >= 1 && r.epoch() <= cur + (owner ? 1 : 0);
                String lines = r.lines();
                int at = 0;
                while (ok && at < lines.length()) {
                    int end = lines.indexOf('\n', at);
                    end = end < 0 ? lines.length() : end;
                    String line = lines.substring(at, end);
                    String to = field(line, 3);
                    if (!s.member(to, id) || !owner && !to.equals(user)) {
                        ok = false;
                    } else {
                        String device = DocumentCrypto.wrapDevice(line);
                        for (int i = s.wraps.size() - 1; i >= 0; i--) {
                            String[] w = s.wraps.get(i);
                            if (w[0].equals(id) && w[1].equals(String.valueOf(r.epoch())) && w[2].equals(to)
                                    && String.valueOf(device).equals(String.valueOf(DocumentCrypto.wrapDevice(w[3])))) {
                                s.wraps.remove(i);
                            }
                        }
                        s.wraps.add(new String[]{id, String.valueOf(r.epoch()), to, line});
                    }
                    at = end + 1;
                }
                answer(c, ok, new ArrayList<WrapDto>());
            }
        };
    }

    static ServerStorageProvider client(Server s, DeviceIdentity id, KeyPins pins) {
        String user = id.getMember();
        return new ServerStorageProvider(docs(s, user), new E2eeClient(id, new KeyApiExchange(keys(s, user), user),
                pins));
    }

    static byte[] utf8(String text) {
        return text.getBytes(StandardCharsets.UTF_8);
    }

    static void refused(ServerStorageProvider p, String id) {
        try {
            p.load(id);
            fail("expected the load to be refused");
        } catch (IOException expected) {
            assertTrue(expected.getMessage() != null);
        }
    }

    private static com.codenameone.office.model.PartKind kindListed(ServerStorageProvider p, String id) throws IOException {
        for (com.codenameone.office.storage.FileEntry e : p.list()) {
            if (e.getId().equals(id)) {
                return e.getKind();
            }
        }
        throw new AssertionError(id + " is not listed");
    }

    /// Every server document was listed as a document: a sheet or a deck had the document's
    /// icon and picture. The device keeps the kind of what it saved or opened, since the
    /// server cannot know an end-to-end document's, and a file it has not seen has none.
    @Test
    public void aSheetIsListedAsASheetOnceThisDeviceHasSeenIt() throws Exception {
        Server s = new Server();
        DeviceIdentity aliceId = DeviceIdentity.generate("alice");
        ServerStorageProvider alice = client(s, aliceId, new KeyPins());
        com.codenameone.office.model.PartKind sheet = com.codenameone.office.model.PartKind.SHEET;
        byte[] data = new com.codenameone.office.model.OfficeFile(sheet, "Numbers").toBytes();
        String id = alice.save(null, "Numbers", data);
        String other = alice.save(null, "Not an office file", utf8("x"));
        assertEquals(sheet, kindListed(alice, id), "saved here: a sheet");
        assertEquals(null, kindListed(alice, other), "unknown, not a document");
        // another device that has never opened it learns the kind by opening it
        com.codename1.io.Preferences.delete(ServerStorageProvider.KIND + id);
        assertEquals(null, kindListed(alice, id));
        alice.load(id);
        assertEquals(sheet, kindListed(alice, id), "opened here: a sheet");
    }

    @Test
    public void anEndToEndTitleReachesTheServerOnlySealed() throws Exception {
        Server s = new Server();
        DeviceIdentity aliceId = DeviceIdentity.generate("alice");
        DeviceIdentity bobId = DeviceIdentity.generate("bob");
        ServerStorageProvider alice = client(s, aliceId, new KeyPins());
        ServerStorageProvider bob = client(s, bobId, new KeyPins());
        String id = alice.save(null, "Secret plan", utf8("x"));
        assertTrue(s.docs.get(id).title.startsWith("E1\t"), s.docs.get(id).title);
        assertTrue(s.docs.get(id).title.indexOf("Secret") < 0);
        assertEquals("Secret plan", alice.list().get(0).getTitle());
        // listing again opens the same sealed line, which the replay check alone refuses
        assertEquals("Secret plan", alice.list().get(0).getTitle());
        assertEquals(ServerStorageProvider.NO_KEYS, alice.shareWith(id, "bob", "editor"));
        refused(bob, id); // publishes bob's device keys
        assertEquals(ServerStorageProvider.SHARED, alice.shareWith(id, "bob", "editor"));
        assertEquals("Secret plan", bob.list().get(0).getTitle());
        // a save that does not rename stores the same sealed line: the server tells everyone
        // with the document open whenever the stored title changes, and a fresh seal per
        // autosave sent that to every member on every save
        String kept = s.docs.get(id).title;
        alice.save(id, "Secret plan", utf8("x2"));
        assertTrue(kept.equals(s.docs.get(id).title), "an unchanged title is not sealed again");
        alice.save(id, "Renamed", utf8("y"));
        assertTrue(!kept.equals(s.docs.get(id).title), "a rename is");
        assertEquals("Renamed", bob.list().get(0).getTitle());

        // revocation re-seals the title under the new key, keeping the content
        String before = s.docs.get(id).title;
        alice.unshareWith(id, "bob");
        String after = s.docs.get(id).title;
        assertTrue(!after.equals(before) && after.startsWith("E1\t"));
        assertEquals("Renamed", client(s, aliceId, new KeyPins()).list().get(0).getTitle());
        assertEquals("y", new String(alice.load(id), StandardCharsets.UTF_8));

        // a server-processed document keeps its title in the clear
        alice.setServerProcessing(id, "Renamed", true, utf8("y"));
        assertEquals("Renamed", s.docs.get(id).title);
    }

    /// A document open while its owner shares it: the live session's key state was opened
    /// before the new member existed and refuses what they seal as a stranger's. The share
    /// tells the open document, which opens a fresh state that knows them -- and so does
    /// taking the document back, so nothing more is sealed for the one removed.
    @Test
    public void anOpenDocumentHearsItsMembersChange() throws Exception {
        Server s = new Server();
        ServerStorageProvider alice = client(s, DeviceIdentity.generate("alice"), new KeyPins());
        String id = alice.save(null, "Live", utf8("x"));
        // bob has an account with keys, from a document of his own
        ServerStorageProvider bob = client(s, DeviceIdentity.generate("bob"), new KeyPins());
        bob.save(null, "Bob's", utf8("b"));
        // alice opens hers while it is hers alone
        DocumentCrypto open = alice.liveCrypto(id);
        final int[] told = new int[1];
        Runnable listener = () -> told[0]++;
        alice.addMembersListener(id, listener);

        assertEquals(ServerStorageProvider.SHARED, alice.shareWith(id, "bob", "editor"));
        assertEquals(1, told[0], "the open document heard the share");
        bob.list();
        String fromBob = bob.liveCrypto(id).seal(DocumentCrypto.PRESENCE, "bobreplica", utf8("{}"));
        assertNull(open.open(fromBob, DocumentCrypto.PRESENCE), "the state opened before refuses bob");
        assertNotNull(alice.liveCrypto(id).open(fromBob, DocumentCrypto.PRESENCE),
                "a fresh one, as the listener opens, takes him");

        alice.unshareWith(id, "bob");
        assertEquals(2, told[0], "and heard him removed");
        alice.removeMembersListener(id, listener);
        alice.shareWith(id, "bob", "editor");
        assertEquals(2, told[0], "a removed listener hears nothing");
    }

    /// The owner turns server processing on while a member has the document open: the
    /// member's provider still takes it for encrypted until it asks again, which is what an
    /// open session does when the server says the document changed form.
    @Test
    public void aMemberLearnsTheDocumentChangedFormWhenItAsks() throws Exception {
        Server s = new Server();
        ServerStorageProvider alice = client(s, DeviceIdentity.generate("alice"), new KeyPins());
        String id = alice.save(null, "Form", utf8("x"));
        ServerStorageProvider bob = client(s, DeviceIdentity.generate("bob"), new KeyPins());
        assertEquals(ServerStorageProvider.NO_KEYS, alice.shareWith(id, "bob", "editor"));
        refused(bob, id); // publishes bob's device keys
        assertEquals(ServerStorageProvider.SHARED, alice.shareWith(id, "bob", "editor"));
        bob.list();
        assertNotNull(bob.liveCrypto(id), "encrypted, as bob opened it");

        alice.setServerProcessing(id, "Form", true, utf8("x"));
        try {
            bob.liveCrypto(id);
            fail("bob's provider has not heard, and asks for keys the server dropped");
        } catch (IOException stale) {
            assertTrue(stale.getMessage() != null);
        }
        assertFalse(bob.refreshEncryption(id), "asked, the server says it is not encrypted now");
        assertNull(bob.liveCrypto(id), "and the session reconnects without a key state");
    }

    /// Sharing asks the server whether the document is encrypted: a provider that never
    /// listed it still sends the key, and one with no keys to send refuses to share.
    @Test
    public void shareWithAsksTheServerWhetherTheDocumentIsEncrypted() throws Exception {
        Server s = new Server();
        DeviceIdentity aliceId = DeviceIdentity.generate("alice");
        KeyPins alicePins = new KeyPins();
        ServerStorageProvider alice = client(s, aliceId, alicePins);
        byte[] secret = utf8("quarterly numbers");
        String id = alice.save(null, "Numbers", secret);
        ServerStorageProvider bob = client(s, DeviceIdentity.generate("bob"), new KeyPins());
        // bob is a member before he has keys, as in the flow above
        assertEquals(ServerStorageProvider.NO_KEYS, alice.shareWith(id, "bob", "editor"));
        refused(bob, id); // publishes bob's device keys

        // a fresh provider of alice's: it has listed nothing, so it knows nothing locally
        ServerStorageProvider fresh = client(s, aliceId, alicePins);
        assertEquals(ServerStorageProvider.SHARED, fresh.shareWith(id, "bob", "editor"));
        bob.list();
        assertArrayEquals(secret, bob.load(id), "the key went out with the share");

        // a device without keys cannot send one: it fails and shares nothing
        ServerStorageProvider keyless = new ServerStorageProvider(docs(s, "alice"));
        try {
            keyless.shareWith(id, "carol", "editor");
            fail("an encrypted document was shared without its key");
        } catch (IOException expected) {
            assertTrue(expected.getMessage().indexOf("encrypted") >= 0, expected.getMessage());
        }
        assertFalse(s.member("carol", id), "nothing was shared");
    }

    @Test
    public void deleteMovesToTrashAndRestoreBringsItBack() throws Exception {
        Server s = new Server();
        ServerStorageProvider alice = client(s, DeviceIdentity.generate("alice"), new KeyPins());
        String id = alice.save(null, "Draft", utf8("notes"));
        alice.delete(id);
        assertTrue(alice.list().isEmpty());
        List<FileEntry> trash = alice.trash();
        assertEquals(1, trash.size());
        assertEquals("Draft", trash.get(0).getTitle());
        alice.restore(id);
        assertTrue(alice.trash().isEmpty());
        assertEquals(id, alice.list().get(0).getId());
        assertEquals("notes", new String(alice.load(id), StandardCharsets.UTF_8));
    }

    @Test
    public void createShareConvergeKeyChangeUnshareAndConvert() throws Exception {
        Server s = new Server();
        DeviceIdentity aliceId = DeviceIdentity.generate("alice");
        KeyPins alicePins = new KeyPins();
        ServerStorageProvider alice = client(s, aliceId, alicePins);
        byte[] secret = utf8("the merger closes friday");
        String id = alice.save(null, "Plan", secret);

        assertTrue(s.docs.get(id).endToEnd, "a new document is end-to-end encrypted by default");
        assertTrue(alice.isEndToEnd(id));
        for (String body : s.bodies) {
            String plain = new String(Base64.decode(body.getBytes(StandardCharsets.US_ASCII)),
                    StandardCharsets.UTF_8);
            assertFalse(plain.indexOf("merger") >= 0, "the server saw the content");
            assertFalse(body.equals(Base64.encodeNoNewline(secret)));
        }
        assertArrayEquals(secret, client(s, aliceId, new KeyPins()).load(id));

        DeviceIdentity bobId = DeviceIdentity.generate("bob");
        ServerStorageProvider bob = client(s, bobId, new KeyPins());
        assertEquals(ServerStorageProvider.NO_KEYS, alice.shareWith(id, "bob", "editor"));
        bob.list();
        refused(bob, id);
        assertEquals(ServerStorageProvider.SHARED, alice.shareWith(id, "bob", "editor"));
        bob.list();
        // only the owner is offered the sensitivity label picker
        alice.list();
        assertTrue(alice.isOwner(id));
        assertFalse(bob.isOwner(id));
        assertEquals(KeyPins.safetyNumber(aliceId.publicKeys(), bobId.publicKeys()), alice.safetyNumber(id, "bob"));
        assertArrayEquals(secret, bob.load(id));

        byte[] edited = utf8("the merger closes monday");
        bob.save(id, "Plan", edited);
        assertArrayEquals(edited, alice.load(id));

        // bob on a new device: it shows its code and waits, and nothing is sent to it. A
        // device waiting for approval is no keys change: a share goes on to the device
        // bob approved, and the waiting one is passed over.
        DeviceIdentity bobNew = DeviceIdentity.generate("bob");
        ServerStorageProvider bob2 = client(s, bobNew, new KeyPins());
        assertEquals(ServerStorageProvider.DEVICE_WAITING, bob2.deviceSetup());
        refused(bob2, id);
        assertEquals(ServerStorageProvider.SHARED, alice.shareWith(id, "bob", "editor"));
        assertFalse(alice.isKeyChanged(id, "bob"));
        refused(bob2, id);
        assertArrayEquals(edited, bob.load(id));
        // the server serving the waiting device's keys in place of bob's is a keys change,
        // and alice accepting them by hand does not stand in for bob's own approval
        s.keys.replace("bob", AccountChain.bundle(bobNew.publicKeys(),
                AccountChain.parse("bob", AccountChain.chainText(s.keys.bundle("bob")))));
        assertEquals(ServerStorageProvider.KEY_CHANGED, alice.shareWith(id, "bob", "editor"));
        assertTrue(alice.isKeyChanged(id, "bob"));
        assertEquals(ServerStorageProvider.KEY_CHANGED, alice.acceptKeys(id, "bob"));
        refused(bob2, id);
        s.keys.restore("bob");
        // bob's existing device is prompted with the same code, and approves it
        assertEquals(bob2.ownApprovalCode(), bob.pendingDeviceCode());
        assertFalse(bob.approvePendingDevice("x" + bob2.ownApprovalCode()));
        assertTrue(bob.approvePendingDevice(bob2.ownApprovalCode()));
        assertNull(bob.pendingDeviceCode());
        assertEquals(ServerStorageProvider.SHARED, alice.shareWith(id, "bob", "editor"));
        assertFalse(alice.isKeyChanged(id, "bob"));
        // both of bob's devices now open it, and what alice saves next
        assertArrayEquals(edited, bob2.load(id));
        assertArrayEquals(edited, bob.load(id));
        alice.save(id, "Plan", edited);
        assertArrayEquals(edited, bob2.load(id));

        alice.unshareWith(id, "bob");
        refused(bob2, id);

        // a server that hands back an encrypted document unencrypted is not believed
        String sealedData = s.docs.get(id).data;
        s.docs.get(id).data = Base64.encodeNoNewline(utf8("forged"));
        refused(alice, id);
        s.docs.get(id).data = sealedData;

        alice.setServerProcessing(id, "Plan", true, edited);
        assertFalse(s.docs.get(id).endToEnd);
        assertEquals(Base64.encodeNoNewline(edited), s.docs.get(id).data);
        assertArrayEquals(edited, alice.load(id));

        alice.shareWith(id, "bob", "editor");
        alice.setServerProcessing(id, "Plan", false, edited);
        assertTrue(s.docs.get(id).endToEnd);
        assertFalse(Base64.encodeNoNewline(edited).equals(s.docs.get(id).data));
        assertArrayEquals(edited, client(s, aliceId, new KeyPins()).load(id));
        assertArrayEquals(edited, bob2.load(id), "re-encrypting sends the new key to trusted members");
    }

    /// The account's first device shows a recovery key once; a later device waits
    /// for approval, and the recovery key typed there approves it, a wrong one not.
    @Test
    public void firstDeviceShowsRecoveryKeyAndANewDeviceUsesIt() throws Exception {
        Server s = new Server();
        ServerStorageProvider first = client(s, DeviceIdentity.generate("carol"), new KeyPins());
        assertEquals(ServerStorageProvider.DEVICE_FIRST, first.deviceSetup());
        String recovery = first.createRecoveryKey();
        assertNotNull(recovery);
        ServerStorageProvider next = client(s, DeviceIdentity.generate("carol"), new KeyPins());
        assertEquals(ServerStorageProvider.DEVICE_WAITING, next.deviceSetup());
        assertFalse(next.useRecoveryKey("not a key"));
        assertFalse(next.useRecoveryKey(com.codenameone.office.e2ee.RecoveryKey.generate().text()));
        assertTrue(next.useRecoveryKey(recovery));
        assertEquals(ServerStorageProvider.DEVICE_TRUSTED, next.deviceSetup());
        assertNull(first.pendingDeviceCode());
    }

    /// The stricter level: a new person gets the key only after the safety number was
    /// compared, a refusal leaves nothing shared, and a confirmed number is not asked
    /// for twice.
    @Test
    public void strictSharingSendsTheKeyOnlyAfterTheNumbersWereCompared() throws Exception {
        Server s = new Server();
        DeviceIdentity aliceId = DeviceIdentity.generate("alice");
        ServerStorageProvider alice = client(s, aliceId, new KeyPins());
        String id = alice.save(null, "Plan", utf8("strictly between us"));
        DeviceIdentity bobId = DeviceIdentity.generate("bob");
        ServerStorageProvider bob = client(s, bobId, new KeyPins());
        bob.list();
        final String[] shown = new String[1];
        final boolean[] answer = new boolean[1];
        final int[] asked = new int[1];
        ServerStorageProvider.Compare ask = (who, number) -> {
            asked[0]++;
            shown[0] = number;
            return answer[0];
        };

        // no keys yet: nothing to compare, nothing sent, and nobody asked
        assertEquals(ServerStorageProvider.NO_KEYS, alice.shareVerified(id, "bob", "editor", ask));
        assertEquals(0, asked[0]);
        refused(bob, id); // publishes bob's device keys

        assertEquals(ServerStorageProvider.DECLINED, alice.shareVerified(id, "bob", "editor", ask));
        assertEquals(1, asked[0], "a new person was shared with and no number was shown");
        assertTrue(shown[0] != null && shown[0].length() > 0);
        bob.list();
        refused(bob, id);

        answer[0] = true;
        assertEquals(ServerStorageProvider.SHARED, alice.shareVerified(id, "bob", "editor", ask));
        assertEquals(2, asked[0]);
        bob.list();
        assertArrayEquals(utf8("strictly between us"), bob.load(id));
        // the same number again is the person's own word already
        assertEquals(ServerStorageProvider.SHARED, alice.shareVerified(id, "bob", "editor", ask));
        assertEquals(2, asked[0], "a number that was confirmed was asked for again");
    }

    /// The number compared and the keys the document key is wrapped for are one answer
    /// of the server: keys swapped while the person compares get nothing.
    @Test
    public void keysSwappedDuringTheComparisonGetNoKey() throws Exception {
        Server s = new Server();
        ServerStorageProvider alice = client(s, DeviceIdentity.generate("alice"), new KeyPins());
        String id = alice.save(null, "Plan", utf8("not for the server"));
        ServerStorageProvider bob = client(s, DeviceIdentity.generate("bob"), new KeyPins());
        final DeviceIdentity forgedId = DeviceIdentity.generate("bob");
        final ServerStorageProvider forged = client(s, forgedId, new KeyPins());
        assertEquals(ServerStorageProvider.NO_KEYS, alice.shareVerified(id, "bob", "editor", (w, n) -> true));
        refused(bob, id); // publishes bob's device keys
        final String doc = id;
        int r = alice.shareVerified(id, "bob", "editor", (who, number) -> {
            // the server answers the comparison with bob's keys and then with others: a
            // device of the account that nobody approved, in place of bob's
            refused(forged, doc);
            s.keys.replace("bob", AccountChain.bundle(forgedId.publicKeys(),
                    AccountChain.parse("bob", AccountChain.chainText(s.keys.bundle("bob")))));
            return true;
        });
        assertEquals(ServerStorageProvider.CHANGED_WHILE_COMPARING, r, "the key went to keys nobody compared");
        refused(forged, id);
        // bob was shared with before (the first call, which found no keys), so that
        // share is what stays; the real bob still has no key either
        refused(bob, id);

        // served beside bob's keys, the device nobody approved is passed over: the key
        // goes to the keys compared, and to nothing else
        s.keys.restore("bob");
        assertEquals(ServerStorageProvider.SHARED, alice.shareVerified(id, "bob", "editor", (who, number) -> {
            refused(forged, doc);
            return true;
        }));
        bob.list();
        assertArrayEquals(utf8("not for the server"), bob.load(id));
        refused(forged, id);
    }

    /// Saying no to the comparison for somebody who already had the document leaves
    /// them as they were; it does not remove them.
    @Test
    public void decliningTheComparisonKeepsAnExistingMember() throws Exception {
        Server s = new Server();
        ServerStorageProvider alice = client(s, DeviceIdentity.generate("alice"), new KeyPins());
        String id = alice.save(null, "Plan", utf8("shared earlier"));
        ServerStorageProvider carol = client(s, DeviceIdentity.generate("carol"), new KeyPins());
        assertEquals(ServerStorageProvider.NO_KEYS, alice.shareWith(id, "carol", "viewer"));
        refused(carol, id); // publishes carol's device keys
        assertEquals(ServerStorageProvider.DECLINED, alice.shareVerified(id, "carol", "editor", (w, n) -> false));
        boolean still = false;
        for (com.codenameone.office.api.ShareDto m : alice.members(id)) {
            still |= "carol".equals(m.username());
        }
        // this test server keeps no roles; that the earlier role is the one put back is
        // ServerStorageProvider.shareVerified's to say
        assertTrue(still, "a refusal removed an existing member");
    }
}
