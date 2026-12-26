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
package com.codenameone.office.server.quota;

import com.codename1.appkit.server.Caller;
import com.codename1.backend.DataIntegrityViolationException;
import com.codename1.backend.ResponseStatusException;
import com.codename1.backend.Transactions;
import com.codename1.backend.annotations.Component;
import com.codename1.backend.annotations.Isolation;
import com.codename1.backend.annotations.Propagation;
import com.codename1.backend.annotations.Value;
import com.codenameone.office.server.account.Accounts;
import com.codenameone.office.server.policy.Policies;
import com.codenameone.office.server.scim.Groups;
import com.codenameone.office.server.settings.ServerSettings;
import com.codenameone.office.server.storage.OfficeStorage;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;

/// Who pays for a document, how much they may keep, and what they keep.
///
/// #### Who pays
///
/// A document is paid for by an account chosen from its **owner**, never from the
/// person writing to it: when a colleague edits a document shared with them, the
/// document's account pays, not the editor's. [#resolve] looks, in order, for
///
/// 1. the owner's own account;
/// 2. a group account: for each group the owner is an active member of, the nearest
///    group up its `parentId` chain (the group itself first) that holds an account,
///    stopping at an archived group as [Groups#reachedBy] does. Of several groups
///    that each lead to one, the account with the **largest quota** pays (unlimited
///    above any number), then the one nearer the owner's own group, then the lower
///    group id. Largest *quota*, not largest *remaining* quota: remaining quota moves
///    with every write, and a payer that changed with it would scatter one owner's
///    documents over several accounts and flip as colleagues saved;
/// 3. the organization's account;
/// 4. the owner's free tier, `office.quota.free` bytes ([#freeQuota]).
///
/// A plan whose paid-until date has passed covers nobody, so resolution falls through
/// to the next level as if it were not there.
///
/// #### What is counted
///
/// Everything a document makes the server keep ([com.codenameone.office.server.documents.Documents#storedSize]):
/// its content (the stub's length when it lives in object storage, the row's text when
/// it does not), its operation log and snapshot, and its live session's blobs. A
/// document in the trash counts nothing, so moving one there always frees its space;
/// restoring it charges it again, and is refused like any other growth.
///
/// #### Existing installs
///
/// The tables are new and created at start-up; nothing existing is altered. An
/// install upgraded with no account rows has everyone on the free tier. Its
/// documents are counted once, in the background, soon after the first start
/// ([com.codenameone.office.server.documents.Documents#countOnStartup]), never
/// inside somebody's write; until that count finishes nothing is refused for quota
/// ([#check]). Once it has, an owner already past the free quota is counted as such:
/// they can still open, read, trash, delete, save smaller and edit live within the
/// grace ([#checkLive]), but nothing else that grows what they keep, until an
/// administrator grants a plan or raises `office.quota.free`.
///
/// #### The live-editing grace
///
/// A relay operation is refused only once it would take the payer past its quota
/// by more than `office.quota.grace` bytes (1 MB when unset): an overdraft, per
/// payer, that only live editing may draw on. Saves, uploads, restores and blobs are
/// held to the quota itself. An overdraft rather than a rule about *which*
/// operations may pass, because the server cannot tell a deletion from an insertion
/// in an end-to-end encrypted document's sealed lines, and in any document a
/// deletion still adds a line to the log; and a fixed overdraft rather than a
/// fraction of the quota, so that it is as small for an organization's terabyte as
/// for the free tier. 1 MB is thousands of keystrokes: enough to delete text and fix
/// a typo in the session the person is in, never enough to keep working in a full
/// account. An owner whose quota was lowered far below what they keep has no
/// overdraft left, and frees space by trashing or saving smaller.
@Component
public class StoragePlans {
    /// The server setting an administrator overrides the free quota with.
    public static final String FREE_QUOTA = "office.quota.free";
    /// The free quota when nothing sets it: 100 MB.
    public static final long DEFAULT_FREE_QUOTA = 104857600L;
    /// The live-editing grace when `office.quota.grace` is unset: 1 MB.
    public static final long DEFAULT_GRACE = 1048576L;
    /// Marks the usage tables as counted from the documents at least once.
    static final String COUNTED = "office.quota.counted";
    /// The stub tail that names an account's own store; no directory starts with it.
    public static final String ACCOUNT_TAIL = "acct:";
    /// What the audit log calls a plan granted, changed or revoked.
    public static final String PLAN_CHANGED = "storage-plan";
    private static final String FREE_PLAN = "free";
    private static final int WRITE_ATTEMPTS = 8;

