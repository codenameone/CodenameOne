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

/// A composite signature of Ed25519 and ML-DSA-65: a signature is valid only
/// when both halves verify, so it stays secure while either algorithm holds.
///
/// Formats (all fixed size, concatenated without length fields):
///
/// - public key (1984 bytes): `ed25519PublicKey(32) || mlDsaPublicKey(1952)`
/// - private key (4096 bytes): `ed25519Seed(32) || ed25519PublicKey(32) || mlDsaPrivateKey(4032)`
/// - signature (3373 bytes): `ed25519Signature(64) || mlDsaSignature(3309)`
///
/// Both algorithms sign the same domain-separated message
///
/// `M' = "CN1-HybridSignature-Ed25519-MLDSA65-v1" || 0x00 || len(ctx) (1 byte) || ctx || M`
///
/// where `ctx` is the application context (at most 255 bytes, null meaning
/// empty). ML-DSA signs it with an empty ML-DSA context. The label keeps a
/// half from being accepted as a plain Ed25519 or ML-DSA signature over `M`,
/// and binds the pairing, so neither half can be stripped or swapped into
/// another protocol. This is not wire compatible with the IETF composite
/// signature drafts.
public final class HybridSignature {
    /// Public key size in bytes.
    public static final int PUBLIC_KEY_BYTES = 32 + MlDsa65.PUBLIC_KEY_BYTES;
    /// Private key size in bytes.
    public static final int PRIVATE_KEY_BYTES = 64 + MlDsa65.PRIVATE_KEY_BYTES;
    /// Signature size in bytes.
    public static final int SIGNATURE_BYTES = 64 + MlDsa65.SIGNATURE_BYTES;

    private static final String LABEL = "CN1-HybridSignature-Ed25519-MLDSA65-v1";

    private HybridSignature() {
    }

    /// A fresh key pair: `{publicKey, privateKey}`.
    public static byte[][] generateKeyPair() {
        return generateKeyPair(SecureRandom.bytes(32), SecureRandom.bytes(32));
    }

    /// The key pair for an Ed25519 seed and an ML-DSA-65 seed (32 bytes each).
    public static byte[][] generateKeyPair(byte[] ed25519Seed, byte[] mlDsaSeed) {
        if (ed25519Seed == null || ed25519Seed.length != 32) {
            throw new IllegalArgumentException("Ed25519 seed must be 32 bytes");
        }
        byte[] edPk = Ed25519.publicKey(ed25519Seed);
        byte[][] m = MlDsa65.generateKeyPair(mlDsaSeed);
        byte[] pk = new byte[PUBLIC_KEY_BYTES];
        System.arraycopy(edPk, 0, pk, 0, 32);
        System.arraycopy(m[0], 0, pk, 32, MlDsa65.PUBLIC_KEY_BYTES);
        byte[] sk = new byte[PRIVATE_KEY_BYTES];
        System.arraycopy(ed25519Seed, 0, sk, 0, 32);
        System.arraycopy(edPk, 0, sk, 32, 32);
        System.arraycopy(m[1], 0, sk, 64, MlDsa65.PRIVATE_KEY_BYTES);
        return new byte[][] {pk, sk};
    }

    /// Signs `message` under `context` (null for empty). The ML-DSA half is
    /// hedged.
    ///
    /// #### Throws
    ///
    /// - `IllegalArgumentException`: on a wrong key size or a context longer
    ///   than 255 bytes
    public static byte[] sign(byte[] privateKey, byte[] message, byte[] context) {
        if (privateKey == null || privateKey.length != PRIVATE_KEY_BYTES) {
            throw new IllegalArgumentException("hybrid private key must be " + PRIVATE_KEY_BYTES + " bytes");
        }
        byte[] m = encode(message, context);
        if (m == null) {
            throw new IllegalArgumentException("context must be at most 255 bytes");
        }
        byte[] edSeed = slice(privateKey, 0, 32);
        byte[] edSig = Ed25519.sign(edSeed, slice(privateKey, 32, 32), m);
        byte[] mlSig = MlDsa65.sign(slice(privateKey, 64, MlDsa65.PRIVATE_KEY_BYTES), m, null);
        for (int i = 0; i < 32; i++) {
            edSeed[i] = 0;
        }
        byte[] sig = new byte[SIGNATURE_BYTES];
        System.arraycopy(edSig, 0, sig, 0, 64);
        System.arraycopy(mlSig, 0, sig, 64, MlDsa65.SIGNATURE_BYTES);
        return sig;
    }

    /// True only when both the Ed25519 and the ML-DSA-65 halves verify.
    /// Malformed input answers false.
    public static boolean verify(byte[] message, byte[] signature, byte[] publicKey, byte[] context) {
        if (publicKey == null || publicKey.length != PUBLIC_KEY_BYTES
                || signature == null || signature.length != SIGNATURE_BYTES) {
            return false;
        }
        byte[] m = encode(message, context);
        if (m == null) {
            return false;
        }
        boolean ed = Ed25519.verify(m, slice(signature, 0, 64), slice(publicKey, 0, 32));
        boolean ml = MlDsa65.verify(m, slice(signature, 64, MlDsa65.SIGNATURE_BYTES),
                slice(publicKey, 32, MlDsa65.PUBLIC_KEY_BYTES), null);
        return ed & ml;
    }

    private static byte[] encode(byte[] message, byte[] context) {
        int ctxLen = context == null ? 0 : context.length;
        if (ctxLen > 255) {
            return null;
        }
        int msgLen = message == null ? 0 : message.length;
        int labelLen = LABEL.length();
        byte[] out = new byte[labelLen + 2 + ctxLen + msgLen];
        for (int i = 0; i < labelLen; i++) {
            out[i] = (byte) LABEL.charAt(i);
        }
        out[labelLen + 1] = (byte) ctxLen;
        if (ctxLen > 0) {
            System.arraycopy(context, 0, out, labelLen + 2, ctxLen);
        }
        if (msgLen > 0) {
            System.arraycopy(message, 0, out, labelLen + 2 + ctxLen, msgLen);
        }
        return out;
    }

    private static byte[] slice(byte[] b, int off, int len) {
        byte[] r = new byte[len];
        System.arraycopy(b, off, r, 0, len);
        return r;
    }
}
