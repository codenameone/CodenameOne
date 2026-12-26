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

/// AES (FIPS 197) in CBC mode over whole 16 byte blocks, with no padding: the
/// building block of formats that define their own padding or key handling,
/// such as the PDF security handler. Runs on the client and on the backend.
///
/// The installed [CryptoEngine] does the work where the platform has a native
/// cipher (the client ports and the backend); elsewhere, the JavaScript port
/// among them, a portable Java implementation produces the same bytes. For
/// authenticated encryption of application data on the client use `Cipher` instead.
///
/// ```java
/// byte[] key = new byte[16];
/// byte[] iv = new byte[16];
/// byte[] sealed = Aes.cbcEncrypt(key, iv, new byte[32]);
/// byte[] plain = Aes.cbcDecrypt(key, iv, sealed);
/// ```
@com.codename1.impl.SharedWithBackend
public final class Aes {
    private static final int[] SBOX = new int[256];
    private static final int[] INV = new int[256];

    static {
        int p = 1;
        int q = 1;
        do {
            p = p ^ ((p << 1) & 0xff) ^ ((p & 0x80) != 0 ? 0x1b : 0);
            q ^= q << 1;
            q ^= q << 2;
            q ^= q << 4;
            q &= 0xff;
            if ((q & 0x80) != 0) {
                q ^= 0x09;
            }
            int x = q ^ rotl(q, 1) ^ rotl(q, 2) ^ rotl(q, 3) ^ rotl(q, 4);
            SBOX[p] = (x ^ 0x63) & 0xff;
        } while (p != 1);
        SBOX[0] = 0x63;
        for (int i = 0; i < 256; i++) {
            INV[SBOX[i]] = i;
        }
    }

    private final int[] w;
    private final int rounds;

    private static int rotl(int x, int s) {
        return ((x << s) | (x >> (8 - s))) & 0xff;
    }

    /// Encrypts `data`, a whole number of blocks, with `key` (16, 24 or 32
    /// bytes) chained from the 16 byte `iv`.
    ///
    /// #### Throws
    ///
    /// - `IllegalArgumentException`: for a key, IV or data of the wrong length
    public static byte[] cbcEncrypt(byte[] key, byte[] iv, byte[] data) {
        check(key, iv, data);
        byte[] fast = CryptoEngine.get().aesCbc(true, key, iv, data);
        return fast != null && fast.length == data.length ? fast : new Aes(key).encryptCbc(iv, data);
    }

    /// Decrypts `data`, a whole number of blocks, with `key` (16, 24 or 32
    /// bytes) chained from the 16 byte `iv`. Padding, if the format has any,
    /// is left for the caller to remove.
    ///
    /// #### Throws
    ///
    /// - `IllegalArgumentException`: for a key, IV or data of the wrong length
    public static byte[] cbcDecrypt(byte[] key, byte[] iv, byte[] data) {
        check(key, iv, data);
        byte[] fast = CryptoEngine.get().aesCbc(false, key, iv, data);
        return fast != null && fast.length == data.length ? fast : new Aes(key).decryptCbc(iv, data);
    }

    /// Encrypts `data`, a whole number of blocks, with `key` chained from an
    /// all-zero IV, for protocols that fix the IV themselves (Oracle's O5LOGON
    /// sign-in). Never use it for data of your own: a fixed IV makes equal
    /// plaintexts encrypt alike. Runs in portable Java on every platform.
    ///
    /// #### Throws
    ///
    /// - `IllegalArgumentException`: for a key or data of the wrong length
    public static byte[] cbcEncryptZeroIv(byte[] key, byte[] data) {
        check(key, null, data);
        return new Aes(key).encryptCbc(null, data);
    }

    /// Decrypts `data`, a whole number of blocks, with `key` chained from an
    /// all-zero IV; the inverse of [#cbcEncryptZeroIv(byte[], byte[])].
    ///
    /// #### Throws
    ///
    /// - `IllegalArgumentException`: for a key or data of the wrong length
    public static byte[] cbcDecryptZeroIv(byte[] key, byte[] data) {
        check(key, null, data);
        return new Aes(key).decryptCbc(null, data);
    }

    /// Encrypts `data`, a whole number of blocks, with `key` in ECB mode: each
    /// block on its own. ECB leaks which blocks are equal; it exists for formats
    /// that fixed it long ago (Office's Standard Encryption). Runs in portable
    /// Java on every platform.
    ///
    /// #### Throws
    ///
    /// - `IllegalArgumentException`: for a key or data of the wrong length
    public static byte[] ecbEncrypt(byte[] key, byte[] data) {
        check(key, null, data);
        Aes a = new Aes(key);
        byte[] out = new byte[data.length];
        for (int b = 0; b < data.length; b += 16) {
            a.encryptBlock(data, b, out, b);
        }
        return out;
    }

