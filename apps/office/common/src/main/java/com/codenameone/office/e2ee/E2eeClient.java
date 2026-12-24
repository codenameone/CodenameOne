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

        /// The published bundle of every member: one `MemberKeys` line for each device
        /// of the account, then the account's [AccountChain].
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

        /// Removes the keys one device of the caller's account published: a request turned
        /// down, or a device revoked.
        ///
        /// #### Parameters
        ///
        /// - `deviceId`: the device's [MemberKeys#deviceId()]
        ///
        /// #### Throws
        ///
        /// - `IOException`: when the server cannot be reached
        void forgetDevice(String deviceId) throws IOException;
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
    /// the account but not vouched for, the one that asked first. Null when there is none.
    public MemberKeys pendingDevice() throws IOException {
        List<MemberKeys> all = pendingDevices();
        return all.isEmpty() ? null : all.get(0);
    }

    /// Every other device of this account waiting for approval, in the order they asked.
    ///
    /// #### Returns
    ///
    /// the devices, empty for none and before the account's chain was read
    ///
    /// #### Throws
    ///
    /// - `IOException`: when the server cannot be reached
    public List<MemberKeys> pendingDevices() throws IOException {
        List<MemberKeys> out = new ArrayList<MemberKeys>();
        String own = exchange.own();
        if (own == null || chain == null) {
            return out;
        }
        chain.merge(AccountChain.chainText(own));
        AccountChain.Trust t = chain.verify();
        if (t == null) {
            return out;
        }
        String me = identity.publicKeys().deviceId();
        for (String line : AccountChain.keysLines(own)) {
            MemberKeys k = MemberKeys.parse(line);
            if (k != null && identity.getMember().equals(k.getMember()) && !me.equals(k.deviceId())
                    && !t.accepts(k)) {
                out.add(k);
            }
        }
        return out;
    }

    /// Whether the server still holds the keys this device published: while it waits for
    /// approval, false once a trusted device turned the request down ([#decline]).
    ///
    /// #### Returns
    ///
    /// true while the request stands
    ///
    /// #### Throws
    ///
    /// - `IOException`: when the server cannot be reached
    public boolean requestStands() throws IOException {
        String me = identity.publicKeys().deviceId();
        for (String line : AccountChain.keysLines(exchange.own())) {
            MemberKeys k = MemberKeys.parse(line);
            if (k != null && me.equals(k.deviceId())) {
                return true;
            }
        }
        return false;
    }

    /// Turns down a device of this account that waits for approval: its keys leave the
    /// server, so nothing is ever wrapped for them, and the device learns it from
    /// [#requestStands()].
    ///
    /// #### Parameters
    ///
    /// - `device`: the waiting device
    ///
    /// #### Throws
    ///
    /// - `IOException`: when the server cannot be reached
    public void decline(MemberKeys device) throws IOException {
        exchange.forgetDevice(device.deviceId());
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
    /// device, republishes the chain and removes the device's keys from the server.
    public void revokeWithRecovery(MemberKeys device, RecoveryKey key) throws IOException {
        refresh();
        chain.revoke(device, key.signer());
        publish();
        exchange.forgetDevice(device.deviceId());
    }

    /// Revokes a device of this account, republishes the chain and removes the device's
    /// keys from the server.
    public void revoke(MemberKeys device) throws IOException {
        refresh();
        chain.revoke(device, identity.getSigner());
        publish();
        exchange.forgetDevice(device.deviceId());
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

    /// Starts a new document's first epoch and stores its wraps: one for every device of
    /// this account the chain vouches for, so the person's other devices open it too.
    public DocumentCrypto create(String documentId) throws IOException {
        DocumentCrypto c = new DocumentCrypto(documentId, identity);
        c.setLegacyReaders(legacyReaders);
        addOwnDevices(c, exchange.own());
        exchange.store(documentId, 1, c.createFirstEpoch());
        return c;
    }

    /// Opens an existing document: fetches the members' keys and the wraps
    /// addressed to this user. Null when no wrap opens, as for a revoked member.
    /// A device of this account that lacks the key of an epoch this device holds --
    /// approved after the document was written -- is handed it on the way; a failure to
    /// store that is left to the next open.
    public DocumentCrypto open(String documentId) throws IOException {
        return open(documentId, false);
    }

    /// Opens a document and hands every device of this account the epoch keys it lacks,
    /// as after a new device was approved.
    ///
    /// #### Parameters
    ///
    /// - `documentId`: the document
    ///
    /// #### Returns
    ///
    /// false when this device cannot open the document itself
    ///
    /// #### Throws
    ///
    /// - `IOException`: when the server cannot be reached, or refuses a wrap
    public boolean handOver(String documentId) throws IOException {
        return open(documentId, true) != null;
    }

    private DocumentCrypto open(String documentId, boolean strict) throws IOException {
        DocumentCrypto c = new DocumentCrypto(documentId, identity);
        c.setLegacyReaders(legacyReaders);
        List<String> listed = exchange.members(documentId);
        // this account's other devices first: a wrap one of them wrote is verified by its key
        for (String line : listed) {
            addOwnDevices(c, line);
        }
        List<String> wraps = exchange.wraps(documentId);
        // This account's own wraps next: they carry the roster, with the account root
        // each reader was shared under, and that has to be known before the server's
        // list of members is read, or its answer would be pinned on first sight.
        for (String line : wraps) {
            // only this account's: the other senders' keys are not known yet
            if (identity.getMember().equals(wrapSender(line))) {
                c.acceptWrap(line);
            }
        }
        loadMembers(c, listed);
        boolean any = c.getEpoch() > 0;
        for (String line : wraps) {
            any |= c.acceptWrap(line);
        }
        if (!any) {
            return null;
        }
        try {
            handOver(c, documentId, wraps);
        } catch (IOException e) {
            if (strict) {
                throw e;
            }
            // the document is open; the next open stores what this one could not
        }
        return c;
    }

    private static String wrapSender(String line) {
        String[] f = Envelope.fields(line, 8);
        if (f == null) {
            f = Envelope.fields(line, 7);
        }
        return f == null ? null : f[2];
    }

    // wraps the epoch keys this device holds for this account's devices that have none
    private void handOver(DocumentCrypto c, String documentId, List<String> wraps) throws IOException {
        java.util.Set<String> have = new java.util.HashSet<String>();
        for (String w : wraps) {
            String device = DocumentCrypto.wrapDevice(w);
            if (device != null && identity.getMember().equals(DocumentCrypto.wrapRecipient(w))) {
                have.add(DocumentCrypto.wrapEpoch(w) + "/" + device);
            }
        }
        String me = identity.publicKeys().deviceId();
        java.util.TreeMap<Integer, List<String>> missing = new java.util.TreeMap<Integer, List<String>>();
        for (MemberKeys d : c.devicesOf(identity.getMember())) {
            if (me.equals(d.deviceId())) {
                continue;
            }
            for (String line : c.shareHistory(d)) {
                int ep = DocumentCrypto.wrapEpoch(line);
                if (!have.contains(ep + "/" + d.deviceId())) {
                    List<String> at = missing.get(Integer.valueOf(ep));
                    if (at == null) {
                        at = new ArrayList<String>();
                        missing.put(Integer.valueOf(ep), at);
                    }
                    at.add(line);
                }
            }
        }
        for (java.util.Map.Entry<Integer, List<String>> e : missing.entrySet()) {
            exchange.store(documentId, e.getKey().intValue(), e.getValue());
        }
    }

    // The devices of this account in a published bundle that the account's chain vouches
    // for under this device's own root: their wraps carry the document's roster, so they
    // are believed only under that root, never under a chain the server presents for the
    // first time.
    private List<MemberKeys> ownDevices(String bundle) {
        List<MemberKeys> out = new ArrayList<MemberKeys>();
        AccountChain.Trust mine = chain == null ? null : chain.verify();
        if (bundle == null || mine == null) {
            return out;
        }
        AccountChain.Trust trust = AccountChain.parse(identity.getMember(), AccountChain.chainText(bundle)).verify();
        if (trust == null || !mine.getRoot().equals(trust.getRoot())) {
            return out;
        }
        String me = identity.publicKeys().deviceId();
        for (String line : AccountChain.keysLines(bundle)) {
            MemberKeys k = MemberKeys.parse(line);
            if (k != null && identity.getMember().equals(k.getMember()) && !me.equals(k.deviceId())
                    && trust.accepts(k)) {
                out.add(k);
            }
        }
        return out;
    }

    private void addOwnDevices(DocumentCrypto c, String bundle) {
        for (MemberKeys k : ownDevices(bundle)) {
            c.addMember(k);
        }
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
        List<MemberKeys> now = loadMembers(c, documentId).get(member);
        boolean listed = contains(now, confirmed);
        if (!listed && (changedKeys.get(member) == null || !same(changedKeys.get(member), confirmed))) {
            return false;
        }
        if (changed.contains(member)) {
            accept(confirmed);
        }
        return share(c, documentId, member, confirmed);
    }

    private static boolean same(MemberKeys a, MemberKeys b) {
        return a.serialize().equals(b.serialize());
    }

    private static boolean contains(List<MemberKeys> devices, MemberKeys k) {
        if (devices != null) {
            for (MemberKeys d : devices) {
                if (same(d, k)) {
                    return true;
                }
            }
        }
        return false;
    }

    private boolean share(DocumentCrypto c, String documentId, String member, MemberKeys expected)
            throws IOException {
        List<MemberKeys> devices = loadMembers(c, documentId).get(member);
        if (devices == null || devices.isEmpty() || changed.contains(member)
                || expected != null && !contains(devices, expected)) {
            return false;
        }
        // the person asked for this member by name: that, and nothing the server
        // lists, is what puts them on the document's roster
        c.addReader(member, roots.get(member));
        if (rotated.contains(member)) {
            // A replaced device: hand the member's devices every epoch, then start a new
            // one so the retired key's epochs end (see DocumentCrypto's floor).
            java.util.TreeMap<Integer, java.util.Map<String, String>> byEpoch
                    = new java.util.TreeMap<Integer, java.util.Map<String, String>>();
            for (MemberKeys k : devices) {
                for (String line : c.shareHistory(k)) {
                    Integer ep = Integer.valueOf(DocumentCrypto.wrapEpoch(line));
                    java.util.Map<String, String> at = byEpoch.get(ep);
                    if (at == null) {
                        at = new java.util.LinkedHashMap<String, String>();
                        byEpoch.put(ep, at);
                    }
                    // this account's own wraps come back once per device: one of each
                    at.put(DocumentCrypto.wrapRecipient(line) + "/" + DocumentCrypto.wrapDevice(line), line);
                }
            }
            for (java.util.Map.Entry<Integer, java.util.Map<String, String>> e : byEpoch.entrySet()) {
                exchange.store(documentId, e.getKey().intValue(), new ArrayList<String>(e.getValue().values()));
            }
            exchange.store(documentId, c.getEpoch() + 1, c.rotate(Collections.<String>emptyList()));
            rotated.remove(member);
            return true;
        }
        List<String> lines = new ArrayList<String>();
        for (MemberKeys k : devices) {
            lines.add(c.share(k));
        }
        // and this account's own wraps again, which is where the roster is kept
        lines.addAll(c.ownWraps());
        exchange.store(documentId, c.getEpoch(), lines);
        return true;
    }

    /// Rotates to a new epoch without `member`, after the server unshared them.
    public void unshare(DocumentCrypto c, String documentId, String member) throws IOException {
        loadMembers(c, documentId);
        exchange.store(documentId, c.getEpoch() + 1, c.rotate(Collections.singletonList(member)));
    }

    private java.util.Map<String, List<MemberKeys>> loadMembers(DocumentCrypto c, String documentId)
            throws IOException {
        return loadMembers(c, exchange.members(documentId));
    }

    // Every member's devices a key may be wrapped for, by account, from the bundles the
    // server lists; each also goes into `c`. An account's chain decides which of its
    // devices count. One the chain does not vouch for beside one it does is a request
    // nobody approved yet, or a revoked device, and is passed over without a word; an
    // account none of whose devices is vouched for is a keys change (see
    // [#getChangedMembers]).
    private java.util.Map<String, List<MemberKeys>> loadMembers(DocumentCrypto c, List<String> listed) {
        java.util.Map<String, List<MemberKeys>> out = new java.util.HashMap<String, List<MemberKeys>>();
        changed.clear();
        changedKeys.clear();
        changedRoots.clear();
        for (String line : listed) {
            List<MemberKeys> rows = new ArrayList<MemberKeys>();
            String member = null;
            for (String l : AccountChain.keysLines(line)) {
                MemberKeys k = MemberKeys.parse(l);
                if (k != null && (member == null || member.equals(k.getMember()))) {
                    member = k.getMember();
                    rows.add(k);
                }
            }
            if (member == null) {
                continue;
            }
            if (member.equals(identity.getMember())) {
                List<MemberKeys> mine = new ArrayList<MemberKeys>();
                for (MemberKeys k : rows) {
                    if (k.serialize().equals(identity.publicKeys().serialize())) {
                        // this device, which the document already knows
                        pins.check(k);
                        mine.add(k);
                    }
                }
                for (MemberKeys k : ownDevices(line)) {
                    mine.add(k);
                    c.addMember(k);
                }
                out.put(member, mine);
                continue;
            }
            AccountChain.Trust trust = AccountChain.parse(member, AccountChain.chainText(line)).verify();
            List<MemberKeys> vouched = new ArrayList<MemberKeys>();
            for (MemberKeys k : rows) {
                // A hand acceptance after comparing the safety number ([#accept]) stands in
                // for a vouch only on an account with no chain yet (a legacy one): where a
                // chain exists it alone decides, so a revocation always wins over an
                // earlier acceptance.
                if (trust != null ? trust.accepts(k) : pins.matches(k)) {
                    vouched.add(k);
                }
            }
            if (vouched.isEmpty()) {
                // Nothing a device of the member's account vouched for: the server's keys,
                // devices nobody approved yet, or revoked ones. Never pinned, never shared to.
                changed.add(member);
                changedKeys.put(member, rows.get(0));
                continue;
            }
            if (trust == null) {
                put(c, out, member, vouched);
                continue;
            }
            String shared = c.rosterRoot(member);
            if (shared != null && !pins.hasRoot(member)) {
                // a device that never met this reader pins the root the owner shared
                // under, as the document records it, before the server's answer is read
                pins.acceptRoot(member, shared);
            }
            int rootSeen = pins.checkRoot(member, trust.getRoot());
            // the pin is one device key of the account: present, replaced, or neither
            int seen = KeyPins.NEW;
            MemberKeys successor = null;
            for (MemberKeys k : vouched) {
                int s = pins.peek(k);
                if (s == KeyPins.SAME) {
                    seen = s;
                    break;
                }
                if (s == KeyPins.CHANGED) {
                    seen = s;
                    if (successor == null && pins.continues(k)) {
                        successor = k;
                    }
                }
            }
            boolean continues = seen == KeyPins.CHANGED && successor != null;
            if (rootSeen == KeyPins.CHANGED && !continues) {
                changed.add(member);
                changedKeys.put(member, vouched.get(0));
                changedRoots.put(member, trust.getRoot());
                continue;
            }
            if (rootSeen == KeyPins.CHANGED) {
                pins.acceptRoot(member, trust.getRoot());
            }
            roots.put(member, trust.getRoot());
            if (seen == KeyPins.NEW) {
                pins.pin(vouched.get(0));
            } else if (continues) {
                pins.pin(successor);
                if (!rotated.contains(member)) {
                    rotated.add(member);
                }
            } else if (seen == KeyPins.CHANGED && rootSeen == KeyPins.SAME) {
                // other devices of the same account, vouched for under the pinned root
                pins.pin(vouched.get(0));
            } else if (seen == KeyPins.CHANGED) {
                changed.add(member);
                changedKeys.put(member, vouched.get(0));
                continue;
            }
            put(c, out, member, vouched);
        }
        return out;
    }

    private static void put(DocumentCrypto c, java.util.Map<String, List<MemberKeys>> out, String member,
            List<MemberKeys> devices) {
        out.put(member, devices);
        for (MemberKeys k : devices) {
            c.addMember(k);
        }
    }

    /// A member's public keys as the server lists them now -- the device that asked first,
    /// of those the account vouches for -- including keys that differ from the pin (see [#getChangedMembers], refreshed by this call).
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
        List<MemberKeys> k = loadMembers(new DocumentCrypto(documentId, identity), documentId).get(member);
        return k != null && !k.isEmpty() ? k.get(0) : changedKeys.get(member);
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
