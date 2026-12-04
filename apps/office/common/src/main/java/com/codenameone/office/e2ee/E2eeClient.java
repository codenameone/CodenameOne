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
    }

    private final DeviceIdentity identity;
    private final Exchange exchange;
    private final KeyPins pins;
    private final List<String> changed = new ArrayList<String>();
    private final List<String> rotated = new ArrayList<String>();
    private final java.util.Map<String, MemberKeys> changedKeys = new java.util.HashMap<String, MemberKeys>();

    /// A client for `identity`, pinning keys in `pins`.
    public E2eeClient(DeviceIdentity identity, Exchange exchange, KeyPins pins) {
        this.identity = identity;
        this.exchange = exchange;
        this.pins = pins;
    }

    /// Publishes this device's public keys.
    public void publish() throws IOException {
        exchange.publish(identity.publicKeys().serialize());
    }

    /// The members whose keys changed since they were pinned, as last seen.
    public List<String> getChangedMembers() {
        return Collections.unmodifiableList(changed);
    }

    /// The pins, for the app to persist.
    public KeyPins getPins() {
        return pins;
    }

    /// Starts a new document's first epoch and stores its wrap.
    public DocumentCrypto create(String documentId) throws IOException {
        DocumentCrypto c = new DocumentCrypto(documentId, identity);
        exchange.store(documentId, 1, c.createFirstEpoch());
        return c;
    }

    /// Opens an existing document: fetches the members' keys and the wraps
    /// addressed to this user. Null when no wrap opens, as for a revoked member.
    public DocumentCrypto open(String documentId) throws IOException {
        DocumentCrypto c = new DocumentCrypto(documentId, identity);
        loadMembers(c, documentId);
        boolean any = false;
        for (String line : exchange.wraps(documentId)) {
            any |= c.acceptWrap(line);
        }
        return any ? c : null;
    }

    /// Shares the current key with `member`, whose published keys must be
    /// fetched first; false when they are missing or changed since pinned.
    public boolean share(DocumentCrypto c, String documentId, String member) throws IOException {
        MemberKeys k = loadMembers(c, documentId).get(member);
        if (k == null || changed.contains(member)) {
            return false;
        }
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
        for (String line : exchange.members(documentId)) {
            MemberKeys k = MemberKeys.parse(line);
            if (k == null) {
                continue;
            }
            int seen = pins.check(k);
            if (seen == KeyPins.CHANGED && pins.continues(k)) {
                pins.accept(k);
                if (!rotated.contains(k.getMember())) {
                    rotated.add(k.getMember());
                }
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
        changed.remove(keys.getMember());
        changedKeys.remove(keys.getMember());
    }
}