    /// Decrypts `data`, a whole number of blocks, with `key` in ECB mode; the
    /// inverse of [#ecbEncrypt(byte[], byte[])].
    ///
    /// #### Throws
    ///
    /// - `IllegalArgumentException`: for a key or data of the wrong length
    public static byte[] ecbDecrypt(byte[] key, byte[] data) {
        check(key, null, data);
        Aes a = new Aes(key);
        byte[] out = new byte[data.length];
        for (int b = 0; b < data.length; b += 16) {
            a.decryptBlock(data, b, out, b);
        }
        return out;
    }

    /// Encrypts with AES in Galois/Counter Mode (NIST SP 800-38D) and a 128 bit tag.
    ///
    /// #### Parameters
    ///
    /// - `key`: 16, 24 or 32 bytes
    /// - `iv`: the nonce; 12 bytes is the standard size, any other length is hashed as the
    ///   specification says
    /// - `aad`: additional authenticated data, or null
    /// - `data`: the plain text, any length
    ///
    /// #### Returns
    ///
    /// the cipher text followed by the 16 byte tag
    public static byte[] gcmEncrypt(byte[] key, byte[] iv, byte[] aad, byte[] data) {
        check(key, null, new byte[0]);
        Aes a = new Aes(key);
        byte[] out = new byte[data.length + 16];
        long[] h = a.gcmH();
        byte[] j0 = a.gcmJ0(h, iv);
        a.gcmCtr(j0, data, 0, data.length, out);
        byte[] tag = a.gcmTag(h, j0, aad, out, data.length);
        System.arraycopy(tag, 0, out, data.length, 16);
        return out;
    }

    /// Decrypts AES-GCM output of [#gcmEncrypt(byte\[\], byte\[\], byte\[\], byte\[\])].
    ///
    /// #### Returns
    ///
    /// the plain text, or null when the tag does not match (a wrong key or damaged data)
    public static byte[] gcmDecrypt(byte[] key, byte[] iv, byte[] aad, byte[] data) {
        check(key, null, new byte[0]);
        if (data.length < 16) {
            return null;
        }
        Aes a = new Aes(key);
        int n = data.length - 16;
        long[] h = a.gcmH();
        byte[] j0 = a.gcmJ0(h, iv);
        byte[] tag = a.gcmTag(h, j0, aad, data, n);
        byte[] given = new byte[16];
        System.arraycopy(data, n, given, 0, 16);
        if (!Hmac.constantTimeEquals(tag, given)) {
            return null;
        }
        byte[] out = new byte[n];
        a.gcmCtr(j0, data, 0, n, out);
        return out;
    }

    private long[] gcmH() {
        byte[] z = new byte[16];
        byte[] hb = new byte[16];
        encryptBlock(z, 0, hb, 0);
        return new long[] {be64(hb, 0), be64(hb, 8)};
    }

    private byte[] gcmJ0(long[] h, byte[] iv) {
        if (iv == null || iv.length == 0) {
            // SP 800-38D requires at least one bit of IV
            throw new IllegalArgumentException("GCM needs a non-empty IV");
        }
        byte[] j0 = new byte[16];
        if (iv.length == 12) {
            System.arraycopy(iv, 0, j0, 0, 12);
            j0[15] = 1;
            return j0;
        }
        long[] y = new long[2];
        ghashBytes(h, y, iv, iv.length);
        y[1] ^= ((long) iv.length) * 8;
        gmul(y, h);
        put64(j0, 0, y[0]);
        put64(j0, 8, y[1]);
        return j0;
    }

    private void gcmCtr(byte[] j0, byte[] in, int off, int len, byte[] out) {
        byte[] ctr = new byte[16];
        System.arraycopy(j0, 0, ctr, 0, 16);
        byte[] ks = new byte[16];
        for (int p = 0; p < len; p += 16) {
            for (int i = 15; i >= 12; i--) {
                ctr[i]++;
                if (ctr[i] != 0) {
                    break;
                }
            }
            encryptBlock(ctr, 0, ks, 0);
            int m = Math.min(16, len - p);
            for (int i = 0; i < m; i++) {
                out[p + i] = (byte) (in[off + p + i] ^ ks[i]);
            }
        }
    }

