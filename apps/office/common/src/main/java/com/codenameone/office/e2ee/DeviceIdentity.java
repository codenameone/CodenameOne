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

import com.codename1.io.Log;
import com.codename1.io.Util;
import com.codename1.security.HybridKem;
import com.codename1.security.SecureStorage;
import com.codename1.ui.CN;
import com.codename1.util.Base64;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/// One device's keys: an Ed25519 signing key and a hybrid KEM key pair. The private
/// halves never leave the device; [#publicKeys()] is what the server publishes.
public final class DeviceIdentity {
    // Where the identities are kept: one entry per member, so a device signed in to two
    // accounts in turn keeps both. The bare name is where every member's identity once went,
    // the one overwriting the other: signing in to a second account threw away the first's
    // keys, and back in that account the device was a stranger to its own documents.
    private static final String STORAGE_ACCOUNT = "office.e2ee.identity";

    /// Receives an identity read from secure storage off the EDT.
    public interface Loaded {
        /// Called on the EDT.
        ///
        /// #### Parameters
        ///
        /// - `id`: the identity, or null when the platform has no secure storage
        void loaded(DeviceIdentity id);
    }

    /// The callers waiting for each member's identity while it is read; touched on the EDT
    /// only, the reading thread hands its result back with callSerially.
    private static final Map<String, List<Loaded>> LOADING = new HashMap<String, List<Loaded>>();
    /// The storage the identity is kept in, or null for the platform's own; for tests.
    private static SecureStorage storageOverride;

    private final String member;
    private final HybridSigner signer;
    private final boolean migrated;
    private final byte[] kemPublic;
    private final byte[] kemPrivate;
    private MemberKeys published;

    private DeviceIdentity(String member, HybridSigner signer, byte[] kemPublic, byte[] kemPrivate,
            boolean migrated) {
        this.member = member;
        this.migrated = migrated;
        this.signer = signer;
        this.kemPublic = kemPublic;
        this.kemPrivate = kemPrivate;
    }

    /// Fresh keys for a member.
    ///
    /// #### Parameters
    ///
    /// - `member`: the member id (the account name), with no tab or newline
    ///
    /// #### Returns
    ///
    /// the identity
    public static DeviceIdentity generate(String member) {
        byte[][] kem = HybridKem.generateKeyPair();
        return new DeviceIdentity(member, HybridSigner.generate(), kem[0], kem[1], false);
    }

    /// The member id.
    ///
    /// #### Returns
    ///
    /// the id
    public String getMember() {
        return member;
    }

    /// The signing key.
    ///
    /// #### Returns
    ///
    /// the signer
    public Signer getSigner() {
        return signer;
    }

    byte[] kemPrivate() {
        return kemPrivate;
    }

    /// The public keys other members wrap document keys for and verify with.
    ///
    /// #### Returns
    ///
    /// the public keys
    public MemberKeys publicKeys() {
        if (published != null) {
            MemberKeys k = MemberKeys.parse(published.serialize());
            if (k != null) {
                return k;
            }
        }
        return new MemberKeys(member, signer.algorithm(), signer.publicKey(), Ed25519Signer.copy(kemPublic));
    }

    /// Makes this device the successor of `previous` (the same member's old device,
    /// or the account's attestation identity): [#publicKeys()] then carries the old key
    /// in a history the old key signed, so members' pins follow the change and what the
    /// old device signed keeps verifying. Store the identity again afterwards.
    ///
    /// #### Parameters
    ///
    /// - `previous`: the identity being replaced
    public void succeed(DeviceIdentity previous) {
        if (!member.equals(previous.member)) {
            throw new IllegalArgumentException("another member");
        }
        MemberKeys mine = new MemberKeys(member, signer.algorithm(), signer.publicKey(), kemPublic);
        published = mine.succeeding(previous.publicKeys(), previous.signer);
    }

    /// The private keys as text, for this device's secure storage only.
    ///
    /// #### Returns
    ///
    /// the serialized identity
    /// True when [#parse] upgraded a stored Ed25519-only identity: the caller
    /// stores it again and republishes [#publicKeys()], since members pinned
    /// the old signing key.
    public boolean isMigrated() {
        return migrated;
    }

