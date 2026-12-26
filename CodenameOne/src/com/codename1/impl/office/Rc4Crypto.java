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
package com.codename1.impl.office;

import com.codename1.io.EncryptedFileException;
import com.codename1.security.Hash;
import com.codename1.security.Hmac;
import java.io.IOException;

/// The RC4 password encryption of the Office 97-2003 binary formats, MS-OFFCRYPTO 2.3.6
/// ("RC4 encryption", MD5 based, `.doc` and `.xls`) and 2.3.5 ("RC4 CryptoAPI encryption",
/// SHA-1 based, `.doc`, `.xls` and `.ppt`). Only reading is supported: the readers decrypt the
/// streams in place and parse them as if they had never been encrypted.
///
/// The key stream restarts at every block: for Word every 512 bytes of a stream, for Excel every
/// 1024 bytes, for PowerPoint at every persist object, whose id is the block number.
public final class Rc4Crypto {
    private final boolean cryptoApi;
    private final byte[] base;
    private final int keyBytes;
    private final int headerLength;
    private final int[] state = new int[256];
    private int si;
    private int sj;
    private long block = -1;
    private int offset;

    private Rc4Crypto(boolean cryptoApi, byte[] base, int keyBytes, int headerLength) {
        this.cryptoApi = cryptoApi;
        this.base = base;
        this.keyBytes = keyBytes;
        this.headerLength = headerLength;
    }

    /// Reads the encryption header at `off` and checks the password against its verifier.
    ///
    /// #### Parameters
    ///
    /// - `b`: the bytes holding the header
    /// - `off`: where the header starts (its version field)
    /// - `len`: the bytes available from `off`
    /// - `password`: the password, or null when none is known yet
    ///
    /// #### Returns
    ///
    /// the decryptor
    ///
    /// #### Throws
    ///
    /// - `EncryptedFileException`: when the password is missing or wrong
    /// - `IOException`: when the header is damaged or names an encryption that is not supported
    public static Rc4Crypto open(byte[] b, int off, int len, String password) throws IOException {
        if (len < 52 || off < 0 || off + len > b.length) {
            throw new IOException("The encryption header is damaged");
        }
        int major = u16(b, off);
        int minor = u16(b, off + 2);
        Rc4Crypto c;
        byte[] verifier = new byte[16];
        byte[] hash;
        if (major == 1 && minor == 1) {
            if (password == null) {
                throw new EncryptedFileException("This document is password protected", false);
            }
            byte[] salt = copy(b, off + 4, 16);
            System.arraycopy(b, off + 20, verifier, 0, 16);
            hash = copy(b, off + 36, 16);
            byte[] h0 = Hash.md5(utf16(password));
            byte[] inter = new byte[336];
            for (int i = 0; i < 16; i++) {
                System.arraycopy(h0, 0, inter, i * 21, 5);
                System.arraycopy(salt, 0, inter, i * 21 + 5, 16);
            }
            byte[] h1 = Hash.md5(inter);
            c = new Rc4Crypto(false, copy(h1, 0, 5), 16, 52);
        } else if ((major == 2 || major == 3 || major == 4) && minor == 2) {
            int headerSize = s32(b, off + 8);
            // a negative or huge size must not wrap past the check
            if (headerSize < 32 || (long) off + 12 + headerSize + 60 > (long) off + len) {
                throw new IOException("The encryption header is damaged");
            }
            int v = off + 12 + headerSize;
            int algId = s32(b, off + 12 + 8);
            int keyBits = s32(b, off + 12 + 16);
            if (algId != 0x6801 && algId != 0) {
                throw new IOException("This document uses an encryption that is not supported (algorithm "
                        + algId + ")");
            }
            if (keyBits == 0) {
                keyBits = 40;
            }
            if (keyBits < 40 || keyBits > 128 || keyBits % 8 != 0 || s32(b, v) != 16) {
                throw new IOException("The document's encryption parameters are not supported");
            }
            if (password == null) {
                throw new EncryptedFileException("This document is password protected", false);
            }
            byte[] salt = copy(b, v + 4, 16);
            System.arraycopy(b, v + 20, verifier, 0, 16);
            int hashSize = s32(b, v + 36);
            if (hashSize != 20) {
                throw new IOException("The encryption header is damaged");
            }
            hash = copy(b, v + 40, 20);
            byte[] pw = utf16(password);
            byte[] in = new byte[16 + pw.length];
            System.arraycopy(salt, 0, in, 0, 16);
            System.arraycopy(pw, 0, in, 16, pw.length);
            c = new Rc4Crypto(true, Hash.sha1(in), keyBits / 8, v + 60 - off);
        } else {
            throw new IOException("This document uses an encryption that is not supported (version "
                    + major + "." + minor + ")");
        }
        byte[] both = new byte[16 + hash.length];
        System.arraycopy(verifier, 0, both, 0, 16);
        System.arraycopy(hash, 0, both, 16, hash.length);
        c.xorBlock(both, 0, both.length, 0);
        byte[] v16 = copy(both, 0, 16);
        byte[] actual = c.cryptoApi ? Hash.sha1(v16) : Hash.md5(v16);
        if (!Hmac.constantTimeEquals(actual, copy(both, 16, hash.length))) {
            throw new EncryptedFileException("The password is incorrect", true);
        }
        return c;
    }