    private final StorageAccountRepository accounts;
    private final StorageUsageRepository usage;
    private final StorageChargeRepository charges;
    private final BillingStampRepository stamps;
    private final Groups groups;
    private final Accounts users;
    private final ServerSettings settings;
    private final Policies policies;
    private final long configuredFree;
    private final long grace;
    private final AtomicBoolean counted = new AtomicBoolean();
    private final AtomicReference<StorageBackendOpener> opener = new AtomicReference<StorageBackendOpener>();
    private final Map<String, OfficeStorage> stores = new ConcurrentHashMap<String, OfficeStorage>();
    private final AtomicReference<Runnable> insertRace = new AtomicReference<Runnable>();

    /// The service; `office.quota.free` is the free quota in bytes until an
    /// administrator stores another ([#setFreeQuota]), and `office.quota.grace` the
    /// bytes live editing may go past a full quota ([#checkLive]).
    public StoragePlans(StorageAccountRepository accounts, StorageUsageRepository usage,
            StorageChargeRepository charges, BillingStampRepository stamps, Groups groups, Accounts users, ServerSettings settings, Policies policies,
            @Value("${office.quota.free:104857600}") String free,
            @Value("${office.quota.grace:1048576}") String grace) {
        this.accounts = accounts;
        this.usage = usage;
        this.charges = charges;
        this.stamps = stamps;
        this.groups = groups;
        this.users = users;
        this.settings = settings;
        this.policies = policies;
        this.configuredFree = parseQuota(free, DEFAULT_FREE_QUOTA);
        this.grace = Math.max(0L, parseQuota(grace, DEFAULT_GRACE));
    }

    private static long parseQuota(String text, long otherwise) {
        if (text == null || text.trim().isEmpty()) {
            return otherwise;
        }
        try {
            return Math.max(-1L, Long.parseLong(text.trim()));
        } catch (NumberFormatException bad) {
            return otherwise;
        }
    }

    /// The free tier's quota in bytes; -1 is unlimited.
    ///
    /// The value an administrator stored wins over `office.quota.free` in the
    /// configuration, which is only the default: the opposite of most settings
    /// ([ServerSettings#get]), because this one is meant to be changed at run time,
    /// and a configured value would otherwise silently undo the change.
    public long freeQuota() {
        return parseQuota(settings.stored(FREE_QUOTA), configuredFree);
    }

    /// Stores a new free quota; -1 is unlimited.
    public void setFreeQuota(String actor, long bytes) throws IOException {
        if (bytes < -1) {
            throw new ResponseStatusException(400, "A quota is a number of bytes, or -1 for unlimited");
        }
        settings.set(actor, FREE_QUOTA, Long.toString(bytes), false);
    }

    /// Who pays for the documents `owner` owns; see the class comment.
    public Payer resolve(String owner) throws IOException {
        return resolve(owner, null);
    }

    /// [#resolve(String)] as if the account whose key is `without` did not exist: who
    /// pays once it is removed. A group without it hands its members on to its parent
    /// group's account, as a group with no account does.
    public Payer resolve(String owner, String without) throws IOException {
        long now = System.currentTimeMillis();
        String who = owner == null ? "" : owner;
        StorageAccount own = absent(accounts.findById(StorageAccount.key(StorageAccount.USER, who)), without);
        if (own != null && own.isActive(now)) {
            return payer(own, who);
        }
        StorageAccount best = null;
        int bestDepth = 0;
        for (String g : groups.groupsOf(who)) {
            List<String> chain = groups.lineage(g);
            for (int depth = 0; depth < chain.size(); depth++) {
                String at = chain.get(depth);
                if (!groups.groupActive(at)) {
                    break;
                }
                StorageAccount a = absent(accounts.findById(StorageAccount.key(StorageAccount.GROUP, at)), without);
                if (a != null && a.isActive(now)) {
                    if (best == null || better(a, depth, best, bestDepth)) {
                        best = a;
                        bestDepth = depth;
                    }
                    break;
                }
            }
        }
        if (best != null) {
            return payer(best, groupName(best.getOwnerId()));
        }
        StorageAccount org = absent(accounts.findById(StorageAccount.key(StorageAccount.ORG, "")), without);
        if (org != null && org.isActive(now)) {
            return payer(org, settings.get(ServerSettings.NAME, "Organization"));
        }
        return new Payer(Payer.FREE + who, StorageAccount.USER, who, who, FREE_PLAN, freeQuota(), 0L, "");
    }

    /// `a`, or null when it is the account keyed `without`.
    private static StorageAccount absent(StorageAccount a, String without) {
        return a != null && a.getId().equals(without) ? null : a;
    }

