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

/// ML-KEM-768, the module-lattice key encapsulation mechanism of FIPS 203, in
/// pure Java.
///
/// - [#generateKeyPair()] returns `{encapsulationKey, decapsulationKey}`
///   (1184 and 2400 bytes).
/// - [#encapsulate(byte\[\])] returns `{sharedKey, ciphertext}` (32 and 1088
///   bytes) for a peer's encapsulation key.
/// - [#decapsulate(byte\[\], byte\[\])] recovers the 32 byte shared key. A
///   ciphertext that does not decrypt consistently yields a pseudorandom key
///   derived from the secret `z` (implicit rejection) rather than an error.
///
/// The deterministic forms that take the seeds `d`, `z` and the message `m`
/// are the `_internal` functions of the standard, for known-answer tests.
///
/// Arithmetic is on coefficients kept in `[0, q)` with mask-based conditional
/// corrections and Barrett reductions (no `%` or `/` on secret values). The
/// only data-dependent loop is rejection sampling of the public matrix.
public final class MlKem768 {
    /// Encapsulation (public) key size in bytes.
    public static final int ENCAPSULATION_KEY_BYTES = 1184;
    /// Decapsulation (private) key size in bytes.
    public static final int DECAPSULATION_KEY_BYTES = 2400;
    /// Ciphertext size in bytes.
    public static final int CIPHERTEXT_BYTES = 1088;
    /// Shared key size in bytes.
    public static final int SHARED_KEY_BYTES = 32;

    private static final int N = 256;
    private static final int Q = 3329;
    private static final int K = 3;
    private static final int DU = 10;
    private static final int DV = 4;
    private static final int POLY_BYTES = 384;

    private static final int[] ZETAS = new int[128];
    private static final int[] GAMMAS = new int[128];

    static {
        int[] pow = new int[256];
        pow[0] = 1;
        for (int i = 1; i < 256; i++) {
            pow[i] = (pow[i - 1] * 17) % Q;
        }
        for (int i = 0; i < 128; i++) {
            int br = bitRev7(i);
            ZETAS[i] = pow[br];
            GAMMAS[i] = pow[2 * br + 1];
        }
    }

    private MlKem768() {
    }

    private static int bitRev7(int x) {
        int r = 0;
        for (int i = 0; i < 7; i++) {
            r |= ((x >> i) & 1) << (6 - i);
        }
        return r;
    }

    /// A fresh key pair from [SecureRandom]: `{encapsulationKey, decapsulationKey}`.
    public static byte[][] generateKeyPair() {
        return generateKeyPair(SecureRandom.bytes(32), SecureRandom.bytes(32));
    }

    /// ML-KEM.KeyGen_internal: the key pair for the 32 byte seeds `d` and `z`.
    public static byte[][] generateKeyPair(byte[] d, byte[] z) {
        if (d == null || z == null || d.length != 32 || z.length != 32) {
            throw new IllegalArgumentException("ML-KEM seeds must be 32 bytes");
        }
        byte[] seed = new byte[33];
        System.arraycopy(d, 0, seed, 0, 32);
        seed[32] = (byte) K;
        byte[] g = Sha3.hash512(seed);
        byte[] rho = slice(g, 0, 32);
        byte[] sigma = slice(g, 32, 32);
        int[][][] a = matrix(rho);
        int[][] s = new int[K][];
        int[][] e = new int[K][];
        int nonce = 0;
        for (int i = 0; i < K; i++) {
            s[i] = cbd(prf(sigma, nonce++));
            ntt(s[i]);
        }
        for (int i = 0; i < K; i++) {
            e[i] = cbd(prf(sigma, nonce++));
            ntt(e[i]);
        }
        byte[] ek = new byte[ENCAPSULATION_KEY_BYTES];
        for (int i = 0; i < K; i++) {
            int[] t = new int[N];
            for (int j = 0; j < K; j++) {
                mulAcc(t, a[i][j], s[j]);
            }
            addTo(t, e[i]);
            encode(t, 12, ek, i * POLY_BYTES);
        }
        System.arraycopy(rho, 0, ek, K * POLY_BYTES, 32);
        byte[] dk = new byte[DECAPSULATION_KEY_BYTES];
        for (int i = 0; i < K; i++) {
            encode(s[i], 12, dk, i * POLY_BYTES);
        }
        int o = K * POLY_BYTES;
        System.arraycopy(ek, 0, dk, o, ek.length);
        o += ek.length;
        System.arraycopy(Sha3.hash256(ek), 0, dk, o, 32);
        System.arraycopy(z, 0, dk, o + 32, 32);
        return new byte[][] {ek, dk};
    }

