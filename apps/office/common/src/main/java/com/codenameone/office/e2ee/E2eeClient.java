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

import java.io.IOException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/// Drives the key exchange of end-to-end encrypted documents against the
/// server's key endpoints, which [Exchange] abstracts: publishing this
/// device's keys, opening a document's key from the wraps addressed to it,
/// sharing, and rotating after an unshare. Every member key fetched is held
/// to [KeyPins]; one that changed is not given the document key until the
/// user accepts it.
public final class E2eeClient {
    /// The server half of the exchange: the `KeyApi` endpoints.
    public interface Exchange {
        /// Publishes this device's keys.
        void publish(String keys) throws IOException;

        /// The published keys of every member, one `MemberKeys` line each.
        List<String> members(String documentId) throws IOException;

        /// The `W1` lines addressed to this user.
        List<String> wraps(String documentId) throws IOException;

        /// Stores wraps for `epoch`.
        void store(String documentId, int epoch, List<String> lines) throws IOException;

        /// The caller's own published bundle (keys line and [AccountChain]), or null
        /// when there is none or the server does not say.
        default String own() throws IOException {
            return null;
        }
    }

    private final DeviceIdentity identity;
    private final Exchange exchange;
    private final KeyPins pins;
    private AccountChain chain;
    private final List<String> changed = new ArrayList<String>();
    private final List<String> rotated = new ArrayList<String>();
    private final java.util.Map<String, MemberKeys> changedKeys = new java.util.HashMap<String, MemberKeys>();
    private final java.util.Map<String, String> changedRoots = new java.util.HashMap<String, String>();
    private final java.util.Map<String, String> roots = new java.util.HashMap<String, String>();

    /// A client for `identity`, pinning keys in `pins`. The account chain is read
    /// from the server on the first [#publish()], or rooted at this device when the
    /// account has none.
    public E2eeClient(DeviceIdentity identity, Exchange exchange, KeyPins pins) {
        this(identity, exchange, pins, (String) null);
    }

    /// A client with the account's device certificates, as [#getChainText()] gave them.
    public E2eeClient(DeviceIdentity identity, Exchange exchange, KeyPins pins, String chainText) {
        this.identity = identity;
        this.exchange = exchange;
        this.pins = pins;
        this.chain = chainText == null ? null : AccountChain.parse(identity.getMember(), chainText);
    }

    /// Publishes this device's public keys with the account's certificates. A
    /// device on an account that already has a valid chain publishes it unchanged:
    /// its keys count only after a trusted device approves it ([#approve]).
    public void publish() throws IOException {
        if (chain == null) {
            String own = exchange.own();
            AccountChain c = own == null ? null : AccountChain.parse(identity.getMember(), AccountChain.chainText(own));
            chain = c != null && c.verify() != null ? c : AccountChain.root(identity.publicKeys(), identity.getSigner());
        } else {
            refresh();
        }
        exchange.publish(AccountChain.bundle(identity.publicKeys(), chain));
    }

    /// Reads the account's chain from the server without publishing, so a device
    /// that is about to approve another does not first replace its keys.
    public void load() throws IOException {
        if (chain != null) {
            refresh();
            return;
        }
        String own = exchange.own();
        AccountChain c = own == null ? null : AccountChain.parse(identity.getMember(), AccountChain.chainText(own));
        if (c != null && c.verify() != null) {
            chain = c;
        }
    }

    /// True when the account's chain vouches for this device's current keys.
    public boolean isTrusted() {
        AccountChain.Trust t = getTrust();
        return t != null && t.accepts(identity.publicKeys());
    }

    /// The code this device shows while a trusted one approves it.
    public String approvalCode() {
        return AccountChain.approvalCode(identity.publicKeys());
    }

    /// Vouches for this very device with the recovery key the user typed.
    public void approveSelfWithRecovery(RecoveryKey key) throws IOException {
        approveWithRecovery(identity.publicKeys(), key);
    }

    /// Merges the certificates the server holds into this copy before a write.
    private void refresh() throws IOException {
        String own = exchange.own();
        if (own != null && chain != null) {
            chain.merge(AccountChain.chainText(own));
        }
    }

    /// The account's device certificates as text, for the app to keep.
    public String getChainText() {
        return chain == null ? null : chain.serialize();
    }

    /// What the account's chain vouches for; null before [#publish()].
    public AccountChain.Trust getTrust() {
        return chain == null ? null : chain.verify();
    }

