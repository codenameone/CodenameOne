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
package com.codenameone.office.server.documents;

import com.codename1.backend.Config;
import com.codename1.backend.ResponseStatusException;
import com.codename1.backend.Transactions;
import com.codename1.backend.annotations.PostConstruct;
import com.codename1.backend.annotations.Scheduled;
import com.codename1.backend.annotations.Component;
import com.codename1.backend.annotations.Transactional;
import com.codename1.backend.annotations.Value;
import com.codename1.collab.CollabDocument;
import com.codename1.collab.Op;
import com.codename1.collab.OpCodec;
import com.codenameone.office.api.ContentDto;
import com.codenameone.office.api.LinkDto;
import com.codenameone.office.api.NewLinkDto;
import com.codenameone.office.api.NewDocumentDto;
import com.codenameone.office.api.DocumentDto;
import com.codenameone.office.api.PolicyDto;
import com.codenameone.office.api.ShareDto;
import com.codenameone.office.server.Ids;
import com.codenameone.office.server.account.Accounts;
import com.codenameone.office.server.policy.Policies;
import com.codenameone.office.server.quota.StoragePlans;
import com.codenameone.office.server.settings.ServerSettings;
import com.codenameone.office.server.storage.OfficeStorage;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicBoolean;

import com.codenameone.office.server.scim.Groups;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.time.Instant;
import java.util.Base64;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Properties;
import java.util.Set;

/// The document store, and the one place access is decided.
///
/// Every method takes the caller and asks [#role] first. A document the caller
/// has no part in answers 404 whether or not it exists, so ids cannot be probed;
/// a reader that writes, and anyone but the owner who deletes or shares,
/// answers 403.
@Component
public class Documents {
    private static final String SEALED = "E1\t";

    public static final String OWNER = "owner";
    public static final String EDITOR = "editor";
    public static final String READER = "reader";
    /// Where a public link is opened: this, then the token.
    public static final String LINK_PATH = "/link/";
    /// Random bytes in a link's token.
    private static final int TOKEN_BYTES = 32;
    private static final SecureRandom RANDOM = new SecureRandom();
    static final int MAX_TITLE = 200;
    /// The longest sealed title stored: a hybrid signature alone is over 3 KB.
    static final int MAX_SEALED_TITLE = 16384;
    /// What the server calls an end-to-end encrypted document -- in the audit log,
    /// the GraphQL kind, anywhere it would otherwise show the title. The real title
    /// reaches it only sealed with the document key.
    public static final String ENCRYPTED_TITLE = "Encrypted document";
    /// The longest content accepted, in Base64 characters (about 24 MB).
    static final int MAX_DATA = 32 * 1024 * 1024;

    private final OfficeDocumentRepository documents;
    private final DocumentShareRepository shares;
    private final DocumentLinkRepository links;
    private final Accounts accounts;
    private final int compactAfter;
    /// The most one document's session blobs may take together, from `office.blobs.quota`.
    private final long blobQuota;
    private final Policies policies;
    private final OfficeStorage storage;
    private OfficeStorage sessionStorage;
    private final Groups groups;
    private final ServerSettings serverSettings;
    private final StoragePlans plans;
    private final String storageUrl;
    private final String storageDir;
    private final String storageBucket;
    private final Map<String, OfficeStorage> stores = new ConcurrentHashMap<>();
    /// Set at start-up when documents exist that were never counted; see [#startupCount].
    private final AtomicBoolean countPending = new AtomicBoolean();

    /// The document service.
    ///
    /// `office.compaction.ops` is how many operation lines the log may hold before
    /// the server folds them into the document's snapshot (2000 when unset; 0
    /// never compacts). A newcomer then loads the snapshot and the few lines after
    /// it instead of replaying every keystroke since the document was created.
    ///
    /// `office.storage.url` moves every document's content out of the database
    /// into [OfficeStorage] (`file:` with `office.storage.dir`, `s3://`,
    /// `azblob://`, ...); the row then keeps only a stub naming the size. Unset,
    /// content stays in the row as before.
    public Documents(OfficeDocumentRepository documents, DocumentShareRepository shares,
            DocumentLinkRepository links,
            Accounts accounts, Policies policies, Groups groups, ServerSettings serverSettings, StoragePlans plans,
            @Value("${office.compaction.ops:2000}") String compactAfter,
            @Value("${office.storage.url:}") String storageUrl,
            @Value("${office.storage.dir:data/blobs}") String storageDir,
            @Value("${office.storage.bucket:office}") String storageBucket,
            @Value("${office.blobs.quota:2147483648}") String blobQuota) throws IOException {
        this.documents = documents;
        this.shares = shares;
        this.links = links;
        this.accounts = accounts;
        this.policies = policies;
        this.groups = groups;
        this.serverSettings = serverSettings;
        this.plans = plans;
        this.storageUrl = storageUrl == null ? "" : storageUrl.trim();
        this.storageDir = storageDir;
        this.storageBucket = storageBucket;
        this.compactAfter = parseLimit(compactAfter);
        this.blobQuota = parseQuota(blobQuota);
        this.storage = openStorage(storageUrl, storageDir, storageBucket);
    }

    private static OfficeStorage openStorage(String url, String dir, String bucket) throws IOException {
        if (url == null || url.trim().length() == 0) {
            return null;
        }
        if (url.startsWith("file:")) {
            Properties p = new Properties();
            p.setProperty("office.storage.url", url);
            p.setProperty("office.storage.dir", dir);
            p.setProperty("office.storage.bucket", bucket);
            return OfficeStorage.open(Config.of(p, "default"));
        }
        // a cloud provider reads its endpoint and secrets from the full configuration
        return OfficeStorage.open(Config.load());
    }

    /// Whether content goes to [OfficeStorage] rather than the database row.
    public boolean usesObjectStorage() {
        return storage != null;
    }

    /// The object key the content a stub names is stored under.
    ///
    /// Every content version has a key of its own, the token in its stub
    /// (`@<length>:<token>`), so a writer puts its content first under a fresh key and
    /// then swaps the row to it with a compare-and-set: whoever loses the swap removes
    /// only its own object, and the winner removes the one it replaced. With one key
    /// per document, a write landing between another's row write and file write left
    /// the row naming one version and the file holding another. A stub written before
    /// tokens (`@<length>`) names the document's original key.
    static String blobKey(String id, String stub) {
        int tab = stub.indexOf('\t');
        String head = tab < 0 ? stub : stub.substring(0, tab);
        int colon = head.indexOf(':');
        if (colon < 0) {
            return "documents/" + id + ".b64";
        }
        return "documents/" + id + "/" + head.substring(colon + 1) + ".b64";
    }

    /// Writes `data` where content lives and records it on the row: the row's
    /// `data` becomes `@<length>:<token>`, which no Base64 text can be. For a row
    /// nobody else can write yet (a new document) or one written whole (a conversion).
    private void storeData(OfficeDocument document, String data) throws IOException {
        String stub = stubFor(data, document.getOwner());
        putData(stub, document.getId(), data);
        document.setData(stub);
        // a stub is the same for any content of the same length; the version is not
        document.setContentVersion(document.getContentVersion() + 1);
    }

    /// What the row holds for content `data`: the content itself, or the stub naming
    /// where [OfficeStorage] keeps it.
    private String stubFor(String data, String owner) throws IOException {
        // An account with a store of its own names it in the tail, also on a server with
        // no store of its own; a hosted account writes exactly the stub written before.
        String own = plans.storeTail(plans.resolve(owner));
        if (own.length() > 0) {
            return STORED + data.length() + ":" + Ids.next() + "\t" + own;
        }
        if (storage == null) {
            return data;
        }
        String dir = storageUrl.startsWith("file:") ? serverSettings.get(ServerSettings.STORAGE_DIR, storageDir) : storageDir;
        return STORED + data.length() + ":" + Ids.next() + (dir.equals(storageDir) ? "" : "\t" + dir);
    }

    /// Writes `data` to [OfficeStorage] when `stub` says it lives there.
    private void putData(String stub, String id, String data) throws IOException {
        if (!stub.startsWith(STORED)) {
            return;
        }
        // The storage directory an administrator stores in the settings applies to a
        // file: store and to content written from then on; the stub names a directory
        // other than the configured one, so what was written before stays readable.
        storeOf(stub).put(blobKey(id, stub), data.getBytes(StandardCharsets.ISO_8859_1));
    }

    /// After a compare-and-set moved the row from `replaced` to `written`: removes
    /// the replaced content once the transaction commits, or the written one if it
    /// rolls back. Never before the commit: until then every other reader still sees
    /// the old row, and a rollback (a later document of [#foldIdle] failing) puts it
    /// back. An outcome nobody can know removes neither.
    private void swapped(final String replaced, final String written, final String id) {
        if (replaced == null || replaced.equals(written)) {
            return;
        }
        if (!Transactions.isActive()) {
            dropData(replaced, id);
            return;
        }
        Transactions.registerSynchronization(new Transactions.Synchronization() {
            @Override
            public void afterCompletion(Transactions.Outcome outcome) {
                if (outcome == Transactions.Outcome.COMMITTED) {
                    dropData(replaced, id);
                } else if (outcome == Transactions.Outcome.ROLLED_BACK) {
                    dropData(written, id);
                }
            }
        });
    }