    /// The stored form: `2 TAB member TAB signPublic TAB signPrivate TAB kemPublic TAB kemPrivate`.
    public String serialize() {
        if (published != null && !published.retired.isEmpty()) {
            return "3" + serializeKeys() + "\t" + Base64.encodeNoNewline(Envelope.utf8(published.serialize()));
        }
        return "2" + serializeKeys();
    }

    private String serializeKeys() {
        return "\t" + member + "\t" + Base64.encodeNoNewline(signer.publicKey()) + "\t"
                + Base64.encodeNoNewline(signer.privateKey()) + "\t"
                + Base64.encodeNoNewline(kemPublic) + "\t" + Base64.encodeNoNewline(kemPrivate);
    }

    /// Parses [#serialize()] output, or null. A version 1 identity (Ed25519
    /// signing only) keeps its KEM keys, so wraps already addressed to it
    /// still open, and gets a fresh hybrid signing key; [#isMigrated()] is
    /// then true.
    public static DeviceIdentity parse(String text) {
        String[] v3 = Envelope.fields(text, 7);
        if (v3 != null && "3".equals(v3[0])) {
            int cut = text.lastIndexOf('\t');
            DeviceIdentity id = parse("2" + text.substring(1, cut));
            byte[] hist = Envelope.b64(v3[6]);
            MemberKeys k = hist == null ? null : MemberKeys.parse(Envelope.text(hist));
            if (id == null || k == null || !k.verifyHistory()
                    || !k.serializeBase().equals(new MemberKeys(id.member, id.signer.algorithm(),
                            id.signer.publicKey(), id.kemPublic).serializeBase())) {
                return id;
            }
            id.published = k;
            return id;
        }
        String[] v2 = Envelope.fields(text, 6);
        if (v2 != null && "2".equals(v2[0])) {
            HybridSigner signer = HybridSigner.fromKeys(Envelope.b64(v2[2]), Envelope.b64(v2[3]));
            byte[] pub = Envelope.b64(v2[4]);
            byte[] priv = Envelope.b64(v2[5]);
            if (signer == null || !kemOk(pub, priv)) {
                return null;
            }
            return new DeviceIdentity(v2[1], signer, pub, priv, false);
        }
        String[] f = Envelope.fields(text, 5);
        if (f == null || !"1".equals(f[0])) {
            return null;
        }
        byte[] seed = Envelope.b64(f[2]);
        byte[] pub = Envelope.b64(f[3]);
        byte[] priv = Envelope.b64(f[4]);
        if (seed == null || seed.length != 32 || !kemOk(pub, priv)) {
            return null;
        }
        return new DeviceIdentity(f[1], HybridSigner.generate(), pub, priv, true);
    }

    private static boolean kemOk(byte[] pub, byte[] priv) {
        return pub != null && pub.length == HybridKem.PUBLIC_KEY_BYTES
                && priv != null && priv.length == HybridKem.PRIVATE_KEY_BYTES;
    }

    /// The identity kept in secure storage for `member`, created (or migrated
    /// from Ed25519-only) and stored again when needed; null when there is no
    /// secure storage to keep a new one in: a platform without it, or a keychain
    /// that refuses the write.
    public static DeviceIdentity loadOrCreate(String member) {
        SecureStorage s = storage();
        if (s == null) {
            return null;
        }
        DeviceIdentity id = parse(s.get(slot(member)));
        if (id == null || !member.equals(id.member)) {
            // kept by a build that had one entry for every member: still this member's, it
            // moves to its own entry and goes on being this device's identity. The old entry
            // goes once the move is kept -- left, it would hold a private key nothing reads
            // for good, and answer again for this member if its own entry were ever lost
            DeviceIdentity shared = parse(s.get(STORAGE_ACCOUNT));
            if (shared != null && member.equals(shared.member)) {
                if (shared.store()) {
                    s.remove(STORAGE_ACCOUNT);
                }
                return shared;
            }
            id = generate(member);
            // keys this device cannot keep are worse than none: they are published as this
            // device's, documents are sealed for them, and the next start makes others that
            // open none of it. Unkept, the device has no identity, and says so
            if (!id.store()) {
                return null;
            }
        } else if (id.migrated) {
            id.store();
        }
        return id;
    }