    /// The keys of a device of this account waiting for approval: published under
    /// the account but not vouched for. Null when there is none.
    public MemberKeys pendingDevice() throws IOException {
        String own = exchange.own();
        MemberKeys k = own == null ? null : MemberKeys.parse(AccountChain.keysLine(own));
        if (k == null || chain == null || !identity.getMember().equals(k.getMember())) {
            return null;
        }
        chain.merge(AccountChain.chainText(own));
        AccountChain.Trust t = chain.verify();
        return t == null || t.accepts(k) ? null : k;
    }

    /// Vouches for a new device of this account after the user compared
    /// [AccountChain#approvalCode] on both screens, and republishes the chain.
    public void approve(MemberKeys device) throws IOException {
        refresh();
        chain.vouch(device, identity.getSigner());
        exchange.publish(AccountChain.bundle(device, chain));
    }

    /// Creates the account's recovery key, certified by this device (which must be
    /// the root device), and republishes. The caller shows [RecoveryKey#text()] once.
    public RecoveryKey createRecoveryKey() throws IOException {
        if (chain == null) {
            publish();
        }
        RecoveryKey key = RecoveryKey.generate();
        chain.addRecovery(key, identity.getSigner());
        publish();
        return key;
    }

    /// Vouches for a new device of this account with the user's recovery key.
    public void approveWithRecovery(MemberKeys device, RecoveryKey key) throws IOException {
        refresh();
        chain.vouch(device, key.signer());
        exchange.publish(AccountChain.bundle(device, chain));
    }

    /// Makes this device the account root with the recovery key, as after the old
    /// root device was lost and revoked, and republishes. Members see the root as
    /// changed and confirm it, as for any keys change.
    public void takeRootWithRecovery(RecoveryKey key) throws IOException {
        refresh();
        chain.rotateRoot(identity.publicKeys(), key.signer());
        publish();
    }

    /// Hands the account root to `device` while this device is still the root, so
    /// this one can then be revoked, and republishes.
    public void handRootTo(MemberKeys device) throws IOException {
        refresh();
        chain.rotateRoot(device, identity.getSigner());
        exchange.publish(AccountChain.bundle(identity.publicKeys(), chain));
    }

    /// Revokes a device of this account with the recovery key, as for a lost root
    /// device, and republishes the chain.
    public void revokeWithRecovery(MemberKeys device, RecoveryKey key) throws IOException {
        refresh();
        chain.revoke(device, key.signer());
        publish();
    }

    /// Revokes a device of this account and republishes the chain.
    public void revoke(MemberKeys device) throws IOException {
        refresh();
        chain.revoke(device, identity.getSigner());
        publish();
    }

    /// The account-level safety number with `member`, which stays the same when
    /// either side approves a device; null until the member's root was seen.
    public String accountSafetyNumber(String member) {
        String theirs = roots.get(member);
        AccountChain.Trust mine = chain == null ? null : chain.verify();
        return theirs == null || mine == null ? null : KeyPins.safetyNumber(mine.getRoot(), theirs);
    }

    /// The members whose keys changed since they were pinned, as last seen.
    public List<String> getChangedMembers() {
        return Collections.unmodifiableList(changed);
    }

    /// The pins, for the app to persist.
    public KeyPins getPins() {
        return pins;
    }

    private DocumentCrypto.ReaderCheck legacyReaders;

    /// Sets the rule documents opened from now on apply to the members of a document
    /// shared before readers were recorded ([DocumentCrypto#setLegacyReaders]).
    ///
    /// #### Parameters
    ///
    /// - `check`: the rule, or null to accept every member
    public void setLegacyReaders(DocumentCrypto.ReaderCheck check) {
        legacyReaders = check;
    }

    /// Starts a new document's first epoch and stores its wrap.
    public DocumentCrypto create(String documentId) throws IOException {
        DocumentCrypto c = new DocumentCrypto(documentId, identity);
        c.setLegacyReaders(legacyReaders);
        exchange.store(documentId, 1, c.createFirstEpoch());
        return c;
    }