    /// Removes the stored content `stub` names: one a compare-and-set replaced, or
    /// one a writer put and then lost the swap with. Nothing for content in the row.
    /// A failure is not the caller's: the row is right either way, and what is left
    /// is an object nothing names.
    private void dropData(String stub, String id) {
        if (stub == null || !stub.startsWith(STORED) || storage == null && !ownStore(stub)) {
            return;
        }
        try {
            storeOf(stub).delete(blobKey(id, stub));
        } catch (IOException ignored) {
            // left behind; see above
        }
    }

    /// The document's content, read from [OfficeStorage] when the row holds a stub.
    String loadData(OfficeDocument document) throws IOException {
        String d = document.getData();
        if (!d.startsWith(STORED)) {
            return d;
        }
        if (storage == null && !ownStore(d)) {
            throw new ResponseStatusException(503, "The document store is not configured");
        }
        String id = document.getId();
        for (int attempt = 0; ; attempt++) {
            try {
                return new String(storeOf(d).get(blobKey(id, d)), StandardCharsets.ISO_8859_1);
            } catch (IOException gone) {
                // A write that committed after this row was read removes the content it
                // replaced, so a stale stub can name nothing; the row as it is now names
                // the current content. Anything else is a real failure.
                OfficeDocument now = attempt < WRITE_ATTEMPTS ? documents.findById(id) : null;
                if (now == null || now.getData().equals(d)) {
                    throw gone;
                }
                d = now.getData();
                if (!d.startsWith(STORED)) {
                    return d;
                }
            }
        }
    }

    private void removeData(OfficeDocument document) throws IOException {
        if ((storage != null || ownStore(document.getData())) && document.getData().startsWith(STORED)) {
            storeOf(document.getData()).delete(blobKey(document.getId(), document.getData()));
        }
    }

    /// The largest session blob: a 4 MB clip piece, sealed and Base64 encoded, fits.
    static final int BLOB_MAX = 8 * 1024 * 1024;
    /// The default of `office.blobs.quota`, the most one document's session blobs may take
    /// together: 2 GB.
    static final long BLOB_QUOTA = 2L * 1024 * 1024 * 1024;

    /// Stores one blob of a document's live session (a piece of a shared clip, sealed by the
    /// clients when the document is end-to-end encrypted). Editors and the owner only; the
    /// name is checked, the size capped and the document's blobs held to `office.blobs.quota`
    /// (default [#BLOB_QUOTA]).
    /// The usage counter is read and written without a lock: two editors racing can pass the
    /// quota by one blob each, which is the cost of not serializing every upload.
    public void putBlob(String username, String id, String name, byte[] data) throws IOException {
        if (!canWrite(role(username, id))) {
            throw new ResponseStatusException(403, "This document is shared with you to read");
        }
        String key = sessionBlobKey(id, name);
        if (data.length > BLOB_MAX) {
            throw new ResponseStatusException(413, "A blob is at most " + BLOB_MAX + " bytes");
        }
        OfficeDocument at = documents.findById(id);
        OfficeStorage s = blobTarget(at);
        OfficeStorage was = blobSource(at);
        String usageKey = "session-blobs/" + id + "/.usage";
        OfficeStorage counted = holding(s, was, usageKey);
        long usage = counted == null ? 0 : parseUsage(counted.get(usageKey));
        OfficeStorage old = holding(s, was, key);
        long replaced = old == null ? 0 : old.get(key).length;
        long next = usage - replaced + data.length;
        if (next > blobQuota) {
            throw new ResponseStatusException(413, "The document's session blobs are over their quota");
        }
        // session blobs count against the document's account like its content
        plans.check(at.getOwner(), next - usage, username);
        s.put(key, data);
        s.put(usageKey, Long.toString(next).getBytes(StandardCharsets.ISO_8859_1));
        // the ledger keeps the blobs' total, so later writes never read .usage again
        OfficeDocument d = documents.findById(id);
        if (d != null) {
            plans.chargeBlobs(id, d.getOwner(), storedSize(d), d.isTrashed(), next);
        }
    }

    /// One blob of a document's live session, for anyone the document is shared with.
    public byte[] blob(String username, String id, String name) throws IOException {
        role(username, id);
        String key = sessionBlobKey(id, name);
        OfficeDocument at = documents.findById(id);
        OfficeStorage s = blobTarget(at);
        OfficeStorage in = holding(s, blobSource(at), key);
        if (in == null) {
            throw notFound();
        }
        return in.get(key);
    }

    /// The store document `d`'s session blobs are written to: the one its paying
    /// account writes content to ([StoragePlans#storeTail]), or [#blobStore] for a
    /// hosted account. Never the per-directory `file:` store, which holds content only.
    private OfficeStorage blobTarget(OfficeDocument d) throws IOException {
        String tail = plans.storeTail(plans.resolve(d.getOwner()));
        return blobStoreOfTail(tail);
    }

    /// The store the session blobs of a document whose row names `stub` were written
    /// to: the account bucket the stub's tail names, or [#blobStore]. While a move
    /// runs it is the store the content leaves, which may still hold blobs.
    private OfficeStorage blobStoreOf(String stub) throws IOException {
        return blobStoreOfTail(ownTail(stub));
    }

    private OfficeStorage blobStoreOfTail(String tail) throws IOException {
        if (tail.isEmpty()) {
            return blobStore();
        }
        OfficeStorage own = plans.accountStore(tail.substring(StoragePlans.ACCOUNT_TAIL.length()));
        return own == null ? blobStore() : own;
    }

    /// Which store [#blobStoreOfTail] opens for `tail`, without opening it: "" for the
    /// server's own, else [StoragePlans#storeKey]. Session blob keys are the same in
    /// every store, so whether two stores are one decides whether a move may delete.
    private String blobStoreKey(String tail) throws IOException {
        return tail.isEmpty() ? "" : plans.storeKey(tail.substring(StoragePlans.ACCOUNT_TAIL.length()));
    }

    /// The store `d`'s blobs may still be in besides [#blobTarget], or null when the
    /// row's stub names that store itself or a bucket that can no longer be opened.
    private OfficeStorage blobSource(OfficeDocument d) {
        try {
            String target = blobStoreKey(plans.storeTail(plans.resolve(d.getOwner())));
            return blobStoreKey(ownTail(d.getData())).equals(target) ? null : blobStoreOf(d.getData());
        } catch (IOException | RuntimeException gone) { //NOPMD AvoidCatchingGenericException - a bucket no longer connected holds no blob this server can read
            return null;
        }
    }

    /// The store holding session blob `key`: `first`, else `second` (null for none);
    /// null when neither has it. A move copies blobs before it swaps the row, so one
    /// of the two always does.
    private static OfficeStorage holding(OfficeStorage first, OfficeStorage second, String key) throws IOException {
        if (first.exists(key)) {
            return first;
        }
        return second != null && second.exists(key) ? second : null;
    }

    /// Copies document `id`'s session blobs from `from` to `to`, each that `to` does not
    /// have yet: one put there since the account changed stores is newer, the usage
    /// counter included (its total already counts what is still in `from`). The
    /// counter goes last, so a copy cut short is finished by the next attempt.
    ///
    /// #### Returns
    ///
    /// the keys now in `to` that `from` holds, for [#dropBlobsAfterCommit]
    private static List<String> copyBlobs(String id, OfficeStorage from, OfficeStorage to) throws IOException {
        List<String> keys = from.list("session-blobs/" + id + "/");
        String usage = "session-blobs/" + id + "/.usage";
        if (keys.remove(usage)) {
            keys.add(usage);
        }
        for (String key : keys) {
            if (!to.exists(key)) {
                to.put(key, from.get(key));
            }
        }
        return keys;
    }

    /// Removes `keys` from `from` once the transaction commits (at once without one),
    /// as [#swapped] removes replaced content; a rollback leaves them, and the copies
    /// are harmless where nothing reads them first. A failure is logged and left.
    private static void dropBlobsAfterCommit(final OfficeStorage from, final List<String> keys, final String id) {
        if (keys.isEmpty()) {
            return;
        }
        Runnable drop = new Runnable() {
            @Override
            public void run() {
                try {
                    for (String key : keys) {
                        from.delete(key);
                    }
                } catch (IOException | RuntimeException left) { //NOPMD AvoidCatchingGenericException - the move is done; what is left is an object nothing reads
                    System.err.println("Could not remove the moved session blobs of document " + id + ": "
                            + left); //NOPMD SystemPrintln - an operator must see blobs that were left behind
                }
            }
        };
        if (!Transactions.isActive()) {
            drop.run();
            return;
        }
        Transactions.registerSynchronization(new Transactions.Synchronization() {
            @Override
            public void afterCompletion(Transactions.Outcome outcome) {
                if (outcome == Transactions.Outcome.COMMITTED) {
                    drop.run();
                }
            }
        });
    }

    // a live session's blobs are transient and never belong in the database: without a
    // configured store they go to files under office.storage.dir, opened on the first blob so
    // a server that never shares a clip creates no directory. Two first blobs racing open two
    // equivalent file stores over the same directory, which is harmless.
    private OfficeStorage blobStore() throws IOException {
        if (storage != null) {
            return storage;
        }
        OfficeStorage s = sessionStorage;
        if (s == null) {
            s = openStorage("file:", storageDir, storageBucket);
            sessionStorage = s;
        }
        return s;
    }

    private static long parseUsage(byte[] b) {
        try {
            return Long.parseLong(new String(b, StandardCharsets.ISO_8859_1));
        } catch (NumberFormatException e) {
            return 0;
        }
    }

