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

import com.codename1.ui.Image;

/// Generates 1D and 2D barcodes in pure Java and draws them as an [Image].
///
/// [#encode(int, String)] returns the module grid, `true` for a dark module,
/// without a quiet zone. A 1D code is a grid of one row.
/// [#create(int, String, int, int)] draws that grid centered in an image of
/// the requested size, with the quiet zone the format needs, at a whole number
/// of pixels per module so a scanner sees clean edges.
///
/// ```java
/// Image ean = BarcodeImage.create(BarcodeImage.EAN_13, "400638133393", 600, 200);
/// Image box = BarcodeImage.create(BarcodeImage.DATA_MATRIX, "PART-0042", 300, 300);
/// Form f = new Form("Labels", BoxLayout.y());
/// f.add(new Label(ean)).add(new Label(box));
/// f.show();
/// ```
///
/// Invalid data, such as a letter in an EAN or a wrong check digit, throws
/// `IllegalArgumentException`.
public final class BarcodeImage {
    /// Code 128, switching between code sets A, B and C to keep the symbol
    /// short. Takes ASCII 0 to 127.
    public static final int CODE_128 = 0;
    /// EAN-13: 12 digits, or 13 with a correct check digit.
    public static final int EAN_13 = 1;
    /// EAN-8: 7 digits, or 8 with a correct check digit.
    public static final int EAN_8 = 2;
    /// UPC-A: 11 digits, or 12 with a correct check digit.
    public static final int UPC_A = 3;
    /// Code 39: digits, upper case letters, space and `- . $ / + %`.
    public static final int CODE_39 = 4;
    /// Interleaved 2 of 5: an even number of digits.
    public static final int ITF = 5;
    /// Data Matrix ECC 200, the smallest square symbol that fits the data.
    public static final int DATA_MATRIX = 6;
    /// QR code at the medium error correction level, through [QrCode].
    public static final int QR_CODE = 7;
    /// PDF417, the stacked code on boarding passes and identity cards. Text is
    /// encoded as UTF-8 bytes in byte compaction mode; each row is three
    /// modules tall in the grid [#encode(int, String)] returns.
    public static final int PDF417 = 8;
    /// Aztec, the smallest compact or full symbol that fits the text as
    /// UTF-8 bytes, with about a third of the symbol spent on error correction.
    public static final int AZTEC = 9;

    private static final int WIDE = 3;

    // Code 128 module widths (bar, space, bar, space, bar, space) for values
    // 0 to 106; 106 is the stop, which has a final 2 module bar.
    static final String[] C128 = {
        "212222", "222122", "222221", "121223", "121322", "131222", "122213", "122312", "132212", "221213",
        "221312", "231212", "112232", "122132", "122231", "113222", "123122", "123221", "223211", "221132",
        "221231", "213212", "223112", "312131", "311222", "321122", "321221", "312212", "322112", "322211",
        "212123", "212321", "232121", "111323", "131123", "131321", "112313", "132113", "132311", "211313",
        "231113", "231311", "112133", "112331", "132131", "113123", "113321", "133121", "313121", "211331",
        "231131", "213113", "213311", "213131", "311123", "311321", "331121", "312113", "312311", "332111",
        "314111", "221411", "431111", "111224", "111422", "121124", "121421", "141122", "141221", "112214",
        "112412", "122114", "122411", "142112", "142211", "241211", "221114", "413111", "241112", "134111",
        "111242", "121142", "121241", "114212", "124112", "124211", "411212", "421112", "421211", "212141",
        "214121", "412121", "111143", "111341", "131141", "114113", "114311", "411113", "411311", "113141",
        "114131", "311141", "411131", "211412", "211214", "211232", "2331112"
    };

    // EAN "L" patterns; "R" is the complement and "G" the reverse of "R".
    private static final String[] EAN_L = {
        "0001101", "0011001", "0010011", "0111101", "0100011",
        "0110001", "0101111", "0111011", "0110111", "0001011"
    };
    // EAN-13 parity of digits 2 to 7 by the first digit, a set bit meaning "G".
    private static final int[] EAN_PARITY = {0x00, 0x0b, 0x0d, 0x0e, 0x13, 0x19, 0x1c, 0x15, 0x16, 0x1a};

