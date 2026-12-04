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
    private final Ed25519Signer signer;
    private final byte[] kemPublic;
    private final byte[] kemPrivate;

    private DeviceIdentity(String member, Ed25519Signer signer, byte[] kemPublic, byte[] kemPrivate) {
        this.member = member;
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
        return new DeviceIdentity(member, Ed25519Signer.generate(), kem[0], kem[1]);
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
    public String serialize() {
        return "1\t" + member + "\t" + Base64.encodeNoNewline(signer.seed()) + "\t"
                + Base64.encodeNoNewline(kemPublic) + "\t" + Base64.encodeNoNewline(kemPrivate);
    }

    /// Reads what [#serialize()] wrote.
    ///
    /// #### Parameters
    ///
    /// - `text`: the serialized identity
    ///
    /// #### Returns
    ///
    /// the identity, or null when the text is not one
    public static DeviceIdentity parse(String text) {
        String[] f = Envelope.fields(text, 5);
        if (f == null || !"1".equals(f[0])) {
            return null;
        }
        byte[] seed = Envelope.b64(f[2]);
        byte[] pub = Envelope.b64(f[3]);
        byte[] priv = Envelope.b64(f[4]);
        if (seed == null || seed.length != 32 || pub == null || pub.length != HybridKem.PUBLIC_KEY_BYTES
                || priv == null || priv.length != HybridKem.PRIVATE_KEY_BYTES) {
            return null;
        }
        return new DeviceIdentity(f[1], Ed25519Signer.fromSeed(seed), pub, priv);
    }

    /// Keeps the private keys in the platform's secure storage (keychain, keystore).
    ///
    /// #### Returns
    ///
    /// false when the platform has no secure storage or refused the write
    public boolean store() {
        SecureStorage s = SecureStorage.getInstance();
        return s != null && s.set(STORAGE_ACCOUNT, serialize());
    }
}
