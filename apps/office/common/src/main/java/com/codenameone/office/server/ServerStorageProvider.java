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

import com.codename1.io.Log;
import com.codename1.io.Preferences;
import com.codename1.io.Storage;
import com.codename1.io.Util;
import com.codename1.ui.CN;
import com.codenameone.office.api.KeyApi;
import com.codename1.io.rest.Response;
import com.codename1.util.AsyncResource;
import com.codename1.util.Base64;
import com.codename1.util.OnComplete;
import com.codenameone.office.api.ContentDto;
import com.codenameone.office.storage.CloudException;
import com.codenameone.office.api.DocumentApi;
import com.codenameone.office.api.LinkDto;
import com.codenameone.office.api.NewLinkDto;
import com.codenameone.office.api.DocumentDto;
import com.codenameone.office.api.NewDocumentDto;
import com.codenameone.office.api.ShareDto;
import com.codenameone.office.e2ee.AccountChain;
import com.codenameone.office.e2ee.DeviceIdentity;
import com.codenameone.office.e2ee.DocumentCrypto;
import com.codenameone.office.e2ee.E2eeClient;
import com.codenameone.office.e2ee.KeyPins;
import com.codenameone.office.e2ee.MemberKeys;
import com.codenameone.office.e2ee.RecoveryKey;
import com.codenameone.office.storage.FileEntry;
import com.codenameone.office.storage.StorageProvider;

import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.atomic.AtomicBoolean;

/// The documents an Office server stores for the signed-in account, its own and those
/// shared with it. Content travels Base64 in the contract's `data` field.
///
/// A new document is end-to-end encrypted by default: the server is sent its title and
/// a sealed `E1` snapshot line (Base64 of its text), never the content, and keeps the
/// document key only wrapped for each member's device. The owner can allow server
/// processing per document ([#setServerProcessing]), which re-uploads it in the clear.
/// A document listed as end-to-end encrypted whose content comes back unsealed is
/// refused, so the server cannot downgrade one.
///
/// [StorageProvider] is synchronous, so each call waits for the REST answer the way
/// `AsyncResource.get` does, without blocking the EDT.
public final class ServerStorageProvider implements StorageProvider {
    /// [#shareWith] stored the share and a key for the member.
    public static final int SHARED = 0;
    /// The member has no device keys on the server yet; the share is stored, the key is
    /// sent once they sign in and someone shares again.
    public static final int NO_KEYS = 1;
    /// The member's keys differ from the ones this device pinned; no key is sent until
    /// the user compares safety numbers and calls [#acceptKeys].
    public static final int KEY_CHANGED = 2;

    private static final String SNAPSHOT_REPLICA = "snapshot";
    private static final String PINS_KEY = "office.e2ee.pins.";
    /// The envelope kind and replica a title is sealed under.
    private static final String TITLE = "title";
    /// What a document is called when its title cannot be decrypted here.
    static final String LOCKED_TITLE = "Encrypted document";

    /// A call on a contract, given the callback it completes.
    interface Call<A, T> {
        void run(A api, OnComplete<Response<T>> done);
    }

    private final DocumentApi api;
    // set on the EDT when the device identity arrives from secure storage; null until then
    // and when the device has none
    private E2eeClient e2ee;
    // true while the identity is read off the EDT; read by saves on other threads, so atomic
    private final AtomicBoolean e2eeLoading = new AtomicBoolean();
    // the keys were read or made and none came: no secure storage, or making them failed
    private boolean keysMissing;
    // the signed-in account the identity is read for, or null; it owns the outbox entries
    private String account;
    // an outbox entry already sent, by its entry: the open document still saves under it
    private final Map<String, String> uploaded = new HashMap<String, String>();
    // outbox entries being sent right now; a save meanwhile updates the entry, sent after
    private final Set<String> uploading = new HashSet<String>();
    private int outboxCount;
    // everything waiting for the keys: the file list and the sign-in page both wait, and a
    // single slot let the second silently drop the first
    private final List<Runnable> keysReady = new ArrayList<Runnable>();
    private final Set<String> sealed = new HashSet<String>();
    // the documents whose form this session learned from the server -- listed, saved, or
    // opened from it; for any other, `sealed` says nothing and the server is asked first
    private final Set<String> learned = new HashSet<String>();
    /// The documents the signed-in user owns, as the server's list and saves said.
    private final Set<String> owned = new HashSet<String>();
    private final Map<String, DocumentCrypto> cryptos = new HashMap<String, DocumentCrypto>();
    private final Map<String, List<Runnable>> membersListeners = new HashMap<String, List<Runnable>>();
    /// Key state used only to open titles, so listing never consumes the replay
    /// counters content and live editing rely on.
    private final Map<String, DocumentCrypto> titleCryptos = new HashMap<String, DocumentCrypto>();
    /// Each sealed title line already opened, by line: the replay check refuses the
    /// same line twice, and every listing sends it again.
    private final Map<String, String> openedTitles = new HashMap<String, String>();
    /// The plaintext title of each end-to-end document, to re-seal on key rotation.
    private final Map<String, String> plainTitles = new HashMap<String, String>();
    /// The last sealed title line per document: the key state it was sealed under, its text and
    /// the line.
    private final Map<String, Object[]> sealedTitles = new HashMap<String, Object[]>();
    private boolean published;
    /// Asked for the account's plan when the server refuses a write as too large; null
    /// means [OfficeServer]'s client.
    private com.codenameone.office.api.StorageApi storageApi;
    // true while kept documents are being sent: a refusal then leaves them where they are
    private boolean draining;
    // the provider whose kept saves go up when there is room again; one at a time
    private static Runnable retryKept;

    /// A provider over the server [OfficeServer] is connected to.
    public ServerStorageProvider() {
        this(OfficeServer.documents(), OfficeServer.user(), OfficeServer.keys());
    }

    /// A provider over `api` whose end-to-end client is built from `user`'s device
    /// identity, read from secure storage off the EDT.
    ///
    /// #### Parameters
    ///
    /// - `api`: the document contract
    /// - `user`: the signed-in account, or null
    /// - `keys`: the key directory, or null
    ServerStorageProvider(DocumentApi api, String user, KeyApi keys) {
        this(api, null);
        loadClient(user, keys);
    }

    ServerStorageProvider(DocumentApi api) {
        this(api, null);
    }

    /// A provider over `api`, sealing new documents with `e2ee` when it is not null.
    ///
    /// #### Parameters
    ///
    /// - `api`: the document contract
    /// - `e2ee`: this device's end-to-end client, or `null` when it has no identity
    ServerStorageProvider(DocumentApi api, E2eeClient e2ee) {
        this.api = api;
        this.e2ee = e2ee;
        strictLegacyReaders(e2ee);
    }

    // At the stricter level a document shared before readers were recorded keeps as
    // readers only the people whose safety number was compared; the others get the key
    // when the owner shares with them again.
    private static void strictLegacyReaders(final E2eeClient client) {
        if (client != null) {
            client.setLegacyReaders(k -> !Preferences.get(VERIFY_FIRST_PREF, false)
                    || isVerified(k.getMember(), client.safetyNumber(k)));
        }
    }

    // the device identity lives in secure storage, which may block on a keychain prompt: it
    // is read on a background thread and handed back on the EDT, so creating the provider
    // never freezes the window
    private void loadClient(final String user, final KeyApi keys) {
        if (user == null || keys == null) {
            // a browser sign-in records no account name, and the server files keys
            // under the account: without one there is nothing to publish them as
            return;
        }
        account = user;
        e2eeLoading.set(true);
        DeviceIdentity.loadOrCreateLater(user, id -> {
            keysMissing = id == null;
            if (id != null) {
                KeyPins pins = KeyPins.parse(Preferences.get(PINS_KEY + user, ""));
                e2ee = new E2eeClient(id, new KeyApiExchange(keys, user), pins);
                strictLegacyReaders(e2ee);
            }
            // cleared after the client is in place: a save waiting in e2ee() on another
            // thread reads the client the moment it sees this, and found null before
            e2eeLoading.set(false);
            drainOutbox();
        });
    }

