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

/// The XOR obfuscation of the Office 97-2003 binary formats, MS-OFFCRYPTO 2.3.7: the 16 bit
/// password verifier (2.3.7.1), the XOR key and the 16 byte XOR array of method 1 (2.3.7.2), and
/// the two ways the array is applied. Excel (MS-XLS 2.2.10) rotates every byte and indexes the
/// array by the byte's stream position plus the size of its record; Word (MS-DOC 2.2.6.1) only
/// XORs, indexes by the stream position, and leaves a zero byte, or a byte that would decode to
/// zero, as it is. This is obfuscation, not encryption; only reading is supported.
public final class XorObfuscation {
    private static final int[] PAD = {
        0xBB, 0xFF, 0xFF, 0xBA, 0xFF, 0xFF, 0xB9, 0x80,
        0x00, 0xBE, 0x0F, 0x00, 0xBF, 0x0F, 0x00,
    };

    private static final int[] INITIAL_CODE = {
        0xE1F0, 0x1D0F, 0xCC9C, 0x84C0, 0x110C, 0x0E10, 0xF1CE, 0x313E,
        0x1872, 0xE139, 0xD40F, 0x84F9, 0x280C, 0xA96A, 0x4EC3,
    };

    private static final int[] XOR_MATRIX = {
        0xAEFC, 0x4DD9, 0x9BB2, 0x2745, 0x4E8A, 0x9D14, 0x2A09, 0x7B61,
        0xF6C2, 0xFDA5, 0xEB6B, 0xC6F7, 0x9DCF, 0x2BBF, 0x4563, 0x8AC6,
        0x05AD, 0x0B5A, 0x16B4, 0x2D68, 0x5AD0, 0x0375, 0x06EA, 0x0DD4,
        0x1BA8, 0x3750, 0x6EA0, 0xDD40, 0xD849, 0xA0B3, 0x5147, 0xA28E,
        0x553D, 0xAA7A, 0x44D5, 0x6F45, 0xDE8A, 0xAD35, 0x4A4B, 0x9496,
        0x390D, 0x721A, 0xEB23, 0xC667, 0x9CEF, 0x29FF, 0x53FE, 0xA7FC,
        0x5FD9, 0x47D3, 0x8FA6, 0x0F6D, 0x1EDA, 0x3DB4, 0x7B68, 0xF6D0,
        0xB861, 0x60E3, 0xC1C6, 0x93AD, 0x377B, 0x6EF6, 0xDDEC, 0x45A0,
        0x8B40, 0x06A1, 0x0D42, 0x1A84, 0x3508, 0x6A10, 0xAA51, 0x4483,
        0x8906, 0x022D, 0x045A, 0x08B4, 0x1168, 0x76B4, 0xED68, 0xCAF1,
        0x85C3, 0x1BA7, 0x374E, 0x6E9C, 0x3730, 0x6E60, 0xDCC0, 0xA9A1,
        0x4363, 0x86C6, 0x1DAD, 0x3331, 0x6662, 0xCCC4, 0x89A9, 0x0373,
        0x06E6, 0x0DCC, 0x1021, 0x2042, 0x4084, 0x8108, 0x1231, 0x2462,
        0x48C4,
    };

    private final int[] array;

    private XorObfuscation(int[] array) {
        this.array = array;
    }

    /// Checks `password` against the stored verifier and prepares the XOR array.
    ///
    /// #### Parameters
    ///
    /// - `password`: the password, or null when none is known yet
    /// - `verifier`: the 16 bit password verifier stored in the file
    ///
    /// #### Returns
    ///
    /// the deobfuscator
    ///
    /// #### Throws
    ///
    /// - `EncryptedFileException`: when the password is missing or wrong
    public static XorObfuscation open(String password, int verifier) throws EncryptedFileException {
        if (password == null) {
            throw new EncryptedFileException("This document is password protected", false);
        }
        byte[] pw = passwordBytes(password);
        // a plain compare, not a constant time one: the verifier is 16 bits in the file
        // itself, so anyone holding the file finds a matching password in microseconds and
        // a timing difference reveals nothing more
        if (pw.length == 0 || verifier(pw) != (verifier & 0xFFFF)) {
            throw new EncryptedFileException("The password is wrong", true);
        }
        return new XorObfuscation(xorArray(pw));
    }

