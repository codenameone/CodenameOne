/*
 * Copyright 2013 ZXing authors
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *      http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */
/*
 * Rewritten for Codename One from ZXing's com.google.zxing.aztec.encoder.Encoder
 * and com.google.zxing.common.reedsolomon: data is carried in one binary shift
 * from upper mode instead of ZXing's optimizing high-level encoder, the
 * Galois fields and Reed-Solomon coder are folded into this class, and the
 * source is Java 5 with no ZXing types.
 */
package com.codename1.qrcode;

/// Aztec encoder behind [BarcodeImage#AZTEC]: the smallest compact (one to
/// four layers) or full (up to 32 layers) symbol holding the data with at
/// least a third of the bits spent on error correction.
final class AztecEncoder {
    static final int EC_PERCENT = 33;
    private static final int[] WORD_SIZE = {
        4, 6, 6, 8, 8, 8, 8, 8, 8, 10, 10, 10, 10, 10, 10, 10, 10, 10, 10, 10, 10, 10, 10,
        12, 12, 12, 12, 12, 12, 12, 12, 12, 12
    };

    private AztecEncoder() {
    }

    /// Bit buffer, most significant bit first.
    static final class Bits {
        boolean[] b = new boolean[64];
        int size;

        void add(int value, int n) {
            for (int i = n - 1; i >= 0; i--) {
                if (size == b.length) {
                    boolean[] nb = new boolean[size * 2];
                    System.arraycopy(b, 0, nb, 0, size);
                    b = nb;
                }
                b[size++] = ((value >> i) & 1) != 0;
            }
        }

        boolean get(int i) {
            return i < size && b[i];
        }
    }

    /// Upper mode binary shift (code 31), the length, then every byte.
    static Bits highLevel(byte[] data) {
        int len = data.length;
        if (len > 2047 + 31) {
            throw new IllegalArgumentException("too much data for an Aztec symbol");
        }
        Bits bits = new Bits();
        bits.add(31, 5);
        if (len <= 31) {
            bits.add(len, 5);
        } else {
            bits.add(0, 5);
            bits.add(len - 31, 11);
        }
        for (int i = 0; i < len; i++) {
            bits.add(data[i] & 0xff, 8);
        }
        return bits;
    }

    static int totalBitsInLayer(int layers, boolean compact) {
        return ((compact ? 88 : 112) + 16 * layers) * layers;
    }

    /// Symbol side in modules, alignment grid included.
    static int matrixSize(int layers, boolean compact) {
        int base = (compact ? 11 : 14) + layers * 4;
        return compact ? base : base + 1 + 2 * ((base / 2 - 1) / 15);
    }