    /// The outbox: a document created while this device's keys are still being read or
    /// made. Making them is the first sign-in's work, and a keychain may ask the person
    /// first; a new document saved meanwhile is kept on the device under this prefix in
    /// [Storage] rather than waiting for them -- closing it or autosaving it waited with
    /// no end when the keys were slow, or never came -- and is sent when they arrive, sealed.
    /// Never unsealed: with no secure storage at all it goes up as any new document would.
    /// Until then it is a file on this device like any local one.
    static final String OUTBOX = "office-outbox-";

    /// A save of a document already on the server that found its account full, kept on
    /// this device under this prefix and the document's id, in the outbox's format, and
    /// sent when there is room ([StorageSpace]) or on the next start. Opening the document
    /// meanwhile opens this copy, so no edit is lost.
    static final String PENDING = "office-pending-";

    /// A kept save ([#PENDING]) whose document was moved to the trash: it waits under this
    /// prefix, which the retry does not match, and is sent when the document is restored.
    static final String TRASHED_PENDING = "office-trashed-kept-";

    /// Whether this device's end-to-end keys are still being read or made. Never waits.
    public boolean keysPending() {
        return e2eeLoading.get();
    }

    /// Whether this device tried to read or make its end-to-end keys and has none: it has no
    /// secure storage to keep them in, or making them failed. Documents it saves then go to
    /// the server unsealed. Never waits.
    public boolean keysMissing() {
        return keysMissing;
    }

    /// Whether `id` is a document kept on this device until it can be sealed and sent.
    public boolean isKept(String id) {
        return isOutboxId(id) && !uploaded.containsKey(id);
    }

    /// The server's id for the document saved as `id`: `id` itself, the id an outbox entry
    /// was sent as, or null while the document is still kept on this device.
    public String serverIdOf(String id) {
        return isOutboxId(id) ? uploaded.get(id) : id;
    }

    /// Runs `r` once the keys arrived and the outbox was sent, or now when nothing waits.
    public void whenKeysReady(Runnable r) {
        if (!e2eeLoading.get()) {
            r.run();
            return;
        }
        keysReady.add(r);
    }

    private static boolean isOutboxId(String id) {
        return id != null && id.startsWith(OUTBOX);
    }

    private static final class Kept {
        final String account;
        final String title;
        final long time;
        final byte[] data;

        Kept(String account, String title, long time, byte[] data) {
            this.account = account;
            this.title = title;
            this.time = time;
            this.data = data;
        }
    }

    private void keep(String entry, String title, byte[] data) throws IOException {
        DataOutputStream out = new DataOutputStream(Storage.getInstance().createOutputStream(entry));
        try {
            out.writeUTF(account == null ? "" : account);
            out.writeUTF(title == null ? "" : title);
            out.writeLong(System.currentTimeMillis());
            out.writeInt(data.length);
            out.write(data);
        } finally {
            out.close();
        }
    }

    private static Kept readKept(String entry) {
        if (!Storage.getInstance().exists(entry)) {
            return null;
        }
        try {
            DataInputStream in = new DataInputStream(Storage.getInstance().createInputStream(entry));
            try {
                String account = in.readUTF();
                String title = in.readUTF();
                long time = in.readLong();
                byte[] data = new byte[in.readInt()];
                in.readFully(data);
                return new Kept(account, title, time, data);
            } finally {
                in.close();
            }
        } catch (IOException ex) {
            Log.e(ex);
            return null;
        }
    }

    // this account's outbox entries, oldest first
    private List<String> keptEntries() {
        List<String> out = new ArrayList<String>();
        String[] all = Storage.getInstance().listEntries();
        for (int i = 0; all != null && i < all.length; i++) {
            if (isOutboxId(all[i]) && !uploaded.containsKey(all[i])) {
                Kept k = readKept(all[i]);
                if (k != null && k.account.equals(account == null ? "" : account)) {
                    out.add(all[i]);
                }
            }
        }
        java.util.Collections.sort(out);
        return out;
    }

    private String newOutboxEntry() {
        // ordered by when it was made; the count tells apart two made in one millisecond
        String stamp = Long.toString(System.currentTimeMillis());
        while (stamp.length() < 15) {
            stamp = "0" + stamp;
        }
        outboxCount++;
        return OUTBOX + stamp + "-" + outboxCount;
    }

    private void sent(String entry, String id, byte[] data) {
        uploaded.put(entry, id);
        Storage.getInstance().deleteStorageFile(entry);
        com.codenameone.office.search.LocalSearch search = com.codenameone.office.search.LocalSearch.get();
        search.remove(entry);
        try {
            // searchable under the id it has now, as a save of it would have indexed it
            search.update(id, com.codenameone.office.model.OfficeFile.read(data), isEndToEnd(id));
        } catch (IOException ex) {
            // a file with a password is indexed when it is opened, as any such file is
            Log.e(ex);
        }
    }

    // what was kept while the keys were made goes up now that they are here
    void drainOutbox() {
        for (String entry : keptEntries()) {
            Kept k = readKept(entry);
            if (k == null) {
                continue;
            }
            uploading.add(entry);
            draining = true;
            try {
                String id = saveNow(null, k.title, k.data);
                // saved again while it was on its way: that is the newer one, sent until
                // what is kept is what the server has
                Kept later = readKept(entry);
                while (later != null && (!later.title.equals(k.title) || !java.util.Arrays.equals(later.data, k.data))) {
                    k = later;
                    id = saveNow(id, k.title, k.data);
                    later = readKept(entry);
                }
                sent(entry, id, k.data);
            } catch (IOException ex) {
                // kept, and sent on the next start
                Log.e(ex);
            } finally {
                uploading.remove(entry);
                draining = false;
            }
        }
        drainPending();
        waitForRoom();
        Runnable[] waiting = keysReady.toArray(new Runnable[keysReady.size()]);
        keysReady.clear();
        for (Runnable r : waiting) {
            r.run();
        }
    }

    // this provider's kept saves are the ones retried when there may be room, and the ones the
    // guide asks about: both together, or a retry of one storage was judged by another's
    private void waitForRoom() {
        listenForSpace(() -> {
            if (!e2eeLoading.get()) {
                drainOutbox();
            }
        });
        StorageSpace.keptBy(this::keptForRoom);
    }

    // the current provider's kept saves are the ones retried; a provider signed out of is not
    private static void listenForSpace(Runnable r) {
        StorageSpace.forget(retryKept);
        retryKept = r;
        StorageSpace.whenFreed(r);
    }

    // whether this account still has a save kept on this device: a new file or an edit
    private boolean keptForRoom() {
        if (!keptEntries().isEmpty()) {
            return true;
        }
        String[] all = Storage.getInstance().listEntries();
        for (int i = 0; all != null && i < all.length; i++) {
            if (all[i].startsWith(PENDING)) {
                Kept k = readKept(all[i]);
                if (k != null && k.account.equals(account == null ? "" : account)) {
                    return true;
                }
            }
        }
        return false;
    }