    private byte[] gcmTag(long[] h, byte[] j0, byte[] aad, byte[] ct, int ctLen) {
        long[] y = new long[2];
        int aadLen = aad == null ? 0 : aad.length;
        if (aadLen > 0) {
            ghashBytes(h, y, aad, aadLen);
        }
        ghashBytes(h, y, ct, ctLen);
        y[0] ^= ((long) aadLen) * 8;
        y[1] ^= ((long) ctLen) * 8;
        gmul(y, h);
        byte[] s = new byte[16];
        encryptBlock(j0, 0, s, 0);
        byte[] tag = new byte[16];
        put64(tag, 0, y[0]);
        put64(tag, 8, y[1]);
        for (int i = 0; i < 16; i++) {
            tag[i] ^= s[i];
        }
        return tag;
    }

    private static void ghashBytes(long[] h, long[] y, byte[] b, int len) {
        byte[] block = new byte[16];
        for (int p = 0; p < len; p += 16) {
            int m = Math.min(16, len - p);
            for (int i = 0; i < 16; i++) {
                block[i] = i < m ? b[p + i] : 0;
            }
            y[0] ^= be64(block, 0);
            y[1] ^= be64(block, 8);
            gmul(y, h);
        }
    }

    /// y = y * h in GF(2^128) with the bit order of SP 800-38D.
    private static void gmul(long[] y, long[] h) {
        long z0 = 0;
        long z1 = 0;
        long v0 = h[0];
        long v1 = h[1];
        for (int i = 0; i < 128; i++) {
            long word = i < 64 ? y[0] : y[1];
            // masks, not branches: which bits are set is the secret, and a branch on them
            // shows in the time taken
            long take = -((word >>> (63 - (i & 63))) & 1);
            z0 ^= v0 & take;
            z1 ^= v1 & take;
            long lsb = -(v1 & 1);
            v1 = (v1 >>> 1) | (v0 << 63);
            v0 = (v0 >>> 1) ^ (0xE100000000000000L & lsb);
        }
        y[0] = z0;
        y[1] = z1;
    }

    private static long be64(byte[] b, int o) {
        long r = 0;
        for (int i = 0; i < 8; i++) {
            r = (r << 8) | (b[o + i] & 0xff);
        }
        return r;
    }

    private static void put64(byte[] b, int o, long v) {
        for (int i = 7; i >= 0; i--) {
            b[o + i] = (byte) v;
            v >>>= 8;
        }
    }

    private static void check(byte[] key, byte[] iv, byte[] data) {
        if (key.length != 16 && key.length != 24 && key.length != 32) {
            throw new IllegalArgumentException("AES key of " + key.length + " bytes");
        }
        if ((iv != null && iv.length != 16) || data.length % 16 != 0) {
            throw new IllegalArgumentException("AES-CBC needs a 16 byte IV and whole blocks");
        }
    }

    private Aes(byte[] key) {
        int nk = key.length / 4;
        rounds = nk + 6;
        w = new int[4 * (rounds + 1)];
        for (int i = 0; i < nk; i++) {
            w[i] = ((key[4 * i] & 0xff) << 24) | ((key[4 * i + 1] & 0xff) << 16) | ((key[4 * i + 2] & 0xff) << 8)
                    | (key[4 * i + 3] & 0xff);
        }
        int rcon = 1;
        for (int i = nk; i < w.length; i++) {
            int t = w[i - 1];
            if (i % nk == 0) {
                t = sub((t << 8) | (t >>> 24)) ^ (rcon << 24);
                rcon = xtime(rcon);
            } else if (nk > 6 && i % nk == 4) {
                t = sub(t);
            }
            w[i] = w[i - nk] ^ t;
        }
    }

    private static int sub(int t) {
        return (SBOX[(t >>> 24) & 0xff] << 24) | (SBOX[(t >>> 16) & 0xff] << 16) | (SBOX[(t >>> 8) & 0xff] << 8)
                | SBOX[t & 0xff];
    }

    private static int xtime(int b) {
        return ((b << 1) ^ ((b & 0x80) != 0 ? 0x1b : 0)) & 0xff;
    }

    private static int mul(int a, int b) {
        int r = 0;
        while (b != 0) {
            if ((b & 1) != 0) {
                r ^= a;
            }
            a = xtime(a);
            b >>= 1;
        }
        return r;
    }

    private void addKey(int[] s, int round) {
        for (int c = 0; c < 4; c++) {
            int k = w[round * 4 + c];
            s[c * 4] ^= (k >>> 24) & 0xff;
            s[c * 4 + 1] ^= (k >>> 16) & 0xff;
            s[c * 4 + 2] ^= (k >>> 8) & 0xff;
            s[c * 4 + 3] ^= k & 0xff;
        }
    }