    /// Refuses, with the guided [QuotaExceededException], removing the account keyed
    /// `key` when the documents it pays for would not fit where their owners fall back
    /// ([#resolve(String, String)]): each other payer must hold what it holds now plus
    /// the charges it takes over within its quota. The body names the first payer that
    /// would not.
    ///
    /// #### Parameters
    ///
    /// - `key`: the account being removed
    /// - `owners`: every document's owner, by document id
    /// - `caller`: who removes it, for the body's `canUpgrade`
    public void checkFallback(String key, Map<String, String> owners, String caller) throws IOException {
        Map<String, Payer> byOwner = new HashMap<String, Payer>();
        Map<String, Payer> payers = new LinkedHashMap<String, Payer>();
        Map<String, Long> taken = new HashMap<String, Long>();
        for (StorageCharge c : charges.findAll()) {
            String owner = owners.get(c.getId());
            if (owner == null || !key.equals(c.getPayer())) {
                continue;
            }
            Payer p = byOwner.get(owner);
            if (p == null) {
                p = resolve(owner, key);
                byOwner.put(owner, p);
            }
            if (p.getQuotaBytes() < 0) {
                continue;
            }
            payers.put(p.getKey(), p);
            Long had = taken.get(p.getKey());
            taken.put(p.getKey(), (had == null ? 0L : had) + c.getBytes());
        }
        for (Payer p : payers.values()) {
            long used = used(p.getKey());
            long more = taken.get(p.getKey());
            if (used + more > p.getQuotaBytes()) {
                throw new QuotaExceededException(p, used, more, canUpgrade(p, caller));
            }
        }
    }

    private static boolean better(StorageAccount a, int depth, StorageAccount b, int bDepth) {
        long qa = a.getQuotaBytes() < 0 ? Long.MAX_VALUE : a.getQuotaBytes();
        long qb = b.getQuotaBytes() < 0 ? Long.MAX_VALUE : b.getQuotaBytes();
        if (qa != qb) {
            return qa > qb;
        }
        if (depth != bDepth) {
            return depth < bDepth;
        }
        return a.getId().compareTo(b.getId()) < 0;
    }

    private String groupName(String id) throws IOException {
        String n = groups.nameOf(id);
        return n == null ? id : n;
    }

    private static Payer payer(StorageAccount a, String name) {
        return new Payer(a.getId(), a.getOwnerKind(), a.getOwnerId(), name, a.getPlan(), a.getQuotaBytes(),
                a.getPaidUntil(), a.getBackend());
    }

    /// The bytes charged to the payer whose key is `key`.
    public long used(String key) {
        StorageUsage u = usage.findById(key);
        return u == null ? 0L : u.getBytes();
    }

    /// Refuses, with [QuotaExceededException], a write that adds `delta` bytes to what
    /// `owner`'s documents keep when that would take their payer over its quota. A
    /// write that adds nothing or frees space always passes: an owner over quota can
    /// still trash, delete and save smaller.
    ///
    /// #### Parameters
    ///
    /// - `owner`: the document's owner, whose account pays
    /// - `delta`: the bytes the write adds
    /// - `caller`: who is writing, for the body's `canUpgrade`; null when unknown
    ///
    /// Fails open until the documents have been counted once ([#isCounted]): on an
    /// upgraded install the counters start empty and fill in the background, and
    /// refusing on a count that is not known yet would block every legacy user, or
    /// let through whoever happened to be counted last.
    public void check(String owner, long delta, String caller) throws IOException {
        check(owner, delta, caller, 0L);
    }

    /// [#check] for a live operation of the relay, which may take the payer past its
    /// quota by the grace, `office.quota.grace` (see the class comment). Past that it
    /// is refused like any other growth.
    public void checkLive(String owner, long delta, String caller) throws IOException {
        check(owner, delta, caller, grace);
    }

    private void check(String owner, long delta, String caller, long overdraft) throws IOException {
        if (delta <= 0 || !isCounted()) {
            return;
        }
        Payer p = resolve(owner);
        if (p.getQuotaBytes() < 0) {
            return;
        }
        long used = used(p.getKey());
        if (used + delta > p.getQuotaBytes() + overdraft) {
            throw new QuotaExceededException(p, used, delta, canUpgrade(p, caller));
        }
    }

    /// Whether `caller` may raise the payer's quota: a server administrator always;
    /// the user themselves for a user's account or free tier; a lead of the group for
    /// a group's account.
    public boolean canUpgrade(Payer p, String caller) throws IOException {
        if (Caller.hasRole(Accounts.ADMIN)) {
            return true;
        }
        if (caller == null || caller.isEmpty()) {
            return false;
        }
        if (StorageAccount.USER.equals(p.getKind())) {
            return caller.equals(p.getOwnerId());
        }
        return StorageAccount.GROUP.equals(p.getKind()) && groups.isLead(p.getOwnerId(), caller);
    }

