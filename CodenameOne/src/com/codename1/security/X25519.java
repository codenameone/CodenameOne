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

/// X25519 Diffie-Hellman (RFC 7748), in pure Java.
///
/// Private keys are 32 random bytes (clamped here, so any 32 bytes will do);
/// public keys and shared secrets are 32 byte little endian u-coordinates.
///
/// ```java
/// byte[] priv = X25519.generatePrivateKey();
/// byte[] pub = X25519.publicKey(priv);
/// byte[] peerPublic = X25519.publicKey(X25519.generatePrivateKey());
/// byte[] shared = X25519.sharedSecret(priv, peerPublic);
/// ```
///
/// The Montgomery ladder runs a fixed 255 steps with a mask-based conditional
/// swap and a Fermat inversion, so no branch or memory index depends on the
/// scalar. The field arithmetic is the one [Ed25519] uses.
public final class X25519 {
    private static final byte[] BASE = new byte[32];

    static {
        BASE[0] = 9;
    }

    private X25519() {
    }

    /// 32 random bytes from [SecureRandom], usable as a private key.
    public static byte[] generatePrivateKey() {
        return SecureRandom.bytes(32);
    }

    /// The public key `X25519(priv, 9)`.
    public static byte[] publicKey(byte[] privateKey) {
        return scalarMult(privateKey, BASE);
    }

    /// The raw shared secret `X25519(priv, peer)`. Callers that need
    /// contributory behaviour should reject an all-zero result (a low order
    /// peer key); [HybridKem] does.
    public static byte[] sharedSecret(byte[] privateKey, byte[] peerPublicKey) {
        return scalarMult(privateKey, peerPublicKey);
    }

    /// The X25519 function of RFC 7748 section 5: scalar `k`, u-coordinate `u`.
    ///
    /// #### Throws
    ///
    /// - `IllegalArgumentException`: when either input is not 32 bytes
    public static byte[] scalarMult(byte[] k, byte[] u) {
        if (k == null || u == null || k.length != 32 || u.length != 32) {
            throw new IllegalArgumentException("X25519 inputs must be 32 bytes");
        }
        byte[] e = new byte[32];
        System.arraycopy(k, 0, e, 0, 32);
        e[0] &= (byte) 248;
        e[31] &= (byte) 127;
        e[31] |= (byte) 64;

        int[] x1 = Ed25519Math.fe();
        Ed25519Math.fromBytes(x1, u, 0);
        int[] x2 = Ed25519Math.fe();
        Ed25519Math.one(x2);
        int[] z2 = Ed25519Math.fe();
        int[] x3 = Ed25519Math.fe();
        Ed25519Math.copy(x3, x1);
        int[] z3 = Ed25519Math.fe();
        Ed25519Math.one(z3);
        int[] a = Ed25519Math.fe();
        int[] aa = Ed25519Math.fe();
        int[] b = Ed25519Math.fe();
        int[] bb = Ed25519Math.fe();
        int[] ee = Ed25519Math.fe();
        int[] c = Ed25519Math.fe();
        int[] d = Ed25519Math.fe();
        int[] da = Ed25519Math.fe();
        int[] cb = Ed25519Math.fe();
        int[] t = Ed25519Math.fe();
        int[] a24 = Ed25519Math.fe();
        a24[0] = 121665;

        int swap = 0;
        for (int pos = 254; pos >= 0; pos--) {
            int bit = (e[pos >> 3] >> (pos & 7)) & 1;
            swap ^= bit;
            cswap(x2, x3, swap);
            cswap(z2, z3, swap);
            swap = bit;

            Ed25519Math.add(a, x2, z2);
            Ed25519Math.carry(a);
            Ed25519Math.sqr(aa, a);
            Ed25519Math.sub(b, x2, z2);
            Ed25519Math.carry(b);
            Ed25519Math.sqr(bb, b);
            Ed25519Math.sub(ee, aa, bb);
            Ed25519Math.carry(ee);
            Ed25519Math.add(c, x3, z3);
            Ed25519Math.carry(c);
            Ed25519Math.sub(d, x3, z3);
            Ed25519Math.carry(d);
            Ed25519Math.mul(da, d, a);
            Ed25519Math.mul(cb, c, b);
            Ed25519Math.add(t, da, cb);
            Ed25519Math.carry(t);
            Ed25519Math.sqr(x3, t);
            Ed25519Math.sub(t, da, cb);
            Ed25519Math.carry(t);
            Ed25519Math.sqr(t, t);
            Ed25519Math.mul(z3, x1, t);
            Ed25519Math.mul(x2, aa, bb);
            Ed25519Math.mul(t, a24, ee);
            Ed25519Math.add(t, t, aa);
            Ed25519Math.carry(t);
            Ed25519Math.mul(z2, ee, t);
        }
        cswap(x2, x3, swap);
        cswap(z2, z3, swap);

        Ed25519Math.invertFermat(t, z2);
        Ed25519Math.mul(x2, x2, t);
        byte[] out = new byte[32];
        Ed25519Math.toBytes(out, 0, x2);
        return out;
    }

    private static void cswap(int[] f, int[] g, int flag) {
        int mask = -flag;
        for (int i = 0; i < 10; i++) {
            int x = (f[i] ^ g[i]) & mask;
            f[i] ^= x;
            g[i] ^= x;
        }
    }
}