    /// Opens an existing document: fetches the members' keys and the wraps
    /// addressed to this user. Null when no wrap opens, as for a revoked member.
    public DocumentCrypto open(String documentId) throws IOException {
        DocumentCrypto c = new DocumentCrypto(documentId, identity);
        c.setLegacyReaders(legacyReaders);
        List<String> wraps = exchange.wraps(documentId);
        // This device's own wraps first: they carry the roster, with the account root
        // each reader was shared under, and that has to be known before the server's
        // list of members is read, or its answer would be pinned on first sight.
        String own = "\t" + identity.getMember() + "\t";
        for (String line : wraps) {
            // only this account's: the other senders' keys are not known yet
            int tab = line.indexOf('\t', line.indexOf('\t') + 1);
            if (tab > 0 && line.startsWith(own, tab)) {
                c.acceptWrap(line);
            }
        }
        loadMembers(c, documentId);
        boolean any = c.getEpoch() > 0;
        for (String line : wraps) {
            any |= c.acceptWrap(line);
        }
        return any ? c : null;
    }

    /// Shares the current key with `member`, whose published keys must be
    /// fetched first; false when they are missing or changed since pinned.
    public boolean share(DocumentCrypto c, String documentId, String member) throws IOException {
        return share(c, documentId, member, null);
    }

    /// Shares the current key with `member` only if the server still lists exactly
    /// `confirmed`, the keys whose safety number the person here compared. Keys that
    /// changed since they were pinned are accepted as `confirmed`, and nothing else is:
    /// a server that answers one set of keys for the comparison and another for the
    /// key gets no key at all.
    ///
    /// #### Parameters
    ///
    /// - `c`: the document's keys
    /// - `documentId`: the document
    /// - `member`: who to share with
    /// - `confirmed`: the keys the person compared
    ///
    /// #### Returns
    ///
    /// false when the listed keys are not `confirmed`, or the member has none
    ///
    /// #### Throws
    ///
    /// - `IOException`: when the server cannot be reached
    public boolean shareConfirmed(DocumentCrypto c, String documentId, String member, MemberKeys confirmed)
            throws IOException {
        if (confirmed == null || !member.equals(confirmed.getMember())) {
            return false;
        }
        MemberKeys now = loadMembers(c, documentId).get(member);
        if (now == null) {
            now = changedKeys.get(member);
        }
        if (now == null || !same(now, confirmed)) {
            return false;
        }
        if (changed.contains(member)) {
            accept(now);
        }
        return share(c, documentId, member, confirmed);
    }

    private static boolean same(MemberKeys a, MemberKeys b) {
        return a.serialize().equals(b.serialize());
    }

    private boolean share(DocumentCrypto c, String documentId, String member, MemberKeys expected)
            throws IOException {
        MemberKeys k = loadMembers(c, documentId).get(member);
        if (k == null || changed.contains(member) || expected != null && !same(k, expected)) {
            return false;
        }
        // the person asked for this member by name: that, and nothing the server
        // lists, is what puts them on the document's roster
        c.addReader(member, roots.get(member));
        if (rotated.contains(member)) {
            // A replaced device: hand the new key every epoch, then start a new one so
            // the retired key's epochs end (see DocumentCrypto's floor).
            int ep = 1;
            for (String line : c.shareHistory(k)) {
                String[] f = Envelope.fields(line, 7);
                List<String> w = new ArrayList<String>();
                w.add(line);
                exchange.store(documentId, f != null ? Envelope.parseInt(f[1]) : ep, w);
                ep++;
            }
            exchange.store(documentId, c.getEpoch() + 1, c.rotate(Collections.<String>emptyList()));
            rotated.remove(member);
            return true;
        }
        List<String> one = new ArrayList<String>();
        one.add(c.share(k));
        // and this device's own wrap again, which is where the roster is kept
        one.add(c.selfWrap());
        exchange.store(documentId, c.getEpoch(), one);
        return true;
    }

    /// Rotates to a new epoch without `member`, after the server unshared them.
    public void unshare(DocumentCrypto c, String documentId, String member) throws IOException {
        loadMembers(c, documentId);
        exchange.store(documentId, c.getEpoch() + 1, c.rotate(Collections.singletonList(member)));
    }