    /// The bytes of document `id`'s live-session blobs, as its ledger row records
    /// them: a database read, never the object store's.
    public long blobBytes(String id) {
        StorageCharge c = charges.findById(id);
        return c == null ? 0L : c.getBlobBytes();
    }

    /// Brings document `id`'s charge to what its row keeps, `rowBytes`, plus the
    /// blobs its ledger row already records (0 when `trashed`), paid by `owner`'s
    /// payer. What every write that changes only the row calls, a relay frame among
    /// them: it reads the database and nothing else.
    public void charge(String id, String owner, long rowBytes, boolean trashed) throws IOException {
        move(id, owner, rowBytes, trashed, -1L);
    }

    /// [#charge(String, String, long, boolean)] that also records the document's
    /// blobs as `blobBytes`: storing a blob, the one write that knows their total.
    public void chargeBlobs(String id, String owner, long rowBytes, boolean trashed, long blobBytes)
            throws IOException {
        move(id, owner, rowBytes, trashed, Math.max(0L, blobBytes));
    }

    /// Removes document `id`'s charge, and its ledger row: the document is gone.
    public void uncharge(String id) {
        for (int attempt = 0; attempt < WRITE_ATTEMPTS; attempt++) {
            StorageCharge c = charges.findById(id);
            if (c == null) {
                return;
            }
            String was = c.getPayer();
            long wasBytes = c.getBytes();
            if (charges.replaceCharge(id, was, 0L, 0L, was, wasBytes, c.getBlobBytes()) == 1) {
                charges.deleteById(id);
                add(was, -wasBytes);
                return;
            }
        }
        throw new ResponseStatusException(409, "The document's storage is being counted by others; try again");
    }

    /// Moves the ledger row and the counters; see [#charge(String, String, long, boolean)].
    /// A negative `blobs` keeps the blob bytes the row records.
    ///
    /// Idempotent, which is what makes accounting safe across the compare-and-set
    /// retries of the writes: it compares against the charge recorded, not against a
    /// difference the caller worked out, and moves the charge itself with a
    /// compare-and-set over all three of its columns, so two charges of one document
    /// racing -- a relay frame and a blob, say -- cannot both apply the same difference
    /// or undo each other's part.
    private void move(String id, String owner, long rowBytes, boolean trashed, long blobs) throws IOException {
        String payer = resolve(owner).getKey();
        for (int attempt = 0; attempt < WRITE_ATTEMPTS; attempt++) {
            StorageCharge c = charges.findById(id);
            if (c == null) {
                long b = Math.max(0L, blobs);
                long total = trashed ? 0L : rowBytes + b;
                final StorageCharge fresh = new StorageCharge();
                fresh.setId(id);
                fresh.setPayer(payer);
                fresh.setBytes(total);
                fresh.setBlobBytes(b);
                if (insertIfAbsent(() -> charges.insert(fresh))) {
                    add(payer, total);
                    return;
                }
                continue;
            }
            String was = c.getPayer();
            long wasBytes = c.getBytes();
            long wasBlobs = c.getBlobBytes();
            long b = blobs < 0 ? wasBlobs : blobs;
            long total = trashed ? 0L : rowBytes + b;
            if (payer.equals(was) && total == wasBytes && b == wasBlobs) {
                return;
            }
            if (charges.replaceCharge(id, payer, total, b, was, wasBytes, wasBlobs) == 1) {
                if (payer.equals(was)) {
                    add(payer, total - wasBytes);
                } else {
                    add(was, -wasBytes);
                    add(payer, total);
                }
                return;
            }
        }
        throw new ResponseStatusException(409, "The document's storage is being counted by others; try again");
    }

    private void add(String key, long delta) {
        if (delta == 0) {
            return;
        }
        for (int attempt = 0; attempt < WRITE_ATTEMPTS; attempt++) {
            StorageUsage u = usage.findById(key);
            if (u == null) {
                Runnable race = insertRace.get();
                if (race != null) {
                    race.run();
                }
                final StorageUsage fresh = new StorageUsage();
                fresh.setId(key);
                fresh.setBytes(delta);
                if (insertIfAbsent(() -> usage.insert(fresh))) {
                    return;
                }
                // another first write made the row: add to it with the compare-and-set
                continue;
            }
            if (usage.replaceBytes(key, u.getBytes() + delta, u.getBytes()) == 1) {
                return;
            }
        }
        throw new ResponseStatusException(409, "Storage usage is being counted by others; try again");
    }