    // blobs live under the document, by a name of letters, digits, '.', '-' and '_' that is
    // neither empty nor a dot path; the usage counter sits beside them as ".usage"
    private static String sessionBlobKey(String id, String name) {
        boolean ok = name != null && name.length() > 0 && name.length() <= 128 && name.charAt(0) != '.';
        for (int i = 0; ok && i < name.length(); i++) {
            char c = name.charAt(i);
            ok = c >= 'a' && c <= 'z' || c >= 'A' && c <= 'Z' || c >= '0' && c <= '9' || c == '.' || c == '-'
                    || c == '_';
        }
        if (!ok) {
            throw new ResponseStatusException(400, "Not a blob name");
        }
        return "session-blobs/" + id + "/b-" + name;
    }

    private static final String STORED = "@";

    /// The store the content a stub names lives in. The tail after a tab is a
    /// directory of the `file:` store (`\t<dir>`), or [StoragePlans#ACCOUNT_TAIL] and
    /// an account id for an account's own store; no tail is the configured store. A
    /// tail naming a hosted account, or one since removed, is the server's own store.
    private OfficeStorage storeOf(String stub) throws IOException {
        int tab = stub.indexOf('\t');
        if (tab >= 0 && stub.startsWith(StoragePlans.ACCOUNT_TAIL, tab + 1)) {
            OfficeStorage own = plans.accountStore(stub.substring(tab + 1 + StoragePlans.ACCOUNT_TAIL.length()));
            if (own == null && storage == null) {
                throw new ResponseStatusException(503, "The document store is not configured");
            }
            return own == null ? storage : own;
        }
        return store(stubDir(stub));
    }

    /// Whether `stub` names an account's own store.
    private static boolean ownStore(String stub) {
        return !ownTail(stub).isEmpty();
    }

    /// The tail after [StoragePlans#ACCOUNT_TAIL] in `stub`, or "".
    private static String ownTail(String stub) {
        int tab = stub.indexOf('\t');
        if (tab >= 0 && stub.startsWith(StoragePlans.ACCOUNT_TAIL, tab + 1)) {
            return stub.substring(tab + 1);
        }
        return "";
    }

    /// The documents a move of account `accountId`'s content concerns: those it pays
    /// for, and those whose content is still in one of its buckets.
    public List<String> concerning(String accountId) throws IOException {
        Map<String, String> payerOf = new HashMap<String, String>();
        List<String> out = new ArrayList<String>();
        for (OfficeDocument d : documents.findAll()) {
            String payer = payerOf.get(d.getOwner());
            if (payer == null) {
                payer = plans.resolve(d.getOwner()).getKey();
                payerOf.put(d.getOwner(), payer);
            }
            String tail = ownTail(d.getData());
            if (accountId.equals(payer) || tail.length() > 0
                    && accountId.equals(StoragePlans.tailAccount(tail.substring(StoragePlans.ACCOUNT_TAIL.length())))) {
                out.add(d.getId());
            }
        }
        return out;
    }

    /// Every document's owner, by document id.
    public Map<String, String> owners() throws IOException {
        Map<String, String> out = new HashMap<String, String>();
        for (OfficeDocument d : documents.findAll()) {
            out.put(d.getId(), d.getOwner());
        }
        return out;
    }

    /// Recharges every document `owner` owns to the payer that resolves now: after a
    /// group membership changed which account pays for them.
    public void rechargeOwner(String owner) throws IOException {
        for (OfficeDocument d : documents.findByOwner(owner)) {
            charge(d.getId());
        }
    }

    /// Moves document `id`'s stored content to the store its payer writes to now,
    /// when that is not where it is: copy, then a compare-and-set of the row's stub,
    /// then the old object is removed after the commit ([#swapped]). A save racing it
    /// wins: the compare-and-set fails, the copy is removed, and the row read again
    /// already names the right store. End-to-end encrypted content is moved as the
    /// opaque text it is. Only the stored content moves; the log stays in the row.
    ///
    /// #### Returns
    ///
    /// true when the content is where it belongs, false when it kept changing
    @Transactional(rollbackFor = IOException.class)
    public boolean relocate(String id) throws IOException {
        for (int attempt = 0; attempt < WRITE_ATTEMPTS; attempt++) {
            OfficeDocument read = documents.findById(id);
            if (read == null) {
                return true;
            }
            String old = read.getData();
            String target = plans.storeTail(plans.resolve(read.getOwner()));
            String at = ownTail(old);
            boolean wrong = target.isEmpty() ? !at.isEmpty() : !target.equals(at);
            if (!wrong) {
                return true;
            }
            String data = loadData(read);
            String stub = stubFor(data, read.getOwner());
            putData(stub, id, data);
            // the session blobs go first: once the row names the new store, the old one
            // is no longer where a read looks second
            OfficeStorage from = blobStoreOf(old);
            OfficeStorage to = blobStoreOf(stub);
            String toKey = blobStoreKey(ownTail(stub));
            List<String> blobs = blobStoreKey(ownTail(old)).equals(toKey) ? new ArrayList<String>()
                    : copyBlobs(id, from, to);
            Runnable race = relocateRace;
            if (race != null) {
                race.run();
            }
            if (documents.replaceData(id, stub, old) == 1) {
                swapped(old, stub, id);
                dropBlobsAfterCommit(from, blobs, id);
                return true;
            }
            dropData(stub, id);
            // a save won the race and wrote to the payer's store, which is `to`: the
            // blobs are copied there already, and the next pass leaves them alone
            OfficeDocument now = documents.findById(id);
            if (now == null || blobStoreKey(ownTail(now.getData())).equals(toKey)) {
                dropBlobsAfterCommit(from, blobs, id);
                return true;
            }
        }
        return false;
    }

    /// Runs between a move's copy and its compare-and-set; tests land a save there.
    private Runnable relocateRace;

    /// Sets the hook [#relocate] runs before its compare-and-set; null for none.
    public void setRelocateRace(Runnable race) {
        relocateRace = race;
    }

    /// The directory a stub names, or the configured one.
    private String stubDir(String stub) {
        int tab = stub.indexOf('\t');
        return tab < 0 ? storageDir : stub.substring(tab + 1);
    }

    /// The store for `dir`; only a file: store has more than one.
    private OfficeStorage store(String dir) throws IOException {
        if (dir.equals(storageDir) || !storageUrl.startsWith("file:")) {
            return storage;
        }
        OfficeStorage s = stores.get(dir);
        if (s == null) {
            s = openStorage(storageUrl, dir, storageBucket);
            OfficeStorage raced = stores.putIfAbsent(dir, s);
            if (raced != null) {
                s = raced;
            }
        }
        return s;
    }

    /// Permanently deletes every document that has been in the trash for longer
    /// than the policy's `retentionDays`, with its shares and stored content.
    /// A live document is never purged, however long it has gone untouched:
    /// retention applies to the trash, not to work people still have. Nothing is
    /// purged while retention is 0 (keep the trash forever) or the organization
    /// is under legal hold.
    ///
    /// #### Returns
    ///
    /// how many documents were purged
    @Scheduled(fixedDelay = 3600000, initialDelay = 300000)
    @Transactional(rollbackFor = IOException.class)
    public int purgeExpired() throws IOException {
        return purgeBefore(Instant.now());
    }

    /// [#purgeExpired] as if it ran at `now`.
    @Transactional(rollbackFor = IOException.class)
    public int purgeBefore(Instant now) throws IOException {
        PolicyDto policy = policies.policy();
        if (policy.legalHold() || policy.retentionDays() <= 0) {
            return 0;
        }
        Instant cutoff = now.minusSeconds(policy.retentionDays() * 86400L);
        int purged = 0;
        List<OfficeDocument> gone = new ArrayList<OfficeDocument>();
        for (OfficeDocument document : documents.findAll()) {
            if (document.isTrashed() && document.getTrashedAt().isBefore(cutoff)) {
                removeData(document);
                shares.deleteByDocumentId(document.getId());
                links.deleteByDocumentId(document.getId());
                documents.deleteById(document.getId());
                plans.uncharge(document.getId());
                gone.add(document);
                policies.record("system", Policies.PURGED, document.getId(),
                        "retention " + policy.retentionDays() + " days");
                purged++;
            }
        }
        dropSessionBlobsAfterCommit(gone);
        return purged;
    }

    /// Removes the session blobs of documents a transaction deleted, once it commits;
    /// at once when there is no transaction. Never before: a rollback brings the
    /// documents back, and their blobs must still be there.
    private void dropSessionBlobsAfterCommit(final List<OfficeDocument> gone) {
        if (gone.isEmpty()) {
            return;
        }
        if (!Transactions.isActive()) {
            dropSessionBlobs(gone);
            return;
        }
        Transactions.registerSynchronization(new Transactions.Synchronization() {
            @Override
            public void afterCompletion(Transactions.Outcome outcome) {
                if (outcome == Transactions.Outcome.COMMITTED) {
                    dropSessionBlobs(gone);
                }
            }
        });
    }

