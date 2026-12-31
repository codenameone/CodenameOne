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
package java.text;

import java.util.HashMap;
import java.util.Map;

/// The normal forms of Unicode text: whether an accented letter is one character or a letter
/// and an accent after it.
///
/// `Normalizer.normalize(text, Normalizer.Form.NFC)` puts them together, so that two texts that
/// look the same are equal. `NFD` takes them apart, and
/// `replaceAll("\\p{M}", "")` then removes the accents, for a search that ignores them.
public final class Normalizer {
    /// The normal forms.
    public enum Form {
        /// Letters and accents apart.
        NFD,
        /// Letters and accents in one character, where there is one.
        NFC,
        /// As `NFD`, and variants such as a ligature or a wide letter become the plain ones.
        NFKD,
        /// As `NFC`, and variants such as a ligature or a wide letter become the plain ones.
        NFKC
    }

    private static final int L_BASE = 0x1100;
    private static final int V_BASE = 0x1161;
    private static final int T_BASE = 0x11a7;
    private static final int S_BASE = 0xac00;
    private static final int L_COUNT = 19;
    private static final int V_COUNT = 21;
    private static final int T_COUNT = 28;
    private static final int S_COUNT = L_COUNT * V_COUNT * T_COUNT;

    private static Tables tables;

    private Normalizer() {
    }

    /// `src` in the normal form `form`.
    public static String normalize(CharSequence src, Form form) {
        if (src == null || form == null) {
            throw new NullPointerException();
        }
        String text = src.toString();
        // Every character before it is the same in each form, in the composed ones up to U+02FF.
        char plain = form == Form.NFC ? '\u0300' : form == Form.NFD ? '\u00c0' : '\u00a0';
        int length = text.length();
        int first = 0;
        while (first < length && text.charAt(first) < plain) {
            first++;
        }
        if (first == length) {
            return text;
        }
        Tables t = tables();
        int[] out = new int[length + 16];
        int count = 0;
        int i = 0;
        while (i < length) {
            int c = text.charAt(i++);
            if (c >= 0xd800 && c < 0xdc00 && i < length && text.charAt(i) >= 0xdc00 && text.charAt(i) < 0xe000) {
                c = 0x10000 + ((c - 0xd800) << 10) + (text.charAt(i++) - 0xdc00);
            }
            // The longest compatible one has 18 characters, each of which may have an accent or two.
            if (out.length - count < 64) {
                int[] more = new int[out.length * 2 + 64];
                System.arraycopy(out, 0, more, 0, count);
                out = more;
            }
            count = decompose(t, c, form == Form.NFKC || form == Form.NFKD, out, count);
        }
        order(t, out, count);
        if (form == Form.NFC || form == Form.NFKC) {
            count = compose(t, out, count);
        }
        StringBuilder b = new StringBuilder(count + 16);
        for (int n = 0; n < count; n++) {
            int c = out[n];
            if (c >= 0x10000) {
                b.append((char) (0xd800 + ((c - 0x10000) >> 10))).append((char) (0xdc00 + (c & 0x3ff)));
            } else {
                b.append((char) c);
            }
        }
        return b.toString();
    }

    /// Whether `src` is in the normal form `form`.
    public static boolean isNormalized(CharSequence src, Form form) {
        return normalize(src, form).equals(src.toString());
    }

    private static int decompose(Tables t, int c, boolean compatible, int[] out, int at) {
        int s = c - S_BASE;
        if (s >= 0 && s < S_COUNT) {
            int count = at;
            out[count++] = L_BASE + s / (V_COUNT * T_COUNT);
            out[count++] = V_BASE + s % (V_COUNT * T_COUNT) / T_COUNT;
            if (s % T_COUNT != 0) {
                out[count++] = T_BASE + s % T_COUNT;
            }
            return count;
        }
        Integer key = Integer.valueOf(c);
        int[] parts = c < 0xa0 ? null : t.canonical.get(key);
        if (parts == null && compatible && c >= 0xa0) {
            parts = t.compatible.get(key);
        }
        if (parts == null) {
            out[at] = c;
            return at + 1;
        }
        int count = at;
        for (int part : parts) {
            count = decompose(t, part, compatible, out, count);
        }
        return count;
    }

    /// Puts the accents after each letter in the order of their classes.
    private static void order(Tables t, int[] text, int count) {
        for (int i = 1; i < count; i++) {
            int c = text[i];
            int cc = t.combiningClass(c);
            if (cc == 0) {
                continue;
            }
            int to = i;
            while (to > 0 && t.combiningClass(text[to - 1]) > cc) {
                text[to] = text[to - 1];
                to--;
            }
            text[to] = c;
        }
    }