    /// Inserts a row that two first writes may both try to create, and answers false,
    /// having changed nothing, when the other one made it first.
    ///
    /// The insert runs in a savepoint and is flushed inside it: the session batches
    /// writes until the commit, where a duplicate key would fail the whole
    /// transaction -- a 500 -- and on PostgreSQL a failed statement aborts the
    /// transaction around it. Rolling back to the savepoint undoes the one insert, and
    /// the caller reads the row the other write made and adds to it.
    private static boolean insertIfAbsent(Runnable insert) {
        try {
            Transactions.execute(Propagation.NESTED, false, -1, Isolation.DEFAULT, () -> {
                insert.run();
                Transactions.currentSession().flush();
                return null;
            });
            return true;
        } catch (RuntimeException failed) {
            if (isDuplicate(failed)) {
                return false;
            }
            throw failed;
        } catch (Exception failed) { //NOPMD AvoidCatchingGenericException - Transactions.execute declares Exception; only a duplicate key is swallowed
            if (isDuplicate(failed)) {
                return false;
            }
            throw new IllegalStateException(failed);
        }
    }

    /// Whether `failed` is, or was caused by, a duplicate key.
    private static boolean isDuplicate(Throwable failed) {
        for (Throwable t = failed; t != null; t = t.getCause()) {
            if (t instanceof DataIntegrityViolationException) {
                return true;
            }
        }
        return false;
    }

    /// Whether usage has been counted from the documents since the tables were made.
    public boolean isCounted() {
        if (counted.get()) {
            return true;
        }
        if (!settings.stored(COUNTED).isEmpty()) {
            counted.set(true);
            return true;
        }
        return false;
    }

    /// Records that the counters are right without counting: a database with no
    /// documents, whose counters are right because they are empty.
    public void markCounted() throws IOException {
        if (!isCounted()) {
            settings.generated(COUNTED, "1");
        }
        counted.set(true);
    }

    /// Marks the counters as not yet counted from the documents, as on an install
    /// upgraded from before storage accounting; the next recount counts them.
    public void markUncounted() throws IOException {
        settings.generated(COUNTED, "");
        counted.set(false);
    }

    /// Runs `race` just before the first usage row of a payer is inserted; null
    /// for none. Tests use it to land a competing first write there.
    public void setInsertRace(Runnable race) {
        insertRace.set(race);
    }

    /// Replaces every charge and counter with the ones `sizes` imply: the recount.
    ///
    /// #### Parameters
    ///
    /// - `owners`: each document's owner, by document id
    /// - `sizes`: what each document is charged, by document id
    /// - `blobs`: the bytes of each document's live-session blobs, part of its size
    ///   unless it is trashed; a document missing here has none
    ///
    /// #### Returns
    ///
    /// the bytes charged to each payer
    public Map<String, Long> rebuild(Map<String, String> owners, Map<String, Long> sizes, Map<String, Long> blobs)
            throws IOException {
        Map<String, String> payerOf = new HashMap<String, String>();
        Map<String, Long> totals = new HashMap<String, Long>();
        // rows are updated in place, not deleted and inserted again: the persistence
        // session still knows a row deleted in bulk, and refuses a new one of its id
        Map<String, StorageCharge> was = new HashMap<String, StorageCharge>();
        for (StorageCharge c : charges.findAll()) {
            was.put(c.getId(), c);
        }
        for (Map.Entry<String, Long> e : sizes.entrySet()) {
            String owner = owners.get(e.getKey());
            String payer = payerOf.get(owner);
            if (payer == null) {
                payer = resolve(owner).getKey();
                payerOf.put(owner, payer);
            }
            long bytes = e.getValue();
            Long b = blobs.get(e.getKey());
            long blobBytes = b == null ? 0L : b.longValue();
            StorageCharge c = was.remove(e.getKey());
            if (c == null) {
                c = new StorageCharge();
                c.setId(e.getKey());
                c.setPayer(payer);
                c.setBytes(bytes);
                c.setBlobBytes(blobBytes);
                charges.insert(c);
            } else if (!payer.equals(c.getPayer()) || bytes != c.getBytes() || blobBytes != c.getBlobBytes()) {
                c.setPayer(payer);
                c.setBytes(bytes);
                c.setBlobBytes(blobBytes);
                charges.save(c);
            }
            Long t = totals.get(payer);
            totals.put(payer, (t == null ? 0L : t) + bytes);
        }
        for (StorageCharge gone : was.values()) {
            charges.delete(gone);
        }
        Map<String, StorageUsage> counters = new HashMap<String, StorageUsage>();
        for (StorageUsage u : usage.findAll()) {
            counters.put(u.getId(), u);
        }
        for (Map.Entry<String, Long> e : totals.entrySet()) {
            StorageUsage u = counters.remove(e.getKey());
            if (u == null) {
                u = new StorageUsage();
                u.setId(e.getKey());
                u.setBytes(e.getValue());
                usage.insert(u);
            } else if (u.getBytes() != e.getValue()) {
                u.setBytes(e.getValue());
                usage.save(u);
            }
        }
        for (StorageUsage gone : counters.values()) {
            usage.delete(gone);
        }
        if (!isCounted()) {
            settings.generated(COUNTED, "1");
        }
        counted.set(true);
        return totals;
    }

