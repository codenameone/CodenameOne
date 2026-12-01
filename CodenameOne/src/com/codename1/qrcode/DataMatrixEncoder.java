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

/// Data Matrix ECC 200 in square symbols, written from ISO/IEC 16022: ASCII
/// encodation (digit pairs packed), Reed-Solomon over GF(256) with the
/// polynomial 0x12d, and the standard module placement.
final class DataMatrixEncoder {
    // size, data region side, regions per side, data codewords, ECC codewords, blocks
    private static final int[][] SIZES = {
        {10, 8, 1, 3, 5, 1}, {12, 10, 1, 5, 7, 1}, {14, 12, 1, 8, 10, 1}, {16, 14, 1, 12, 12, 1},
        {18, 16, 1, 18, 14, 1}, {20, 18, 1, 22, 18, 1}, {22, 20, 1, 30, 20, 1}, {24, 22, 1, 36, 24, 1},
        {26, 24, 1, 44, 28, 1}, {32, 14, 2, 62, 36, 1}, {36, 16, 2, 86, 42, 1}, {40, 18, 2, 114, 48, 1},
        {44, 20, 2, 144, 56, 1}, {48, 22, 2, 174, 68, 1}, {52, 24, 2, 204, 84, 2}, {64, 14, 4, 280, 112, 2},
        {72, 16, 4, 368, 144, 4}, {80, 18, 4, 456, 192, 4}, {88, 20, 4, 576, 224, 4}, {96, 22, 4, 696, 272, 4},
        {104, 24, 4, 816, 336, 6}, {120, 18, 6, 1050, 408, 6}, {132, 20, 6, 1304, 496, 8}
    };

    private static final int[] EXP = new int[512];
    private static final int[] LOG = new int[256];

    static {
        int x = 1;
        for (int i = 0; i < 255; i++) {
            EXP[i] = x;
            LOG[x] = i;
            x <<= 1;
            if (x > 255) {
                x ^= 0x12d;
            }
        }
        for (int i = 255; i < 512; i++) {
            EXP[i] = EXP[i - 255];
        }
    }

    private int[] grid;
    private int nrow;
    private int ncol;

    private DataMatrixEncoder() {
    }

    static boolean[][] encode(String data) {
        int[] cw = asciiCodewords(data);
        int[] size = null;
        for (int i = 0; i < SIZES.length; i++) {
            if (SIZES[i][3] >= cw.length) {
                size = SIZES[i];
                break;
            }
        }
        if (size == null) {
            throw new IllegalArgumentException("too much data for a Data Matrix symbol");
        }
        int[] all = withErrorCorrection(pad(cw, size[3]), size[4], size[5]);
        DataMatrixEncoder e = new DataMatrixEncoder();
        int region = size[1];
        int regions = size[2];
        e.place(all, region * regions);
        int side = size[0];
        boolean[][] m = new boolean[side][side];
        for (int ry = 0; ry < regions; ry++) {
            for (int rx = 0; rx < regions; rx++) {
                int oy = ry * (region + 2);
                int ox = rx * (region + 2);
                for (int k = 0; k < region + 2; k++) {
                    m[oy + k][ox] = true;
                    m[oy + region + 1][ox + k] = true;
                    m[oy][ox + k] = k % 2 == 0;
                    m[oy + k][ox + region + 1] = k % 2 != 0;
                }
                for (int y = 0; y < region; y++) {
                    for (int x = 0; x < region; x++) {
                        int v = e.grid[(ry * region + y) * e.ncol + rx * region + x];
                        m[oy + 1 + y][ox + 1 + x] = v == 1;
                    }
                }
            }
        }
        return m;
    }

    /// ASCII encodation: two digits in one codeword, other characters as
    /// value plus one, bytes above 127 behind an upper shift.
    static int[] asciiCodewords(String data) {
        int[] out = new int[data.length() * 2];
        int n = 0;
        int i = 0;
        while (i < data.length()) {
            char c = data.charAt(i);
            if (c > 255) {
                throw new IllegalArgumentException("Data Matrix takes characters 0 to 255");
            }
            if (isDigit(c) && i + 1 < data.length() && isDigit(data.charAt(i + 1))) {
                out[n++] = 130 + (c - '0') * 10 + (data.charAt(i + 1) - '0');
                i += 2;
                continue;
            }
            if (c > 127) {
                out[n++] = 235;
                out[n++] = c - 127;
            } else {
                out[n++] = c + 1;
            }
            i++;
        }
        int[] r = new int[n];
        System.arraycopy(out, 0, r, 0, n);
        return r;
    }

    private static boolean isDigit(char c) {
        return c >= '0' && c <= '9';
    }

    private static int[] pad(int[] cw, int capacity) {
        int[] r = new int[capacity];
        System.arraycopy(cw, 0, r, 0, cw.length);
        for (int i = cw.length; i < capacity; i++) {
            if (i == cw.length) {
                r[i] = 129;
            } else {
                int v = 129 + ((149 * (i + 1)) % 253) + 1;
                r[i] = v > 254 ? v - 254 : v;
            }
        }
        return r;
    }