    /// Removes every object under each document's `session-blobs/<id>/`, its usage
    /// counter included. A blob that cannot be removed is logged and left: the
    /// document is gone either way, and what is left is an object nothing names.
    private void dropSessionBlobs(List<OfficeDocument> gone) {
        for (OfficeDocument document : gone) {
            // blobs are in the payer's store, the store the row names, or the server's
            // (a move cut short, or one under way, can leave them in two); each is
            // cleared on its own, so one bucket out of reach leaves the others clean
            List<OfficeStorage> in = new ArrayList<OfficeStorage>();
            List<String> seen = new ArrayList<String>();
            List<String> tails = new ArrayList<String>();
            tails.add(ownTail(document.getData()));
            try {
                tails.add(plans.storeTail(plans.resolve(document.getOwner())));
            } catch (IOException | RuntimeException noPayer) { //NOPMD AvoidCatchingGenericException - the row's store and the server's are still cleared
                logLeftBlobs(document, noPayer);
            }
            for (String tail : tails) {
                if (!tail.isEmpty()) {
                    try {
                        if (!seen.contains(blobStoreKey(tail))) {
                            seen.add(blobStoreKey(tail));
                            in.add(blobStoreOfTail(tail));
                        }
                    } catch (IOException | RuntimeException unreachable) { //NOPMD AvoidCatchingGenericException - a bucket out of reach must not keep the others' blobs
                        logLeftBlobs(document, unreachable);
                    }
                }
            }
            if (!seen.contains("")) {
                OfficeStorage s = storage != null ? storage : sessionStorage;
                if (s != null || new File(storageDir).exists()) {
                    in.add(s);
                }
            }
            for (OfficeStorage at : in) {
                try {
                    OfficeStorage store = at == null ? blobStore() : at;
                    for (String key : store.list("session-blobs/" + document.getId() + "/")) {
                        store.delete(key);
                    }
                } catch (IOException | RuntimeException left) { //NOPMD AvoidCatchingGenericException - a store's failure must not undo a finished deletion
                    logLeftBlobs(document, left);
                }
            }
        }
    }

    private static void logLeftBlobs(OfficeDocument document, Exception left) {
        System.err.println("Could not remove the session blobs of deleted document " + document.getId()
                + ": " + left); //NOPMD SystemPrintln - an operator must see blobs that were left behind
    }

    /// Deletes every document `owner` owns, for good and whatever the retention is --
    /// content, shares and public links -- and the shares other people gave them: the
    /// documents half of deleting an account.
    ///
    /// #### Parameters
    ///
    /// - `owner`: the account being deleted
    ///
    /// #### Returns
    ///
    /// the documents that were deleted, for the stores keyed by document and for
    /// [#dropData], which removes their stored content once everything else succeeded
    @Transactional(rollbackFor = IOException.class)
    public List<OfficeDocument> deleteAllOf(String owner) throws IOException {
        List<OfficeDocument> gone = new ArrayList<OfficeDocument>();
        for (OfficeDocument document : documents.findByOwner(owner)) {
            shares.deleteByDocumentId(document.getId());
            links.deleteByDocumentId(document.getId());
            documents.deleteById(document.getId());
            plans.uncharge(document.getId());
            gone.add(document);
        }
        for (DocumentShare given : shares.findByUsername(owner)) {
            shares.deleteById(given.getId());
        }
        plans.forget(owner);
        return gone;
    }

    /// Removes the stored content of documents whose rows are already deleted. It is
    /// the last step of a deletion on purpose: a blob store takes no part in the
    /// database's transaction, so content removed before a failed step would be gone
    /// from documents the rollback brought back. A blob that cannot be removed is
    /// logged and left, never a reason to undo the deletion.
    ///
    /// #### Parameters
    ///
    /// - `gone`: what [#deleteAllOf] returned
    public void dropData(List<OfficeDocument> gone) {
        dropSessionBlobs(gone);
        for (OfficeDocument document : gone) {
            try {
                removeData(document);
            } catch (IOException | RuntimeException left) { //NOPMD AvoidCatchingGenericException - a store's failure must not undo a finished deletion
                System.err.println("Could not remove the content of deleted document " + document.getId()
                        + ": " + left); //NOPMD SystemPrintln - an operator must see content that was left behind
            }
        }
    }

    /// `office.blobs.quota`: bytes, at least zero.
    private static long parseQuota(String text) {
        try {
            return Math.max(0L, Long.parseLong(text.trim()));
        } catch (NumberFormatException bad) {
            throw new IllegalArgumentException("office.blobs.quota must be a number of bytes, not " + text, bad);
        }
    }

    private static int parseLimit(String text) {
        try {
            return Math.max(0, Integer.parseInt(text.trim()));
        } catch (NumberFormatException bad) {
            throw new IllegalArgumentException("office.compaction.ops must be a number, not " + text, bad);
        }
    }

    /// Refuses a request that names a document of this server the caller has no role
    /// on. An approval or a submission may be about a file the server never held, so
    /// an id it does not know passes; one it does know must be the caller's to use, or
    /// anyone could start a chain or record a hand-in against somebody else's document.
    public void mayReference(String username, String id) throws IOException {
        if (id != null && id.length() > 0 && documents.findById(id) != null) {
            role(username, id);
        }
    }

    /// The caller's role on the document: [#OWNER], [#EDITOR] or [#READER].
    /// 404 when they have none.
    public String role(String username, String id) throws IOException {
        OfficeDocument document = id == null ? null : documents.findById(id);
        if (document == null || username == null || document.isTrashed()) {
            throw notFound();
        }
        if (document.getOwner().equals(username)) {
            return OWNER;
        }
        String role = shareRole(id, username);
        if (role == null) {
            throw notFound();
        }
        return role;
    }

    /// The role `username` has through a share, direct or through a group, or
    /// null. Of several, the one that may write wins.
    private String shareRole(String id, String username) throws IOException {
        DocumentShare share = shares.findById(DocumentShare.key(id, username));
        String best = share == null ? null : share.getRole();
        if (canWrite(best)) {
            return best;
        }
        for (String group : groups.reachedBy(username)) {
            DocumentShare g = shares.findById(DocumentShare.key(id, Groups.PREFIX + group));
            if (g != null && (best == null || canWrite(g.getRole()))) {
                best = g.getRole();
            }
        }
        return best;
    }

    /// Whether `username` is a member of the document other than its owner,
    /// directly or through a group.
    public boolean isMember(String id, String username) throws IOException {
        return shareRole(id, username) != null;
    }

    /// Everybody the document is shared with, groups expanded to their current
    /// members; what an end-to-end encrypted document's owner wraps the key for.
    public List<String> memberNames(String id) throws IOException {
        List<String> out = new ArrayList<String>();
        for (DocumentShare row : shares.findByDocumentId(id)) {
            String name = row.getUsername();
            if (name.startsWith(Groups.PREFIX)) {
                for (String m : groups.membersUnder(name.substring(Groups.PREFIX.length()))) {
                    if (!out.contains(m)) {
                        out.add(m);
                    }
                }
            } else if (!out.contains(name)) {
                out.add(name);
            }
        }
        return out;
    }

    /// Whether the role may change the document.
    public static boolean canWrite(String role) {
        return OWNER.equals(role) || EDITOR.equals(role);
    }

    /// The documents the caller owns, then those shared with them.
    public List<DocumentDto> list(String username) throws IOException {
        List<DocumentDto> out = new ArrayList<DocumentDto>();
        List<OfficeDocument> own = documents.findByOwner(username);
        for (OfficeDocument document : own) {
            if (!document.isTrashed()) {
                out.add(describe(document, OWNER));
            }
        }
        List<String> seen = new ArrayList<String>();
        List<DocumentShare> given = new ArrayList<DocumentShare>(shares.findByUsername(username));
        for (String group : groups.reachedBy(username)) {
            given.addAll(shares.findByUsername(Groups.PREFIX + group));
        }
        for (DocumentShare share : given) {
            OfficeDocument document = documents.findById(share.getDocumentId());
            if (document != null && !document.isTrashed() && !document.getOwner().equals(username)
                    && !seen.contains(document.getId())) {
                seen.add(document.getId());
                out.add(describe(document, shareRole(document.getId(), username)));
            }
        }
        return out;
    }

    @Transactional(rollbackFor = IOException.class)
    public DocumentDto create(String owner, String title, String data) throws IOException {
        return create(owner, title, data, policies.policy().endToEndDefault());
    }

    /// Creates a document, end-to-end encrypted or one the server may process.
    ///
    /// #### Parameters
    ///
    /// - `owner`: the owner
    /// - `title`: the title, which stays visible to the server
    /// - `data`: the content; ciphertext for an end-to-end encrypted document
    /// - `endToEnd`: true when the server must only store and relay ciphertext
    ///
    /// #### Returns
    ///
    /// the document
    public DocumentDto create(String owner, String title, String data, boolean endToEnd) throws IOException {
        OfficeDocument document = new OfficeDocument();
        document.setEndToEnd(endToEnd);
        document.setId(Ids.next());
        document.setOwner(owner);
        document.setTitle(endToEnd ? sealedTitle(title, ENCRYPTED_TITLE) : title(title, "Untitled"));
        String content = data(data);
        requireSealed(endToEnd, content);
        plans.check(owner, content.length(), owner);
        storeData(document, content);
        document.setUpdatedAt(Instant.now());
        documents.insert(document);
        charge(document.getId());
        return describe(document, OWNER);
    }

    /// The document's title and content. The log is folded into the content first
    /// ([#fold(OfficeDocument)]), so a reader that does not join the live session gets
    /// every edit made in it.
    @Transactional(rollbackFor = IOException.class)
    public ContentDto content(String username, String id) throws IOException {
        role(username, id);
        OfficeDocument document = documents.findById(id);
        foldAndSave(document);
        return new ContentDto(document.getTitle(), loadData(document));
    }

    // "E1\t", the start of every sealed line, in Base64: content arrives encoded
    private static final String SEALED_BASE64 = "RTEJ";