    // saves that found the account full go up, oldest first, until one is refused again
    private void drainPending() {
        String[] all = Storage.getInstance().listEntries();
        List<String> mine = new ArrayList<String>();
        for (int i = 0; all != null && i < all.length; i++) {
            if (all[i].startsWith(PENDING)) {
                mine.add(all[i]);
            }
        }
        java.util.Collections.sort(mine);
        for (String entry : mine) {
            Kept k = readKept(entry);
            if (k == null || !k.account.equals(account == null ? "" : account)) {
                continue;
            }
            try {
                saveNow(entry.substring(PENDING.length()), k.title, k.data);
                Storage.getInstance().deleteStorageFile(entry);
            } catch (IOException ex) {
                // still no room, or no connection: kept for the next try
                Log.e(ex);
                return;
            }
        }
    }

    /// Whether a save of `id` is kept on this device because its account was full.
    ///
    /// #### Parameters
    ///
    /// - `id`: the document
    ///
    /// #### Returns
    ///
    /// true while the server does not have the latest save
    public boolean isPendingForSpace(String id) {
        return id != null && Storage.getInstance().exists(PENDING + id);
    }

    void storageApi(com.codenameone.office.api.StorageApi a) {
        storageApi = a;
    }

    // A 413 from the server: the account is full, or the write was too large. The body
    // says which, and names the account that pays (the document's, which need not be
    // this person's). Only a body that is not the quota refusal -- a proxy's page, an
    // older server -- falls back to this person's plan: full when the write would take
    // it past its quota.
    private StorageFull classify(TooLarge ex, long requested) {
        StorageFull full = StorageFull.parse(ex.getBody());
        if (full != null) {
            return full;
        }
        com.codenameone.office.api.StorageApi a = storageApi != null ? storageApi : OfficeServer.storageApi();
        if (a == null) {
            return null;
        }
        try {
            com.codenameone.office.api.StoragePlanDto p = await(a, (x, d) -> x.storage(d));
            return StorageFull.fromPlan(p, requested);
        } catch (IOException err) {
            Log.e(err);
            return null;
        }
    }

    // keeps what the full account refused: under the id it was saved as, or a new outbox
    // entry for a new document; answers the id it is kept under
    private String keepRefused(String id, String title, byte[] data) throws IOException {
        // this storage now holds a save for want of room: room coming back retries it, and the
        // guide's "Try again" asks it whether anything is still waiting
        waitForRoom();
        if (id == null) {
            if (draining) {
                return null;
            }
            String entry = newOutboxEntry();
            keep(entry, title, data);
            return entry;
        }
        if (isOutboxId(id)) {
            keep(id, title, data);
            return id;
        }
        keep(PENDING + id, title, data);
        return id;
    }

    // removes a document this device created and could not fill; the server purges one that
    // never held content rather than trashing it. Best effort: a server out of reach keeps it
    private void discard(String nid) {
        sealed.remove(nid);
        cryptos.remove(nid);
        try {
            this.<DocumentDto>await((a, d) -> a.delete(nid, d));
        } catch (IOException err) {
            Log.e(err);
        }
    }

    /// The server refused a write with 413 (the account full, or the write too large).
    /// The server answered a request with a failure status. What the person is told is
    /// still [Trouble]'s to word; a caller that can say more about its own request, such as
    /// whom a document could not be shared with, reads the status.
    public static final class Refused extends IOException {
        private static final long serialVersionUID = 1L;
        private final int status;

        Refused(int status, String message) {
            super(message);
            this.status = status;
        }

        /// The HTTP status the server answered, 0 when nothing answered.
        ///
        /// #### Returns
        ///
        /// the status
        public int getStatus() {
            return status;
        }
    }

    static final class TooLarge extends CloudException {
        private static final long serialVersionUID = 1L;

        TooLarge(String body) {
            super(413, "The document is larger than the server accepts", body);
        }
    }

    // the end-to-end client; work that needs it before the identity arrived waits for it
    // with the EDT still serving events, so a new document is never created unsealed just
    // because the keychain was slow to answer
    private E2eeClient e2ee() {
        while (e2eeLoading.get()) {
            CN.invokeAndBlock(() -> Util.sleep(20));
        }
        return e2ee;
    }

    /// The most document the server takes, in Base64 characters (its
    /// `Documents.MAX_DATA`). A larger upload is refused BEFORE it is sent: the
    /// server cuts the connection on a body past its cap, so the user would see a
    /// dropped connection instead of the reason.
    public static final int MAX_DATA = 32 * 1024 * 1024;

    public static void fits(String b64) throws CloudException {
        if (b64.length() > MAX_DATA) {
            throw new CloudException(413, "The document is larger than the server accepts");
        }
    }

    @Override
    public String getName() {
        String n = OfficeServer.name();
        return n == null ? "Office server" : n;
    }

    /// Whether new documents are created end-to-end encrypted.
    ///
    /// #### Returns
    ///
    /// true when this device has keys to seal with
    public boolean isEndToEndAvailable() {
        return e2ee() != null;
    }

    /// Whether the document is end-to-end encrypted, as the server last listed it.
    ///
    /// #### Parameters
    ///
    /// - `id`: the document
    ///
    /// #### Returns
    ///
    /// true when only members' devices can read it
    public boolean isEndToEnd(String id) {
        if (isOutboxId(id)) {
            // kept on the device until it can be sealed: held as one already, so nothing of it
            // goes to a cloud model meanwhile
            String sentAs = uploaded.get(id);
            return sentAs == null || sealed.contains(sentAs);
        }
        return sealed.contains(id);
    }

    @Override
    public List<FileEntry> list() throws IOException {
        // What the device keeps is read before the request as well as after it. The keys can
        // arrive while the request is on its way, and the outbox is sent then: an entry sent
        // meanwhile is gone from the device afterwards, and the server's answer, made before
        // it got there, does not have it either -- the new document vanished from the list
        // until the next refresh.
        List<FileEntry> keptBefore = keptFiles();
        List<DocumentDto> docs = await((a, d) -> a.list(d));
        List<FileEntry> out = new ArrayList<FileEntry>();
        Set<String> listed = new HashSet<String>();
        if (docs != null) {
            for (DocumentDto doc : docs) {
                remember(doc);
                out.add(new FileEntry(doc.id(), titleOf(doc), doc.updatedAt()).describe(knownKind(doc.id()), null));
                listed.add(doc.id());
            }
        }
        for (FileEntry e : keptBefore) {
            String sentAs = uploaded.get(e.getId());
            if (sentAs != null && listed.add(sentAs)) {
                out.add(new FileEntry(sentAs, e.getTitle(), e.getModified()).describe(knownKind(sentAs), null));
            }
        }
        for (FileEntry e : keptFiles()) {
            out.add(e);
        }
        return out;
    }

    private List<FileEntry> keptFiles() {
        List<FileEntry> out = new ArrayList<FileEntry>();
        for (String entry : keptEntries()) {
            Kept k = readKept(entry);
            if (k != null) {
                out.add(new FileEntry(entry, k.title, k.time));
            }
        }
        return out;
    }

    /// Whether the signed-in user owns document `id`, as the server last said; false
    /// for a document this provider has not seen yet.
    public boolean isOwner(String id) {
        if (isOutboxId(id)) {
            // made here, by this account; the server's copy is its own once sent
            String sentAs = uploaded.get(id);
            return sentAs == null || owned.contains(sentAs);
        }
        return id != null && owned.contains(id);
    }

    /// The title a document is shown under: an end-to-end document's title reaches the
    /// server only sealed with the document key, and is opened here.
    private String titleOf(DocumentDto doc) {
        return titleShown(doc.id(), doc.title());
    }