    /// Reed-Solomon check codewords for one block: the remainder of the data
    /// times x^n divided by the product of (x - 2^i) for i from 1 to n.
    static int[] reedSolomon(int[] data, int n) {
        int[] gen = new int[n + 1];
        gen[0] = 1;
        for (int i = 1; i <= n; i++) {
            for (int j = i; j > 0; j--) {
                gen[j] = gen[j - 1] ^ mul(gen[j], EXP[i]);
            }
            gen[0] = mul(gen[0], EXP[i]);
        }
        // gen[k] is the coefficient of x^k; gen[n] == 1
        int[] rem = new int[n];
        for (int i = 0; i < data.length; i++) {
            int f = data[i] ^ rem[0];
            for (int j = 0; j < n - 1; j++) {
                rem[j] = rem[j + 1] ^ mul(f, gen[n - 1 - j]);
            }
            rem[n - 1] = mul(f, gen[0]);
        }
        return rem;
    }

    private static int mul(int a, int b) {
        if (a == 0 || b == 0) {
            return 0;
        }
        return EXP[LOG[a] + LOG[b]];
    }

    private static int[] withErrorCorrection(int[] data, int eccTotal, int blocks) {
        int[] all = new int[data.length + eccTotal];
        System.arraycopy(data, 0, all, 0, data.length);
        int eccPerBlock = eccTotal / blocks;
        for (int b = 0; b < blocks; b++) {
            int count = 0;
            for (int i = b; i < data.length; i += blocks) {
                count++;
            }
            int[] block = new int[count];
            for (int i = b, k = 0; i < data.length; i += blocks) {
                block[k++] = data[i];
            }
            int[] ecc = reedSolomon(block, eccPerBlock);
            for (int k = 0; k < eccPerBlock; k++) {
                all[data.length + b + k * blocks] = ecc[k];
            }
        }
        return all;
    }

    private void place(int[] cw, int side) {
        nrow = side;
        ncol = side;
        grid = new int[side * side];
        for (int i = 0; i < grid.length; i++) {
            grid[i] = -1;
        }
        int chr = 0;
        int row = 4;
        int col = 0;
        do {
            if (row == nrow && col == 0) {
                corner(cw[chr++], new int[] {nrow - 1, 0, nrow - 1, 1, nrow - 1, 2, 0, ncol - 2,
                    0, ncol - 1, 1, ncol - 1, 2, ncol - 1, 3, ncol - 1});
            }
            if (row == nrow - 2 && col == 0 && ncol % 4 != 0) {
                corner(cw[chr++], new int[] {nrow - 3, 0, nrow - 2, 0, nrow - 1, 0, 0, ncol - 4,
                    0, ncol - 3, 0, ncol - 2, 0, ncol - 1, 1, ncol - 1});
            }
            if (row == nrow - 2 && col == 0 && ncol % 8 == 4) {
                corner(cw[chr++], new int[] {nrow - 3, 0, nrow - 2, 0, nrow - 1, 0, 0, ncol - 2,
                    0, ncol - 1, 1, ncol - 1, 2, ncol - 1, 3, ncol - 1});
            }
            if (row == nrow + 4 && col == 2 && ncol % 8 == 0) {
                corner(cw[chr++], new int[] {nrow - 1, 0, nrow - 1, ncol - 1, 0, ncol - 3, 0, ncol - 2,
                    0, ncol - 1, 1, ncol - 3, 1, ncol - 2, 1, ncol - 1});
            }
            do {
                if (row < nrow && col >= 0 && grid[row * ncol + col] < 0) {
                    utah(row, col, cw[chr++]);
                }
                row -= 2;
                col += 2;
            } while (row >= 0 && col < ncol);
            row += 1;
            col += 3;
            do {
                if (row >= 0 && col < ncol && grid[row * ncol + col] < 0) {
                    utah(row, col, cw[chr++]);
                }
                row += 2;
                col -= 2;
            } while (row < nrow && col >= 0);
            row += 3;
            col += 1;
        } while (row < nrow || col < ncol);
        if (grid[nrow * ncol - 1] < 0) {
            grid[nrow * ncol - 1] = 1;
            grid[nrow * ncol - 2] = 0;
            grid[(nrow - 1) * ncol - 1] = 0;
            grid[(nrow - 1) * ncol - 2] = 1;
        }
    }

    private void module(int row, int col, int value, int bit) {
        int r = row;
        int c = col;
        if (r < 0) {
            r += nrow;
            c += 4 - ((nrow + 4) % 8);
        }
        if (c < 0) {
            c += ncol;
            r += 4 - ((ncol + 4) % 8);
        }
        grid[r * ncol + c] = (value >> (8 - bit)) & 1;
    }

    private void utah(int row, int col, int value) {
        module(row - 2, col - 2, value, 1);
        module(row - 2, col - 1, value, 2);
        module(row - 1, col - 2, value, 3);
        module(row - 1, col - 1, value, 4);
        module(row - 1, col, value, 5);
        module(row, col - 2, value, 6);
        module(row, col - 1, value, 7);
        module(row, col, value, 8);
    }

    private void corner(int value, int[] pos) {
        for (int i = 0; i < 8; i++) {
            module(pos[i * 2], pos[i * 2 + 1], value, i + 1);
        }
    }
}