    /// The length of the encryption header that was read, in bytes.
    ///
    /// #### Returns
    ///
    /// the header length
    public int headerLength() {
        return headerLength;
    }

    /// Whether this is the CryptoAPI (SHA-1) flavour rather than the MD5 one.
    ///
    /// #### Returns
    ///
    /// true for RC4 CryptoAPI
    public boolean isCryptoApi() {
        return cryptoApi;
    }

    /// Decrypts `len` bytes of `data` at `from` in place, as the bytes at `streamPos` of a stream
    /// whose key changes every `blockSize` bytes.
    ///
    /// #### Parameters
    ///
    /// - `data`: the bytes
    /// - `from`: the first byte to decrypt
    /// - `len`: the number of bytes
    /// - `streamPos`: the position of `data[from]` in the encrypted stream
    /// - `blockSize`: 512 for Word, 1024 for Excel
    public void decrypt(byte[] data, int from, int len, long streamPos, int blockSize) {
        for (int i = 0; i < len; i++) {
            long pos = streamPos + i;
            long b = pos / blockSize;
            int o = (int) (pos % blockSize);
            if (b != block || o < offset) {
                rekey(b);
            }
            while (offset < o) {
                next();
            }
            data[from + i] ^= next();
        }
    }

    /// Decrypts `len` bytes at `from` in place with the key stream of block `blockNo` from its
    /// start, as PowerPoint encrypts each persist object.
    ///
    /// #### Parameters
    ///
    /// - `data`: the bytes
    /// - `from`: the first byte
    /// - `len`: the number of bytes
    /// - `blockNo`: the block number, the persist id for PowerPoint
    public void xorBlock(byte[] data, int from, int len, long blockNo) {
        rekey(blockNo);
        for (int i = 0; i < len; i++) {
            data[from + i] ^= next();
        }
    }

    private void rekey(long b) {
        byte[] in = new byte[base.length + 4];
        System.arraycopy(base, 0, in, 0, base.length);
        for (int i = 0; i < 4; i++) {
            in[base.length + i] = (byte) (b >>> (8 * i));
        }
        byte[] key;
        if (cryptoApi) {
            byte[] h = Hash.sha1(in);
            // a 40 bit key is padded with zeros to 128 bits (MS-OFFCRYPTO 2.3.5.2)
            key = new byte[keyBytes == 5 ? 16 : keyBytes];
            System.arraycopy(h, 0, key, 0, keyBytes);
        } else {
            key = Hash.md5(in);
        }
        for (int i = 0; i < 256; i++) {
            state[i] = i;
        }
        int j = 0;
        for (int i = 0; i < 256; i++) {
            j = (j + state[i] + (key[i % key.length] & 0xff)) & 0xff;
            int t = state[i];
            state[i] = state[j];
            state[j] = t;
        }
        si = 0;
        sj = 0;
        block = b;
        offset = 0;
    }

    private int next() {
        si = (si + 1) & 0xff;
        sj = (sj + state[si]) & 0xff;
        int t = state[si];
        state[si] = state[sj];
        state[sj] = t;
        offset++;
        return state[(state[si] + state[sj]) & 0xff];
    }

    private static byte[] utf16(String s) {
        int n = Math.min(s.length(), 255);
        byte[] r = new byte[n * 2];
        for (int i = 0; i < n; i++) {
            char ch = s.charAt(i);
            r[i * 2] = (byte) ch;
            r[i * 2 + 1] = (byte) (ch >> 8);
        }
        return r;
    }

    private static byte[] copy(byte[] b, int off, int len) {
        byte[] r = new byte[len];
        System.arraycopy(b, off, r, 0, len);
        return r;
    }

    private static int u16(byte[] b, int o) {
        return (b[o] & 0xff) | ((b[o + 1] & 0xff) << 8);
    }

    private static int s32(byte[] b, int o) {
        return u16(b, o) | (u16(b, o + 2) << 16);
    }
}
