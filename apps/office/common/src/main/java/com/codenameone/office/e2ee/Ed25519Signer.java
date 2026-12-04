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

import com.codename1.security.Ed25519;
import com.codename1.security.SecureRandom;

/// A [Signer] over Ed25519.
public final class Ed25519Signer implements Signer {
    /// The algorithm id of Ed25519 signatures in an envelope.
    public static final int ALGORITHM = 1;

    private final byte[] seed;
    private final byte[] pub;

    private Ed25519Signer(byte[] seed) {
        this.seed = seed;
        this.pub = Ed25519.publicKey(seed);
    }

    /// A signer with a fresh random key.
    ///
    /// #### Returns
    ///
    /// the signer
    public static Ed25519Signer generate() {
        return new Ed25519Signer(SecureRandom.bytes(Ed25519.PRIVATE_KEY_LENGTH));
    }

    /// The signer for a stored private key.
    ///
    /// #### Parameters
    ///
    /// - `seed`: the 32-byte private key
    ///
    /// #### Returns
    ///
    /// the signer
    public static Ed25519Signer fromSeed(byte[] seed) {
        if (seed == null || seed.length != Ed25519.PRIVATE_KEY_LENGTH) {
            throw new IllegalArgumentException("Ed25519 private key must be 32 bytes");
        }
        return new Ed25519Signer(copy(seed));
    }

    /// The private key, for storing on this device only.
    ///
    /// #### Returns
    ///
    /// a copy of the 32-byte private key
    public byte[] seed() {
        return copy(seed);
    }

    @Override
    public int algorithm() {
        return ALGORITHM;
    }

    @Override
    public byte[] publicKey() {
        return copy(pub);
    }

    @Override
    public byte[] sign(byte[] message) {
        return Ed25519.sign(seed, pub, message);
    }

    /// Checks a signature made by any supported algorithm.
    ///
    /// #### Parameters
    ///
    /// - `algorithm`: the algorithm id from the envelope
    /// - `publicKey`: the signer's public key
    /// - `message`: the signed bytes
    /// - `signature`: the signature
    ///
    /// #### Returns
    ///
    /// true only when the algorithm is known and the signature is valid
    public static boolean verify(int algorithm, byte[] publicKey, byte[] message, byte[] signature) {
        if (algorithm != ALGORITHM || publicKey == null || signature == null
                || publicKey.length != Ed25519.PUBLIC_KEY_LENGTH
                || signature.length != Ed25519.SIGNATURE_LENGTH) {
            return false;
        }
        return Ed25519.verify(message, signature, publicKey);
    }

    static byte[] copy(byte[] b) {
        byte[] out = new byte[b.length];
        System.arraycopy(b, 0, out, 0, b.length);
        return out;
    }
}