    /// The title a document is shown under, from the title the server stores: an end-to-end
    /// document's is sealed with the document key and opened here.
    ///
    /// #### Parameters
    ///
    /// - `id`: the document
    /// - `t`: its stored title
    ///
    /// #### Returns
    ///
    /// the title to show
    public String titleShown(String id, String t) {
        if (t == null || !isSealedLine(t.getBytes(StandardCharsets.UTF_8))) {
            return t;
        }
        String plain = openedTitles.get(t);
        if (plain == null) {
            plain = openTitle(id, t);
            if (plain == null) {
                // a trashed document's key may no longer be served; its last title stays
                String known = plainTitles.get(id);
                return known == null ? LOCKED_TITLE : known;
            }
            openedTitles.put(t, plain);
        }
        plainTitles.put(id, plain);
        return plain;
    }

    private String openTitle(String id, String line) {
        try {
            DocumentCrypto c = titleCryptos.get(id);
            byte[] plain = c == null ? null : c.open(line, TITLE);
            if (plain == null) {
                // a rotation since the key state was fetched: fetch it again
                // listing never waits for the keys: until they come it shows what it knows,
                // and the list is shown again when they do (whenKeysReady)
                c = e2eeLoading.get() || e2ee == null ? null : e2ee.open(id);
                plain = c == null ? null : c.open(line, TITLE);
                if (c != null) {
                    titleCryptos.put(id, c);
                }
            }
            return plain == null ? null : new String(plain, StandardCharsets.UTF_8);
        } catch (IOException e) {
            return null;
        }
    }

    /// `title` sealed under the document's current key. Numbered by the clock, so a
    /// later rename from another session is never refused as a replay.
    ///
    /// The same title under the same key state is the line sealed last time: the server tells
    /// everyone with the document open whenever the stored title changes, and a fresh seal on
    /// every save sent each member a title frame per autosave. A new key state (a share, a
    /// revocation, a reload) replaces the crypto object, so a rotated key always seals anew.
    String sealTitle(String id, String title) throws IOException {
        String t = title == null ? "" : title;
        plainTitles.put(id, t);
        DocumentCrypto c = cryptoFor(id);
        Object[] last = sealedTitles.get(id);
        if (last != null && last[0] == c && t.equals(last[1])) { //NOPMD CompareObjectsWithEquals - the same key state
            return (String) last[2];
        }
        String line = c.seal(TITLE, TITLE, System.currentTimeMillis(), t.getBytes(StandardCharsets.UTF_8));
        sealedTitles.put(id, new Object[]{c, t, line});
        return line;
    }

    private void remember(DocumentDto doc) {
        if (doc == null || doc.id() == null) {
            return;
        }
        if ("owner".equals(doc.role())) {
            owned.add(doc.id());
        } else {
            owned.remove(doc.id());
        }
        learned.add(doc.id());
        if (doc.endToEnd()) {
            sealed.add(doc.id());
        } else {
            sealed.remove(doc.id());
            cryptos.remove(doc.id());
        }
    }

    @Override
    public byte[] load(final String id) throws IOException {
        if (id != null && !isOutboxId(id)) {
            Kept pending = readKept(PENDING + id);
            if (pending != null) {
                // saved here after the account was full: newer than the server's copy
                return pending.data;
            }
        }
        if (isOutboxId(id)) {
            String sentAs = uploaded.get(id);
            if (sentAs != null) {
                return load(sentAs);
            }
            Kept k = readKept(id);
            if (k == null) {
                throw new IOException("This document is no longer on this device");
            }
            return k.data;
        }
        ContentDto c = await((a, d) -> a.content(id, d));
        if (c == null || c.data() == null) {
            throw new IOException("The server sent no content");
        }
        byte[] raw = Base64.decode(c.data().getBytes(StandardCharsets.US_ASCII));
        boolean isSealed = isSealedLine(raw);
        if (!isSealed && !sealed.contains(id)) {
            learnKind(id, raw);
            return raw;
        }
        if (!isSealed) {
            throw new IOException("The server sent this encrypted document unencrypted; it was not opened");
        }
        sealed.add(id);
        // a fresh key state per load: the replay check refuses a sequence number it saw
        DocumentCrypto crypto = openCrypto(id);
        byte[] plain = crypto.open(new String(raw, StandardCharsets.UTF_8), DocumentCrypto.SNAPSHOT);
        if (plain == null) {
            throw new IOException("This document did not decrypt; it may have been tampered with");
        }
        cryptos.put(id, crypto);
        learnKind(id, plain);
        return plain;
    }

    private static boolean isSealedLine(byte[] raw) {
        return raw != null && raw.length > 3 && raw[0] == 'E' && raw[1] == '1' && raw[2] == '\t';
    }

    private DocumentCrypto openCrypto(String id) throws IOException {
        if (e2ee() == null) {
            throw new IOException("This document is end-to-end encrypted; sign in with your e-mail to open it");
        }
        publishOnce();
        DocumentCrypto crypto = e2ee().open(id);
        if (crypto == null) {
            throw new IOException("This document's key has not been shared with this device yet");
        }
        return crypto;
    }

    private DocumentCrypto cryptoFor(String id) throws IOException {
        DocumentCrypto c = cryptos.get(id);
        if (c == null) {
            c = openCrypto(id);
            cryptos.put(id, c);
        }
        return c;
    }

    /// The key state live editing seals operations with.
    ///
    /// #### Parameters
    ///
    /// - `id`: the document
    ///
    /// #### Returns
    ///
    /// a fresh key state, or `null` when the document is not end-to-end encrypted
    ///
    /// #### Throws
    ///
    /// - `IOException`: when it is encrypted and this device holds no key for it
    public DocumentCrypto liveCrypto(String id) throws IOException {
        return sealed.contains(id) ? openCrypto(id) : null;
    }

    /// [#deviceSetup()]: no end-to-end identity on this device.
    public static final int DEVICE_NONE = 0;
    /// [#deviceSetup()]: the account's chain vouches for this device.
    public static final int DEVICE_TRUSTED = 1;
    /// [#deviceSetup()]: this device waits for another to approve it; it shows
    /// [#ownApprovalCode()] meanwhile, or takes the recovery key.
    public static final int DEVICE_WAITING = 2;
    /// [#deviceSetup()]: the account's first device; show [#createRecoveryKey()] once.
    public static final int DEVICE_FIRST = 3;

    /// Publishes this device's keys after sign-in and says what the user is shown next.
    public int deviceSetup() throws IOException {
        if (e2ee() == null) {
            return DEVICE_NONE;
        }
        if (published) {
            // asked again while waiting: re-read the chain, or an approval made on
            // another device is never seen and this one waits forever
            e2ee().load();
        } else {
            publishOnce();
        }
        if (!e2ee().isTrusted()) {
            return DEVICE_WAITING;
        }
        AccountChain.Trust t = e2ee().getTrust();
        return t.deviceCount() == 1 && !t.hasRecovery() ? DEVICE_FIRST : DEVICE_TRUSTED;
    }

    /// The six digit code this device shows while waiting for approval.
    public String ownApprovalCode() {
        return e2ee() == null ? null : e2ee().approvalCode();
    }

    /// Creates the account's recovery key from this first device; the text is shown
    /// once and stored nowhere.
    public String createRecoveryKey() throws IOException {
        return e2ee() == null ? null : e2ee().createRecoveryKey().text();
    }

    /// Approves this device with the recovery key the user typed; false when it is
    /// not a recovery key of this account.
    public boolean useRecoveryKey(String typed) throws IOException {
        RecoveryKey key = RecoveryKey.parse(typed);
        if (e2ee() == null || key == null) {
            return false;
        }
        e2ee().approveSelfWithRecovery(key);
        return e2ee().isTrusted();
    }

