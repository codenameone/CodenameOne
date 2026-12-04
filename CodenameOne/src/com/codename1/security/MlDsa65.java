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

/// ML-DSA-65, the module-lattice digital signature algorithm of FIPS 204, in
/// pure Java.
///
/// - [#generateKeyPair()] returns `{publicKey, privateKey}` (1952 and 4032
///   bytes); [#generateKeyPair(byte\[\])] derives the pair from a 32 byte seed.
/// - [#sign(byte\[\], byte\[\], byte\[\])] produces a 3309 byte hedged
///   signature (fresh randomness mixed with the key),
///   [#signDeterministic(byte\[\], byte\[\], byte\[\])] the deterministic
///   variant, and [#sign(byte\[\], byte\[\], byte\[\], byte\[\])] takes the
///   32 byte `rnd` explicitly.
/// - [#verify(byte\[\], byte\[\], byte\[\], byte\[\])] checks a signature.
///
/// This is "pure" ML-DSA with a context string of up to 255 bytes (the
/// message signed is `0 || len(ctx) || ctx || M`); HashML-DSA and external mu
/// are not provided.
///
/// Coefficients are kept in `[0, q)`. Reduction uses the shape of
/// `q = 2^23 - 2^13 + 1` (shifts and adds, then masked corrections), and the
/// rounding functions use the multiply-shift forms of the reference
/// implementation, so no secret value meets `%` or `/`. The loops whose
/// length depends on data are the rejection samplers and the signing loop's
/// restart, whose count reveals nothing about the key.
public final class MlDsa65 {
    /// Public key size in bytes.
    public static final int PUBLIC_KEY_BYTES = 1952;
    /// Private key size in bytes.
    public static final int PRIVATE_KEY_BYTES = 4032;
    /// Signature size in bytes.
    public static final int SIGNATURE_BYTES = 3309;
    /// Key generation seed size in bytes.
    public static final int SEED_BYTES = 32;

    private static final int N = 256;
    private static final int Q = 8380417;
    private static final int D = 13;
    private static final int K = 6;
    private static final int L = 5;
    private static final int ETA = 4;
    private static final int TAU = 49;
    private static final int BETA = 196;
    private static final int GAMMA1 = 1 << 19;
    private static final int GAMMA2 = (Q - 1) / 32;
    private static final int OMEGA = 55;
    private static final int CT_BYTES = 48;
    private static final int T1_BYTES = 320;
    private static final int ETA_BYTES = 128;
    private static final int T0_BYTES = 416;
    private static final int Z_BYTES = 640;
    private static final int W1_BYTES = 128;
    private static final int INV_N = 8347681;

    private static final int[] ZETAS = new int[N];

    static {
        for (int k = 0; k < N; k++) {
            int br = 0;
            for (int b = 0; b < 8; b++) {
                br |= ((k >> b) & 1) << (7 - b);
            }
            long z = 1;
            long base = 1753;
            int e = br;
            while (e > 0) {
                if ((e & 1) != 0) {
                    z = z * base % Q;
                }
                base = base * base % Q;
                e >>= 1;
            }
            ZETAS[k] = (int) z;
        }
    }

    private MlDsa65() {
    }

    /// A fresh key pair: `{publicKey, privateKey}`.
    public static byte[][] generateKeyPair() {
        return generateKeyPair(SecureRandom.bytes(SEED_BYTES));
    }