    /// Encapsulates a fresh shared key to `ek`: `{sharedKey, ciphertext}`.
    public static byte[][] encapsulate(byte[] ek) {
        return encapsulate(ek, SecureRandom.bytes(32));
    }

    /// ML-KEM.Encaps_internal with the explicit 32 byte randomness `m`.
    ///
    /// #### Throws
    ///
    /// - `IllegalArgumentException`: when `ek` fails the FIPS 203 input check
    ///   (wrong length, or a coefficient that is not reduced mod q)
    public static byte[][] encapsulate(byte[] ek, byte[] m) {
        checkEncapsulationKey(ek);
        if (m == null || m.length != 32) {
            throw new IllegalArgumentException("ML-KEM randomness must be 32 bytes");
        }
        byte[] in = new byte[64];
        System.arraycopy(m, 0, in, 0, 32);
        System.arraycopy(Sha3.hash256(ek), 0, in, 32, 32);
        byte[] g = Sha3.hash512(in);
        byte[] c = encrypt(ek, m, slice(g, 32, 32));
        return new byte[][] {slice(g, 0, 32), c};
    }

    /// ML-KEM.Decaps: the shared key for ciphertext `c` under `dk`. A
    /// ciphertext that was not produced for this key returns an unrelated
    /// pseudorandom key (implicit rejection), never an error.
    ///
    /// #### Throws
    ///
    /// - `IllegalArgumentException`: on wrong lengths or a decapsulation key
    ///   whose embedded hash does not match its encapsulation key
    public static byte[] decapsulate(byte[] dk, byte[] c) {
        if (dk == null || dk.length != DECAPSULATION_KEY_BYTES) {
            throw new IllegalArgumentException("ML-KEM-768 decapsulation key must be 2400 bytes");
        }
        if (c == null || c.length != CIPHERTEXT_BYTES) {
            throw new IllegalArgumentException("ML-KEM-768 ciphertext must be 1088 bytes");
        }
        int o = K * POLY_BYTES;
        byte[] ek = slice(dk, o, ENCAPSULATION_KEY_BYTES);
        byte[] h = slice(dk, o + ENCAPSULATION_KEY_BYTES, 32);
        byte[] z = slice(dk, o + ENCAPSULATION_KEY_BYTES + 32, 32);
        if (!Hmac.constantTimeEquals(h, Sha3.hash256(ek))) {
            throw new IllegalArgumentException("ML-KEM-768 decapsulation key is inconsistent");
        }
        byte[] m = decrypt(dk, c);
        byte[] in = new byte[64];
        System.arraycopy(m, 0, in, 0, 32);
        System.arraycopy(h, 0, in, 32, 32);
        byte[] g = Sha3.hash512(in);
        byte[] key = slice(g, 0, 32);
        byte[] zc = new byte[32 + c.length];
        System.arraycopy(z, 0, zc, 0, 32);
        System.arraycopy(c, 0, zc, 32, c.length);
        byte[] reject = Sha3.shake256(zc, 32);
        byte[] c2 = encrypt(ek, m, slice(g, 32, 32));
        int diff = 0;
        for (int i = 0; i < c.length; i++) {
            diff |= c[i] ^ c2[i];
        }
        // mask is -1 when the ciphertexts differ, 0 when they match
        int mask = -((diff | -diff) >>> 31);
        for (int i = 0; i < 32; i++) {
            key[i] = (byte) (key[i] ^ ((key[i] ^ reject[i]) & mask));
        }
        return key;
    }

    private static void checkEncapsulationKey(byte[] ek) {
        if (ek == null || ek.length != ENCAPSULATION_KEY_BYTES) {
            throw new IllegalArgumentException("ML-KEM-768 encapsulation key must be 1184 bytes");
        }
        int[] p = new int[N];
        byte[] re = new byte[POLY_BYTES];
        for (int i = 0; i < K; i++) {
            decode(ek, i * POLY_BYTES, 12, p);
            for (int j = 0; j < N; j++) {
                p[j] = csubq(p[j]);
            }
            encode(p, 12, re, 0);
            for (int j = 0; j < POLY_BYTES; j++) {
                if (re[j] != ek[i * POLY_BYTES + j]) {
                    throw new IllegalArgumentException("ML-KEM-768 encapsulation key is not reduced");
                }
            }
        }
    }

