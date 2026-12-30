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
package com.codename1.security;

/// A hybrid post-quantum key encapsulation: X25519 and ML-KEM-768 combined, so
/// the shared key stays secret as long as EITHER of them holds.
///
/// #### Construction
///
/// - Public key `pk = pkM || pkX`: the ML-KEM-768 encapsulation key (1184
///   bytes) and an X25519 public key (32 bytes).
/// - Private key `sk = dkM || skX || pkX` (2400 + 32 + 32 bytes).
/// - Encapsulation draws an ephemeral X25519 key `e`, computes
///   `ssX = X25519(e, pkX)` and `ctX = X25519(e, 9)`, and
///   `(ssM, ctM) = ML-KEM-768.Encaps(pkM)`. The ciphertext is `ctM || ctX`.
/// - The key is `HKDF-SHA256(salt = LABEL, ikm = ssM || ssX,
///   info = pkM || pkX || ctM || ctX, L = 32)`, where `LABEL` is the ASCII
///   string `CN1-HybridKem-X25519-MLKEM768-v1`.
///
/// Binding both public keys and both ciphertexts into the derivation follows
/// the X-Wing reasoning (draft-connolly-cfrg-xwing-kem): the X25519 half is
/// not ciphertext-binding on its own, so its transcript goes into the KDF.
/// Unlike X-Wing it binds the ML-KEM transcript too and uses HKDF-SHA256, so
/// it is not wire compatible with X-Wing. Encapsulation refuses a peer key
/// that gives an all-zero X25519 secret (a low order point). Decapsulation does
/// not fail on a bad ciphertext: like ML-KEM it returns a key, one the sender
/// does not have, and the authenticated decryption that uses it fails.
public final class HybridKem {
    /// Public key size in bytes.
    public static final int PUBLIC_KEY_BYTES = MlKem768.ENCAPSULATION_KEY_BYTES + 32;
    /// Private key size in bytes.
    public static final int PRIVATE_KEY_BYTES = MlKem768.DECAPSULATION_KEY_BYTES + 64;
    /// Ciphertext size in bytes.
    public static final int CIPHERTEXT_BYTES = MlKem768.CIPHERTEXT_BYTES + 32;

    private static final String LABEL = "CN1-HybridKem-X25519-MLKEM768-v1";
    private static final int PKM = MlKem768.ENCAPSULATION_KEY_BYTES;
    private static final int DKM = MlKem768.DECAPSULATION_KEY_BYTES;
    private static final int CTM = MlKem768.CIPHERTEXT_BYTES;

    private HybridKem() {
    }

    /// A fresh key pair: `{publicKey, privateKey}`.
    public static byte[][] generateKeyPair() {
        return generateKeyPair(SecureRandom.bytes(32), SecureRandom.bytes(32), SecureRandom.bytes(32));
    }

    /// The key pair for explicit seeds: ML-KEM `d` and `z`, and the X25519
    /// private key `x`.
    public static byte[][] generateKeyPair(byte[] d, byte[] z, byte[] x) {
        byte[][] m = MlKem768.generateKeyPair(d, z);
        byte[] pkX = X25519.publicKey(x);
        byte[] pk = new byte[PUBLIC_KEY_BYTES];
        System.arraycopy(m[0], 0, pk, 0, PKM);
        System.arraycopy(pkX, 0, pk, PKM, 32);
        byte[] sk = new byte[PRIVATE_KEY_BYTES];
        System.arraycopy(m[1], 0, sk, 0, DKM);
        System.arraycopy(x, 0, sk, DKM, 32);
        System.arraycopy(pkX, 0, sk, DKM + 32, 32);
        return new byte[][] {pk, sk};
    }

    /// Encapsulates a fresh key to `publicKey`: `{sharedKey, ciphertext}`.
    public static byte[][] encapsulate(byte[] publicKey) {
        return encapsulate(publicKey, SecureRandom.bytes(32), SecureRandom.bytes(32));
    }