    /// Every account.
    public List<StorageAccount> accounts() {
        return accounts.findAll();
    }

    /// Grants `ownerKind`/`ownerId` a plan, or changes the one they have. The caller
    /// recounts afterwards: documents already charged elsewhere move to the new payer.
    ///
    /// #### Parameters
    ///
    /// - `actor`: who grants it, for the audit log
    /// - `ownerKind`: user, group or org
    /// - `ownerId`: the user's e-mail, the group's id, or "" for the organization
    /// - `quotaBytes`: the quota; -1 is unlimited
    /// - `paidUntil`: when it lapses (epoch ms), or 0
    /// - `plan`: the label clients show
    ///
    /// #### Returns
    ///
    /// the account
    public StorageAccount grant(String actor, String ownerKind, String ownerId, long quotaBytes, long paidUntil,
            String plan) throws IOException {
        String[] owner = owner(ownerKind, ownerId);
        String kind = owner[0];
        String id = owner[1];
        if (quotaBytes < -1) {
            throw new ResponseStatusException(400, "A quota is a number of bytes, or -1 for unlimited");
        }
        String key = StorageAccount.key(kind, id);
        StorageAccount a = accounts.findById(key);
        boolean fresh = a == null;
        if (fresh) {
            a = new StorageAccount();
            a.setId(key);
            a.setOwnerKind(kind);
            a.setOwnerId(id);
        }
        a.setQuotaBytes(quotaBytes);
        a.setPaidUntil(Math.max(0L, paidUntil));
        String label = plan == null ? "" : plan.trim();
        a.setPlan(label.length() > 64 ? label.substring(0, 64) : label);
        a.setUpdatedAt(System.currentTimeMillis());
        if (fresh) {
            accounts.insert(a);
        } else {
            accounts.save(a);
        }
        policies.record(actor, PLAN_CHANGED, key, a.getPlan() + " " + quotaBytes);
        stores.clear();
        return a;
    }

    /// The account owner `ownerKind`/`ownerId` names, as `{kind, id}` in the form an account
    /// key uses: a user by their normalized e-mail, a group by its id (a name is looked up),
    /// the organization with an empty id.
    private String[] owner(String ownerKind, String ownerId) throws IOException {
        String kind = ownerKind == null ? "" : ownerKind.trim();
        String id = ownerId == null ? "" : ownerId.trim();
        if (StorageAccount.USER.equalsIgnoreCase(kind)) {
            kind = StorageAccount.USER;
            id = Accounts.email(id);
            if (!users.exists(id)) {
                throw new ResponseStatusException(404, "There is no account with that e-mail");
            }
        } else if (StorageAccount.GROUP.equalsIgnoreCase(kind)) {
            kind = StorageAccount.GROUP;
            if (groups.nameOf(id) == null) {
                String byName = groups.idOf(id);
                if (byName == null) {
                    throw new ResponseStatusException(404, "There is no group with that id or name");
                }
                id = byName;
            }
        } else if (StorageAccount.ORG.equalsIgnoreCase(kind)) {
            kind = StorageAccount.ORG;
            id = "";
        } else {
            throw new ResponseStatusException(400, "An account is held by a user, a group or the org");
        }
        return new String[] {kind, id};
    }