    public boolean store() {
        SecureStorage s = storage();
        return s != null && s.set(slot(member), serialize());
    }

    /// Forgets the identity kept for `member`, after its account was deleted. Signing out keeps
    /// it: the device is still that account's, approved, when it signs in again.
    ///
    /// The entry is the device's identity for that address wherever it is used, so a Google
    /// Drive or OneDrive account with the same address loses it too, and its encrypted sessions
    /// make it a new device. Kept instead, the deleted account's private keys would stay on the
    /// device for good, and an account registered again under the address would start out with
    /// them. Secure storage may ask the person first, so call it off the EDT.
    ///
    /// #### Parameters
    ///
    /// - `member`: the deleted account
    public static void forget(String member) {
        SecureStorage s = storage();
        if (s == null) {
            return;
        }
        s.remove(slot(member));
        DeviceIdentity shared = parse(s.get(STORAGE_ACCOUNT));
        if (shared != null && member.equals(shared.member)) {
            s.remove(STORAGE_ACCOUNT);
        }
    }

    private static String slot(String member) {
        return STORAGE_ACCOUNT + "." + member;
    }

    private static SecureStorage storage() {
        SecureStorage o = storageOverride;
        return o != null ? o : SecureStorage.getInstance();
    }

    /// Replaces the secure storage identities are kept in; for tests. Call it on the EDT
    /// before any identity is read.
    ///
    /// #### Parameters
    ///
    /// - `s`: the storage, or null for the platform's own
    public static void useStorage(SecureStorage s) {
        storageOverride = s;
    }

    /// Reads (or creates) the identity for `member` on a background thread, because secure
    /// storage may block on a prompt (the macOS keychain asks the person), and hands it to
    /// `done` on the EDT. Callers asking while a read for the same member is under way are
    /// queued and answered by that read. Call on the EDT.
    ///
    /// #### Parameters
    ///
    /// - `member`: the member id
    /// - `done`: receives the identity, or null when there is no secure storage
    public static void loadOrCreateLater(final String member, Loaded done) {
        List<Loaded> waiting = LOADING.get(member);
        if (waiting != null) {
            waiting.add(done);
            return;
        }
        waiting = new ArrayList<Loaded>();
        waiting.add(done);
        LOADING.put(member, waiting);
        CN.startThread(() -> {
            DeviceIdentity id = null;
            try {
                id = loadOrCreate(member);
            } catch (RuntimeException ex) {
                Log.e(ex);
            } finally {
                // answered whatever happened, an Error included: whoever asked is never left
                // waiting for an answer that does not come
                final DeviceIdentity loaded = id;
                CN.callSerially(() -> {
                    List<Loaded> all = LOADING.remove(member);
                    for (int i = 0; all != null && i < all.size(); i++) {
                        all.get(i).loaded(loaded);
                    }
                });
            }
        }, "office-identity").start();
    }

    /// [#loadOrCreate(String)] for a caller that needs the answer before it goes on. On the
    /// EDT the read happens on a background thread while the EDT keeps painting and serving
    /// events ([CN#invokeAndBlock(Runnable)]), so a keychain prompt never freezes the window;
    /// off the EDT it reads in place.
    ///
    /// #### Parameters
    ///
    /// - `member`: the member id
    ///
    /// #### Returns
    ///
    /// the identity, or null when the platform has no secure storage
    public static DeviceIdentity loadOrCreateWaiting(String member) {
        if (!CN.isEdt()) {
            return loadOrCreate(member);
        }
        final DeviceIdentity[] out = new DeviceIdentity[1];
        // written and read on the EDT only: the answer arrives through callSerially, which
        // invokeAndBlock keeps serving
        final boolean[] done = new boolean[1];
        loadOrCreateLater(member, id -> {
            out[0] = id;
            done[0] = true;
        });
        while (!done[0]) {
            CN.invokeAndBlock(() -> Util.sleep(20));
        }
        return out[0];
    }
}
