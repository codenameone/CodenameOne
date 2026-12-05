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

class Pdf417AztecTest {

    private static String bits(boolean[] r, int from, int len) {
        StringBuilder sb = new StringBuilder();
        for (int i = from; i < from + len; i++) {
            sb.append(r[i] ? '1' : '0');
        }
        return sb.toString();
    }

    @Test
    void pdf417GeneratorMatchesAnnexF() {
        assertArrayEquals(new int[]{27, 917}, Pdf417Encoder.generator(2));
        assertArrayEquals(new int[]{522, 568, 723, 809}, Pdf417Encoder.generator(4));
    }

    /// Long division of d(x) * x^k by prod(x - 3^i), negated, all mod 929.
    private static int[] pdf417Ec(int[] data, int k) {
        long[] g = new long[k + 1];
        g[0] = 1;
        long root = 1;
        for (int i = 1; i <= k; i++) {
            root = root * 3 % 929;
            long[] n = new long[k + 1];
            for (int j = 0; j < i; j++) {
                n[j + 1] = (n[j + 1] + g[j]) % 929;
                n[j] = (n[j] + g[j] * (929 - root)) % 929;
            }
            g = n;
        }
        long[] r = new long[data.length + k];
        for (int i = 0; i < data.length; i++) {
            r[i] = data[i];
        }
        for (int i = 0; i < data.length; i++) {
            long f = r[i] % 929;
            for (int j = 0; j <= k; j++) {
                r[i + j] = ((r[i + j] - f * g[k - j]) % 929 + 929) % 929;
            }
        }
        int[] out = new int[k];
        for (int j = 0; j < k; j++) {
            out[j] = (int) ((929 - r[data.length + j]) % 929);
        }
        return out;
    }

    @Test
    void pdf417ErrorCorrectionIsTheRemainder() {
        int[] data = {5, 453, 178, 121, 239};
        assertArrayEquals(pdf417Ec(data, 8), Pdf417Encoder.errorCorrection(data, 8));
        int[] data2 = {16, 901, 65, 66, 67, 900, 900, 1, 2, 3, 4, 5, 6, 7, 8, 9};
        assertArrayEquals(pdf417Ec(data2, 16), Pdf417Encoder.errorCorrection(data2, 16));
    }

    @Test
    void pdf417ByteCompaction() {
        int[] cw = Pdf417Encoder.byteCompaction("ABCDEFG".getBytes());
        assertEquals(901, cw[0]);
        long v = 0;
        for (int i = 1; i <= 5; i++) {
            v = v * 900 + cw[i];
        }
        assertEquals(0x414243444546L, v);
        assertEquals('G', cw[6]);
        assertEquals(924, Pdf417Encoder.byteCompaction("ABCDEF".getBytes())[0]);
    }

    @Test
    void pdf417StartStopAndDimensions() {
        boolean[][] m = BarcodeImage.encode(BarcodeImage.PDF417, "Codename One PDF417");
        int w = m[0].length;
        assertEquals(0, (w - 69) % 17, "width is 17 * columns + 69");
        assertEquals(0, m.length % Pdf417Encoder.ROW_HEIGHT);
        assertTrue(m.length / Pdf417Encoder.ROW_HEIGHT >= 3);
        for (boolean[] r : m) {
            assertEquals("11111111010101000", bits(r, 0, 17));
            assertEquals("111111101000101001", bits(r, w - 18, 18));
        }
    }

    @Test
    void pdf417RejectsTooMuchData() {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < 1300; i++) {
            sb.append('x');
        }
        String s = sb.toString();
        assertThrows(IllegalArgumentException.class, () -> BarcodeImage.encode(BarcodeImage.PDF417, s));
    }

    /// GF(16), x^4 + x + 1, generator roots alpha^1..alpha^n, by long division.
    private static int[] gf16Ec(int[] data, int n) {
        int[] exp = new int[15];
        int x = 1;
        for (int i = 0; i < 15; i++) {
            exp[i] = x;
            x <<= 1;
            if (x >= 16) {
                x ^= 0x13;
            }
        }
        int[] g = {1};
        for (int i = 1; i <= n; i++) {
            int[] ng = new int[g.length + 1];
            for (int j = 0; j < g.length; j++) {
                ng[j] ^= g[j];
                ng[j + 1] ^= mul16(g[j], exp[i % 15], exp);
            }
            g = ng;
        }
        int[] r = new int[data.length + n];
        System.arraycopy(data, 0, r, 0, data.length);
        for (int i = 0; i < data.length; i++) {
            int f = r[i];
            for (int j = 0; j < g.length; j++) {
                r[i + j] ^= mul16(f, g[j], exp);
            }
        }
        int[] out = new int[n];
        System.arraycopy(r, data.length, out, 0, n);
        return out;
    }

    private static int mul16(int a, int b, int[] exp) {
        if (a == 0 || b == 0) {
            return 0;
        }
        int la = 0;
        int lb = 0;
        for (int i = 0; i < 15; i++) {
            if (exp[i] == a) {
                la = i;
            }
            if (exp[i] == b) {
                lb = i;
            }
        }
        return exp[(la + lb) % 15];
    }

    @Test
    void aztecReedSolomonMatchesLongDivision() {
        assertArrayEquals(gf16Ec(new int[]{0, 2}, 5), AztecEncoder.reedSolomon(new int[]{0, 2}, 2, 5, 0x13, 16));
        assertArrayEquals(gf16Ec(new int[]{9, 3, 14}, 7), AztecEncoder.reedSolomon(new int[]{9, 3, 14}, 3, 7, 0x13, 16));
    }

    @Test
    void aztecCompactBullseyeAndModeMessage() {
        boolean[][] m = BarcodeImage.encode(BarcodeImage.AZTEC, "A");
        assertEquals(15, m.length);
        assertEquals(15, m[0].length);
        int c = 7;
        for (int d = 0; d <= 4; d++) {
            boolean dark = d % 2 == 0;
            assertEquals(dark, m[c - d][c], "ring " + d);
            assertEquals(dark, m[c][c + d], "ring " + d);
        }
        // B/S 11111, length 00001, 'A' 01000001: the first 6 bit word 111110
        // has its five high bits set, so a bit is stuffed and it takes four
        // words. layers-1 = 0, words-1 = 3.
        int[] ec = gf16Ec(new int[]{0, 3}, 5);
        StringBuilder want = new StringBuilder("00000011");
        for (int v : ec) {
            for (int i = 3; i >= 0; i--) {
                want.append((v >> i) & 1);
            }
        }
        StringBuilder got = new StringBuilder();
        for (int i = 0; i < 7; i++) {
            got.append(m[c - 5][c - 3 + i] ? '1' : '0');
        }
        for (int i = 0; i < 7; i++) {
            got.append(m[c - 3 + i][c + 5] ? '1' : '0');
        }
        assertEquals(want.substring(0, 14), got.toString());
    }

    @Test
    void aztecFullSymbolForLongerData() {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < 120; i++) {
            sb.append((char) ('a' + i % 26));
        }
        boolean[][] m = BarcodeImage.encode(BarcodeImage.AZTEC, sb.toString());
        boolean found = false;
        for (int l = 4; l <= 32; l++) {
            if (AztecEncoder.matrixSize(l, false) == m.length) {
                found = true;
            }
        }
        assertTrue(found, "size " + m.length + " is a full symbol size");
        int c = m.length / 2;
        for (int d = 0; d <= 6; d++) {
            assertEquals(d % 2 == 0, m[c][c - d], "ring " + d);
        }
    }
}