    /// [#grant], from the billing hook: refused with 409, changing nothing, unless the signed
    /// request was issued after the last one applied for the same owner. The hook's window
    /// alone let a captured upgrade be sent again to undo a later downgrade.
    ///
    /// #### Parameters
    ///
    /// - `issuedAt`: when the billing system signed the request, epoch ms
    ///
    /// #### Returns
    ///
    /// the account
    // synchronized orders the hook's requests within this server; several servers behind one
    // database can still interleave two of them, which the billing system's own ordering of
    // its webhooks has to cover
    public synchronized StorageAccount grantIssued(String actor, String ownerKind, String ownerId, long quotaBytes,
            long paidUntil, String plan, long issuedAt) throws IOException {
        String[] owner = owner(ownerKind, ownerId);
        String key = StorageAccount.key(owner[0], owner[1]);
        BillingStamp stamp = stamps.findById(key);
        if (stamp != null && stamp.getIssuedAt() == issuedAt) {
            // the billing system retrying a request whose answer it never got: the same
            // change is applied already, and answering 409 would read to it as a failure
            StorageAccount now = accounts.findById(key);
            String label = plan == null ? "" : plan.trim();
            if (now != null && now.getQuotaBytes() == quotaBytes && now.getPaidUntil() == Math.max(0L, paidUntil)
                    && now.getPlan().equals(label.length() > 64 ? label.substring(0, 64) : label)) {
                return now;
            }
        }
        if (stamp != null && stamp.getIssuedAt() >= issuedAt) {
            throw new ResponseStatusException(409, "A newer plan change was already applied");
        }
        StorageAccount a = grant(actor, owner[0], owner[1], quotaBytes, paidUntil, plan);
        if (stamp == null) {
            stamp = new BillingStamp();
            stamp.setId(key);
            stamp.setIssuedAt(issuedAt);
            stamps.insert(stamp);
        } else {
            stamp.setIssuedAt(issuedAt);
            stamps.save(stamp);
        }
        return a;
    }

    /// Ends the account `ownerKind`/`ownerId` holds; its documents fall back to the
    /// next level once the caller recounts.
    public void revoke(String actor, String ownerKind, String ownerId) throws IOException {
        String kind = ownerKind == null ? "" : ownerKind.trim();
        String id = StorageAccount.USER.equalsIgnoreCase(kind) ? Accounts.email(ownerId) : ownerId;
        String key = StorageAccount.key(kind, id == null ? "" : id.trim());
        StorageAccount a = accounts.findById(key);
        if (a == null) {
            throw new ResponseStatusException(404, "There is no such storage account");
        }
        // its documents are in its bucket, and the row holds the only key to it
        if (!StorageAccount.HOSTED.equals(a.getBackend())) {
            throw new ResponseStatusException(409, "This account keeps its documents in a bucket of its own: "
                    + "disconnect the bucket first (POST /api/storage/disconnect), which moves them back");
        }
        accounts.deleteById(key);
        policies.record(actor, PLAN_CHANGED, key, "revoked");
        stores.clear();
    }

    /// Forgets everything storage accounting holds about `owner`: their own account
    /// and the counters of it and of their free tier. The end of deleting an account,
    /// after its documents' charges are gone; an address registered again later starts
    /// on the free tier, not on the plan the deleted account held.
    public void forget(String owner) {
        String key = StorageAccount.key(StorageAccount.USER, owner);
        if (accounts.existsById(key)) {
            accounts.deleteById(key);
        }
        if (usage.existsById(key)) {
            usage.deleteById(key);
        }
        if (usage.existsById(Payer.FREE + owner)) {
            usage.deleteById(Payer.FREE + owner);
        }
        stores.clear();
    }

    /// The name a person knows an account by.
    public String nameOf(StorageAccount a) throws IOException {
        if (StorageAccount.GROUP.equals(a.getOwnerKind())) {
            return groupName(a.getOwnerId());
        }
        if (StorageAccount.ORG.equals(a.getOwnerKind())) {
            return settings.get(ServerSettings.NAME, "Organization");
        }
        return a.getOwnerId();
    }

    /// Registers what opens the store of an account that is not hosted.
    public void setBackendOpener(StorageBackendOpener o) {
        opener.set(o);
        stores.clear();
    }

    /// The stub tail content written for `payer` carries: "" for content in the
    /// server's own store (every hosted account, and so every stub written today), or
    /// [#ACCOUNT_TAIL] and the account id for an account's own store.
    ///
    /// The account id is followed by [#TAG_MARK] and the bucket's [#tagOf] tag, so a
    /// stub keeps naming the bucket it was written to after the account connects
    /// another one, or goes back to hosted storage, while its content is being moved.
    public String storeTail(Payer payer) {
        String backend = payer.getBackend();
        if (backend.isEmpty() || StorageAccount.HOSTED.equals(backend) || opener.get() == null) {
            return "";
        }
        StorageAccount a = accounts.findById(payer.getKey());
        if (a == null || StorageAccount.HOSTED.equals(a.getBackend())) {
            return "";
        }
        return ACCOUNT_TAIL + a.getId() + TAG_MARK + tagOf(a);
    }

    /// Separates an account id from its bucket's tag in a stub tail.
    public static final char TAG_MARK = '#';