    private static final String C39_CHARS = "0123456789ABCDEFGHIJKLMNOPQRSTUVWXYZ-. $/+%*";
    // Nine elements each, bar first, a set bit (most significant first) meaning wide.
    static final int[] C39 = {
        0x034, 0x121, 0x061, 0x160, 0x031, 0x130, 0x070, 0x025, 0x124, 0x064,
        0x109, 0x049, 0x148, 0x019, 0x118, 0x058, 0x00D, 0x10C, 0x04C, 0x01C,
        0x103, 0x043, 0x142, 0x013, 0x112, 0x052, 0x007, 0x106, 0x046, 0x016,
        0x181, 0x0C1, 0x1C0, 0x091, 0x190, 0x0D0, 0x085, 0x184, 0x0C4,
        0x0A8, 0x0A2, 0x08A, 0x02A, 0x094
    };

    // Interleaved 2 of 5 digit patterns, five elements, a set bit (most
    // significant first) meaning wide.
    private static final int[] ITF_DIGITS = {0x06, 0x11, 0x09, 0x18, 0x05, 0x14, 0x0c, 0x03, 0x12, 0x0a};

    private BarcodeImage() {
    }

    /// Encodes `data` into its module grid, indexed `[row][column]`, without a
    /// quiet zone. A 1D format answers a single row.
    ///
    /// #### Parameters
    ///
    /// - `format`: one of the format constants, such as [#CODE_128]
    ///
    /// - `data`: the text to encode
    ///
    /// #### Returns
    ///
    /// the grid, `true` for a dark module
    public static boolean[][] encode(int format, String data) {
        if (data == null || data.length() == 0) {
            throw new IllegalArgumentException("no data to encode");
        }
        switch (format) {
            case CODE_128:
                return row(code128Modules(code128Codewords(data)));
            case EAN_13:
                return row(ean(digits(data, 12, "EAN-13")));
            case EAN_8:
                return row(ean(digits(data, 7, "EAN-8")));
            case UPC_A:
                return row(ean("0" + digits(data, 11, "UPC-A")));
            case CODE_39:
                return row(code39(data));
            case ITF:
                return row(itf(data));
            case DATA_MATRIX:
                return DataMatrixEncoder.encode(data);
            case QR_CODE:
                return qr(data);
            case PDF417:
                return Pdf417Encoder.encode(utf8(data));
            case AZTEC:
                return AztecEncoder.encode(utf8(data));
            default:
                throw new IllegalArgumentException("unknown barcode format " + format);
        }
    }

    /// Draws `data` black on white, centered in a `width` by `height` image.
    /// A 1D code fills the height; a 2D code stays square.
    ///
    /// #### Parameters
    ///
    /// - `format`: one of the format constants, such as [#EAN_13]
    ///
    /// - `data`: the text to encode
    ///
    /// - `width`: image width in pixels
    ///
    /// - `height`: image height in pixels
    ///
    /// #### Returns
    ///
    /// the barcode image
    public static Image create(int format, String data, int width, int height) {
        return create(format, data, width, height, 0xff000000, 0xffffffff);
    }

    /// Like [#create(int, String, int, int)] with ARGB colors. Keep the
    /// contrast high and the dark modules darker than the ground.
    ///
    /// #### Parameters
    ///
    /// - `format`: one of the format constants
    ///
    /// - `data`: the text to encode
    ///
    /// - `width`: image width in pixels
    ///
    /// - `height`: image height in pixels
    ///
    /// - `dark`: ARGB color of the dark modules
    ///
    /// - `light`: ARGB color of the ground
    ///
    /// #### Returns
    ///
    /// the barcode image
    public static Image create(int format, String data, int width, int height, int dark, int light) {
        boolean[][] m = encode(format, data);
        int quiet = quietZone(format);
        int rows = m.length;
        int cols = m[0].length;
        boolean linear = format != DATA_MATRIX && format != QR_CODE && format != PDF417 && format != AZTEC;
        int scale = width / (cols + 2 * quiet);
        if (!linear) {
            scale = Math.min(scale, height / (rows + 2 * quiet));
        }
        if (scale < 1 || height < 1) {
            throw new IllegalArgumentException("the image is too small for this barcode");
        }
        int[] argb = new int[width * height];
        for (int i = 0; i < argb.length; i++) {
            argb[i] = light;
        }
        int symW = cols * scale;
        int symH = linear ? height : rows * scale;
        int ox = (width - symW) / 2;
        int oy = (height - symH) / 2;
        for (int py = 0; py < symH; py++) {
            boolean[] r = m[linear ? 0 : py / scale];
            int base = (oy + py) * width + ox;
            for (int px = 0; px < symW; px++) {
                if (r[px / scale]) {
                    argb[base + px] = dark;
                }
            }
        }
        return Image.createImage(argb, width, height);
    }