    /// The code of a device of this account that waits for this device to approve it, or
    /// null. Null too on a device that waits itself: the request it finds is its own.
    public String pendingDeviceCode() throws IOException {
        if (e2ee() == null) {
            return null;
        }
        e2ee().load();
        if (!e2ee().isTrusted()) {
            return null;
        }
        MemberKeys k = e2ee().pendingDevice();
        return k == null ? null : AccountChain.approvalCode(k);
    }

    /// Approves the waiting device the user compared `code` with; false when no waiting
    /// device shows that code any more. Follow it with [#handOverDocuments()], or the
    /// device opens only what is written from now on.
    public boolean approvePendingDevice(String code) throws IOException {
        MemberKeys k = waiting(code);
        if (k == null) {
            return false;
        }
        e2ee().approve(k);
        return true;
    }

    // the device of this account that waits for approval and shows `code`, or null
    private MemberKeys waiting(String code) throws IOException {
        if (e2ee() == null || code == null) {
            return null;
        }
        e2ee().load();
        for (MemberKeys k : e2ee().pendingDevices()) {
            if (AccountChain.approvalCode(k).equals(code)) {
                return k;
            }
        }
        return null;
    }

    /// Hands every device of this account the keys of the end-to-end encrypted documents
    /// it lacks and this device holds, as after [#approvePendingDevice]: a key is wrapped
    /// for each device apart, so a device approved after a document was written cannot
    /// open it until a device that can gives it the key.
    ///
    /// #### Returns
    ///
    /// how many documents could not be handed over: ones this device cannot open
    /// either, and ones the server could not be reached for
    ///
    /// #### Throws
    ///
    /// - `IOException`: when the documents cannot be listed
    public int handOverDocuments() throws IOException {
        if (e2ee() == null) {
            return 0;
        }
        if (sealed.isEmpty()) {
            list();
        }
        int failed = 0;
        for (String id : new ArrayList<String>(sealed)) {
            try {
                if (!e2ee().handOver(id)) {
                    failed++;
                }
            } catch (IOException e) {
                failed++;
            }
        }
        return failed;
    }

    /// Turns down the device of this account that waits for approval showing `code`: its
    /// keys leave the server, so nothing is ever wrapped for them. The device turned down
    /// learns it from [#ownRequestStands()].
    public void declinePendingDevice(String code) throws IOException {
        MemberKeys k = waiting(code);
        if (k != null) {
            e2ee().decline(k);
        }
    }

    /// While this device waits for approval: whether its request still stands. False once
    /// a trusted device turned it down; then nothing will ever approve it until it asks
    /// again ([#askAgain()]).
    public boolean ownRequestStands() throws IOException {
        if (e2ee() == null) {
            return false;
        }
        e2ee().load();
        return e2ee().isTrusted() || e2ee().requestStands();
    }

    /// Puts this device's request back after [#ownRequestStands()] turned false. The code
    /// it shows stays the same: it is this device's keys that are asked about.
    public void askAgain() throws IOException {
        if (e2ee() != null) {
            e2ee().publish();
        }
    }

    private void publishOnce() throws IOException {
        if (!published && e2ee() != null) {
            // the server keeps each device's keys apart, so this never touches a request
            // another device of the account left there to be approved
            e2ee().publish();
            published = true;
        }
    }

    private String sealContent(String id, byte[] data) throws IOException {
        String line = cryptoFor(id).seal(DocumentCrypto.SNAPSHOT, SNAPSHOT_REPLICA, data);
        return Base64.encodeNoNewline(line.getBytes(StandardCharsets.UTF_8));
    }

    // The kind (document, sheet, deck, drawing) of each document this device saved or opened,
    // for its card in the list. The server is never told: an end-to-end document's kind is
    // part of its content. A document never opened here is listed with no kind.
    static final String KIND = "office.serverKind.";

    private static void learnKind(String id, byte[] data) {
        if (id == null || data == null || isOutboxId(id)
                || Preferences.get(KIND + id, null) != null) {
            return;
        }
        try {
            com.codenameone.office.model.PartKind k = com.codenameone.office.model.OfficeFile.read(data).getRoot().getKind();
            if (k != null) {
                Preferences.set(KIND + id, k.getId());
            }
        } catch (IOException locked) {
            // a password-protected file keeps its kind to itself too, and is listed without one
        }
    }

    static com.codenameone.office.model.PartKind knownKind(String id) {
        String k = id == null ? null : Preferences.get(KIND + id, null);
        return k == null ? null : com.codenameone.office.model.PartKind.forId(k);
    }

    @Override
    public String save(final String id, final String title, byte[] data) throws IOException {
        try {
            String saved = saveNow(id, title, data);
            learnKind(saved, data);
            if (id != null && !isOutboxId(id) && Storage.getInstance().exists(PENDING + id)) {
                // the server has the latest now
                Storage.getInstance().deleteStorageFile(PENDING + id);
            }
            return saved;
        } catch (TooLarge ex) {
            StorageFull full = classify(ex, ((data.length + 2L) / 3L) * 4L);
            if (full == null) {
                // too large rather than full: handled as any 413 was
                throw ex;
            }
            StorageFullException refused = new StorageFullException(full, keepRefused(id, title, data));
            refused.initCause(ex);
            throw refused;
        }
    }

    private String saveNow(final String id, final String title, byte[] data) throws IOException {
        if (isOutboxId(id)) {
            String sentAs = uploaded.get(id);
            if (sentAs != null) {
                return save(sentAs, title, data);
            }
            if (e2eeLoading.get() || uploading.contains(id)) {
                keep(id, title, data);
                return id;
            }
            String nid = saveNow(null, title, data);
            sent(id, nid, data);
            return nid;
        }
        if (id == null && e2eeLoading.get()) {
            String entry = newOutboxEntry();
            keep(entry, title, data);
            return entry;
        }
        DocumentDto doc;
        if (id == null && e2ee() != null) {
            publishOnce();
            // the document key's associated data names the document, so the id comes
            // first, from an empty document; the content is never sent unsealed
            // nor the title: the server names it with a placeholder until the sealed one
            DocumentDto created = await((a, d) -> a.create(new NewDocumentDto("", "", true), d));
            if (created == null || created.id() == null) {
                throw new IOException("The server did not create the document");
            }
            final String nid = created.id();
            sealed.add(nid);
            learned.add(nid);
            try {
                cryptos.put(nid, e2ee().create(nid));
                final String body = sealContent(nid, data);
                fits(body);
                final String sealedTitle = sealTitle(nid, title);
                this.<DocumentDto>await((a, d) -> a.save(nid, new ContentDto(sealedTitle, body), d));
            } catch (IOException ex) {
                // the content never got there (a full account, a dropped connection): the empty
                // document is removed again, or every attempt left one more "Encrypted
                // document" in the list; the caller keeps the edit and creates it afresh
                discard(nid);
                throw ex;
            }
            return nid;
        }
        final boolean e2e = id != null && sealedOnServer(id);
        final String b64 = e2e ? sealContent(id, data) : Base64.encodeNoNewline(data);
        final String sentTitle = e2e ? sealTitle(id, title) : title;
        fits(b64);
        if (id == null) {
            doc = await((a, d) -> a.create(new NewDocumentDto(title, b64, false), d));
        } else {
            doc = await((a, d) -> a.save(id, new ContentDto(sentTitle, b64), d));
        }
        if (doc != null && doc.id() != null) {
            // the server's answer says the document's form now: another device may have
            // switched it since this one listed it, and the next save follows
            remember(doc);
        }
        return doc == null || doc.id() == null ? id : doc.id();
    }

