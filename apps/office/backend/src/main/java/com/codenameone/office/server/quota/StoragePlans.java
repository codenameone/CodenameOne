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
import com.codename1.backend.ResponseStatusException;
import com.codename1.backend.annotations.Component;
import com.codename1.backend.annotations.Value;
import com.codenameone.office.server.account.Accounts;
import com.codenameone.office.server.policy.Policies;
import com.codenameone.office.server.scim.Groups;
import com.codenameone.office.server.settings.ServerSettings;
import com.codenameone.office.server.storage.OfficeStorage;

import java.io.IOException;
import java.util.HashMap;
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
/// install upgraded with no account rows has everyone on the free tier. Its first
/// quota check counts every document ([#isCounted]), so an owner already past the
/// free quota is counted as such: they can still open, read, trash, delete and save
/// smaller, but nothing that grows what they keep, until an administrator grants a
/// plan or raises `office.quota.free`.
@Component
public class StoragePlans {
    /// The server setting an administrator overrides the free quota with.
    public static final String FREE_QUOTA = "office.quota.free";
    /// The free quota when nothing sets it: 100 MB.
    public static final long DEFAULT_FREE_QUOTA = 104857600L;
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
    private final Groups groups;
    private final Accounts users;
    private final ServerSettings settings;
    private final Policies policies;
    private final long configuredFree;
    private final AtomicBoolean counted = new AtomicBoolean();
    private final AtomicReference<StorageBackendOpener> opener = new AtomicReference<StorageBackendOpener>();
    private final Map<String, OfficeStorage> stores = new ConcurrentHashMap<String, OfficeStorage>();

    /// The service; `office.quota.free` is the free quota in bytes until an
    /// administrator stores another ([#setFreeQuota]).
    public StoragePlans(StorageAccountRepository accounts, StorageUsageRepository usage,
            StorageChargeRepository charges, Groups groups, Accounts users, ServerSettings settings, Policies policies,
            @Value("${office.quota.free:104857600}") String free) {
        this.accounts = accounts;
        this.usage = usage;
        this.charges = charges;
        this.groups = groups;
        this.users = users;
        this.settings = settings;
        this.policies = policies;
        this.configuredFree = parseQuota(free, DEFAULT_FREE_QUOTA);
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
        long now = System.currentTimeMillis();
        String who = owner == null ? "" : owner;
        StorageAccount own = accounts.findById(StorageAccount.key(StorageAccount.USER, who));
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
                StorageAccount a = accounts.findById(StorageAccount.key(StorageAccount.GROUP, at));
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
        StorageAccount org = accounts.findById(StorageAccount.key(StorageAccount.ORG, ""));
        if (org != null && org.isActive(now)) {
            return payer(org, settings.get(ServerSettings.NAME, "Organization"));
        }
        return new Payer(Payer.FREE + who, StorageAccount.USER, who, who, FREE_PLAN, freeQuota(), 0L, "");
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
    public void check(String owner, long delta, String caller) throws IOException {
        if (delta <= 0) {
            return;
        }
        Payer p = resolve(owner);
        if (p.getQuotaBytes() < 0) {
            return;
        }
        long used = used(p.getKey());
        if (used + delta > p.getQuotaBytes()) {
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

    /// Brings document `id`'s charge to `bytes`, paid by `owner`'s payer, and moves the
    /// difference between what it was charged and that onto the usage counters. A
    /// negative `bytes` removes the charge (the document is gone).
    ///
    /// Idempotent, which is what makes accounting safe across the compare-and-set
    /// retries of the writes: it compares against the charge recorded, not against a
    /// difference the caller worked out, and moves the charge itself with a
    /// compare-and-set, so two charges of one document racing cannot both apply the
    /// same difference.
    public void charge(String id, String owner, long bytes) throws IOException {
        String payer = bytes < 0 ? null : resolve(owner).getKey();
        for (int attempt = 0; attempt < WRITE_ATTEMPTS; attempt++) {
            StorageCharge c = charges.findById(id);
            if (c == null) {
                if (payer == null) {
                    return;
                }
                c = new StorageCharge();
                c.setId(id);
                c.setPayer(payer);
                c.setBytes(bytes);
                charges.insert(c);
                add(payer, bytes);
                return;
            }
            String was = c.getPayer();
            long wasBytes = c.getBytes();
            if (payer == null) {
                if (charges.replaceCharge(id, was, 0L, was, wasBytes) == 1) {
                    charges.deleteById(id);
                    add(was, -wasBytes);
                    return;
                }
            } else if (payer.equals(was) && bytes == wasBytes) {
                return;
            } else if (charges.replaceCharge(id, payer, bytes, was, wasBytes) == 1) {
                if (payer.equals(was)) {
                    add(payer, bytes - wasBytes);
                } else {
                    add(was, -wasBytes);
                    add(payer, bytes);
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
                u = new StorageUsage();
                u.setId(key);
                u.setBytes(delta);
                usage.insert(u);
                return;
            }
            if (usage.replaceBytes(key, u.getBytes() + delta, u.getBytes()) == 1) {
                return;
            }
        }
        throw new ResponseStatusException(409, "Storage usage is being counted by others; try again");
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

    /// Replaces every charge and counter with the ones `sizes` imply: the recount.
    ///
    /// #### Parameters
    ///
    /// - `owners`: each document's owner, by document id
    /// - `sizes`: what each document keeps, by document id
    ///
    /// #### Returns
    ///
    /// the bytes charged to each payer
    public Map<String, Long> rebuild(Map<String, String> owners, Map<String, Long> sizes) throws IOException {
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
            StorageCharge c = was.remove(e.getKey());
            if (c == null) {
                c = new StorageCharge();
                c.setId(e.getKey());
                c.setPayer(payer);
                c.setBytes(bytes);
                charges.insert(c);
            } else if (!payer.equals(c.getPayer()) || bytes != c.getBytes()) {
                c.setPayer(payer);
                c.setBytes(bytes);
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

    /// Ends the account `ownerKind`/`ownerId` holds; its documents fall back to the
    /// next level once the caller recounts.
    public void revoke(String actor, String ownerKind, String ownerId) throws IOException {
        String kind = ownerKind == null ? "" : ownerKind.trim();
        String id = StorageAccount.USER.equalsIgnoreCase(kind) ? Accounts.email(ownerId) : ownerId;
        String key = StorageAccount.key(kind, id == null ? "" : id.trim());
        if (accounts.findById(key) == null) {
            throw new ResponseStatusException(404, "There is no such storage account");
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
    public String storeTail(Payer payer) {
        String backend = payer.getBackend();
        if (backend.isEmpty() || StorageAccount.HOSTED.equals(backend) || opener.get() == null) {
            return "";
        }
        return ACCOUNT_TAIL + payer.getKey();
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
    public OfficeStorage accountStore(String accountId) throws IOException {
        StorageAccount a = accounts.findById(accountId);
        if (a == null || StorageAccount.HOSTED.equals(a.getBackend())) {
            return null;
        }
        String cacheKey = a.getId() + "/" + a.getBackend();
        OfficeStorage s = stores.get(cacheKey);
        if (s != null) {
            return s;
        }
        StorageBackendOpener o = opener.get();
        if (o == null) {
            throw new ResponseStatusException(503, "This account's own storage is not connected");
        }
        s = o.open(a);
        OfficeStorage raced = stores.putIfAbsent(cacheKey, s);
        return raced == null ? s : raced;
    }
}