    private void encryptBlock(byte[] in, int inOff, byte[] out, int outOff) {
        int[] s = new int[16];
        for (int i = 0; i < 16; i++) {
            s[i] = in[inOff + i] & 0xff;
        }
        addKey(s, 0);
        for (int r = 1; r <= rounds; r++) {
            for (int i = 0; i < 16; i++) {
                s[i] = SBOX[s[i]];
            }
            int[] t = new int[16];
            for (int c = 0; c < 4; c++) {
                for (int row = 0; row < 4; row++) {
                    t[c * 4 + row] = s[((c + row) % 4) * 4 + row];
                }
            }
            if (r != rounds) {
                for (int c = 0; c < 4; c++) {
                    int a0 = t[c * 4];
                    int a1 = t[c * 4 + 1];
                    int a2 = t[c * 4 + 2];
                    int a3 = t[c * 4 + 3];
                    s[c * 4] = mul(a0, 2) ^ mul(a1, 3) ^ a2 ^ a3;
                    s[c * 4 + 1] = a0 ^ mul(a1, 2) ^ mul(a2, 3) ^ a3;
                    s[c * 4 + 2] = a0 ^ a1 ^ mul(a2, 2) ^ mul(a3, 3);
                    s[c * 4 + 3] = mul(a0, 3) ^ a1 ^ a2 ^ mul(a3, 2);
                }
            } else {
                System.arraycopy(t, 0, s, 0, 16);
            }
            addKey(s, r);
        }
        for (int i = 0; i < 16; i++) {
            out[outOff + i] = (byte) s[i];
        }
    }

    private void decryptBlock(byte[] in, int inOff, byte[] out, int outOff) {
        int[] s = new int[16];
        for (int i = 0; i < 16; i++) {
            s[i] = in[inOff + i] & 0xff;
        }
        addKey(s, rounds);
        for (int r = rounds - 1; r >= 0; r--) {
            int[] t = new int[16];
            for (int c = 0; c < 4; c++) {
                for (int row = 0; row < 4; row++) {
                    t[((c + row) % 4) * 4 + row] = s[c * 4 + row];
                }
            }
            for (int i = 0; i < 16; i++) {
                s[i] = INV[t[i]];
            }
            addKey(s, r);
            if (r != 0) {
                for (int c = 0; c < 4; c++) {
                    int a0 = s[c * 4];
                    int a1 = s[c * 4 + 1];
                    int a2 = s[c * 4 + 2];
                    int a3 = s[c * 4 + 3];
                    s[c * 4] = mul(a0, 14) ^ mul(a1, 11) ^ mul(a2, 13) ^ mul(a3, 9);
                    s[c * 4 + 1] = mul(a0, 9) ^ mul(a1, 14) ^ mul(a2, 11) ^ mul(a3, 13);
                    s[c * 4 + 2] = mul(a0, 13) ^ mul(a1, 9) ^ mul(a2, 14) ^ mul(a3, 11);
                    s[c * 4 + 3] = mul(a0, 11) ^ mul(a1, 13) ^ mul(a2, 9) ^ mul(a3, 14);
                }
            }
        }
        for (int i = 0; i < 16; i++) {
            out[outOff + i] = (byte) s[i];
        }
    }

    private byte[] decryptCbc(byte[] iv, byte[] data) {
        int off = 0;
        int blocks = data.length / 16;
        byte[] out = new byte[blocks * 16];
        byte[] prev = new byte[16];
        if (iv != null) {
            System.arraycopy(iv, 0, prev, 0, 16);
        }
        for (int b = 0; b < blocks; b++) {
            decryptBlock(data, off + b * 16, out, b * 16);
            for (int i = 0; i < 16; i++) {
                out[b * 16 + i] ^= prev[i];
            }
            System.arraycopy(data, off + b * 16, prev, 0, 16);
        }
        return out;
    }

    private byte[] encryptCbc(byte[] iv, byte[] data) {
        byte[] out = new byte[data.length / 16 * 16];
        byte[] prev = new byte[16];
        if (iv != null) {
            System.arraycopy(iv, 0, prev, 0, 16);
        }
        byte[] block = new byte[16];
        for (int b = 0; b < out.length; b += 16) {
            for (int i = 0; i < 16; i++) {
                block[i] = (byte) (data[b + i] ^ prev[i]);
            }
            encryptBlock(block, 0, out, b);
            System.arraycopy(out, b, prev, 0, 16);
        }
        return out;
    }
}