    static boolean[][] encode(byte[] data) {
        Bits bits = highLevel(data);
        int eccBits = bits.size * EC_PERCENT / 100 + 11;
        int totalSizeBits = bits.size + eccBits;
        boolean compact = false;
        int layers = 0;
        int totalBitsInLayer = 0;
        int wordSize = 0;
        Bits stuffed = null;
        for (int i = 0; ; i++) {
            if (i > 32) {
                throw new IllegalArgumentException("too much data for an Aztec symbol");
            }
            compact = i <= 3;
            layers = compact ? i + 1 : i;
            totalBitsInLayer = totalBitsInLayer(layers, compact);
            if (totalSizeBits > totalBitsInLayer) {
                continue;
            }
            if (stuffed == null || wordSize != WORD_SIZE[layers]) {
                wordSize = WORD_SIZE[layers];
                stuffed = stuffBits(bits, wordSize);
            }
            int usable = totalBitsInLayer - (totalBitsInLayer % wordSize);
            if (compact && stuffed.size > wordSize * 64) {
                continue;
            }
            if (stuffed.size + eccBits <= usable) {
                break;
            }
        }
        Bits message = checkWords(stuffed, totalBitsInLayer, wordSize);
        int words = stuffed.size / wordSize;
        Bits mode = modeMessage(compact, layers, words);
        int base = (compact ? 11 : 14) + layers * 4;
        int[] map = new int[base];
        int size = matrixSize(layers, compact);
        if (compact) {
            for (int i = 0; i < base; i++) {
                map[i] = i;
            }
        } else {
            int origCenter = base / 2;
            int center = size / 2;
            for (int i = 0; i < origCenter; i++) {
                int off = i + i / 15;
                map[origCenter - i - 1] = center - off - 1;
                map[origCenter + i] = center + off + 1;
            }
        }
        boolean[][] m = new boolean[size][size];
        for (int i = 0, rowOffset = 0; i < layers; i++) {
            int rowSize = (layers - i) * 4 + (compact ? 9 : 12);
            for (int j = 0; j < rowSize; j++) {
                int co = j * 2;
                for (int k = 0; k < 2; k++) {
                    if (message.get(rowOffset + co + k)) {
                        set(m, map[i * 2 + k], map[i * 2 + j]);
                    }
                    if (message.get(rowOffset + rowSize * 2 + co + k)) {
                        set(m, map[i * 2 + j], map[base - 1 - i * 2 - k]);
                    }
                    if (message.get(rowOffset + rowSize * 4 + co + k)) {
                        set(m, map[base - 1 - i * 2 - k], map[base - 1 - i * 2 - j]);
                    }
                    if (message.get(rowOffset + rowSize * 6 + co + k)) {
                        set(m, map[base - 1 - i * 2 - j], map[i * 2 + k]);
                    }
                }
            }
            rowOffset += rowSize * 8;
        }
        drawModeMessage(m, compact, size, mode);
        int c = size / 2;
        if (compact) {
            bullsEye(m, c, 5);
        } else {
            bullsEye(m, c, 7);
            for (int i = 0, j = 0; i < base / 2 - 1; i += 15, j += 16) {
                for (int k = c & 1; k < size; k += 2) {
                    set(m, c - j, k);
                    set(m, c + j, k);
                    set(m, k, c - j);
                    set(m, k, c + j);
                }
            }
        }
        return m;
    }

    private static void set(boolean[][] m, int x, int y) {
        m[y][x] = true;
    }

    private static void bullsEye(boolean[][] m, int c, int size) {
        for (int i = 0; i < size; i += 2) {
            for (int j = c - i; j <= c + i; j++) {
                set(m, j, c - i);
                set(m, j, c + i);
                set(m, c - i, j);
                set(m, c + i, j);
            }
        }
        set(m, c - size, c - size);
        set(m, c - size + 1, c - size);
        set(m, c - size, c - size + 1);
        set(m, c + size, c - size);
        set(m, c + size, c - size + 1);
        set(m, c + size, c + size - 1);
    }

    static Bits modeMessage(boolean compact, int layers, int words) {
        Bits mode = new Bits();
        if (compact) {
            mode.add(layers - 1, 2);
            mode.add(words - 1, 6);
            return checkWords(mode, 28, 4);
        }
        mode.add(layers - 1, 5);
        mode.add(words - 1, 11);
        return checkWords(mode, 40, 4);
    }

    private static void drawModeMessage(boolean[][] m, boolean compact, int size, Bits mode) {
        int c = size / 2;
        if (compact) {
            for (int i = 0; i < 7; i++) {
                int off = c - 3 + i;
                if (mode.get(i)) {
                    set(m, off, c - 5);
                }
                if (mode.get(i + 7)) {
                    set(m, c + 5, off);
                }
                if (mode.get(20 - i)) {
                    set(m, off, c + 5);
                }
                if (mode.get(27 - i)) {
                    set(m, c - 5, off);
                }
            }
        } else {
            for (int i = 0; i < 10; i++) {
                int off = c - 5 + i + i / 5;
                if (mode.get(i)) {
                    set(m, off, c - 7);
                }
                if (mode.get(i + 10)) {
                    set(m, c + 7, off);
                }
                if (mode.get(29 - i)) {
                    set(m, off, c + 7);
                }
                if (mode.get(39 - i)) {
                    set(m, c - 7, off);
                }
            }
        }
    }