    /// Refuses `data` (Base64) for an end-to-end encrypted document unless it is empty or a
    /// sealed line. The server cannot check the encryption, only the envelope -- but a client
    /// that had not yet learned the document was sealed (content kept on the device while the
    /// account was full, sent after a restart) uploaded it in the clear, and it was stored.
    private static void requireSealed(boolean endToEnd, String data) {
        if (endToEnd && data != null && !data.isEmpty() && !data.startsWith(SEALED_BASE64)) {
            throw new ResponseStatusException(400, "This document is end-to-end encrypted: its content must be "
                    + "sealed on the device");
        }
    }

    @Transactional(rollbackFor = IOException.class)
    public DocumentDto save(String username, String id, ContentDto content) throws IOException {
        return saveAs(role(username, id), id, content, username);
    }

    private DocumentDto saveAs(String role, String id, ContentDto content, String caller) throws IOException {
        if (!canWrite(role)) {
            throw new ResponseStatusException(403, "This document is shared with you to read");
        }
        if (content == null) {
            throw new ResponseStatusException(400, "Send the content to save");
        }
        // no data at all renames: a client re-seals the title after a key rotation
        String data = content.data() == null ? null : data(content.data());
        for (int attempt = 0; attempt < WRITE_ATTEMPTS; attempt++) {
            OfficeDocument read = documents.findById(id);
            if (read == null) {
                throw notFound();
            }
            if (data != null) {
                requireSealed(read.isEndToEnd(), data);
            }
            String readData = read.getData();
            long readVersion = read.getContentVersion();
            String title = read.isEndToEnd() ? sealedTitle(content.title(), read.getTitle())
                    : title(content.title(), read.getTitle());
            String stub = readData;
            long version = readVersion;
            if (data != null) {
                // a save that grows what the document keeps is refused over quota; one
                // that shrinks it always passes
                plans.check(read.getOwner(), data.length() - dataLength(readData), caller);
                // the content goes under a key of its own before the row names it
                stub = stubFor(data, read.getOwner());
                putData(stub, id, data);
                version++;
            }
            Runnable race = saveRace;
            if (race != null) {
                race.run();
            }
            Instant now = Instant.now();
            if (documents.replaceContent(id, title, stub, version, now, readData, readVersion) == 1) {
                if (data != null) {
                    swapped(readData, stub, id);
                }
                boolean renamed = title == null ? read.getTitle() != null : !title.equals(read.getTitle());
                read.setTitle(title);
                java.util.function.BiConsumer<String, String> told = retitled;
                if (renamed && told != null) {
                    told.accept(id, title);
                }
                read.setData(stub);
                read.setContentVersion(version);
                read.setUpdatedAt(now);
                charge(id);
                return describe(read, role);
            }
            if (data != null) {
                dropData(stub, id);
            }
        }
        throw new ResponseStatusException(409, "The document is being changed by others; save it again");
    }

    // told the document and its stored title when a save changes the title: the relay hub,
    // which tells everyone who has the document open. Set once, as the hub is made
    private java.util.function.BiConsumer<String, String> retitled;

    /// Names who is told when a save changes a document's title, with the document and
    /// the title as stored (an end-to-end document's sealed, as its apps sent it).
    ///
    /// #### Parameters
    ///
    /// - `r`: the listener
    public void onRetitled(java.util.function.BiConsumer<String, String> r) {
        retitled = r;
    }

    /// Runs between a save's read of the row and its write; a test makes a fold land
    /// there. Null in service.
    private Runnable saveRace;

    /// Sets [#saveRace]; for tests.
    /// Puts the live-session blobs in `s`, for a test that counts what the store is asked.
    void setBlobStore(OfficeStorage s) {
        sessionStorage = s;
    }

    void setSaveRace(Runnable race) {
        saveRace = race;
    }

    /// Switches a document between end-to-end encrypted and server processed.
    ///
    /// Only the owner may: consenting to the server reading a document is the owner's
    /// call. The content is replaced by `mode.data()` and the log and snapshot are
    /// dropped, since they are in the old form.
    ///
    /// #### Parameters
    ///
    /// - `username`: the caller
    /// - `id`: the document
    /// - `mode`: the new form, and the content in it
    ///
    /// #### Returns
    ///
    /// the document as it now is
    @Transactional(rollbackFor = IOException.class)
    public DocumentDto convert(String username, String id, NewDocumentDto mode) throws IOException {
        owner(username, id);
        if (mode == null) {
            throw new ResponseStatusException(400, "Send the new mode");
        }
        OfficeDocument document = documents.findById(id);
        // a title seen in the clear is not kept once the document is sealed
        document.setTitle(mode.endToEnd() ? sealedTitle(mode.title(), ENCRYPTED_TITLE)
                : title(mode.title(), serverTitle(document)));
        document.setEndToEnd(mode.endToEnd());
        if (mode.endToEnd()) {
            // a sealed document has no public links -- createLink refuses them -- so the
            // ones made while it was readable end here, or an old editor link would
            // still write over the sealed content
            links.deleteByDocumentId(id);
        }
        String replaced = document.getData();
        String next = data(mode.data());
        requireSealed(mode.endToEnd(), next);
        // the log and the snapshot go with the old form
        plans.check(document.getOwner(), next.length() - storedSize(document), username);
        storeData(document, next);
        document.setOps("");
        document.setSnapshot("");
        document.setSnapshotVersion("");
        document.setUpdatedAt(Instant.now());
        documents.save(document);
        swapped(replaced, document.getData(), id);
        charge(id);
        return describe(document, OWNER);
    }

    /// Moves the document to the owner's trash. Its content and shares are kept,
    /// so [#restore] brings it back exactly; until then nobody can open it and it
    /// is listed only by [#trash]. [#purgeExpired] removes it for good once it
    /// has been in the trash for the retention period.
    ///
    /// A document that never held anything -- the empty one an end-to-end client
    /// creates to learn the id it seals under, whose first save was then refused --
    /// is removed at once instead: there is nothing in it to restore, and in the
    /// trash it is an "Encrypted document" nobody can open. Not under a legal hold.
    @Transactional(rollbackFor = IOException.class)
    public DocumentDto delete(String username, String id) throws IOException {
        owner(username, id);
        OfficeDocument document = documents.findById(id);
        if (neverWritten(document) && !policies.policy().legalHold()) {
            DocumentDto described = describe(document, OWNER);
            removeData(document);
            documents.deleteById(id);
            plans.uncharge(id);
            policies.record(username, Policies.PURGED, id, "never written");
            List<OfficeDocument> gone = new ArrayList<OfficeDocument>();
            gone.add(document);
            dropSessionBlobsAfterCommit(gone);
            return described;
        }
        document.setTrashedAt(Instant.now());
        documents.save(document);
        // a trashed document counts nothing, so trashing always frees its space
        charge(id);
        policies.record(username, Policies.TRASHED, id, serverTitle(document));
        return describe(document, OWNER);
    }

    // nothing was ever stored in it, shared from it or put beside it
    private boolean neverWritten(OfficeDocument document) throws IOException {
        String id = document.getId();
        return storedSize(document) == 0 && plans.blobBytes(id) == 0
                && shares.findByDocumentId(id).isEmpty() && links.findByDocumentId(id).isEmpty();
    }

    /// The caller's trashed documents.
    public List<DocumentDto> trash(String username) throws IOException {
        List<DocumentDto> out = new ArrayList<DocumentDto>();
        if (username == null) {
            return out;
        }
        for (OfficeDocument document : documents.findByOwner(username)) {
            if (document.isTrashed()) {
                out.add(describe(document, OWNER));
            }
        }
        return out;
    }

    /// Takes one of the caller's documents out of the trash. 404 for a
    /// document that is not theirs or not trashed.
    @Transactional(rollbackFor = IOException.class)
    public DocumentDto restore(String username, String id) throws IOException {
        OfficeDocument document = id == null ? null : documents.findById(id);
        if (document == null || username == null || !document.isTrashed()
                || !document.getOwner().equals(username)) {
            throw notFound();
        }
        plans.check(document.getOwner(), storedSize(document) + plans.blobBytes(id), username);
        document.setTrashedAt(Instant.EPOCH);
        documents.save(document);
        charge(id);
        policies.record(username, Policies.RESTORED, id, serverTitle(document));
        return describe(document, OWNER);
    }

    public List<ShareDto> shares(String username, String id) throws IOException {
        role(username, id);
        List<DocumentShare> rows = shares.findByDocumentId(id);
        List<ShareDto> out = new ArrayList<ShareDto>();
        for (DocumentShare row : rows) {
            String name = row.getUsername();
            if (name.startsWith(Groups.PREFIX)) {
                String display = groups.nameOf(name.substring(Groups.PREFIX.length()));
                name = Groups.PREFIX + (display == null ? "?" : display);
            }
            out.add(new ShareDto(name, row.getRole()));
        }
        return out;
    }

    /// Shares the document with `with`, or changes the role they have.
    @Transactional(rollbackFor = IOException.class)
    public List<ShareDto> share(String username, String id, String with, String role)
            throws IOException {
        owner(username, id);
        if (!EDITOR.equals(role) && !READER.equals(role)) {
            throw new ResponseStatusException(400, "A share is an editor or a reader");
        }
        String target = shareTarget(with);
        if (target.equals(username)) {
            throw new ResponseStatusException(400, "You own this document");
        }
        if (!target.startsWith(Groups.PREFIX) && !accounts.exists(target)) {
            throw new ResponseStatusException(404, "There is no account with that e-mail");
        }
        DocumentShare share = shares.findById(DocumentShare.key(id, target));
        if (share == null) {
            share = new DocumentShare();
            share.setId(DocumentShare.key(id, target));
            share.setDocumentId(id);
            share.setUsername(target);
            share.setRole(role);
            shares.insert(share);
        } else {
            share.setRole(role);
            shares.save(share);
        }
        return shares(username, id);
    }