    private java.util.Map<String, MemberKeys> loadMembers(DocumentCrypto c, String documentId) throws IOException {
        java.util.Map<String, MemberKeys> out = new java.util.HashMap<String, MemberKeys>();
        changed.clear();
        changedKeys.clear();
        changedRoots.clear();
        for (String line : exchange.members(documentId)) {
            MemberKeys k = MemberKeys.parse(AccountChain.keysLine(line));
            if (k == null) {
                continue;
            }
            AccountChain.Trust trust = AccountChain.parse(k.getMember(), AccountChain.chainText(line)).verify();
            boolean vouched = trust != null && trust.accepts(k);
            if (k.getMember().equals(identity.getMember())) {
                // This account's own other devices: their wraps carry the document's
                // roster, so they are believed only under this device's own account
                // root, never under a chain the server presents for the first time.
                if (k.serialize().equals(identity.publicKeys().serialize())) {
                    // this device, which the document already knows
                    pins.check(k);
                    out.put(k.getMember(), k);
                    continue;
                }
                AccountChain.Trust mine = chain == null ? null : chain.verify();
                if (mine == null || !vouched || !mine.getRoot().equals(trust.getRoot())) {
                    continue;
                }
                out.put(k.getMember(), k);
                c.addMember(k);
                continue;
            }
            if (!vouched && (trust != null || !pins.matches(k))) {
                // Not vouched for by a device of the member's account: the server's
                // keys, a device nobody approved yet, or a revoked one. Never pinned,
                // never shared to. A hand acceptance after comparing the safety number
                // ([#accept]) stands in for a vouch only on an account with no chain
                // yet (a legacy one): where a chain exists it alone decides, so a
                // revocation always wins over an earlier acceptance.
                changed.add(k.getMember());
                changedKeys.put(k.getMember(), k);
                continue;
            }
            if (!vouched) {
                out.put(k.getMember(), k);
                c.addMember(k);
                continue;
            }
            String shared = c.rosterRoot(k.getMember());
            if (shared != null && !pins.hasRoot(k.getMember())) {
                // a device that never met this reader pins the root the owner shared
                // under, as the document records it, before the server's answer is read
                pins.acceptRoot(k.getMember(), shared);
            }
            int rootSeen = pins.checkRoot(k.getMember(), trust.getRoot());
            int seen = pins.check(k);
            boolean continues = seen == KeyPins.CHANGED && pins.continues(k);
            if (rootSeen == KeyPins.CHANGED && !continues) {
                changed.add(k.getMember());
                changedKeys.put(k.getMember(), k);
                changedRoots.put(k.getMember(), trust.getRoot());
                continue;
            }
            if (rootSeen == KeyPins.CHANGED) {
                pins.acceptRoot(k.getMember(), trust.getRoot());
            }
            roots.put(k.getMember(), trust.getRoot());
            if (continues) {
                pins.pin(k);
                if (!rotated.contains(k.getMember())) {
                    rotated.add(k.getMember());
                }
            } else if (seen == KeyPins.CHANGED && rootSeen == KeyPins.SAME) {
                // Another device of the same account, vouched for under the pinned root.
                pins.pin(k);
            } else if (seen == KeyPins.CHANGED) {
                changed.add(k.getMember());
                changedKeys.put(k.getMember(), k);
                continue;
            }
            out.put(k.getMember(), k);
            c.addMember(k);
        }
        return out;
    }


    /// A member's public keys as the server lists them now, including keys that differ
    /// from the pin (see [#getChangedMembers], refreshed by this call).
    ///
    /// #### Parameters
    ///
    /// - `documentId`: a document both share
    /// - `member`: the member
    ///
    /// #### Returns
    ///
    /// the keys, or `null` when the member published none
    public MemberKeys memberKeys(String documentId, String member) throws IOException {
        MemberKeys k = loadMembers(new DocumentCrypto(documentId, identity), documentId).get(member);
        return k != null ? k : changedKeys.get(member);
    }

    /// The safety number of this device and `keys`, for the two people to compare.
    ///
    /// #### Parameters
    ///
    /// - `keys`: the other member's keys
    ///
    /// #### Returns
    ///
    /// the number
    public String safetyNumber(MemberKeys keys) {
        return KeyPins.safetyNumber(identity.publicKeys(), keys);
    }

    /// Trusts `keys` after the user re-verified them, replacing the old pin.
    ///
    /// #### Parameters
    ///
    /// - `keys`: the member's new keys
    public void accept(MemberKeys keys) {
        pins.accept(keys);
        String root = changedRoots.remove(keys.getMember());
        if (root != null) {
            pins.acceptRoot(keys.getMember(), root);
        }
        changed.remove(keys.getMember());
        changedKeys.remove(keys.getMember());
    }
}
