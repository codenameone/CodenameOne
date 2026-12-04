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

import com.codename1.security.HybridSignature;

/// The device signing key: Ed25519 and ML-DSA-65 composed by
/// [HybridSignature], so a sealed envelope stays unforgeable while either
/// algorithm holds. [#verify] still accepts the older Ed25519-only id, but an
/// envelope must name the algorithm its sender's published keys declare, so a
/// hybrid member cannot be downgraded to Ed25519 alone.
public final class HybridSigner implements Signer {
    /// The algorithm id written into envelopes.
    public static final int ALGORITHM = 2;

    private static final byte[] CONTEXT = {'c', 'n', '1', 'o', 'f', 'f', 'i', 'c', 'e', '-', 'e', '2', 'e', 'e'};

    private final byte[] priv;
    private final byte[] pub;

    private HybridSigner(byte[] pub, byte[] priv) {
        this.pub = pub;
        this.priv = priv;
    }

    /// A fresh key pair.
    public static HybridSigner generate() {
        byte[][] kp = HybridSignature.generateKeyPair();
        return new HybridSigner(kp[0], kp[1]);
    }

    /// Restores a signer from its stored keys; null when either has the wrong size.
    public static HybridSigner fromKeys(byte[] publicKey, byte[] privateKey) {
        if (publicKey == null || privateKey == null || publicKey.length != HybridSignature.PUBLIC_KEY_BYTES
                || privateKey.length != HybridSignature.PRIVATE_KEY_BYTES) {
            return null;
        }
        return new HybridSigner(Ed25519Signer.copy(publicKey), Ed25519Signer.copy(privateKey));
    }

    byte[] privateKey() {
        return Ed25519Signer.copy(priv);
    }

    @Override
    public int algorithm() {
        return ALGORITHM;
    }

    @Override
    public byte[] publicKey() {
        return Ed25519Signer.copy(pub);
    }

    @Override
    public byte[] sign(byte[] message) {
        return HybridSignature.sign(priv, message, CONTEXT);
    }

    /// Verifies a signature of either supported algorithm id.
    public static boolean verify(int algorithm, byte[] publicKey, byte[] message, byte[] signature) {
        if (algorithm == Ed25519Signer.ALGORITHM) {
            return Ed25519Signer.verify(algorithm, publicKey, message, signature);
        }
        if (algorithm != ALGORITHM || publicKey == null || signature == null || message == null) {
            return false;
        }
        return HybridSignature.verify(message, signature, publicKey, CONTEXT);
    }
}
