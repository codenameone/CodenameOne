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

import com.codename1.security.HybridKem;
import com.codename1.security.SecureStorage;
import com.codename1.util.Base64;

/// One device's keys: an Ed25519 signing key and a hybrid KEM key pair. The private
/// halves never leave the device; [#publicKeys()] is what the server publishes.
public final class DeviceIdentity {
    private static final String STORAGE_ACCOUNT = "office.e2ee.identity";

    private final String member;
    private final HybridSigner signer;
    private final boolean migrated;
    private final byte[] kemPublic;
    private final byte[] kemPrivate;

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
        return new MemberKeys(member, signer.algorithm(), signer.publicKey(), Ed25519Signer.copy(kemPublic));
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
        return "2\t" + member + "\t" + Base64.encodeNoNewline(signer.publicKey()) + "\t"
                + Base64.encodeNoNewline(signer.privateKey()) + "\t"
                + Base64.encodeNoNewline(kemPublic) + "\t" + Base64.encodeNoNewline(kemPrivate);
    }

    /// Parses [#serialize()] output, or null. A version 1 identity (Ed25519
    /// signing only) keeps its KEM keys, so wraps already addressed to it
    /// still open, and gets a fresh hybrid signing key; [#isMigrated()] is
    /// then true.
    public static DeviceIdentity parse(String text) {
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
    /// from Ed25519-only) and stored again when needed; null when the platform
    /// has no secure storage.
    public static DeviceIdentity loadOrCreate(String member) {
        SecureStorage s = SecureStorage.getInstance();
        if (s == null) {
            return null;
        }
        DeviceIdentity id = parse(s.get(STORAGE_ACCOUNT));
        if (id == null || !member.equals(id.member)) {
            id = generate(member);
            id.store();
        } else if (id.migrated) {
            id.store();
        }
        return id;
    }

    public boolean store() {
        SecureStorage s = SecureStorage.getInstance();
        return s != null && s.set(STORAGE_ACCOUNT, serialize());
    }
}
