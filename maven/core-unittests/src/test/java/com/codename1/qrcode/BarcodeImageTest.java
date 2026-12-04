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
package com.codename1.qrcode;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class BarcodeImageTest {

    private static String row(boolean[][] m) {
        StringBuilder sb = new StringBuilder();
        for (boolean b : m[0]) {
            sb.append(b ? '1' : '0');
        }
        return sb.toString();
    }

    @Test
    void checkDigits() {
        assertEquals(1, BarcodeImage.checkDigit("400638133393"));
        assertEquals(7, BarcodeImage.checkDigit("7351353"));
        assertEquals(2, BarcodeImage.checkDigit("03600029145"));
    }

    @Test
    void code128TableIsElevenModulesEach() {
        for (int i = 0; i < 106; i++) {
            int sum = 0;
            for (char c : BarcodeImage.C128[i].toCharArray()) {
                sum += c - '0';
            }
            assertEquals(11, sum, "value " + i);
        }
    }

    @Test
    void code128SetBAndChecksum() {
        // Start B (104), "A"=33, "B"=34, "C"=35; checksum computed by hand.
        int sum = 104 + 33 * 1 + 34 * 2 + 35 * 3;
        assertArrayEquals(new int[] {104, 33, 34, 35, sum % 103, 106}, BarcodeImage.code128Codewords("ABC"));
        String modules = row(BarcodeImage.encode(BarcodeImage.CODE_128, "ABC"));
        // Start B 211214, "A" 111323, ... stop 2331112.
        assertTrue(modules.startsWith("11010010000" + "10100011000"));
        assertTrue(modules.endsWith("1100011101011"));
        assertEquals(11 * 5 + 13, modules.length());
    }

    @Test
    void code128PacksDigitsInSetC() {
        assertArrayEquals(new int[] {105, 12, 34, 56, (105 + 12 + 34 * 2 + 56 * 3) % 103, 106},
                BarcodeImage.code128Codewords("123456"));
        int[] mixed = BarcodeImage.code128Codewords("X12345");
        // B, X, one digit in B, then C for 2345
        assertEquals(104, mixed[0]);
        assertEquals('X' - 32, mixed[1]);
        assertEquals('1' - 32, mixed[2]);
        assertEquals(99, mixed[3]);
        assertEquals(23, mixed[4]);
        assertEquals(45, mixed[5]);
        int[] ctl = BarcodeImage.code128Codewords("\t");
        assertEquals(103, ctl[0]);
        assertEquals(9 + 64, ctl[1]);
    }

    @Test
    void ean13Pattern() {
        String m = row(BarcodeImage.encode(BarcodeImage.EAN_13, "4006381333931"));
        assertEquals(95, m.length());
        // first digit 4 -> LGLLGG; digit 2 is "0" in L, digit 3 is "0" in G
        assertEquals("101" + "0001101" + "0100111", m.substring(0, 17));
        assertEquals("01010", m.substring(45, 50));
        // last digit 1 in R
        assertEquals("1100110" + "101", m.substring(85));
        assertEquals(m, row(BarcodeImage.encode(BarcodeImage.EAN_13, "400638133393")));
    }

    @Test
    void ean8AndUpcA() {
        assertEquals(67, row(BarcodeImage.encode(BarcodeImage.EAN_8, "7351353")).length());
        assertEquals(95, row(BarcodeImage.encode(BarcodeImage.UPC_A, "036000291452")).length());
    }

    @Test
    void code39AndItf() {
        String c = row(BarcodeImage.encode(BarcodeImage.CODE_39, "A"));
        // three characters of 6 narrow + 3 wide (x3) = 15 modules, plus two gaps
        assertEquals(15 * 3 + 2, c.length());
        for (int p : BarcodeImage.C39) {
            assertEquals(3, Integer.bitCount(p));
        }
        String i = row(BarcodeImage.encode(BarcodeImage.ITF, "1234"));
        // start 4 + 2 pairs of 2 * (3 narrow + 2 wide) = 18 each + stop 5
        assertEquals(4 + 2 * 18 + 5, i.length());
    }

    @Test
    void invalidDataThrows() {
        assertThrows(IllegalArgumentException.class, () -> BarcodeImage.encode(BarcodeImage.EAN_13, "4006381333932"));
        assertThrows(IllegalArgumentException.class, () -> BarcodeImage.encode(BarcodeImage.EAN_13, "40063813339a"));
        assertThrows(IllegalArgumentException.class, () -> BarcodeImage.encode(BarcodeImage.CODE_39, "abc"));
        assertThrows(IllegalArgumentException.class, () -> BarcodeImage.encode(BarcodeImage.ITF, "123"));
        assertThrows(IllegalArgumentException.class, () -> BarcodeImage.encode(BarcodeImage.CODE_128, String.valueOf((char) 0xe9)));
        assertThrows(IllegalArgumentException.class, () -> BarcodeImage.encode(99, "1"));
    }

    @Test
    void dataMatrixReedSolomonKnownVector() {
        // ISO/IEC 16022 worked example: "123456" in a 10x10 symbol.
        int[] data = DataMatrixEncoder.asciiCodewords("123456");
        assertArrayEquals(new int[] {142, 164, 186}, data);
        assertArrayEquals(new int[] {114, 25, 5, 88, 102}, DataMatrixEncoder.reedSolomon(data, 5));
        assertArrayEquals(independentRs(new int[] {1, 2, 3, 4, 5, 6, 7, 8}, 10),
                DataMatrixEncoder.reedSolomon(new int[] {1, 2, 3, 4, 5, 6, 7, 8}, 10));
    }

    // Long division by the generator, written independently with bitwise
    // GF(256) multiplication (no tables) over the polynomial 0x12d.
    private static int[] independentRs(int[] data, int n) {
        int[] gen = {1};
        int alpha = 1;
        for (int i = 1; i <= n; i++) {
            alpha = gmul(alpha, 2);
            int[] next = new int[gen.length + 1];
            for (int j = 0; j < gen.length; j++) {
                next[j] ^= gen[j];
                next[j + 1] ^= gmul(gen[j], alpha);
            }
            gen = next; // highest degree first
        }
        int[] msg = new int[data.length + n];
        System.arraycopy(data, 0, msg, 0, data.length);
        for (int i = 0; i < data.length; i++) {
            int f = msg[i];
            if (f != 0) {
                for (int j = 0; j < gen.length; j++) {
                    msg[i + j] ^= gmul(gen[j], f);
                }
            }
        }
        int[] r = new int[n];
        System.arraycopy(msg, data.length, r, 0, n);
        return r;
    }

    private static int gmul(int a, int b) {
        int r = 0;
        while (b != 0) {
            if ((b & 1) != 0) {
                r ^= a;
            }
            a <<= 1;
            if ((a & 0x100) != 0) {
                a ^= 0x12d;
            }
            b >>= 1;
        }
        return r;
    }

    @Test
    void dataMatrixSizesAndFinder() {
        assertEquals(10, BarcodeImage.encode(BarcodeImage.DATA_MATRIX, "123456").length);
        assertEquals(12, BarcodeImage.encode(BarcodeImage.DATA_MATRIX, "Hello").length);
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < 70; i++) {
            sb.append('x');
        }
        boolean[][] m = BarcodeImage.encode(BarcodeImage.DATA_MATRIX, sb.toString());
        assertEquals(36, m.length);
        for (int k = 0; k < 36; k++) {
            assertTrue(m[k][0], "left edge");
            assertTrue(m[35][k], "bottom edge");
            assertEquals(k % 2 == 0, m[0][k], "top clock");
        }
        // a two by two symbol has a finder in each region
        assertTrue(m[17][17] && m[17][0] && m[18][0]);
    }

    @Test
    void qrDelegates() {
        assertEquals(QrCode.encode("hi", QrCode.ECC_MEDIUM).getSize(),
                BarcodeImage.encode(BarcodeImage.QR_CODE, "hi").length);
    }
}