    private static byte[] encrypt(byte[] ek, byte[] m, byte[] r) {
        int[][] t = new int[K][N];
        for (int i = 0; i < K; i++) {
            decode(ek, i * POLY_BYTES, 12, t[i]);
        }
        int[][][] a = matrix(slice(ek, K * POLY_BYTES, 32));
        int nonce = 0;
        int[][] y = new int[K][];
        for (int i = 0; i < K; i++) {
            y[i] = cbd(prf(r, nonce++));
            ntt(y[i]);
        }
        byte[] c = new byte[CIPHERTEXT_BYTES];
        int[] tmp = new int[N];
        for (int i = 0; i < K; i++) {
            int[] u = new int[N];
            for (int j = 0; j < K; j++) {
                mulAcc(u, a[j][i], y[j]);
            }
            invNtt(u);
            addTo(u, cbd(prf(r, nonce++)));
            for (int j = 0; j < N; j++) {
                tmp[j] = compress(u[j], DU);
            }
            encode(tmp, DU, c, i * 32 * DU);
        }
        int[] e2 = cbd(prf(r, nonce));
        int[] v = new int[N];
        for (int i = 0; i < K; i++) {
            mulAcc(v, t[i], y[i]);
        }
        invNtt(v);
        addTo(v, e2);
        decode(m, 0, 1, tmp);
        for (int j = 0; j < N; j++) {
            tmp[j] = decompress(tmp[j], 1);
        }
        addTo(v, tmp);
        for (int j = 0; j < N; j++) {
            tmp[j] = compress(v[j], DV);
        }
        encode(tmp, DV, c, K * 32 * DU);
        return c;
    }

    private static byte[] decrypt(byte[] dk, byte[] c) {
        int[] w = new int[N];
        int[] s = new int[N];
        int[] u = new int[N];
        for (int i = 0; i < K; i++) {
            decode(c, i * 32 * DU, DU, u);
            for (int j = 0; j < N; j++) {
                u[j] = decompress(u[j], DU);
            }
            ntt(u);
            decode(dk, i * POLY_BYTES, 12, s);
            for (int j = 0; j < N; j++) {
                s[j] = csubq(s[j]);
            }
            mulAcc(w, s, u);
        }
        invNtt(w);
        int[] v = new int[N];
        decode(c, K * 32 * DU, DV, v);
        byte[] m = new byte[32];
        for (int j = 0; j < N; j++) {
            int x = subq(decompress(v[j], DV), w[j]);
            u[j] = compress(x, 1);
        }
        encode(u, 1, m, 0);
        return m;
    }

    // A_hat[i][j] = SampleNTT(rho || j || i)
    private static int[][][] matrix(byte[] rho) {
        int[][][] a = new int[K][K][];
        byte[] seed = new byte[34];
        System.arraycopy(rho, 0, seed, 0, 32);
        for (int i = 0; i < K; i++) {
            for (int j = 0; j < K; j++) {
                seed[32] = (byte) j;
                seed[33] = (byte) i;
                a[i][j] = sampleNtt(seed);
            }
        }
        return a;
    }

    private static int[] sampleNtt(byte[] seed) {
        Sha3 xof = Sha3.newShake128();
        xof.absorb(seed, 0, seed.length);
        int[] f = new int[N];
        byte[] b = new byte[168];
        int j = 0;
        while (j < N) {
            xof.squeeze(b, 0, 168);
            for (int p = 0; p < 168 && j < N; p += 3) {
                int b0 = b[p] & 0xff;
                int b1 = b[p + 1] & 0xff;
                int b2 = b[p + 2] & 0xff;
                int d1 = b0 | ((b1 & 15) << 8);
                int d2 = (b1 >> 4) | (b2 << 4);
                if (d1 < Q) {
                    f[j++] = d1;
                }
                if (d2 < Q && j < N) {
                    f[j++] = d2;
                }
            }
        }
        return f;
    }

