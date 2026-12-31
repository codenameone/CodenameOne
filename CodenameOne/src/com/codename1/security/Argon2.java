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

/// Argon2id password hashing (RFC 9106, version 0x13), computed on one thread whatever the
/// lane count; the lanes change the result, not the speed. Memory is `memoryKiB` kibibytes of
/// `long` arrays, held for the duration of the call.
@com.codename1.impl.SharedWithBackend
public final class Argon2 {
    /// Data dependent addressing.
    public static final int ARGON2_D = 0;
    /// Data independent addressing.
    public static final int ARGON2_I = 1;
    /// The recommended hybrid of the two.
    public static final int ARGON2_ID = 2;
    /// The version from before RFC 9106, for hashes stored long ago.
    public static final int VERSION_10 = 0x10;
    /// The version RFC 9106 describes.
    public static final int VERSION_13 = 0x13;
    private static final int SYNC_POINTS = 4;
    private static final int WORDS = 128;
    private static final int[][] ROWS = new int[8][16];
    private static final int[][] COLUMNS = new int[8][16];

    static {
        for (int i = 0; i < 8; i++) {
            for (int j = 0; j < 16; j++) {
                ROWS[i][j] = 16 * i + j;
                COLUMNS[i][j] = 2 * i + (j & 1) + 16 * (j >> 1);
            }
        }
    }

    private final long[] mem;
    private final int lanes;
    private final int laneLength;
    private final int segmentLength;
    private final int passes;
    private final int blocks;
    private final int type;
    private final int version;
    private final long[] r = new long[WORDS];
    private final long[] tmp = new long[WORDS]; //NOPMD SingularField - reused for every block instead of allocating one per block

    private Argon2(int type, int version, int passes, int blocks, int lanes) {
        this.type = type;
        this.version = version;
        this.passes = passes;
        this.blocks = blocks;
        this.lanes = lanes;
        this.laneLength = blocks / lanes;
        this.segmentLength = laneLength / SYNC_POINTS;
        this.mem = new long[blocks * WORDS];
    }

    /// Argon2id without a secret or associated data.
    ///
    /// #### Parameters
    ///
    /// - `password`: the password bytes
    /// - `salt`: the salt, at least 8 bytes
    /// - `iterations`: the number of passes, at least 1
    /// - `memoryKiB`: the memory in kibibytes, at least 8 per lane and below 16 GiB, the
    ///   most one array holds
    /// - `lanes`: the degree of parallelism, 1 or more
    /// - `length`: the tag length in bytes, at least 4
    ///
    /// #### Returns
    ///
    /// the tag
    public static byte[] argon2id(byte[] password, byte[] salt, int iterations, int memoryKiB, int lanes,
            int length) {
        return argon2id(password, salt, null, null, iterations, memoryKiB, lanes, length);
    }

    /// Argon2id with the optional secret `key` and associated data `ad` of RFC 9106.
    ///
    /// #### Parameters
    ///
    /// - `password`: the password bytes
    /// - `salt`: the salt, at least 8 bytes
    /// - `key`: the secret, or null
    /// - `ad`: the associated data, or null
    /// - `iterations`: the number of passes, at least 1
    /// - `memoryKiB`: the memory in kibibytes, at least 8 per lane and below 16 GiB, the
    ///   most one array holds
    /// - `lanes`: the degree of parallelism, 1 or more
    /// - `length`: the tag length in bytes, at least 4
    ///
    /// #### Returns
    ///
    /// the tag
    public static byte[] argon2id(byte[] password, byte[] salt, byte[] key, byte[] ad, int iterations,
            int memoryKiB, int lanes, int length) {
        if (salt.length < 8) {
            throw new IllegalArgumentException("Argon2 parameters out of range");
        }
        return hash(ARGON2_ID, VERSION_13, password, salt, key, ad, iterations, memoryKiB, lanes, length);
    }