    /// Switches a document between end-to-end encrypted and server processed; owner only.
    ///
    /// Allowing processing re-uploads `data` in the clear, so call it only with the
    /// owner's consent. Refusing it seals `data` under a new key and wraps that key for
    /// every member whose keys this device can trust.
    ///
    /// #### Parameters
    ///
    /// - `kept`: the document as it was saved: its id, or the outbox entry it is kept under
    /// - `title`: its title
    /// - `allow`: true to let the server read and process it
    /// - `data`: the document as it is now
    public void setServerProcessing(final String kept, final String title, boolean allow, byte[] data)
            throws IOException {
        // a document made while the keys were loading is kept here under an outbox entry,
        // which the server has never heard of: the server's id once it was sent
        final String id = serverIdOf(kept);
        if (id == null) {
            if (!allow || uploading.contains(kept)) {
                // kept documents are sealed when they are sent, which is what was asked; one
                // on its way is converted once it arrived
                if (allow) {
                    throw new IOException("This document is still being sent to the server. Try again in a moment.");
                }
                return;
            }
            // processed by the server: it needs no keys, so it is sent now, in that form
            final String b64 = Base64.encodeNoNewline(data);
            DocumentDto doc = await((a, d) -> a.create(new NewDocumentDto(title, b64, false), d));
            sent(kept, doc.id(), data);
            remember(doc);
            return;
        }
        if (allow) {
            final String b64 = Base64.encodeNoNewline(data);
            DocumentDto doc = await((a, d) -> a.convert(id, new NewDocumentDto(title, b64, false), d));
            sealed.remove(id);
            cryptos.remove(id);
            remember(doc);
            return;
        }
        if (e2ee() == null) {
            throw new IOException("Sign in with your e-mail to encrypt documents");
        }
        publishOnce();
        // the server drops every old wrap, so the first key of the new form is epoch 1
        DocumentDto doc = await((a, d) -> a.convert(id, new NewDocumentDto("", "", true), d));
        sealed.add(id);
        learned.add(id);
        cryptos.put(id, e2ee().create(id));
        final String body = sealContent(id, data);
        final String sealedTitle = sealTitle(id, title);
        this.<DocumentDto>await((a, d) -> a.save(id, new ContentDto(sealedTitle, body), d));
        boolean strict = Preferences.get(VERIFY_FIRST_PREF, false);
        for (ShareDto s : members(id)) {
            if (s != null && s.username() != null && !"owner".equals(s.role())) {
                if (!strict) {
                    e2ee().share(cryptoFor(id), id, s.username());
                    continue;
                }
                // the stricter level: only people whose number was compared get the key
                // now; the others get it when the owner shares with them again
                MemberKeys k = e2ee().memberKeys(id, s.username());
                if (k != null && isVerified(s.username(), e2ee().safetyNumber(k))) {
                    e2ee().shareConfirmed(cryptoFor(id), id, s.username(), k);
                }
            }
        }
        remember(doc);
    }

    /// The people the document is shared with.
    ///
    /// #### Parameters
    ///
    /// - `id`: the document
    ///
    /// #### Returns
    ///
    /// the shares, as the server lists them
    public List<ShareDto> members(final String id) throws IOException {
        List<ShareDto> out = await((a, d) -> a.shares(id, d));
        return out == null ? new ArrayList<ShareDto>() : out;
    }

    /// Shares the document with `user`, and for an encrypted one sends them its key.
    ///
    /// #### Parameters
    ///
    /// - `id`: the document
    /// - `user`: the account to share with
    /// - `role`: `editor` or `viewer`
    ///
    /// #### Returns
    ///
    /// [#SHARED], [#NO_KEYS] or [#KEY_CHANGED]
    ///
    /// #### Throws
    ///
    /// - `IOException`: when the server does not list the document, or it is end-to-end
    ///   encrypted and this device has no keys to send; nothing is shared then
    public int shareWith(final String id, final String user, final String role) throws IOException {
        // the server decides whether the document is encrypted, never what this provider
        // happened to list before: a provider that has not listed it yet (a fresh one, a
        // link opened straight into the share dialog) would share it without its key
        boolean encrypted = endToEndOnServer(id);
        if (encrypted && e2ee() == null) {
            throw new IOException("This document is end-to-end encrypted and this device has no keys "
                    + "to share it with; it was not shared");
        }
        this.<List<ShareDto>>await((a, d) -> a.share(id, new ShareDto(user, role), d));
        return encrypted ? sendKey(id, user) : SHARED;
    }

    /// [#shareVerified] shared nothing: the person here did not confirm the safety
    /// number.
    public static final int DECLINED = 3;

    /// Asks the person at this device to compare a safety number with somebody.
    public interface Compare {
        /// Shows `number` and waits for the answer.
        ///
        /// #### Parameters
        ///
        /// - `user`: who to compare it with
        /// - `number`: the safety number
        ///
        /// #### Returns
        ///
        /// true when the person says the two match
        boolean matches(String user, String number);
    }

    /// Shares the document as [#shareWith] does, at the stricter level: for an
    /// encrypted document the key is sent only once the person here has compared the
    /// safety number with `user`, now or before. The server learns of the share first,
    /// because it lists a person's keys only for the members of a document; the key
    /// itself never leaves before the answer, and a refusal takes the share back.
    ///
    /// #### Parameters
    ///
    /// - `id`: the document
    /// - `user`: the account to share with
    /// - `role`: `editor` or `viewer`
    /// - `ask`: how the person is asked
    ///
    /// #### Returns
    ///
    /// [#SHARED], [#NO_KEYS] or [#DECLINED]
    ///
    /// #### Throws
    ///
    /// - `IOException`: as [#shareWith]
    public int shareVerified(final String id, final String user, final String role, Compare ask)
            throws IOException {
        boolean encrypted = endToEndOnServer(id);
        if (encrypted && e2ee() == null) {
            throw new IOException("This document is end-to-end encrypted and this device has no keys "
                    + "to share it with; it was not shared");
        }
        // what the person had before, so that a refusal puts it back rather than
        // removing somebody who was already a member
        String before = null;
        for (ShareDto m : members(id)) {
            if (m != null && user.equals(m.username())) {
                before = m.role();
            }
        }
        this.<List<ShareDto>>await((a, d) -> a.share(id, new ShareDto(user, role), d));
        if (!encrypted) {
            return SHARED;
        }
        // One fetch of their keys: the number shown and the keys the key is wrapped
        // for are the same object, never two answers of the server.
        MemberKeys keys = e2ee().memberKeys(id, user);
        String number = keys == null ? null : e2ee().safetyNumber(keys);
        if (number == null) {
            // No keys to compare yet. The share waits without a key, and nothing sends
            // one later by itself: the key goes when the owner shares again, which
            // comes back here and to the comparison.
            return NO_KEYS;
        }
        if (!isVerified(user, number)) {
            if (!ask.matches(user, number)) {
                // no key was sent, so there is none to rotate away from
                restore(id, user, before);
                return DECLINED;
            }
            setVerified(user, number);
        }
        boolean sent = false;
        try {
            sent = e2ee().shareConfirmed(cryptoFor(id), id, user, keys);
            savePins();
        } finally {
            if (!sent) {
                // nothing was sent: the share must not stay as if it had been
                restore(id, user, before);
            }
        }
        // the keys changed between the comparison and the send: compare again
        return sent ? SHARED : CHANGED_WHILE_COMPARING;
    }

    /// [#shareVerified] sent nothing: the keys the server listed changed while the
    /// person compared the number, so it has to be compared again.
    public static final int CHANGED_WHILE_COMPARING = 4;