    /// The tag of the bucket `a` names: eight hex digits of the SHA-256 of its
    /// provider, endpoint, region and bucket. Never of the credential, which is
    /// replaced when keys are rotated without the content moving.
    public static String tagOf(StorageAccount a) {
        return tag(a.getProvider(), a.getEndpoint(), a.getRegion(), a.getBucket());
    }

    /// [#tagOf] for a bucket's descriptor.
    public static String tag(String provider, String endpoint, String region, String bucket) {
        try {
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            byte[] h = md.digest((provider + "\n" + endpoint + "\n" + region + "\n" + bucket)
                    .getBytes(StandardCharsets.UTF_8));
            StringBuilder b = new StringBuilder();
            for (int i = 0; i < 4; i++) {
                b.append(Character.forDigit((h[i] >> 4) & 0xf, 16)).append(Character.forDigit(h[i] & 0xf, 16));
            }
            return b.toString();
        } catch (NoSuchAlgorithmException impossible) {
            throw new IllegalStateException(impossible);
        }
    }

    /// The account id a stub tail after [#ACCOUNT_TAIL] names, without its tag.
    public static String tailAccount(String rest) {
        return splitTail(rest)[0];
    }

    private static String[] splitTail(String rest) {
        int n = rest.length();
        if (n > 9 && rest.charAt(n - 9) == TAG_MARK) {
            boolean hex = true;
            for (int i = n - 8; i < n && hex; i++) {
                hex = Character.digit(rest.charAt(i), 16) >= 0;
            }
            if (hex) {
                return new String[] {rest.substring(0, n - 9), rest.substring(n - 8)};
            }
        }
        return new String[] {rest, ""};
    }

    /// The bucket a stub tail after [#ACCOUNT_TAIL] names, as `account/tag`: equal
    /// for two tails exactly when [#accountStore] opens the same bucket for both, ""
    /// when it answers the server's own store or cannot open one. Compares stores
    /// without opening them, which object identity cannot: [#forgetStores] makes a
    /// bucket a new instance.
    public String storeKey(String tail) throws IOException {
        String[] parts = splitTail(tail);
        StorageAccount target = target(accounts.findById(parts[0]), parts[0], parts[1]);
        return target == null ? "" : parts[0] + "/" + tagOf(target);
    }

    /// The account whose bucket a tail of `accountId` and `tag` names: `a` while
    /// connected to that bucket, else the bucket a move is leaving; null for none.
    private StorageAccount target(StorageAccount a, String accountId, String tag) throws IOException {
        boolean connected = a != null && !StorageAccount.HOSTED.equals(a.getBackend());
        StorageAccount target = connected && (tag.isEmpty() || tag.equals(tagOf(a))) ? a : null;
        StorageBackendOpener o = opener.get();
        if (target == null && !tag.isEmpty() && o != null) {
            target = o.source(accountId, tag);
        }
        return target;
    }

    /// Forgets every store opened for an account: credentials or a bucket changed.
    public void forgetStores() {
        stores.clear();
    }

    /// The store a stub's [#ACCOUNT_TAIL] names, cached by account and backend; null
    /// for a hosted account, or one that no longer exists, whose content is in the
    /// server's own store.
    ///
    /// #### Parameters
    ///
    /// - `accountId`: the tail after [#ACCOUNT_TAIL]
    ///
    /// #### Returns
    ///
    /// the store, or null for the server's own
    ///
    /// A tail whose tag is not the account's current bucket names the bucket its
    /// content is being moved out of, which the opener still knows
    /// ([StorageBackendOpener#source]) until the move finishes.
    public OfficeStorage accountStore(String tail) throws IOException {
        String[] parts = splitTail(tail);
        String accountId = parts[0];
        String tag = parts[1];
        StorageAccount a = accounts.findById(accountId);
        boolean connected = a != null && !StorageAccount.HOSTED.equals(a.getBackend());
        StorageBackendOpener o = opener.get();
        StorageAccount target = target(a, accountId, tag);
        if (target == null) {
            if (tag.isEmpty() && !connected) {
                return null;
            }
            throw new ResponseStatusException(503, "This document is in a bucket that is no longer connected");
        }
        String cacheKey = accountId + "/" + tagOf(target);
        OfficeStorage s = stores.get(cacheKey);
        if (s != null) {
            return s;
        }
        if (o == null) {
            throw new ResponseStatusException(503, "This account's own storage is not connected");
        }
        s = o.open(target);
        OfficeStorage raced = stores.putIfAbsent(cacheKey, s);
        return raced == null ? s : raced;
    }
}