    /// Any type and version of Argon2, for checking hashes made elsewhere. New hashes should
    /// use [#argon2id(byte\[\], byte\[\], int, int, int, int)].
    ///
    /// #### Parameters
    ///
    /// - `type`: [#ARGON2_D], [#ARGON2_I] or [#ARGON2_ID]
    /// - `version`: [#VERSION_10] or [#VERSION_13]
    /// - `password`: the password bytes
    /// - `salt`: the salt
    /// - `key`: an optional secret, or null
    /// - `ad`: optional associated data, or null
    /// - `iterations`: the number of passes, at least 1
    /// - `memoryKiB`: the memory in kibibytes, at least 8 per lane
    /// - `lanes`: the degree of parallelism, 1 or more
    /// - `length`: the tag length in bytes, at least 4
    ///
    /// #### Returns
    ///
    /// the tag
    ///
    /// #### Throws
    ///
    /// - `IllegalArgumentException`: for a parameter out of range
    public static byte[] hash(int type, int version, byte[] password, byte[] salt, byte[] key, byte[] ad, //NOPMD ExcessiveParameterList - the inputs RFC 9106 names
            int iterations, int memoryKiB, int lanes, int length) {
        if (type < ARGON2_D || type > ARGON2_ID || version != VERSION_10 && version != VERSION_13
                || iterations < 1 || lanes < 1 || lanes > 0xFFFFFF || length < 4
                || memoryKiB < 8 * lanes || memoryKiB > Integer.MAX_VALUE / WORDS) {
            throw new IllegalArgumentException("Argon2 parameters out of range");
        }
        int blocks = 4 * lanes * (memoryKiB / (4 * lanes));
        Hash h0 = blake2b(64);
        int32(h0, lanes);
        int32(h0, length);
        int32(h0, memoryKiB);
        int32(h0, iterations);
        int32(h0, version);
        int32(h0, type);
        field(h0, password);
        field(h0, salt);
        field(h0, key);
        field(h0, ad);
        byte[] seed = new byte[72];
        System.arraycopy(h0.digest(), 0, seed, 0, 64);
        Argon2 a = new Argon2(type, version, iterations, blocks, lanes);
        byte[] block = new byte[1024];
        for (int l = 0; l < lanes; l++) {
            for (int i = 0; i < 2; i++) {
                le32(seed, 64, i);
                le32(seed, 68, l);
                hashPrime(seed, block);
                a.load(block, l * a.laneLength + i);
            }
        }
        for (int pass = 0; pass < iterations; pass++) {
            for (int slice = 0; slice < SYNC_POINTS; slice++) {
                for (int l = 0; l < lanes; l++) {
                    a.fillSegment(pass, l, slice);
                }
            }
        }
        long[] c = new long[WORDS];
        for (int l = 0; l < lanes; l++) {
            int last = (l * a.laneLength + a.laneLength - 1) * WORDS;
            for (int i = 0; i < WORDS; i++) {
                c[i] ^= a.mem[last + i];
            }
        }
        for (int i = 0; i < WORDS; i++) {
            long w = c[i];
            for (int j = 0; j < 8; j++) {
                block[i * 8 + j] = (byte) (w >>> (8 * j));
            }
        }
        byte[] out = new byte[length];
        hashPrime(block, out);
        return out;
    }

    private void load(byte[] b, int index) {
        int base = index * WORDS;
        for (int i = 0; i < WORDS; i++) {
            long w = 0;
            for (int j = 7; j >= 0; j--) {
                w = (w << 8) | (b[i * 8 + j] & 0xff);
            }
            mem[base + i] = w;
        }
    }

    private void fillSegment(int pass, int lane, int slice) {
        boolean independent = type == ARGON2_I
                || type == ARGON2_ID && pass == 0 && slice < SYNC_POINTS / 2;
        long[] address = null;
        long[] input = null;
        long[] zero = null;
        if (independent) {
            address = new long[WORDS];
            input = new long[WORDS];
            zero = new long[WORDS];
            input[0] = pass;
            input[1] = lane;
            input[2] = slice;
            input[3] = blocks;
            input[4] = passes;
            input[5] = type;
        }
        int start = 0;
        if (pass == 0 && slice == 0) {
            start = 2;
            if (independent) {
                nextAddresses(address, input, zero);
            }
        }
        int cur = lane * laneLength + slice * segmentLength + start;
        int prev = cur % laneLength == 0 ? cur + laneLength - 1 : cur - 1;
        for (int i = start; i < segmentLength; i++, cur++, prev++) {
            if (cur % laneLength == 1) {
                prev = cur - 1;
            }
            long rand;
            if (independent) {
                if (i % WORDS == 0) {
                    nextAddresses(address, input, zero);
                }
                rand = address[i % WORDS];
            } else {
                rand = mem[prev * WORDS];
            }
            int refLane = (int) ((rand >>> 32) % lanes);
            if (pass == 0 && slice == 0) {
                refLane = lane;
            }
            int refIndex = indexAlpha(pass, slice, i, rand & 0xFFFFFFFFL, refLane == lane);
            fillBlock(mem, prev * WORDS, mem, (refLane * laneLength + refIndex) * WORDS, mem, cur * WORDS,
                    pass != 0 && version == VERSION_13);
        }
    }