    /// The modulo 10 check digit of EAN-13, EAN-8 and UPC-A: weight 3 on the
    /// rightmost data digit, alternating with 1 to the left.
    ///
    /// #### Parameters
    ///
    /// - `digits`: the data digits without a check digit
    ///
    /// #### Returns
    ///
    /// the check digit, 0 to 9
    public static int checkDigit(String digits) {
        int sum = 0;
        int weight = 3;
        for (int i = digits.length() - 1; i >= 0; i--) {
            char c = digits.charAt(i);
            if (c < '0' || c > '9') {
                throw new IllegalArgumentException("not a digit: " + c);
            }
            sum += (c - '0') * weight;
            weight = 4 - weight;
        }
        return (10 - sum % 10) % 10;
    }

    /// The Code 128 symbol values for `data`: the start code, the data, the
    /// modulo 103 checksum and the stop code (106).
    ///
    /// #### Parameters
    ///
    /// - `data`: ASCII 0 to 127
    ///
    /// #### Returns
    ///
    /// the symbol values, each 0 to 106
    public static int[] code128Codewords(String data) {
        int len = data.length();
        int[] out = new int[len * 2 + 4];
        int n = 0;
        int set = -1; // 0 = A, 1 = B, 2 = C
        int i = 0;
        while (i < len) {
            int c = data.charAt(i);
            if (c > 127) {
                throw new IllegalArgumentException("Code 128 takes ASCII only");
            }
            int run = digitRun(data, i);
            boolean useC = run >= 2 && (set == 2 || run >= 4 || (set == -1 && run == len));
            if (useC && set != 2 && run % 2 != 0) {
                // encode one digit in A or B first, the rest pairs in C
                useC = false;
            }
            if (useC) {
                if (set != 2) {
                    out[n++] = set == -1 ? 105 : 99;
                    set = 2;
                }
                out[n++] = (c - '0') * 10 + (data.charAt(i + 1) - '0');
                i += 2;
                continue;
            }
            int want;
            if (c < 32) {
                want = 0;
            } else if (c >= 96) {
                want = 1;
            } else {
                want = set == 0 ? 0 : 1;
            }
            if (set != want) {
                if (set == -1) {
                    out[n++] = want == 0 ? 103 : 104;
                } else {
                    out[n++] = want == 0 ? 101 : 100;
                }
                set = want;
            }
            out[n++] = c < 32 ? c + 64 : c - 32;
            i++;
        }
        int sum = out[0];
        for (int k = 1; k < n; k++) {
            sum += out[k] * k;
        }
        out[n++] = sum % 103;
        out[n++] = 106;
        int[] r = new int[n];
        System.arraycopy(out, 0, r, 0, n);
        return r;
    }

    private static int digitRun(String s, int from) {
        int i = from;
        while (i < s.length() && s.charAt(i) >= '0' && s.charAt(i) <= '9') {
            i++;
        }
        return i - from;
    }

    private static boolean[][] qr(String data) {
        QrCode q = QrCode.encode(data, QrCode.ECC_MEDIUM);
        int n = q.getSize();
        boolean[][] m = new boolean[n][n];
        for (int y = 0; y < n; y++) {
            for (int x = 0; x < n; x++) {
                m[y][x] = q.isDark(x, y);
            }
        }
        return m;
    }