    // puts the share back as it was before shareVerified: removed, or the earlier role
    private void restore(final String id, final String user, final String was) throws IOException {
        if (was == null) {
            this.<List<ShareDto>>await((a, d) -> a.unshare(id, new ShareDto(user, null), d));
        } else {
            this.<List<ShareDto>>await((a, d) -> a.share(id, new ShareDto(user, was), d));
        }
    }

    /// Whether the server holds the document end-to-end encrypted, asked of the server
    /// itself; also brings this provider's record of it up to date.
    /// Asks the server again whether the document is end-to-end encrypted, after it
    /// said the document changed form under an open session, and remembers the answer
    /// for [#liveCrypto].
    ///
    /// #### Parameters
    ///
    /// - `id`: the document
    ///
    /// #### Returns
    ///
    /// true when it is
    ///
    /// #### Throws
    ///
    /// - `IOException`: when the server cannot be asked, or no longer lists it
    public boolean refreshEncryption(String id) throws IOException {
        return endToEndOnServer(id);
    }

    /// Whether `id` is end-to-end encrypted, from what this session learned, or from the
    /// server when it learned nothing yet. `sealed` alone said no for a document never listed
    /// -- one opened from a copy kept on the device while the account was full, after a
    /// restart -- and its content went up in the clear.
    ///
    /// A document the list does not show (one reached another way) keeps what `sealed` says:
    /// the server refuses plain content for a sealed document, so the save fails rather than
    /// leak.
    private boolean sealedOnServer(String id) throws IOException {
        if (learned.contains(id)) {
            return sealed.contains(id);
        }
        DocumentDto listed = listed(id);
        return listed == null ? sealed.contains(id) : listed.endToEnd();
    }

    private boolean endToEndOnServer(String id) throws IOException {
        DocumentDto listed = listed(id);
        if (listed == null) {
            throw new IOException("The server does not list this document; it was not shared");
        }
        return listed.endToEnd();
    }

    // the server's listing of `id`, remembered, or null when it does not list it
    private DocumentDto listed(String id) throws IOException {
        List<DocumentDto> docs = await((a, d) -> a.list(d));
        if (docs != null) {
            for (DocumentDto doc : docs) {
                if (id.equals(doc.id())) {
                    remember(doc);
                    return doc;
                }
            }
        }
        return null;
    }

    private int sendKey(String id, String user) throws IOException {
        DocumentCrypto c = cryptoFor(id);
        boolean sent = e2ee().share(c, id, user);
        // first sightings were pinned by that call; keep them, or a swap between two
        // visits would read as a first sighting again
        savePins();
        if (sent) {
            membersChanged(id);
            return SHARED;
        }
        return e2ee().getChangedMembers().contains(user) ? KEY_CHANGED : NO_KEYS;
    }

    /// The safety number this device and `user` should both see, or `null` when the
    /// document is not encrypted or `user` has no keys yet. For a member whose keys
    /// changed it is the number for the NEW keys, which is what to compare.
    ///
    /// #### Parameters
    ///
    /// - `id`: the document
    /// - `user`: the member
    ///
    /// #### Returns
    ///
    /// the digits, grouped
    public String safetyNumber(String id, String user) throws IOException {
        if (!sealed.contains(id) || e2ee() == null) {
            return null;
        }
        MemberKeys k = e2ee().memberKeys(id, user);
        return k == null ? null : e2ee().safetyNumber(k);
    }

    /// The preference that makes a first share of an encrypted document wait for the
    /// safety numbers to be compared; off, keys seen for the first time are trusted.
    public static final String VERIFY_FIRST_PREF = "office.e2ee.verifyFirst";

    /// Whether the document is end-to-end encrypted, as this provider last heard.
    ///
    /// #### Parameters
    ///
    /// - `id`: the document
    ///
    /// #### Returns
    ///
    /// true for an encrypted document this device has keys for
    public boolean isSealed(String id) {
        return sealed.contains(id) && e2ee() != null;
    }

    private static String verifiedKey(String user) {
        return "office.e2ee.verified." + OfficeServer.user() + "." + user;
    }

    /// Whether the person here compared `number` with `user` and said it matched.
    /// This is their own word, kept apart from the keys a device pins the first time it
    /// sees them: a server can make a device see keys, it cannot make a person say this.
    /// A safety number changes with either side's keys, so a change asks again.
    ///
    /// #### Parameters
    ///
    /// - `user`: the person
    /// - `number`: the safety number shown now
    ///
    /// #### Returns
    ///
    /// true when that number was confirmed
    public static boolean isVerified(String user, String number) {
        return number != null && number.equals(Preferences.get(verifiedKey(user), ""));
    }

    /// Records that the person compared `number` with `user`.
    ///
    /// #### Parameters
    ///
    /// - `user`: the person
    /// - `number`: the safety number they confirmed
    public static void setVerified(String user, String number) {
        Preferences.set(verifiedKey(user), number);
    }

    /// Whether `user`'s keys differ from those this device pinned.
    ///
    /// #### Parameters
    ///
    /// - `id`: the document
    /// - `user`: the member
    ///
    /// #### Returns
    ///
    /// true until the user re-verifies them with [#acceptKeys]
    public boolean isKeyChanged(String id, String user) throws IOException {
        if (!sealed.contains(id) || e2ee() == null) {
            return false;
        }
        e2ee().memberKeys(id, user);
        return e2ee().getChangedMembers().contains(user);
    }

    /// Trusts `user`'s new keys after the safety numbers were compared, and sends them
    /// the document key.
    ///
    /// #### Parameters
    ///
    /// - `id`: the document
    /// - `user`: the member
    ///
    /// #### Returns
    ///
    /// [#SHARED], [#NO_KEYS] or [#KEY_CHANGED]
    public int acceptKeys(String id, String user) throws IOException {
        if (e2ee() == null) {
            return NO_KEYS;
        }
        MemberKeys k = e2ee().memberKeys(id, user);
        if (k == null) {
            return NO_KEYS;
        }
        e2ee().accept(k);
        savePins();
        return endToEndOnServer(id) ? sendKey(id, user) : SHARED;
    }

    private void savePins() {
        String me = OfficeServer.user();
        if (me != null && e2ee() != null) {
            Preferences.set(PINS_KEY + me, e2ee().getPins().serialize());
        }
    }

    /// Takes the document back from `user`; an encrypted one moves to a new key that
    /// `user` never receives.
    ///
    /// The document's public links, without their tokens.
    ///
    /// #### Parameters
    ///
    /// - `id`: the document
    ///
    /// #### Returns
    ///
    /// the links
    public List<LinkDto> links(final String id) throws IOException {
        List<LinkDto> out = await((a, d) -> a.links(id, d));
        return out == null ? new ArrayList<LinkDto>() : out;
    }

    /// Creates a public link to the document.
    ///
    /// #### Parameters
    ///
    /// - `id`: the document
    /// - `role`: `reader` or `editor`
    /// - `expiresInSeconds`: how long it works, 0 for always
    ///
    /// #### Returns
    ///
    /// the link's full address; the server shows the token this once
    public String createLink(final String id, final String role, final long expiresInSeconds) throws IOException {
        LinkDto made = this.<LinkDto>await((a, d) -> a.createLink(id, new NewLinkDto(role, expiresInSeconds), d));
        if (made == null || made.path() == null) {
            throw new IOException("The server did not answer a link");
        }
        return OfficeServer.address(made.path());
    }

    /// Revokes a public link; whoever holds it can no longer open the document.
    ///
    /// #### Parameters
    ///
    /// - `id`: the document
    /// - `link`: the link's id, from [#links(String)]
    public void revokeLink(final String id, final String link) throws IOException {
        this.<List<LinkDto>>await((a, d) -> a.revokeLink(id, link, d));
    }