    private int indexAlpha(int pass, int slice, int index, long rand, boolean sameLane) {
        long area;
        if (pass == 0) {
            if (slice == 0) {
                area = (long) index - 1;
            } else if (sameLane) {
                area = (long) slice * segmentLength + index - 1;
            } else {
                area = (long) slice * segmentLength + (index == 0 ? -1 : 0);
            }
        } else if (sameLane) {
            area = (long) laneLength - segmentLength + index - 1;
        } else {
            area = (long) laneLength - segmentLength + (index == 0 ? -1 : 0);
        }
        long rel = (rand * rand) >>> 32;
        rel = area - 1 - ((area * rel) >>> 32);
        long startPos = 0;
        if (pass != 0) {
            startPos = slice == SYNC_POINTS - 1 ? 0 : (long) (slice + 1) * segmentLength;
        }
        return (int) ((startPos + rel) % laneLength);
    }

    private void nextAddresses(long[] address, long[] input, long[] zero) {
        input[6]++;
        fillBlock(zero, 0, input, 0, address, 0, false);
        fillBlock(zero, 0, address, 0, address, 0, false);
    }

    private void fillBlock(long[] pa, int po, long[] ra, int ro, long[] na, int no, boolean xor) {
        for (int i = 0; i < WORDS; i++) {
            r[i] = ra[ro + i] ^ pa[po + i];
            tmp[i] = xor ? r[i] ^ na[no + i] : r[i];
        }
        for (int i = 0; i < 8; i++) {
            round(ROWS[i]);
        }
        for (int i = 0; i < 8; i++) {
            round(COLUMNS[i]);
        }
        for (int i = 0; i < WORDS; i++) {
            na[no + i] = tmp[i] ^ r[i];
        }
    }

    private void round(int[] w) {
        mix(w[0], w[4], w[8], w[12]);
        mix(w[1], w[5], w[9], w[13]);
        mix(w[2], w[6], w[10], w[14]);
        mix(w[3], w[7], w[11], w[15]);
        mix(w[0], w[5], w[10], w[15]);
        mix(w[1], w[6], w[11], w[12]);
        mix(w[2], w[7], w[8], w[13]);
        mix(w[3], w[4], w[9], w[14]);
    }

    private void mix(int a, int b, int c, int d) {
        long[] v = r;
        v[a] = blamka(v[a], v[b]);
        v[d] = rotr(v[d] ^ v[a], 32);
        v[c] = blamka(v[c], v[d]);
        v[b] = rotr(v[b] ^ v[c], 24);
        v[a] = blamka(v[a], v[b]);
        v[d] = rotr(v[d] ^ v[a], 16);
        v[c] = blamka(v[c], v[d]);
        v[b] = rotr(v[b] ^ v[c], 63);
    }

    private static long blamka(long x, long y) {
        return x + y + 2 * (x & 0xFFFFFFFFL) * (y & 0xFFFFFFFFL);
    }

    /// The variable length hash H' of RFC 9106 section 3.3, filling `out`.
    private static void hashPrime(byte[] in, byte[] out) {
        int t = out.length;
        byte[] len = new byte[4];
        le32(len, 0, t);
        if (t <= 64) {
            Hash b = blake2b(t);
            b.update(len, 0, 4);
            b.update(in, 0, in.length);
            System.arraycopy(b.digest(), 0, out, 0, t);
            return;
        }
        Hash b = blake2b(64);
        b.update(len, 0, 4);
        b.update(in, 0, in.length);
        byte[] v = b.digest();
        int pos = 0;
        while (t - pos > 64) {
            System.arraycopy(v, 0, out, pos, 32);
            pos += 32;
            if (t - pos > 64) {
                v = blake2b(64).digest(v);
            }
        }
        byte[] last = blake2b(t - pos).digest(v);
        System.arraycopy(last, 0, out, pos, t - pos);
    }

    private static final byte[] NONE = new byte[0];

    /// An unkeyed BLAKE2b of `size` bytes, as RFC 9106 uses it.
    private static Hash blake2b(int size) {
        return Hash.blake2b(size, NONE, NONE, NONE);
    }

    private static long rotr(long x, int n) {
        return (x >>> n) | (x << (64 - n));
    }

    private static void int32(Hash b, int v) {
        byte[] x = new byte[4];
        le32(x, 0, v);
        b.update(x, 0, 4);
    }

    private static void field(Hash b, byte[] data) {
        int32(b, data == null ? 0 : data.length);
        if (data != null) {
            b.update(data, 0, data.length);
        }
    }

    private static void le32(byte[] b, int o, int v) {
        b[o] = (byte) v;
        b[o + 1] = (byte) (v >>> 8);
        b[o + 2] = (byte) (v >>> 16);
        b[o + 3] = (byte) (v >>> 24);
    }
}