    /// The key pair for a 32 byte seed (ML-DSA.KeyGen_internal):
    /// `{publicKey, privateKey}`.
    ///
    /// #### Throws
    ///
    /// - `IllegalArgumentException`: if the seed is not 32 bytes
    public static byte[][] generateKeyPair(byte[] seed) {
        if (seed == null || seed.length != SEED_BYTES) {
            throw new IllegalArgumentException("ML-DSA seed must be 32 bytes");
        }
        byte[] ex = shake256(new byte[][] {seed, new byte[] {(byte) K, (byte) L}}, 128);
        byte[] rho = slice(ex, 0, 32);
        byte[] rhoP = slice(ex, 32, 64);
        byte[] key = slice(ex, 96, 32);
        int[][][] a = expandA(rho);
        int[][] s1 = new int[L][];
        int[][] s2 = new int[K][];
        for (int r = 0; r < L; r++) {
            s1[r] = boundedPoly(rhoP, r);
        }
        for (int r = 0; r < K; r++) {
            s2[r] = boundedPoly(rhoP, r + L);
        }
        int[][] s1h = nttVec(s1);
        byte[] pk = new byte[PUBLIC_KEY_BYTES];
        byte[] sk = new byte[PRIVATE_KEY_BYTES];
        System.arraycopy(rho, 0, pk, 0, 32);
        System.arraycopy(rho, 0, sk, 0, 32);
        System.arraycopy(key, 0, sk, 32, 32);
        int t0Off = 128 + (L + K) * ETA_BYTES;
        for (int i = 0; i < K; i++) {
            int[] t = mulRow(a[i], s1h);
            invNtt(t);
            int[] t1 = new int[N];
            int[] t0 = new int[N];
            for (int j = 0; j < N; j++) {
                int v = addQ(t[j], s2[i][j]);
                int hi = (v + (1 << (D - 1)) - 1) >> D;
                t1[j] = hi;
                t0[j] = (1 << (D - 1)) - (v - (hi << D));
            }
            pack(t1, 10, pk, 32 + i * T1_BYTES);
            pack(t0, 13, sk, t0Off + i * T0_BYTES);
        }
        for (int i = 0; i < L; i++) {
            packEta(s1[i], sk, 128 + i * ETA_BYTES);
        }
        for (int i = 0; i < K; i++) {
            packEta(s2[i], sk, 128 + (L + i) * ETA_BYTES);
        }
        byte[] tr = shake256(new byte[][] {pk}, 64);
        System.arraycopy(tr, 0, sk, 64, 64);
        wipe(ex);
        wipe(rhoP);
        wipe(key);
        return new byte[][] {pk, sk};
    }

    /// A hedged signature of `message` under `context` (null for the empty
    /// context), with fresh randomness.
    public static byte[] sign(byte[] privateKey, byte[] message, byte[] context) {
        return sign(privateKey, message, context, SecureRandom.bytes(32));
    }

    /// The deterministic signature of `message` under `context` (null for
    /// empty): `rnd` is 32 zero bytes.
    public static byte[] signDeterministic(byte[] privateKey, byte[] message, byte[] context) {
        return sign(privateKey, message, context, new byte[32]);
    }

    /// A signature with the 32 byte randomness `rnd` given explicitly, for
    /// known-answer tests.
    ///
    /// #### Throws
    ///
    /// - `IllegalArgumentException`: on a wrong key or `rnd` size, or a
    ///   context longer than 255 bytes
    public static byte[] sign(byte[] privateKey, byte[] message, byte[] context, byte[] rnd) {
        if (privateKey == null || privateKey.length != PRIVATE_KEY_BYTES) {
            throw new IllegalArgumentException("ML-DSA private key must be " + PRIVATE_KEY_BYTES + " bytes");
        }
        if (rnd == null || rnd.length != 32) {
            throw new IllegalArgumentException("ML-DSA rnd must be 32 bytes");
        }
        byte[] prefix = contextPrefix(context);
        if (prefix == null) {
            throw new IllegalArgumentException("ML-DSA context must be at most 255 bytes");
        }
        byte[] msg = message == null ? new byte[0] : message;
        byte[] key = slice(privateKey, 32, 32);
        int[][] s1h = new int[L][];
        int[][] s2h = new int[K][];
        int[][] t0h = new int[K][];
        for (int i = 0; i < L; i++) {
            s1h[i] = unpackEta(privateKey, 128 + i * ETA_BYTES);
            ntt(s1h[i]);
        }
        for (int i = 0; i < K; i++) {
            s2h[i] = unpackEta(privateKey, 128 + (L + i) * ETA_BYTES);
            ntt(s2h[i]);
            int[] t0 = unpack(privateKey, 128 + (L + K) * ETA_BYTES + i * T0_BYTES, 13);
            for (int j = 0; j < N; j++) {
                t0[j] = subQ(1 << (D - 1), t0[j]);
            }
            ntt(t0);
            t0h[i] = t0;
        }
        int[][][] a = expandA(slice(privateKey, 0, 32));
        byte[] mu = shake256(new byte[][] {slice(privateKey, 64, 64), prefix, msg}, 64);
        byte[] rhoPP = shake256(new byte[][] {key, rnd, mu}, 64);
        int kappa = 0;
        byte[] sig = null;
        while (sig == null) {
            sig = attempt(a, s1h, s2h, t0h, mu, rhoPP, kappa);
            kappa += L;
        }
        wipe(key);
        wipe(rhoPP);
        return sig;
    }