    /// The document's public links, owner only; none carries its token.
    public List<LinkDto> links(String username, String id) throws IOException {
        owner(username, id);
        List<LinkDto> out = new ArrayList<LinkDto>();
        for (DocumentLink row : links.findByDocumentId(id)) {
            out.add(describe(row, "", ""));
        }
        return out;
    }

    /// Creates a public link to the document, owner only, and answers it with its
    /// token: the only time the token leaves the server, which keeps its hash alone.
    @Transactional(rollbackFor = IOException.class)
    public LinkDto createLink(String username, String id, NewLinkDto request) throws IOException {
        owner(username, id);
        String role = request == null || request.role() == null || request.role().isEmpty()
                ? READER : request.role();
        if (!EDITOR.equals(role) && !READER.equals(role)) {
            throw new ResponseStatusException(400, "A link is for an editor or a reader");
        }
        long seconds = request == null ? 0 : request.expiresInSeconds();
        if (seconds < 0) {
            throw new ResponseStatusException(400, "A link cannot expire in the past");
        }
        if (documents.findById(id).isEndToEnd()) {
            // the server holds only ciphertext, which a link would hand to nobody able to open it
            throw new ResponseStatusException(409, "An end-to-end encrypted document cannot have a public link");
        }
        byte[] raw = new byte[TOKEN_BYTES];
        RANDOM.nextBytes(raw);
        String token = Base64.getUrlEncoder().withoutPadding().encodeToString(raw);
        Instant now = Instant.now();
        DocumentLink link = new DocumentLink();
        link.setId(hash(token));
        link.setDocumentId(id);
        link.setRole(role);
        link.setCreatedAt(now);
        link.setExpiresAt(seconds == 0 ? Instant.EPOCH : now.plusSeconds(seconds));
        links.insert(link);
        return describe(link, token, LINK_PATH + token);
    }

    /// Revokes the public link `linkId` of the document, owner only; the links left.
    @Transactional(rollbackFor = IOException.class)
    public List<LinkDto> revokeLink(String username, String id, String linkId) throws IOException {
        owner(username, id);
        DocumentLink link = linkId == null ? null : links.findById(linkId);
        if (link == null || !link.getDocumentId().equals(id)) {
            throw new ResponseStatusException(404, "There is no such link");
        }
        links.deleteById(linkId);
        return links(username, id);
    }

    /// The content of the document a public link opens. 401 for no such link, a
    /// revoked or expired one, and one whose document is gone or in the trash.
    /// The log is folded into the content first, so the link shows every edit made in
    /// the live session, not the content as it was last uploaded.
    @Transactional(rollbackFor = IOException.class)
    public ContentDto contentByLink(String token) throws IOException {
        OfficeDocument document = documents.findById(byLink(token).getDocumentId());
        foldAndSave(document);
        return new ContentDto(document.getTitle(), loadData(document));
    }

    /// Saves through a public link; 403 for a link that only reads.
    @Transactional(rollbackFor = IOException.class)
    public DocumentDto saveByLink(String token, ContentDto content) throws IOException {
        DocumentLink link = byLink(token);
        return saveAs(link.getRole(), link.getDocumentId(), content, null);
    }

    private DocumentLink byLink(String token) throws IOException {
        DocumentLink link = token == null || token.isEmpty() ? null : links.findById(hash(token));
        OfficeDocument document = link == null || link.isExpired(Instant.now()) ? null
                : documents.findById(link.getDocumentId());
        if (document == null || document.isTrashed()) {
            throw new ResponseStatusException(401, "This link is not valid or has expired");
        }
        return link;
    }

    private static LinkDto describe(DocumentLink link, String token, String path) {
        long expires = Instant.EPOCH.equals(link.getExpiresAt()) ? 0 : link.getExpiresAt().toEpochMilli();
        return new LinkDto(link.getId(), token, path, link.getRole(), expires);
    }