    /// The password as at most 15 single bytes: each character's low byte, or its high byte when
    /// the low one is zero (MS-OFFCRYPTO 2.3.7.1).
    static byte[] passwordBytes(String password) {
        int n = Math.min(15, password.length());
        byte[] b = new byte[n];
        for (int i = 0; i < n; i++) {
            char c = password.charAt(i);
            int lo = c & 0xFF;
            b[i] = (byte) (lo != 0 ? lo : (c >> 8) & 0xFF);
        }
        return b;
    }

    /// The password verifier, MS-OFFCRYPTO 2.3.7.1: the bytes are folded in from the last to
    /// the first, then the length.
    static int verifier(byte[] pw) {
        int v = 0;
        for (int i = pw.length; i >= 0; i--) {
            int c = i == 0 ? pw.length : pw[i - 1] & 0xFF;
            int hi = (v & 0x4000) == 0 ? 0 : 1;
            v = (hi ^ ((v << 1) & 0x7FFF)) ^ c;
        }
        return v ^ 0xCE4B;
    }

    /// The XOR key of method 1, MS-OFFCRYPTO 2.3.7.2.
    static int xorKey(byte[] pw) {
        int key = INITIAL_CODE[pw.length - 1];
        int element = 0x68;
        for (int i = pw.length - 1; i >= 0; i--) {
            int c = pw[i] & 0xFF;
            for (int bit = 0; bit < 7; bit++) {
                if ((c & 0x40) != 0) {
                    key ^= XOR_MATRIX[element];
                }
                c = (c << 1) & 0xFF;
                element--;
            }
        }
        return key & 0xFFFF;
    }

    private static int xorRor(int a, int b) {
        int v = (a ^ b) & 0xFF;
        return ((v >>> 1) | (v << 7)) & 0xFF;
    }

    /// The XOR array of method 1, MS-OFFCRYPTO 2.3.7.2.
    static int[] xorArray(byte[] pw) {
        int key = xorKey(pw);
        int hi = (key >>> 8) & 0xFF;
        int lo = key & 0xFF;
        int[] a = new int[16];
        int index = pw.length;
        if ((index & 1) == 1) {
            a[index] = xorRor(PAD[0], hi);
            index--;
            a[index] = xorRor(pw[pw.length - 1] & 0xFF, lo);
        }
        while (index > 0) {
            index--;
            a[index] = xorRor(pw[index] & 0xFF, hi);
            index--;
            a[index] = xorRor(pw[index] & 0xFF, lo);
        }
        index = 15;
        int pad = 15 - pw.length;
        while (pad > 0) {
            a[index] = xorRor(PAD[pad], hi);
            index--;
            pad--;
            a[index] = xorRor(PAD[pad], lo);
            index--;
            pad--;
        }
        return a;
    }

    /// Deobfuscates bytes of one Excel record body in place.
    ///
    /// #### Parameters
    ///
    /// - `data`: the stream
    /// - `from`: the first byte to deobfuscate
    /// - `len`: the number of bytes
    /// - `recordLength`: the size of the record body the bytes belong to
    public void decryptExcel(byte[] data, int from, int len, int recordLength) {
        for (int i = 0; i < len; i++) {
            int p = from + i;
            int v = (data[p] & 0xFF) ^ array[(p + recordLength) & 15];
            data[p] = (byte) (((v >>> 5) | (v << 3)) & 0xFF);
        }
    }

    /// Deobfuscates the bytes of a Word stream from `from` to its end in place.
    ///
    /// #### Parameters
    ///
    /// - `data`: the stream
    /// - `from`: the first obfuscated byte
    public void decryptWord(byte[] data, int from) {
        for (int p = from; p < data.length; p++) {
            int c = data[p] & 0xFF;
            int v = c ^ array[p & 15];
            if (c != 0 && v != 0) {
                data[p] = (byte) v;
            }
        }
    }
}
