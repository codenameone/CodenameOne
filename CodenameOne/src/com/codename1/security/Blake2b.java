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

/// BLAKE2b (RFC 7693), with an optional key and any digest length from 1 to 64 bytes. It is
/// here as the hash Argon2 is built on.
public final class Blake2b {
    private static final long[] IV = {
        0x6a09e667f3bcc908L, 0xbb67ae8584caa73bL, 0x3c6ef372fe94f82bL, 0xa54ff53a5f1d36f1L,
        0x510e527fade682d1L, 0x9b05688c2b3e6c1fL, 0x1f83d9abfb41bd6bL, 0x5be0cd19137e2179L
    };
    private static final byte[][] SIGMA = {
        {0, 1, 2, 3, 4, 5, 6, 7, 8, 9, 10, 11, 12, 13, 14, 15},
        {14, 10, 4, 8, 9, 15, 13, 6, 1, 12, 0, 2, 11, 7, 5, 3},
        {11, 8, 12, 0, 5, 2, 15, 13, 10, 14, 3, 6, 7, 1, 9, 4},
        {7, 9, 3, 1, 13, 12, 11, 14, 2, 6, 5, 10, 4, 0, 15, 8},
        {9, 0, 5, 7, 2, 4, 10, 15, 14, 1, 11, 12, 6, 8, 3, 13},
        {2, 12, 6, 10, 0, 11, 8, 3, 4, 13, 7, 5, 15, 14, 1, 9},
        {12, 5, 1, 15, 14, 13, 4, 10, 0, 7, 6, 3, 9, 2, 8, 11},
        {13, 11, 7, 14, 12, 1, 3, 9, 5, 0, 15, 4, 8, 6, 2, 10},
        {6, 15, 14, 9, 11, 3, 0, 8, 12, 2, 13, 7, 1, 4, 10, 5},
        {10, 2, 8, 4, 7, 6, 1, 5, 15, 11, 9, 14, 3, 12, 13, 0}
    };

    private final long[] h = new long[8];
    private final long[] v = new long[16];
    private final long[] m = new long[16]; //NOPMD SingularField - reused by every compression instead of allocating one each time
    private final byte[] buf = new byte[128];
    private final int outLen;
    private int fill;
    private long count;

    /// A digest of `outLen` bytes (1 to 64), keyed when `key` is not null (up to 64 bytes).
    ///
    /// #### Parameters
    ///
    /// - `outLen`: the digest length in bytes
    /// - `key`: the key, or null for a plain hash
    public Blake2b(int outLen, byte[] key) {
        int keyLen = key == null ? 0 : key.length;
        if (outLen < 1 || outLen > 64 || keyLen > 64) {
            throw new IllegalArgumentException("BLAKE2b digest of " + outLen + " bytes, key of " + keyLen);
        }
        this.outLen = outLen;
        System.arraycopy(IV, 0, h, 0, 8);
        h[0] ^= 0x01010000L ^ ((long) keyLen << 8) ^ outLen;
        if (keyLen > 0) {
            update(key, 0, keyLen);
            fill = 128;
        }
    }

    /// The unkeyed BLAKE2b digest of `data`.
    ///
    /// #### Parameters
    ///
    /// - `data`: the input
    /// - `outLen`: the digest length in bytes, 1 to 64
    ///
    /// #### Returns
    ///
    /// the digest
    public static byte[] hash(byte[] data, int outLen) {
        Blake2b b = new Blake2b(outLen, null);
        b.update(data, 0, data.length);
        return b.digest();
    }

    /// Adds `len` bytes of `data` starting at `off`.
    ///
    /// #### Parameters
    ///
    /// - `data`: the input
    /// - `off`: the first byte
    /// - `len`: the number of bytes
    public void update(byte[] data, int off, int len) {
        for (int i = 0; i < len; i++) {
            if (fill == 128) {
                count += 128;
                compress(false);
                fill = 0;
            }
            buf[fill++] = data[off + i];
        }
    }

    /// Finishes the digest; the object cannot be used afterwards.
    ///
    /// #### Returns
    ///
    /// the digest
    public byte[] digest() {
        count += fill;
        for (int i = fill; i < 128; i++) {
            buf[i] = 0;
        }
        compress(true);
        byte[] out = new byte[outLen];
        for (int i = 0; i < outLen; i++) {
            out[i] = (byte) (h[i >> 3] >>> (8 * (i & 7)));
        }
        return out;
    }

    private void compress(boolean last) {
        for (int i = 0; i < 16; i++) {
            long w = 0;
            for (int j = 7; j >= 0; j--) {
                w = (w << 8) | (buf[i * 8 + j] & 0xff);
            }
            m[i] = w;
        }
        System.arraycopy(h, 0, v, 0, 8);
        System.arraycopy(IV, 0, v, 8, 8);
        v[12] ^= count;
        if (last) {
            v[14] = ~v[14];
        }
        for (int r = 0; r < 12; r++) {
            byte[] s = SIGMA[r % 10];
            mix(0, 4, 8, 12, m[s[0]], m[s[1]]);
            mix(1, 5, 9, 13, m[s[2]], m[s[3]]);
            mix(2, 6, 10, 14, m[s[4]], m[s[5]]);
            mix(3, 7, 11, 15, m[s[6]], m[s[7]]);
            mix(0, 5, 10, 15, m[s[8]], m[s[9]]);
            mix(1, 6, 11, 12, m[s[10]], m[s[11]]);
            mix(2, 7, 8, 13, m[s[12]], m[s[13]]);
            mix(3, 4, 9, 14, m[s[14]], m[s[15]]);
        }
        for (int i = 0; i < 8; i++) {
            h[i] ^= v[i] ^ v[i + 8];
        }
    }

    private void mix(int a, int b, int c, int d, long x, long y) {
        v[a] = v[a] + v[b] + x;
        v[d] = rotr(v[d] ^ v[a], 32);
        v[c] = v[c] + v[d];
        v[b] = rotr(v[b] ^ v[c], 24);
        v[a] = v[a] + v[b] + y;
        v[d] = rotr(v[d] ^ v[a], 16);
        v[c] = v[c] + v[d];
        v[b] = rotr(v[b] ^ v[c], 63);
    }

    static long rotr(long x, int n) {
        return (x >>> n) | (x << (64 - n));
    }
}