    /// The stored form of a link's token: its SHA-256, in hex.
    static String hash(String token) {
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256").digest(token.getBytes(StandardCharsets.UTF_8));
            StringBuilder out = new StringBuilder(digest.length * 2);
            for (byte b : digest) {
                out.append(Character.forDigit((b >> 4) & 0xf, 16)).append(Character.forDigit(b & 0xf, 16));
            }
            return out.toString();
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 is missing", e);
        }
    }

    /// `group:<display name>` as the stored `group:<id>`, 404 for no such group;
    /// anything else as a folded e-mail address.
    private String shareTarget(String with) throws IOException {
        if (with != null && with.startsWith(Groups.PREFIX)) {
            String id = groups.idOf(with.substring(Groups.PREFIX.length()).trim());
            if (id == null) {
                throw new ResponseStatusException(404, "There is no group with that name");
            }
            return Groups.PREFIX + id;
        }
        return Accounts.email(with);
    }

    @Transactional(rollbackFor = IOException.class)
    public List<ShareDto> unshare(String username, String id, String with) throws IOException {
        owner(username, id);
        String key = DocumentShare.key(id, shareTarget(with));
        if (shares.existsById(key)) {
            shares.deleteById(key);
        }
        return shares(username, id);
    }

    /// The operations since the last compaction, or "" for a document that is gone.
    public String log(String id) throws IOException {
        OfficeDocument document = documents.findById(id);
        return document == null ? "" : document.getOps();
    }

    /// The snapshot the log continues from, or "" when it was never compacted.
    public String snapshot(String id) throws IOException {
        OfficeDocument document = documents.findById(id);
        return document == null ? "" : document.getSnapshot();
    }

    /// Appends the operation lines the log does not have yet, and answers them.
    ///
    /// A line's identity is its second tab-separated field, the operation id
    /// (`<clock>@<replica>`), compared as text. A line that is not an operation
    /// is dropped, and so is one the snapshot already holds: a replica's
    /// operations are numbered without gaps, so the snapshot's version vector
    /// says exactly which those are. That matters for a device that was offline
    /// across a compaction and sends its old operations again.
    ///
    /// The log is read whole to check for duplicates, which is linear in its
    /// length; compaction is what keeps that length bounded.
    @Transactional(rollbackFor = IOException.class)
    ///
    /// The new log is written with a compare-and-set
    /// ([OfficeDocumentRepository#replaceOps]): when a fold or another append changed
    /// the row since it was read, the lines are checked again against the row as it is
    /// now, so none is lost and none is appended to a log a fold already merged.
    public String appendOps(String id, String text) throws IOException {
        return appendOps(id, text, null);
    }

    /// [#appendOps(String, String)] for `caller`, who is named in a quota refusal's
    /// `canUpgrade`. Lines that would take the document's account over its quota are
    /// refused whole with [com.codenameone.office.server.quota.QuotaExceededException].
    @Transactional(rollbackFor = IOException.class)
    public String appendOps(String id, String text, String caller) throws IOException {
        for (int attempt = 0; attempt < WRITE_ATTEMPTS; attempt++) {
            OfficeDocument document = documents.findById(id);
            if (document == null || text == null) {
                return "";
            }
            String accepted = document.isEndToEnd() ? acceptSealed(document, text) : acceptPlain(document, text);
            if (accepted.isEmpty()) {
                return accepted;
            }
            // live editing may draw on the grace past a full quota, so a person over
            // it can still delete text and fix a typo in the session they are in
            plans.checkLive(document.getOwner(), accepted.length(), caller);
            String log = document.getOps();
            if (documents.replaceOps(id, log + accepted, Instant.now(), log, document.getSnapshotVersion(),
                    document.getContentVersion()) == 1) {
                charge(id);
                if (!document.isEndToEnd() && compactAfter > 0 && lines(log + accepted) > compactAfter) {
                    foldAndSave(id);
                }
                return accepted;
            }
        }
        throw new ResponseStatusException(409, "The document is being changed by others; send the operations again");
    }

    /// How often a compare-and-set write is tried before the caller is told to retry.
    private static final int WRITE_ATTEMPTS = 8;

    private static int lines(String log) {
        int n = 0;
        for (int at = log.indexOf('\n'); at >= 0; at = log.indexOf('\n', at + 1)) {
            n++;
        }
        return n;
    }

    /// The lines of `text` a plain document's log does not have yet.
    private static String acceptPlain(OfficeDocument document, String text) {
        String log = document.getOps();
        Map<String, Long> covered = OpCodec.decodeVersion(document.getSnapshotVersion());
        Set<String> seen = new HashSet<String>();
        int at = 0;
        while (at < log.length()) {
            int end = lineEnd(log, at);
            String opId = opId(log, at, end);
            if (opId != null) {
                seen.add(opId);
            }
            at = end + 1;
        }
        StringBuilder accepted = new StringBuilder();
        at = 0;
        while (at < text.length()) {
            int end = lineEnd(text, at);
            int stop = end > at && text.charAt(end - 1) == '\r' ? end - 1 : end;
            String opId = opId(text, at, stop);
            if (opId != null && isNew(text.substring(at, stop), covered) && seen.add(opId)) {
                accepted.append(text, at, stop).append('\n');
            }
            at = end + 1;
        }
        return accepted.toString();
    }

    /// Stores sealed lines of an end-to-end encrypted document as they are: the server
    /// reads only the id slot (`seq@replica`) to drop duplicates and acknowledge, and
    /// refuses a plain operation line, which would put plaintext in the store.
    private static String acceptSealed(OfficeDocument document, String text) {
        String log = document.getOps();
        Set<String> seen = new HashSet<String>();
        int at = 0;
        while (at < log.length()) {
            int end = lineEnd(log, at);
            String opId = opId(log, at, end);
            if (opId != null) {
                seen.add(opId);
            }
            at = end + 1;
        }
        StringBuilder accepted = new StringBuilder();
        at = 0;
        while (at < text.length()) {
            int end = lineEnd(text, at);
            int stop = end > at && text.charAt(end - 1) == '\r' ? end - 1 : end;
            String opId = opId(text, at, stop);
            if (opId != null && text.startsWith(SEALED, at) && seen.add(opId)) {
                accepted.append(text, at, stop).append('\n');
            }
            at = end + 1;
        }
        return accepted.toString();
    }

    /// Fails for an end-to-end encrypted document. Anything that reads a document's
    /// content on the server (assistants, search, export, conversion) calls this first.
    ///
    /// #### Parameters
    ///
    /// - `username`: the caller
    /// - `id`: the document
    ///
    /// #### Returns
    ///
    /// the document, which the server may process
    ///
    /// #### Throws
    ///
    /// - `ResponseStatusException`: 409 when the document is end-to-end encrypted
    public OfficeDocument requireProcessable(String username, String id) throws IOException {
        role(username, id);
        OfficeDocument document = documents.findById(id);
        if (document == null) {
            throw new ResponseStatusException(404, "No such document");
        }
        if (document.isEndToEnd()) {
            throw new ResponseStatusException(409, "This document is end-to-end encrypted; "
                    + "the server cannot read it, so this feature is not available for it");
        }
        // an export or a submission is of the document as it is now, live edits included
        foldAndSave(document);
        if (document.getData().startsWith(STORED)) {
            // a detached copy carrying the content; the row itself keeps its stub
            OfficeDocument copy = new OfficeDocument();
            copy.setId(document.getId());
            copy.setOwner(document.getOwner());
            copy.setTitle(document.getTitle());
            copy.setUpdatedAt(document.getUpdatedAt());
            copy.setData(loadData(document));
            copy.setOps(document.getOps());
            copy.setSnapshot(document.getSnapshot());
            copy.setSnapshotVersion(document.getSnapshotVersion());
            return copy;
        }
        return document;
    }

    private static boolean isNew(String line, Map<String, Long> covered) {
        Op op;
        try {
            op = OpCodec.decode(line);
        } catch (IllegalArgumentException notAnOperation) {
            return false;
        }
        Long upTo = covered.get(op.getId().getReplica());
        return upTo == null || op.getSeq() > upTo.longValue();
    }

    /// How often [#foldIdle] runs, in milliseconds: every five minutes.
    static final long FOLD_INTERVAL = 300000L;

    /// Folds the log of the document `id` into its stored content; nothing for an
    /// end-to-end encrypted document or one that is gone. The relay calls it when the
    /// last person leaves a live session.
    ///
    /// #### Parameters
    ///
    /// - `id`: the document
    @Transactional(rollbackFor = IOException.class)
    public void fold(String id) throws IOException {
        OfficeDocument document = id == null ? null : documents.findById(id);
        if (document != null) {
            foldAndSave(document);
        }
    }

    /// Folds every document whose log holds operations the stored content lacks, so a
    /// reader nobody asks the server for (a copy fetched by a sync client, a backup of the
    /// store) is never more than [#FOLD_INTERVAL] behind the live session.
    ///
    /// #### Returns
    ///
    /// how many documents were rewritten
    @Scheduled(fixedDelay = FOLD_INTERVAL, initialDelay = FOLD_INTERVAL)
    @Transactional(rollbackFor = IOException.class)
    public int foldIdle() throws IOException {
        int folded = 0;
        for (OfficeDocument document : documents.findAll()) {
            if (!document.isEndToEnd() && !document.isTrashed() && document.getOps().length() > 0
                    && foldIdle(document)) {
                folded++;
            }
        }
        return folded;
    }

    /// One document of [#foldIdle]. A row whose log or snapshot cannot be read is left
    /// as it is and reported: it must not stop every other document from being folded,
    /// on every run from then on.
    private boolean foldIdle(OfficeDocument document) throws IOException {
        try {
            return foldAndSave(document);
        } catch (IllegalArgumentException unreadable) {
            System.err.println("office: document " + document.getId() + " was not folded: " //NOPMD SystemPrintln - an operator must see a document that cannot be folded
                    + unreadable.getMessage());
            return false;
        }
    }

    private boolean foldAndSave(String id) throws IOException {
        OfficeDocument document = documents.findById(id);
        return document != null && foldAndSave(document);
    }

    /// Runs between a fold's read of the row and its write; a test makes an operation
    /// land there. Null in service.
    private Runnable foldRace;

    /// Sets [#foldRace]; for tests.
    void setFoldRace(Runnable race) {
        foldRace = race;
    }

    /// Runs right after a fold's row write, before it removes the content it replaced;
    /// a test makes an upload land there. Null in service.
    private Runnable foldWrittenRace;

    /// Sets [#foldWrittenRace]; for tests.
    void setFoldWrittenRace(Runnable race) {
        foldWrittenRace = race;
    }

    /// Folds the row of `document` and writes the result with a compare-and-set
    /// ([OfficeDocumentRepository#replaceFolded]) and copies it into `document`.
    ///
    /// A lock in this process could not make this safe: the write commits with the
    /// caller's transaction, after any lock is released, and another server may share
    /// the database. So the fold works on a copy of the row and writes only while the
    /// row still holds the log, snapshot version and content it read. The log it
    /// writes back is what it could not apply, so it trims exactly the operations it
    /// merged; an operation committed after the read fails the write, and the fold
    /// starts again from the row as it is now, so that operation is neither dropped
    /// nor merged twice. Content kept in [OfficeStorage] goes under a fresh key
    /// ([#blobKey(String, String)]) before the row is written, so the row never names a
    /// file another writer can overwrite; a lost write removes that file again and a
    /// won one removes the file it replaced. The row's content version is compared as
    /// well as its stub. A
    /// fold that keeps losing gives up: the row is consistent as it
    /// is, and the next fold catches up.
    private boolean foldAndSave(OfficeDocument document) throws IOException {
        if (document == null || document.isEndToEnd()) {
            return false;
        }
        String id = document.getId();
        for (int attempt = 0; attempt < WRITE_ATTEMPTS; attempt++) {
            // a fresh read: the session was cleared by any earlier write here
            OfficeDocument read = documents.findById(id);
            if (read == null) {
                return false;
            }
            // The compare-and-set compares what was read, so it is taken from a copy:
            // the row object may be the one the persistence session hands a write that
            // lands meanwhile, and that write would change it under this fold.
            OfficeDocument seen = copyOf(read);
            OfficeDocument next = copyOf(read);
            String content = loadData(read);
            String folded = fold(next, content);
            if (folded != null && folded.equals(content)) {
                // nothing to write: a fresh key for the same bytes would only churn the store
                folded = null;
            }
            boolean opsChanged = !next.getOps().equals(seen.getOps());
            if (!opsChanged && folded == null) {
                return false;
            }
            Runnable race = foldRace;
            if (race != null) {
                race.run();
            }
            String data = folded == null ? seen.getData() : stubFor(folded, read.getOwner());
            if (folded != null) {
                putData(data, id, folded);
            }
            long contentVersion = seen.getContentVersion() + (folded == null ? 0 : 1);
            if (documents.replaceFolded(id, next.getOps(), next.getSnapshot(), next.getSnapshotVersion(), data,
                    contentVersion, seen.getOps(), seen.getSnapshotVersion(), seen.getData(),
                    seen.getContentVersion()) == 1) {
                Runnable written = foldWrittenRace;
                if (written != null) {
                    written.run();
                }
                if (folded != null) {
                    swapped(seen.getData(), data, id);
                }
                // counted, never refused: a fold is housekeeping, and it runs when a
                // reader opens the document
                charge(id);
                document.setData(data);
                document.setContentVersion(contentVersion);
                document.setOps(next.getOps());
                document.setSnapshot(next.getSnapshot());
                document.setSnapshotVersion(next.getSnapshotVersion());
                return true;
            }
            if (folded != null) {
                dropData(data, id);
            }
        }
        return false;
    }

    private static OfficeDocument copyOf(OfficeDocument row) {
        OfficeDocument copy = new OfficeDocument();
        copy.setId(row.getId());
        copy.setEndToEnd(row.isEndToEnd());
        copy.setData(row.getData());
        copy.setContentVersion(row.getContentVersion());
        copy.setOps(row.getOps());
        copy.setSnapshot(row.getSnapshot());
        copy.setSnapshotVersion(row.getSnapshotVersion());
        return copy;
    }

    /// Folds the log into the snapshot ([#compact]) and writes the snapshot into the
    /// stored Office file ([CollabFold]), so the content is the document as the live
    /// session left it. `document` is a copy of the row whose log and snapshot this
    /// changes; the content is answered, not stored.
    ///
    /// The server does this only for a document it may read. An end-to-end encrypted
    /// document's log is ciphertext the server cannot apply, so there the owner's app
    /// writes a sealed snapshot of the session back as the document's content
    /// (`SnapshotWriteBack` in the app); such a document can have no public link, and
    /// its members always open it through the live session.
    ///
    /// #### Returns
    ///
    /// the new content, or null when it stays as it is
    private static String fold(OfficeDocument document, String content) throws IOException {
        if (document.isEndToEnd()) {
            return null;
        }
        if (document.getOps().length() > 0) {
            compact(document);
        }
        if (document.getSnapshot().length() > 0) {
            String folded = CollabFold.withSnapshot(content, document.getSnapshot());
            if (folded != null && folded.length() <= MAX_DATA) {
                return folded;
            }
        }
        return null;
    }

    /// Folds the log into the snapshot. The server is just another replica that
    /// never edits: it applies every operation and writes the result, deleted
    /// elements included, so an operation from a device that was offline still
    /// finds what it refers to. Nothing is lost when an operation cannot apply
    /// yet (one it follows never arrived): the log is then left as it is.
    public static void compact(OfficeDocument document) {
        if (document.isEndToEnd()) {
            // ciphertext: there is nothing the server could apply
            return;
        }
        CollabDocument doc = document.getSnapshot().length() == 0 ? new CollabDocument(SERVER_REPLICA)
                : CollabDocument.fromSnapshot(SERVER_REPLICA, document.getSnapshot());
        doc.receiveAll(OpCodec.decodeAll(document.getOps()));
        if (doc.getPendingCount() > 0) {
            return;
        }
        document.setSnapshot(doc.snapshot());
        document.setSnapshotVersion(OpCodec.encodeVersion(doc.getVersion()));
        document.setOps("");
    }

    /// The replica name the server merges under. It never issues an operation.
    static final String SERVER_REPLICA = "server";

    private static int lineEnd(String text, int from) {
        int end = text.indexOf('\n', from);
        return end < 0 ? text.length() : end;
    }

    /// The text between the first and second tab of the line, or null.
    public static String opId(String text, int from, int to) {
        int first = text.indexOf('\t', from);
        if (first < 0 || first >= to) {
            return null;
        }
        int second = text.indexOf('\t', first + 1);
        if (second < 0 || second >= to || second == first + 1) {
            return null;
        }
        return text.substring(first + 1, second);
    }

    private void owner(String username, String id) throws IOException {
        if (!OWNER.equals(role(username, id))) {
            throw new ResponseStatusException(403, "Only the owner can do that");
        }
    }

    private static DocumentDto describe(OfficeDocument document, String role) {
        return new DocumentDto(document.getId(), document.getTitle(), document.getOwner(), role,
                document.getUpdatedAt().toEpochMilli(), dataLength(document.getData()) / 4L * 3L,
                document.isEndToEnd());
    }

    /// The bytes the document's row makes the server keep: its content (a stub's
    /// declared length when the content lives in object storage), its log and its
    /// snapshot. Its session blobs are [#blobUsage].
    ///
    /// #### Parameters
    ///
    /// - `document`: the row
    ///
    /// #### Returns
    ///
    /// the size in bytes
    public static long storedSize(OfficeDocument document) {
        return dataLength(document.getData()) + document.getOps().length() + document.getSnapshot().length();
    }

    /// The bytes the document's live-session blobs take, from their usage counter.
    /// Opens no store, and creates no directory, on a server that never stored one.
    /// For a document in an account's own bucket, the ledger's total instead.
    long blobUsage(OfficeDocument d) throws IOException {
        String key = "session-blobs/" + d.getId() + "/.usage";
        if (ownStore(d.getData()) || !plans.storeTail(plans.resolve(d.getOwner())).isEmpty()) {
            // in a bucket of the account's own, or being moved into or out of one: the
            // ledger's total, which every blob put records and a move leaves as it is,
            // so the recount opens no customer bucket and cannot fail on one
            return plans.blobBytes(d.getId());
        }
        OfficeStorage s = storage != null ? storage : sessionStorage;
        if (s == null) {
            if (!new File(storageDir).exists()) {
                return 0;
            }
            s = blobStore();
        }
        return s.exists(key) ? parseUsage(s.get(key)) : 0;
    }

    /// Brings the document's storage charge to what its row and blobs hold now; see
    /// [StoragePlans#charge(String, String, long, boolean)]. Called after every
    /// successful write, never before, so a write that lost its compare-and-set and
    /// retried charges once. Reads the database only: the blobs' total is on the
    /// ledger row, so a relay frame costs no object-store round trip.
    private void charge(String id) throws IOException {
        OfficeDocument d = documents.findById(id);
        if (d == null) {
            plans.uncharge(id);
        } else {
            plans.charge(id, d.getOwner(), storedSize(d), d.isTrashed());
        }
    }

    /// Counts every document unless that was done: what an administrator's storage
    /// page asks before it shows the counters. Writes never call it; see
    /// [#countOnStartup].
    @Transactional(rollbackFor = IOException.class)
    public void ensureCounted() throws IOException {
        if (!plans.isCounted()) {
            recountStorage();
        }
    }

    /// Decides at start-up whether the documents need their first count: a database
    /// with no documents is counted by being empty, and one with documents and no
    /// count -- an install upgraded from before storage accounting -- is counted by
    /// [#startupCount] in the background, a few seconds later. One query, never a scan.
    @PostConstruct
    public void noteUncounted() throws IOException {
        if (plans.isCounted()) {
            return;
        }
        if (documents.count() == 0) {
            plans.markCounted();
        } else {
            countPending.set(true);
        }
    }

    /// The background half of [#noteUncounted]: runs [#countOnStartup] once, when
    /// start-up found documents that were never counted. The hourly recount would
    /// get there too; this gets there within seconds.
    @Scheduled(fixedDelay = 3600000, initialDelay = 5000)
    @Transactional(rollbackFor = IOException.class)
    public void startupCount() throws IOException {
        if (countPending.getAndSet(false) && !plans.isCounted()) {
            recountStorage();
        }
    }

    /// The first count of an install upgraded from before storage accounting: every
    /// document, once. It is never part of a write -- a write on an upgraded install
    /// would otherwise scan every document inside the first person's request -- and
    /// until it has run quota checks fail open ([StoragePlans#check]).
    @Transactional(rollbackFor = IOException.class)
    public void countOnStartup() throws IOException {
        if (!plans.isCounted()) {
            recountStorage();
        }
    }

    /// Rebuilds every storage charge and counter from the documents: the
    /// administrator's recount, the first count of an upgraded install, and an hourly
    /// pass that moves documents to a new payer once a plan lapsed or a membership
    /// changed (a write moves its own document at once).
    ///
    /// #### Returns
    ///
    /// the bytes charged to each payer, by payer key
    @Scheduled(fixedDelay = 3600000, initialDelay = 600000)
    @Transactional(rollbackFor = IOException.class)
    public Map<String, Long> recountStorage() throws IOException {
        Map<String, String> owners = new HashMap<String, String>();
        Map<String, Long> sizes = new HashMap<String, Long>();
        Map<String, Long> blobs = new HashMap<String, Long>();
        for (OfficeDocument d : documents.findAll()) {
            // the recount is the one pass besides putBlob that reads the blobs' counters
            long b = blobUsage(d);
            owners.put(d.getId(), d.getOwner());
            sizes.put(d.getId(), d.isTrashed() ? 0L : storedSize(d) + b);
            blobs.put(d.getId(), b);
        }
        return plans.rebuild(owners, sizes, blobs);
    }

    private static long dataLength(String data) {
        if (data.startsWith(STORED)) {
            try {
                int end = data.length();
                for (int i = STORED.length(); i < data.length(); i++) {
                    char c = data.charAt(i);
                    if (c == '\t' || c == ':') {
                        end = i;
                        break;
                    }
                }
                return Long.parseLong(data.substring(STORED.length(), end));
            } catch (NumberFormatException bad) {
                return 0;
            }
        }
        return data.length();
    }

    /// The title the server itself may use: [#ENCRYPTED_TITLE] for an end-to-end
    /// encrypted document, whose stored title is ciphertext.
    public static String serverTitle(OfficeDocument document) {
        return document.isEndToEnd() ? ENCRYPTED_TITLE : document.getTitle();
    }

    /// An end-to-end document's title: a sealed envelope line as the client sent it,
    /// else `otherwise`. Anything else -- a title an older client sent in the clear
    /// -- is never stored, so the database holds no plaintext title for it.
    private static String sealedTitle(String title, String otherwise) {
        if (title != null && title.startsWith("E1\t") && title.length() <= MAX_SEALED_TITLE
                && title.indexOf('\n') < 0) {
            return title;
        }
        return otherwise;
    }

    private static String title(String title, String otherwise) {
        String trimmed = title == null ? "" : title.trim();
        if (trimmed.length() == 0) {
            return otherwise;
        }
        return trimmed.length() > MAX_TITLE ? trimmed.substring(0, MAX_TITLE) : trimmed;
    }

    private static String data(String data) {
        if (data == null) {
            return "";
        }
        if (data.length() > MAX_DATA) {
            throw new ResponseStatusException(413, "That document is too large");
        }
        for (int iter = 0; iter < data.length(); iter++) {
            char c = data.charAt(iter);
            boolean base64 = c >= 'A' && c <= 'Z' || c >= 'a' && c <= 'z' || c >= '0' && c <= '9'
                    || c == '+' || c == '/' || c == '=';
            if (!base64) {
                throw new ResponseStatusException(400, "The content is not Base64");
            }
        }
        return data;
    }

    private static ResponseStatusException notFound() {
        return new ResponseStatusException(404, "No such document");
    }
}