    private static boolean[] code128Modules(int[] values) {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < values.length; i++) {
            String w = C128[values[i]];
            for (int k = 0; k < w.length(); k++) {
                appendRun(sb, k % 2 == 0 ? '1' : '0', w.charAt(k) - '0');
            }
        }
        return bits(sb.toString());
    }

    private static String digits(String data, int dataLen, String name) {
        for (int i = 0; i < data.length(); i++) {
            char c = data.charAt(i);
            if (c < '0' || c > '9') {
                throw new IllegalArgumentException(name + " takes digits only");
            }
        }
        if (data.length() == dataLen) {
            return data + checkDigit(data);
        }
        if (data.length() == dataLen + 1) {
            String body = data.substring(0, dataLen);
            if (checkDigit(body) != data.charAt(dataLen) - '0') {
                throw new IllegalArgumentException(name + " check digit is wrong");
            }
            return data;
        }
        throw new IllegalArgumentException(name + " needs " + dataLen + " or " + (dataLen + 1) + " digits");
    }

    // Takes 13 digits (EAN-13, UPC-A with a leading zero) or 8 (EAN-8).
    private static boolean[] ean(String d) {
        StringBuilder sb = new StringBuilder("101");
        boolean thirteen = d.length() == 13;
        int parity = thirteen ? EAN_PARITY[d.charAt(0) - '0'] : 0;
        int start = thirteen ? 1 : 0;
        int half = thirteen ? 6 : 4;
        for (int i = 0; i < half; i++) {
            String l = EAN_L[d.charAt(start + i) - '0'];
            boolean g = ((parity >> (half - 1 - i)) & 1) != 0;
            sb.append(g ? reverse(complement(l)) : l);
        }
        sb.append("01010");
        for (int i = 0; i < half; i++) {
            sb.append(complement(EAN_L[d.charAt(start + half + i) - '0']));
        }
        sb.append("101");
        return bits(sb.toString());
    }

    private static boolean[] code39(String data) {
        StringBuilder sb = new StringBuilder();
        String full = "*" + data + "*";
        int last = full.length() - 1;
        for (int i = 0; i <= last; i++) {
            char c = full.charAt(i);
            int idx = C39_CHARS.indexOf(c);
            if (idx < 0 || (c == '*' && i > 0 && i < last)) {
                throw new IllegalArgumentException("Code 39 cannot encode '" + c + "'");
            }
            if (i > 0) {
                sb.append('0');
            }
            for (int k = 8; k >= 0; k--) {
                appendRun(sb, (8 - k) % 2 == 0 ? '1' : '0', ((C39[idx] >> k) & 1) != 0 ? WIDE : 1);
            }
        }
        return bits(sb.toString());
    }

    private static boolean[] itf(String data) {
        if (data.length() % 2 != 0) {
            throw new IllegalArgumentException("ITF needs an even number of digits");
        }
        for (int i = 0; i < data.length(); i++) {
            char c = data.charAt(i);
            if (c < '0' || c > '9') {
                throw new IllegalArgumentException("ITF takes digits only");
            }
        }
        StringBuilder sb = new StringBuilder("1010");
        for (int i = 0; i < data.length(); i += 2) {
            int bars = ITF_DIGITS[data.charAt(i) - '0'];
            int spaces = ITF_DIGITS[data.charAt(i + 1) - '0'];
            for (int k = 4; k >= 0; k--) {
                appendRun(sb, '1', ((bars >> k) & 1) != 0 ? WIDE : 1);
                appendRun(sb, '0', ((spaces >> k) & 1) != 0 ? WIDE : 1);
            }
        }
        appendRun(sb, '1', WIDE);
        sb.append("01");
        return bits(sb.toString());
    }

    private static void appendRun(StringBuilder sb, char bit, int n) {
        for (int i = 0; i < n; i++) {
            sb.append(bit);
        }
    }

    private static String complement(String s) {
        StringBuilder sb = new StringBuilder(s.length());
        for (int i = 0; i < s.length(); i++) {
            sb.append(s.charAt(i) == '0' ? '1' : '0');
        }
        return sb.toString();
    }

    private static String reverse(String s) {
        StringBuilder sb = new StringBuilder(s.length());
        for (int i = s.length() - 1; i >= 0; i--) {
            sb.append(s.charAt(i));
        }
        return sb.toString();
    }

    private static boolean[] bits(String s) {
        boolean[] b = new boolean[s.length()];
        for (int i = 0; i < b.length; i++) {
            b[i] = s.charAt(i) == '1';
        }
        return b;
    }

    private static boolean[][] row(boolean[] r) {
        return new boolean[][] {r};
    }

    private static byte[] utf8(String data) {
        try {
            return data.getBytes("UTF-8");
        } catch (java.io.UnsupportedEncodingException e) {
            throw new IllegalArgumentException("UTF-8 is not available");
        }
    }

    private static int quietZone(int format) {
        switch (format) {
            case DATA_MATRIX:
            case AZTEC:
                return 1;
            case PDF417:
                return 2;
            case QR_CODE:
                return 4;
            case EAN_13:
            case EAN_8:
            case UPC_A:
                return 9;
            default:
                return 10;
        }
    }
}