    private static byte[] prf(byte[] s, int nonce) {
        byte[] in = new byte[33];
        System.arraycopy(s, 0, in, 0, 32);
        in[32] = (byte) nonce;
        return Sha3.shake256(in, 128);
    }

    // SamplePolyCBD with eta = 2 over 128 bytes
    private static int[] cbd(byte[] b) {
        int[] f = new int[N];
        for (int i = 0; i < N; i++) {
            int bits = (b[i >> 1] & 0xff) >> ((i & 1) << 2);
            int x = (bits & 1) + ((bits >> 1) & 1);
            int y = ((bits >> 2) & 1) + ((bits >> 3) & 1);
            f[i] = subq(x, y);
        }
        return f;
    }

    private static void ntt(int[] f) {
        int k = 1;
        for (int len = 128; len >= 2; len >>= 1) {
            for (int start = 0; start < N; start += 2 * len) {
                int zeta = ZETAS[k++];
                for (int j = start; j < start + len; j++) {
                    int t = reduce(zeta * f[j + len]);
                    f[j + len] = subq(f[j], t);
                    f[j] = addq(f[j], t);
                }
            }
        }
    }

    private static void invNtt(int[] f) {
        int k = 127;
        for (int len = 2; len <= 128; len <<= 1) {
            for (int start = 0; start < N; start += 2 * len) {
                int zeta = ZETAS[k--];
                for (int j = start; j < start + len; j++) {
                    int t = f[j];
                    f[j] = addq(t, f[j + len]);
                    f[j + len] = reduce(zeta * subq(f[j + len], t));
                }
            }
        }
        for (int j = 0; j < N; j++) {
            f[j] = reduce(f[j] * 3303);
        }
    }

    // acc += f o g in the NTT domain (MultiplyNTTs)
    private static void mulAcc(int[] acc, int[] f, int[] g) {
        for (int i = 0; i < 128; i++) {
            int a0 = f[2 * i];
            int a1 = f[2 * i + 1];
            int b0 = g[2 * i];
            int b1 = g[2 * i + 1];
            int c0 = reduce(a0 * b0 + reduce(a1 * b1) * GAMMAS[i]);
            int c1 = reduce(a0 * b1 + a1 * b0);
            acc[2 * i] = addq(acc[2 * i], c0);
            acc[2 * i + 1] = addq(acc[2 * i + 1], c1);
        }
    }

    private static void addTo(int[] f, int[] g) {
        for (int i = 0; i < N; i++) {
            f[i] = addq(f[i], g[i]);
        }
    }

    // x mod q for 0 <= x < 2^31, Barrett with 2^32 / q
    private static int reduce(int x) {
        int t = (int) (((x & 0xffffffffL) * 1290167L) >>> 32);
        return csubq(x - t * Q);
    }

    private static int csubq(int x) {
        int r = x - Q;
        return r + ((r >> 31) & Q);
    }

    private static int addq(int a, int b) {
        return csubq(a + b);
    }

    private static int subq(int a, int b) {
        int r = a - b;
        return r + ((r >> 31) & Q);
    }

    // round(2^d / q * x) mod 2^d, by multiplication rather than division
    private static int compress(int x, int d) {
        long t = ((long) x << d) + (Q >> 1);
        return (int) ((t * 10321340L) >>> 35) & ((1 << d) - 1);
    }

    private static int decompress(int y, int d) {
        return (y * Q + (1 << (d - 1))) >> d;
    }

    private static void encode(int[] f, int d, byte[] out, int off) {
        long acc = 0;
        int bits = 0;
        int o = off;
        for (int i = 0; i < N; i++) {
            acc |= ((long) f[i]) << bits;
            bits += d;
            while (bits >= 8) {
                out[o++] = (byte) acc;
                acc >>>= 8;
                bits -= 8;
            }
        }
    }

    private static void decode(byte[] in, int off, int d, int[] f) {
        long acc = 0;
        int bits = 0;
        int o = off;
        int mask = (1 << d) - 1;
        for (int i = 0; i < N; i++) {
            while (bits < d) {
                acc |= ((long) (in[o++] & 0xff)) << bits;
                bits += 8;
            }
            f[i] = (int) acc & mask;
            acc >>>= d;
            bits -= d;
        }
    }

    private static byte[] slice(byte[] src, int off, int len) {
        byte[] out = new byte[len];
        System.arraycopy(src, off, out, 0, len);
        return out;
    }
}