    /// One iteration of the signing loop; null when it is rejected.
    private static byte[] attempt(int[][][] a, int[][] s1h, int[][] s2h, int[][] t0h,
            byte[] mu, byte[] rhoPP, int kappa) {
        int[][] y = new int[L][];
        for (int r = 0; r < L; r++) {
            int nonce = kappa + r;
            byte[] buf = shake256(new byte[][] {rhoPP, new byte[] {(byte) nonce, (byte) (nonce >> 8)}}, Z_BYTES);
            int[] p = unpack(buf, 0, 20);
            for (int j = 0; j < N; j++) {
                p[j] = subQ(GAMMA1, p[j]);
            }
            y[r] = p;
        }
        int[][] yh = nttVec(y);
        int[][] w = new int[K][];
        byte[] w1enc = new byte[K * W1_BYTES];
        int[] w1 = new int[N];
        for (int i = 0; i < K; i++) {
            w[i] = mulRow(a[i], yh);
            invNtt(w[i]);
            for (int j = 0; j < N; j++) {
                w1[j] = highBits(w[i][j]);
            }
            pack(w1, 4, w1enc, i * W1_BYTES);
        }
        byte[] ct = shake256(new byte[][] {mu, w1enc}, CT_BYTES);
        int[] ch = sampleInBall(ct);
        ntt(ch);
        int bad = 0;
        int[][] z = new int[L][];
        for (int i = 0; i < L; i++) {
            int[] cs1 = mulPoly(ch, s1h[i]);
            invNtt(cs1);
            for (int j = 0; j < N; j++) {
                cs1[j] = addQ(y[i][j], cs1[j]);
            }
            bad |= normExceeds(cs1, GAMMA1 - BETA);
            z[i] = cs1;
        }
        if (bad != 0) {
            return null;
        }
        int hints = 0;
        int[][] h = new int[K][N];
        for (int i = 0; i < K; i++) {
            int[] cs2 = mulPoly(ch, s2h[i]);
            invNtt(cs2);
            int[] ct0 = mulPoly(ch, t0h[i]);
            invNtt(ct0);
            for (int j = 0; j < N; j++) {
                int r = subQ(w[i][j], cs2[j]);
                int r0 = lowBits(r);
                int m = r0 >> 31;
                bad |= (GAMMA2 - BETA - 1 - ((r0 ^ m) - m)) >> 31;
                int hb = highBits(r) ^ highBits(addQ(r, ct0[j]));
                int bit = (hb | -hb) >>> 31;
                h[i][j] = bit;
                hints += bit;
            }
            bad |= normExceeds(ct0, GAMMA2);
        }
        if (bad != 0 || hints > OMEGA) {
            return null;
        }
        byte[] sig = new byte[SIGNATURE_BYTES];
        System.arraycopy(ct, 0, sig, 0, CT_BYTES);
        for (int i = 0; i < L; i++) {
            for (int j = 0; j < N; j++) {
                z[i][j] = subQ(GAMMA1, z[i][j]);
            }
            pack(z[i], 20, sig, CT_BYTES + i * Z_BYTES);
        }
        int idx = 0;
        int hOff = CT_BYTES + L * Z_BYTES;
        for (int i = 0; i < K; i++) {
            for (int j = 0; j < N; j++) {
                if (h[i][j] != 0) {
                    sig[hOff + idx] = (byte) j;
                    idx++;
                }
            }
            sig[hOff + OMEGA + i] = (byte) idx;
        }
        return sig;
    }