    /// Encapsulation with explicit randomness: the ephemeral X25519 private
    /// key `e` and the ML-KEM message `m`.
    public static byte[][] encapsulate(byte[] publicKey, byte[] e, byte[] m) {
        if (publicKey == null || publicKey.length != PUBLIC_KEY_BYTES) {
            throw new IllegalArgumentException("hybrid public key must be " + PUBLIC_KEY_BYTES + " bytes");
        }
        byte[] pkM = slice(publicKey, 0, PKM);
        byte[] pkX = slice(publicKey, PKM, 32);
        byte[][] km = MlKem768.encapsulate(pkM, m);
        byte[] ctX = X25519.publicKey(e);
        byte[] ssX = checkedX(e, pkX);
        byte[] ct = new byte[CIPHERTEXT_BYTES];
        System.arraycopy(km[1], 0, ct, 0, CTM);
        System.arraycopy(ctX, 0, ct, CTM, 32);
        return new byte[][] {combine(km[0], ssX, pkM, pkX, ct), ct};
    }

    /// Recovers the shared key for `ciphertext` with `privateKey`. A forged or
    /// damaged ciphertext yields an unrelated key, through ML-KEM's implicit
    /// rejection, so the failure shows up when the key is used (an AEAD tag).
    public static byte[] decapsulate(byte[] privateKey, byte[] ciphertext) {
        if (privateKey == null || privateKey.length != PRIVATE_KEY_BYTES) {
            throw new IllegalArgumentException("hybrid private key must be " + PRIVATE_KEY_BYTES + " bytes");
        }
        if (ciphertext == null || ciphertext.length != CIPHERTEXT_BYTES) {
            throw new IllegalArgumentException("hybrid ciphertext must be " + CIPHERTEXT_BYTES + " bytes");
        }
        byte[] dkM = slice(privateKey, 0, DKM);
        byte[] skX = slice(privateKey, DKM, 32);
        byte[] pkX = slice(privateKey, DKM + 32, 32);
        byte[] pkM = slice(dkM, 3 * 384, PKM);
        byte[] ssM = MlKem768.decapsulate(dkM, slice(ciphertext, 0, CTM));
        // Not checked for low order, as encapsulation is: a forged X25519 half must yield an
        // unrelated key, as a forged ML-KEM half does, never an exception. The combined key
        // still rests on ML-KEM's secret and on the whole ciphertext, so an all-zero X25519
        // secret gives the forger nothing.
        byte[] ssX = X25519.sharedSecret(skX, slice(ciphertext, CTM, 32));
        return combine(ssM, ssX, pkM, pkX, ciphertext);
    }

    private static byte[] checkedX(byte[] priv, byte[] pub) {
        byte[] ss = X25519.sharedSecret(priv, pub);
        int acc = 0;
        for (int i = 0; i < 32; i++) {
            acc |= ss[i];
        }
        if (acc == 0) {
            throw new IllegalArgumentException("X25519 peer key has low order");
        }
        return ss;
    }

    private static byte[] combine(byte[] ssM, byte[] ssX, byte[] pkM, byte[] pkX, byte[] ct) {
        byte[] ikm = new byte[64];
        System.arraycopy(ssM, 0, ikm, 0, 32);
        System.arraycopy(ssX, 0, ikm, 32, 32);
        byte[] info = new byte[pkM.length + 32 + ct.length];
        System.arraycopy(pkM, 0, info, 0, pkM.length);
        System.arraycopy(pkX, 0, info, pkM.length, 32);
        System.arraycopy(ct, 0, info, pkM.length + 32, ct.length);
        byte[] salt = new byte[LABEL.length()];
        for (int i = 0; i < salt.length; i++) {
            salt[i] = (byte) LABEL.charAt(i);
        }
        return Hkdf.derive(Hash.SHA256, salt, ikm, info, 32);
    }

    private static byte[] slice(byte[] src, int off, int len) {
        byte[] out = new byte[len];
        System.arraycopy(src, off, out, 0, len);
        return out;
    }
}