    /// #### Parameters
    ///
    /// - `id`: the document
    /// - `user`: the member
    public void unshareWith(final String id, final String user) throws IOException {
        // read the content under the current key first: once the key rotates, the
        // stored snapshot would still be sealed under the old one, and every member
        // (the owner included) would fail to open it until the next save
        // asked of the server: a document this session never listed would otherwise keep
        // its key, and the removed member could go on reading what is saved next
        final boolean e2e = endToEndOnServer(id);
        final byte[] content = e2e ? load(id) : null;
        this.<List<ShareDto>>await((a, d) -> a.unshare(id, new ShareDto(user, null), d));
        if (e2e) {
            e2ee().unshare(cryptoFor(id), id, user);
            // the title and the content both move to the new key
            String plain = plainTitles.get(id);
            final String sealedTitle = plain == null ? null : sealTitle(id, plain);
            final String body = sealContent(id, content);
            this.<DocumentDto>await((a, d) -> a.save(id, new ContentDto(sealedTitle, body), d));
            membersChanged(id);
        }
    }

    /// Asks to be told when an end-to-end encrypted document's members change from this
    /// device: a share sends someone the key, an unshare moves the document to a new one.
    /// An open live session takes the new key state, or it cannot open what the new member
    /// sends, and keeps sealing for the one removed.
    ///
    /// #### Parameters
    ///
    /// - `id`: the document
    ///
    /// - `r`: what to run, on the thread that changed the members
    public void addMembersListener(String id, Runnable r) {
        List<Runnable> l = membersListeners.get(id);
        if (l == null) {
            l = new ArrayList<Runnable>();
            membersListeners.put(id, l);
        }
        l.add(r);
    }

    /// Stops telling `r` about `id`'s members.
    ///
    /// #### Parameters
    ///
    /// - `id`: the document
    ///
    /// - `r`: the listener added
    public void removeMembersListener(String id, Runnable r) {
        List<Runnable> l = membersListeners.get(id);
        if (l != null) {
            l.remove(r);
            if (l.isEmpty()) {
                membersListeners.remove(id);
            }
        }
    }

    private void membersChanged(String id) {
        List<Runnable> l = membersListeners.get(id);
        if (l != null) {
            for (Runnable r : new ArrayList<Runnable>(l)) {
                r.run();
            }
        }
    }

    @Override
    public void delete(final String id) throws IOException {
        if (isOutboxId(id)) {
            String sentAs = uploaded.get(id);
            if (sentAs != null) {
                delete(sentAs);
                return;
            }
            Storage.getInstance().deleteStorageFile(id);
            com.codenameone.office.search.LocalSearch.get().remove(id);
            return;
        }
        this.<DocumentDto>await((a, d) -> a.delete(id, d));
        if (id != null && Storage.getInstance().exists(PENDING + id)) {
            // the edit the full account refused goes to the trash with its document, and back
            // with it: a restore would otherwise open the document without it
            moveEntry(PENDING + id, TRASHED_PENDING + id);
        }
        com.codenameone.office.search.LocalSearch.get().remove(id);
        sealed.remove(id);
        cryptos.remove(id);
    }

    /// The caller's trashed documents, which [#delete(String)] moved there.
    ///
    /// #### Returns
    ///
    /// the trashed files
    ///
    /// #### Throws
    ///
    /// - `IOException`: when the server cannot be reached
    public List<FileEntry> trash() throws IOException {
        List<DocumentDto> docs = await((a, d) -> a.trash(d));
        List<FileEntry> out = new ArrayList<FileEntry>();
        if (docs != null) {
            for (DocumentDto doc : docs) {
                out.add(new FileEntry(doc.id(), titleOf(doc), doc.updatedAt()).describe(knownKind(doc.id()), null));
            }
        }
        return out;
    }

    /// Takes a document out of the trash.
    ///
    /// #### Parameters
    ///
    /// - `id`: the document
    ///
    /// #### Throws
    ///
    /// - `IOException`: when it cannot be restored
    public void restore(final String id) throws IOException {
        DocumentDto doc;
        try {
            doc = this.<DocumentDto>await((a, d) -> a.restore(id, d));
        } catch (TooLarge ex) {
            StorageFull full = classify(ex, -1);
            if (full == null) {
                throw ex;
            }
            StorageFullException refused = new StorageFullException(full, null);
            refused.initCause(ex);
            throw refused;
        }
        remember(doc);
        if (id != null && Storage.getInstance().exists(TRASHED_PENDING + id)) {
            moveEntry(TRASHED_PENDING + id, PENDING + id);
            Kept k = readKept(PENDING + id);
            if (k != null && k.account.equals(account == null ? "" : account)) {
                try {
                    saveNow(id, k.title, k.data);
                    Storage.getInstance().deleteStorageFile(PENDING + id);
                } catch (IOException ex) {
                    // still no room, or no connection: kept, and sent when there is space
                    Log.e(ex);
                }
            }
        }
    }

    /// Whether a save of `id` that its full account refused went to the trash with it.
    ///
    /// #### Parameters
    ///
    /// - `id`: the document
    ///
    /// #### Returns
    ///
    /// true while the kept edit waits for the document to be restored
    public boolean isKeptInTrash(String id) {
        return id != null && Storage.getInstance().exists(TRASHED_PENDING + id);
    }

    // copies a Storage entry byte for byte under a new name and removes the old one
    private static void moveEntry(String from, String to) throws IOException {
        try (java.io.InputStream in = Storage.getInstance().createInputStream(from);
                java.io.OutputStream out = Storage.getInstance().createOutputStream(to)) {
            Util.copyNoClose(in, out, 8192);
        }
        Storage.getInstance().deleteStorageFile(from);
    }

    private <T> T await(Call<DocumentApi, T> call) throws IOException {
        if (api == null) {
            throw new IOException("Not connected to an Office server");
        }
        return await(api, call);
    }

    /// Runs `call` on `api` and waits for the answer.
    ///
    /// #### Parameters
    ///
    /// - `api`: a REST contract
    /// - `call`: the request
    ///
    /// #### Returns
    ///
    /// the answer's body
    ///
    /// #### Throws
    ///
    /// - `IOException`: for an answer outside 2xx, worded for the user
    static <A, T> T await(A api, Call<A, T> call) throws IOException {
        if (api == null) {
            throw new IOException("Not connected to an Office server");
        }
        final AsyncResource<Response<T>> r = new AsyncResource<Response<T>>();
        call.run(api, resp -> r.complete(resp));
        Response<T> resp = r.get();
        int code = resp == null ? 0 : resp.getResponseCode();
        if (code == 401) {
            // the sign-in this device holds is no longer accepted (expired, revoked, or issued
            // by a server that has since been reset): the app shows itself signed out
            OfficeServer.refused();
        }
        if (code == 413) {
            // the generated client reads an error's body as text and hands it over as the
            // response data: the quota refusal's JSON, which says who pays and how full it is
            Object raw = resp.getResponseData();
            throw new TooLarge(raw instanceof String ? (String) raw : resp.getResponseErrorMessage());
        }
        if (code < 200 || code >= 300) {
            throw new Refused(code, code == 0 ? "Could not reach the server"
                    : code == 401 ? "Sign in to the server again"
                    : code == 403 ? "You do not have access to that document"
                    : code == 409 ? "The server cannot process an end-to-end encrypted document"
                    : "The server answered " + code);
        }
        return resp.getResponseData();
    }

    @Override
    public String saveAs(String id, String name, byte[] data) throws IOException {
        throw new IOException(getName() + " keeps Codename One files only");
    }

    @Override
    public String renameTarget(String id, String name) {
        return null;
    }
}