    /// Verifies `signature` over `message` under `context` (null for the
    /// empty context). Malformed input of any kind answers false.
    public static boolean verify(byte[] message, byte[] signature, byte[] publicKey, byte[] context) {
        if (publicKey == null || publicKey.length != PUBLIC_KEY_BYTES
                || signature == null || signature.length != SIGNATURE_BYTES) {
            return false;
        }
        byte[] prefix = contextPrefix(context);
        if (prefix == null) {
            return false;
        }
        int[][] h = decodeHints(signature);
        if (h == null) {
            return false;
        }
        int[][] z = new int[L][];
        for (int i = 0; i < L; i++) {
            int[] p = unpack(signature, CT_BYTES + i * Z_BYTES, 20);
            for (int j = 0; j < N; j++) {
                p[j] = subQ(GAMMA1, p[j]);
            }
            if (normExceeds(p, GAMMA1 - BETA) != 0) {
                return false;
            }
            ntt(p);
            z[i] = p;
        }
        byte[] msg = message == null ? new byte[0] : message;
        byte[] tr = shake256(new byte[][] {publicKey}, 64);
        byte[] mu = shake256(new byte[][] {tr, prefix, msg}, 64);
        byte[] ct = slice(signature, 0, CT_BYTES);
        int[] ch = sampleInBall(ct);
        ntt(ch);
        int[][][] a = expandA(slice(publicKey, 0, 32));
        byte[] w1enc = new byte[K * W1_BYTES];
        for (int i = 0; i < K; i++) {
            int[] w = mulRow(a[i], z);
            int[] t1 = unpack(publicKey, 32 + i * T1_BYTES, 10);
            for (int j = 0; j < N; j++) {
                t1[j] = t1[j] << D;
            }
            ntt(t1);
            for (int j = 0; j < N; j++) {
                w[j] = subQ(w[j], mulQ(ch[j], t1[j]));
            }
            invNtt(w);
            for (int j = 0; j < N; j++) {
                w[j] = useHint(h[i][j], w[j]);
            }
            pack(w, 4, w1enc, i * W1_BYTES);
        }
        byte[] ct2 = shake256(new byte[][] {mu, w1enc}, CT_BYTES);
        int diff = 0;
        for (int i = 0; i < CT_BYTES; i++) {
            diff |= ct[i] ^ ct2[i];
        }
        return diff == 0;
    }

    private static int[][] decodeHints(byte[] signature) {
        int hOff = CT_BYTES + L * Z_BYTES;
        int[][] h = new int[K][N];
        int idx = 0;
        for (int i = 0; i < K; i++) {
            int end = signature[hOff + OMEGA + i] & 0xff;
            if (end < idx || end > OMEGA) {
                return null;
            }
            int first = idx;
            while (idx < end) {
                int pos = signature[hOff + idx] & 0xff;
                if (idx > first && (signature[hOff + idx - 1] & 0xff) >= pos) {
                    return null;
                }
                h[i][pos] = 1;
                idx++;
            }
        }
        for (int i = idx; i < OMEGA; i++) {
            if (signature[hOff + i] != 0) {
                return null;
            }
        }
        return h;
    }

    private static byte[] contextPrefix(byte[] context) {
        int len = context == null ? 0 : context.length;
        if (len > 255) {
            return null;
        }
        byte[] p = new byte[2 + len];
        p[1] = (byte) len;
        if (len > 0) {
            System.arraycopy(context, 0, p, 2, len);
        }
        return p;
    }

    /// `x mod q` for `0 <= x < 2^47`, branch free, from `2^23 = 2^13 - 1 (mod q)`.
    private static int reduce(long x) {
        long v = (x >>> 23) * 8191 + (x & 0x7fffff);
        v = (v >>> 23) * 8191 + (v & 0x7fffff);
        v = (v >>> 23) * 8191 + (v & 0x7fffff);
        int r = (int) v - Q;
        r += (r >> 31) & Q;
        r -= Q;
        r += (r >> 31) & Q;
        return r;
    }