    private static Bits checkWords(Bits in, int totalBits, int wordSize) {
        int dataWords = in.size / wordSize;
        int totalWords = totalBits / wordSize;
        int[] words = new int[totalWords];
        for (int i = 0; i < dataWords; i++) {
            int v = 0;
            for (int j = 0; j < wordSize; j++) {
                if (in.get(i * wordSize + j)) {
                    v |= 1 << (wordSize - j - 1);
                }
            }
            words[i] = v;
        }
        int[] ec = reedSolomon(words, dataWords, totalWords - dataWords, primitive(wordSize), 1 << wordSize);
        System.arraycopy(ec, 0, words, dataWords, ec.length);
        Bits out = new Bits();
        out.add(0, totalBits % wordSize);
        for (int i = 0; i < totalWords; i++) {
            out.add(words[i], wordSize);
        }
        return out;
    }

    /// The field polynomial Aztec uses for a codeword size.
    static int primitive(int wordSize) {
        switch (wordSize) {
            case 4:
                return 0x13;
            case 6:
                return 0x43;
            case 8:
                return 0x12d;
            case 10:
                return 0x409;
            default:
                return 0x1069;
        }
    }

    /// Reed-Solomon check words over GF(`fieldSize`) with generator roots
    /// alpha^1 .. alpha^`ecWords`.
    static int[] reedSolomon(int[] data, int dataWords, int ecWords, int poly, int fieldSize) {
        int[] exp = new int[fieldSize * 2];
        int[] log = new int[fieldSize];
        int x = 1;
        for (int i = 0; i < fieldSize - 1; i++) {
            exp[i] = x;
            exp[i + fieldSize - 1] = x;
            log[x] = i;
            x <<= 1;
            if (x >= fieldSize) {
                x ^= poly;
            }
        }
        int[] g = new int[ecWords + 1];
        g[0] = 1;
        for (int i = 1; i <= ecWords; i++) {
            int root = exp[i];
            for (int j = i; j >= 1; j--) {
                g[j] = g[j - 1] ^ mul(g[j], root, exp, log, fieldSize);
            }
            g[0] = mul(g[0], root, exp, log, fieldSize);
        }
        // g[j] is the coefficient of x^j; g[ecWords] == 1
        int[] rem = new int[ecWords];
        for (int i = 0; i < dataWords; i++) {
            int f = data[i] ^ rem[0];
            for (int j = 0; j < ecWords - 1; j++) {
                rem[j] = rem[j + 1] ^ mul(f, g[ecWords - 1 - j], exp, log, fieldSize);
            }
            rem[ecWords - 1] = mul(f, g[0], exp, log, fieldSize);
        }
        return rem;
    }

    private static int mul(int a, int b, int[] exp, int[] log, int fieldSize) {
        if (a == 0 || b == 0) {
            return 0;
        }
        return exp[(log[a] + log[b]) % (fieldSize - 1)];
    }

    private static Bits stuffBits(Bits bits, int wordSize) {
        Bits out = new Bits();
        int n = bits.size;
        int mask = (1 << wordSize) - 2;
        for (int i = 0; i < n; i += wordSize) {
            int word = 0;
            for (int j = 0; j < wordSize; j++) {
                if (i + j >= n || bits.get(i + j)) {
                    word |= 1 << (wordSize - 1 - j);
                }
            }
            if ((word & mask) == mask) {
                out.add(word & mask, wordSize);
                i--;
            } else if ((word & mask) == 0) {
                out.add(word | 1, wordSize);
                i--;
            } else {
                out.add(word, wordSize);
            }
        }
        return out;
    }
}
