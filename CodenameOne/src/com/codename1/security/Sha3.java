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

/// SHA-3 hashes and SHAKE extendable-output functions (FIPS 202), in pure Java.
///
/// - [#hash256(byte\[\])] and [#hash512(byte\[\])] -- fixed length digests
/// - [#shake128(byte\[\], int)] and [#shake256(byte\[\], int)] -- any output length
///
/// An instance is an incremental sponge: [#absorb(byte\[\], int, int)] any
/// number of times, then [#squeeze(byte\[\], int, int)] as much output as
/// needed. ML-KEM ([MlKem768]) samples its matrix from such a stream.
///
/// The sponge shares Keccak-f[1600] with [Hash#SHA3_256] and [Hash#KECCAK256].
/// Nothing in it branches on the data, so it runs in constant time.
public final class Sha3 {
    private final long[] state = new long[25];
    private final byte[] buffer;
    private final int rate;
    private final byte domain;
    private int pos;
    private boolean squeezing;

    private Sha3(int rate, byte domain) {
        this.rate = rate;
        this.domain = domain;
        this.buffer = new byte[rate];
    }

    /// A new SHAKE128 sponge, ready to absorb.
    public static Sha3 newShake128() {
        return new Sha3(168, (byte) 0x1f);
    }

    /// A new SHAKE256 sponge, ready to absorb.
    public static Sha3 newShake256() {
        return new Sha3(136, (byte) 0x1f);
    }

    /// One-shot SHA3-256 (32 byte digest).
    public static byte[] hash256(byte[] data) {
        return run(new Sha3(136, (byte) 0x06), data, 32);
    }

    /// One-shot SHA3-512 (64 byte digest).
    public static byte[] hash512(byte[] data) {
        return run(new Sha3(72, (byte) 0x06), data, 64);
    }

    /// One-shot SHAKE128 with `outLen` bytes of output.
    public static byte[] shake128(byte[] data, int outLen) {
        return run(newShake128(), data, outLen);
    }

    /// One-shot SHAKE256 with `outLen` bytes of output.
    public static byte[] shake256(byte[] data, int outLen) {
        return run(newShake256(), data, outLen);
    }

    private static byte[] run(Sha3 s, byte[] data, int outLen) {
        s.absorb(data, 0, data.length);
        byte[] out = new byte[outLen];
        s.squeeze(out, 0, outLen);
        return out;
    }

    /// Feeds `length` bytes of `data` from `offset` into the sponge.
    ///
    /// #### Throws
    ///
    /// - `IllegalStateException`: once squeezing has started
    public void absorb(byte[] data, int offset, int length) {
        if (squeezing) {
            throw new IllegalStateException("SHA-3 sponge is already squeezing");
        }
        for (int i = 0; i < length; i++) {
            buffer[pos++] = data[offset + i];
            if (pos == rate) {
                xorBlock();
                MessageDigestImpl.Keccak.keccakF(state);
                pos = 0;
            }
        }
    }

    /// Writes the next `length` bytes of output into `out` at `offset`. The
    /// first call pads and finishes absorbing.
    public void squeeze(byte[] out, int offset, int length) {
        if (!squeezing) {
            for (int i = pos; i < rate; i++) {
                buffer[i] = 0;
            }
            buffer[pos] ^= domain;
            buffer[rate - 1] ^= (byte) 0x80;
            xorBlock();
            MessageDigestImpl.Keccak.keccakF(state);
            squeezing = true;
            pos = 0;
        }
        for (int i = 0; i < length; i++) {
            if (pos == rate) {
                MessageDigestImpl.Keccak.keccakF(state);
                pos = 0;
            }
            out[offset + i] = (byte) (state[pos >> 3] >>> ((pos & 7) << 3));
            pos++;
        }
    }

    private void xorBlock() {
        for (int i = 0; i < rate; i++) {
            state[i >> 3] ^= (buffer[i] & 0xffL) << ((i & 7) << 3);
        }
    }
}