    private static int mulQ(int a, int b) {
        return reduce((long) a * b);
    }

    private static int addQ(int a, int b) {
        int r = a + b - Q;
        return r + ((r >> 31) & Q);
    }

    private static int subQ(int a, int b) {
        int r = a - b;
        return r + ((r >> 31) & Q);
    }

    /// Nonzero when some centered coefficient has magnitude `>= bound`.
    private static int normExceeds(int[] p, int bound) {
        int bad = 0;
        for (int j = 0; j < N; j++) {
            int c = p[j] - ((((Q - 1) / 2 - p[j]) >> 31) & Q);
            int m = c >> 31;
            bad |= (bound - 1 - ((c ^ m) - m)) >> 31;
        }
        return bad;
    }

    /// The reference implementation's decompose for `gamma2 = (q-1)/32`,
    /// `a` in `[0, q)`.
    private static int highBits(int a) {
        int a1 = (a + 127) >> 7;
        a1 = (a1 * 1025 + (1 << 21)) >> 22;
        return a1 & 15;
    }

    private static int lowBits(int a) {
        int a0 = a - highBits(a) * 2 * GAMMA2;
        a0 -= (((Q - 1) / 2 - a0) >> 31) & Q;
        return a0;
    }

    private static int useHint(int hint, int a) {
        int a1 = highBits(a);
        if (hint == 0) {
            return a1;
        }
        return lowBits(a) > 0 ? (a1 + 1) & 15 : (a1 - 1) & 15;
    }

    private static void ntt(int[] w) {
        int m = 0;
        for (int len = 128; len >= 1; len >>= 1) {
            for (int start = 0; start < N; start += 2 * len) {
                m++;
                int z = ZETAS[m];
                for (int j = start; j < start + len; j++) {
                    int t = mulQ(z, w[j + len]);
                    w[j + len] = subQ(w[j], t);
                    w[j] = addQ(w[j], t);
                }
            }
        }
    }

    private static void invNtt(int[] w) {
        int m = N;
        for (int len = 1; len < N; len <<= 1) {
            for (int start = 0; start < N; start += 2 * len) {
                m--;
                int z = Q - ZETAS[m];
                for (int j = start; j < start + len; j++) {
                    int t = w[j];
                    w[j] = addQ(t, w[j + len]);
                    w[j + len] = mulQ(z, subQ(t, w[j + len]));
                }
            }
        }
        for (int j = 0; j < N; j++) {
            w[j] = mulQ(w[j], INV_N);
        }
    }

    private static int[][] nttVec(int[][] v) {
        int[][] out = new int[v.length][];
        for (int i = 0; i < v.length; i++) {
            int[] p = new int[N];
            System.arraycopy(v[i], 0, p, 0, N);
            ntt(p);
            out[i] = p;
        }
        return out;
    }

    private static int[] mulPoly(int[] a, int[] b) {
        int[] r = new int[N];
        for (int j = 0; j < N; j++) {
            r[j] = mulQ(a[j], b[j]);
        }
        return r;
    }

    private static int[] mulRow(int[][] row, int[][] v) {
        int[] acc = new int[N];
        for (int s = 0; s < v.length; s++) {
            for (int j = 0; j < N; j++) {
                acc[j] = addQ(acc[j], mulQ(row[s][j], v[s][j]));
            }
        }
        return acc;
    }

    private static int[][][] expandA(byte[] rho) {
        int[][][] a = new int[K][L][];
        byte[] seed = new byte[34];
        System.arraycopy(rho, 0, seed, 0, 32);
        byte[] buf = new byte[168];
        for (int r = 0; r < K; r++) {
            for (int s = 0; s < L; s++) {
                seed[32] = (byte) s;
                seed[33] = (byte) r;
                Sha3 xof = Sha3.newShake128();
                xof.absorb(seed, 0, 34);
                int[] p = new int[N];
                int n = 0;
                while (n < N) {
                    xof.squeeze(buf, 0, 168);
                    for (int i = 0; i < 168 && n < N; i += 3) {
                        int c = (buf[i] & 0xff) | ((buf[i + 1] & 0xff) << 8) | ((buf[i + 2] & 0x7f) << 16);
                        if (c < Q) {
                            p[n] = c;
                            n++;
                        }
                    }
                }
                a[r][s] = p;
            }
        }
        return a;
    }