    private static int compose(Tables t, int[] text, int count) {
        int out = 0;
        int starter = -1;
        int before = 0;
        for (int i = 0; i < count; i++) {
            int c = text[i];
            int cc = t.combiningClass(c);
            // An accent reaches the letter unless one of its own class, or a letter, is between them.
            if (starter >= 0 && (starter == out - 1 || before != 0 && before < cc)) {
                int one = pair(t, text[starter], c);
                if (one >= 0) {
                    text[starter] = one;
                    continue;
                }
            }
            if (cc == 0) {
                starter = out;
            }
            before = cc;
            text[out++] = c;
        }
        return out;
    }

    /// The one character for `a` and `b`, or -1.
    private static int pair(Tables t, int a, int b) {
        int l = a - L_BASE;
        int v = b - V_BASE;
        if (l >= 0 && l < L_COUNT && v >= 0 && v < V_COUNT) {
            return S_BASE + (l * V_COUNT + v) * T_COUNT;
        }
        int s = a - S_BASE;
        int trail = b - T_BASE;
        if (s >= 0 && s < S_COUNT && s % T_COUNT == 0 && trail > 0 && trail < T_COUNT) {
            return a + trail;
        }
        Integer one = t.pairs.get(Long.valueOf(((long) a << 32) | b));
        return one == null ? -1 : one.intValue();
    }

    private static synchronized Tables tables() {
        if (tables == null) {
            tables = new Tables();
        }
        return tables;
    }

    /// What `NormalizerData` says.
    private static final class Tables {
        final Map<Integer, int[]> canonical = new HashMap<Integer, int[]>(4096);
        final Map<Integer, int[]> compatible = new HashMap<Integer, int[]>(8192);
        final Map<Long, Integer> pairs = new HashMap<Long, Integer>(2048);
        private final int[] starts;
        private final int[] ends;
        private final byte[] classes;

        Tables() {
            read(NormalizerData.CANONICAL, canonical, pairs);
            read(NormalizerData.COMPATIBLE, compatible, null);
            Numbers in = new Numbers(NormalizerData.CLASSES);
            int runs = 1;
            for (int i = 0; i < NormalizerData.CLASSES.length(); i++) {
                if (NormalizerData.CLASSES.charAt(i) == ',') {
                    runs++;
                }
            }
            starts = new int[runs];
            ends = new int[runs];
            classes = new byte[runs];
            int start = 0;
            for (int i = 0; i < runs; i++) {
                start += in.next();
                starts[i] = start;
                ends[i] = start + in.next();
                classes[i] = (byte) in.next();
            }
        }

        private static void read(String data, Map<Integer, int[]> into, Map<Long, Integer> pairs) {
            Numbers in = new Numbers(data);
            int[] parts = new int[32];
            int c = 0;
            while (in.more()) {
                c += in.next();
                int count = 0;
                do {
                    parts[count++] = in.next();
                } while (in.end == ' ');
                int[] own = new int[count];
                System.arraycopy(parts, 0, own, 0, count);
                into.put(Integer.valueOf(c), own);
                if (in.end == '!') {
                    in.skip();
                } else if (pairs != null && count == 2) {
                    pairs.put(Long.valueOf(((long) own[0] << 32) | own[1]), Integer.valueOf(c));
                }
            }
        }

        int combiningClass(int c) {
            if (c < 0x300) {
                return 0;
            }
            int low = 0;
            int high = starts.length - 1;
            while (low <= high) {
                int mid = (low + high) >>> 1;
                if (c < starts[mid]) {
                    high = mid - 1;
                } else if (c >= ends[mid]) {
                    low = mid + 1;
                } else {
                    return classes[mid] & 0xff;
                }
            }
            return 0;
        }
    }

    /// Reads the numbers of a table, in base 36.
    private static final class Numbers {
        private final String text;
        private int at;
        /// What ended the number read last, 0 at the end of the table.
        char end;

        Numbers(String text) {
            this.text = text;
            end = ' ';
        }

        boolean more() {
            return at < text.length();
        }

        void skip() {
            at++;
        }

        int next() {
            int n = 0;
            while (at < text.length()) {
                char c = text.charAt(at++);
                if (c >= '0' && c <= '9') {
                    n = n * 36 + c - '0';
                } else if (c >= 'a') {
                    n = n * 36 + c - 'a' + 10;
                } else {
                    end = c;
                    return n;
                }
            }
            end = 0;
            return n;
        }
    }
}