    private static int[] boundedPoly(byte[] rhoP, int nonce) {
        byte[] seed = new byte[66];
        System.arraycopy(rhoP, 0, seed, 0, 64);
        seed[64] = (byte) nonce;
        seed[65] = (byte) (nonce >> 8);
        Sha3 xof = Sha3.newShake256();
        xof.absorb(seed, 0, 66);
        byte[] buf = new byte[136];
        int[] p = new int[N];
        int n = 0;
        while (n < N) {
            xof.squeeze(buf, 0, 136);
            for (int i = 0; i < 136 && n < N; i++) {
                int lo = buf[i] & 15;
                int hi = (buf[i] >> 4) & 15;
                if (lo < 9) {
                    p[n] = subQ(ETA, lo);
                    n++;
                }
                if (hi < 9 && n < N) {
                    p[n] = subQ(ETA, hi);
                    n++;
                }
            }
        }
        wipe(seed);
        wipe(buf);
        return p;
    }

    private static int[] sampleInBall(byte[] seed) {
        Sha3 xof = Sha3.newShake256();
        xof.absorb(seed, 0, seed.length);
        byte[] buf = new byte[136];
        xof.squeeze(buf, 0, 136);
        long signs = 0;
        for (int i = 0; i < 8; i++) {
            signs |= (long) (buf[i] & 0xff) << (8 * i);
        }
        int pos = 8;
        int[] c = new int[N];
        for (int i = N - TAU; i < N; i++) {
            int j = i + 1;
            while (j > i) {
                if (pos == 136) {
                    xof.squeeze(buf, 0, 136);
                    pos = 0;
                }
                j = buf[pos] & 0xff;
                pos++;
            }
            c[i] = c[j];
            c[j] = (signs & 1) != 0 ? Q - 1 : 1;
            signs >>>= 1;
        }
        return c;
    }

    private static byte[] shake256(byte[][] parts, int outLen) {
        Sha3 xof = Sha3.newShake256();
        for (byte[] part : parts) {
            xof.absorb(part, 0, part.length);
        }
        byte[] out = new byte[outLen];
        xof.squeeze(out, 0, outLen);
        return out;
    }

    private static void pack(int[] p, int bits, byte[] out, int off) {
        long acc = 0;
        int have = 0;
        int o = off;
        for (int j = 0; j < N; j++) {
            acc |= (long) p[j] << have;
            have += bits;
            while (have >= 8) {
                out[o] = (byte) acc;
                o++;
                acc >>>= 8;
                have -= 8;
            }
        }
    }

    private static int[] unpack(byte[] in, int off, int bits) {
        int[] p = new int[N];
        long acc = 0;
        int have = 0;
        int o = off;
        int mask = (1 << bits) - 1;
        for (int j = 0; j < N; j++) {
            while (have < bits) {
                acc |= (long) (in[o] & 0xff) << have;
                o++;
                have += 8;
            }
            p[j] = (int) acc & mask;
            acc >>>= bits;
            have -= bits;
        }
        return p;
    }

    private static void packEta(int[] s, byte[] out, int off) {
        int[] t = new int[N];
        for (int j = 0; j < N; j++) {
            t[j] = subQ(ETA, s[j]);
        }
        pack(t, 4, out, off);
    }

    private static int[] unpackEta(byte[] in, int off) {
        int[] p = unpack(in, off, 4);
        for (int j = 0; j < N; j++) {
            p[j] = subQ(ETA, p[j]);
        }
        return p;
    }

    private static byte[] slice(byte[] b, int off, int len) {
        byte[] r = new byte[len];
        System.arraycopy(b, off, r, 0, len);
        return r;
    }

    private static void wipe(byte[] b) {
        for (int i = 0; i < b.length; i++) {
            b[i] = 0;
        }
    }
}
