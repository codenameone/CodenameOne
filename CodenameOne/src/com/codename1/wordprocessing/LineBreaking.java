/*
 * Copyright (c) 2012, Codename One and/or its affiliates. All rights reserved.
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
package com.codename1.wordprocessing;

/// The rules the layout breaks lines by beyond spaces: East Asian line breaking (kinsoku)
/// and the hyphenation of words.
///
/// Hyphenation follows Liang's patterns with Knuth's TeX set for English (`Hyphenator`),
/// which find `pa-per-work`, `bet-ter` and `teach-ing`, and always leave two letters before
/// the break and three after it. A soft hyphen in the text is always a break point.
public final class LineBreaking {
    /// The soft hyphen, a break point the user placed by hand.
    public static final char SOFT_HYPHEN = 0xad;

    // closing punctuation and small kana a line may not start with
    private static final String NO_START = "\u3001\u3002\uff0c\uff0e\uff09\u300d\u300f\u3011"
            + "\u3009\u300b\u3015\uff3d\uff5d\uff01\uff1f\uff1a\uff1b\u30fc\u3005\u309d\u309e"
            + "\u30fd\u30fe\u3041\u3043\u3045\u3047\u3049\u3063\u3083\u3085\u3087\u30a1\u30a3"
            + "\u30a5\u30a7\u30a9\u30c3\u30e3\u30e5\u30e7\u30fb),.!?:;]}";

    // opening punctuation a line may not end with
    private static final String NO_END = "\uff08\u300c\u300e\u3010\u3008\u300a\u3014\uff3b"
            + "\uff5b([{";

    private LineBreaking() {
    }

    /// Whether a line may not start with `c`: closing punctuation and small kana.
    ///
    /// #### Parameters
    ///
    /// - `c`: the character
    ///
    /// #### Returns
    ///
    /// true when it must stay on the line before
    public static boolean isNoStart(char c) {
        return NO_START.indexOf(c) >= 0;
    }

    /// Whether a line may not end with `c`: opening punctuation.
    ///
    /// #### Parameters
    ///
    /// - `c`: the character
    ///
    /// #### Returns
    ///
    /// true when it must move to the next line with what follows it
    public static boolean isNoEnd(char c) {
        return NO_END.indexOf(c) >= 0;
    }

    /// Whether `c` is an East Asian character a line may break after without a space:
    /// ideographs, kana, Hangul and full-width punctuation.
    ///
    /// #### Parameters
    ///
    /// - `c`: the character
    ///
    /// #### Returns
    ///
    /// true for a CJK character
    public static boolean isCjk(char c) {
        return c >= 0x2e80 && c <= 0x9fff || c >= 0xac00 && c <= 0xd7af
                || c >= 0xf900 && c <= 0xfaff || c >= 0xff00 && c <= 0xffef;
    }

    /// Whether `c` is full-width punctuation that compressing draws at half its width.
    ///
    /// #### Parameters
    ///
    /// - `c`: the character
    ///
    /// #### Returns
    ///
    /// true for compressible punctuation
    public static boolean isCompressible(char c) {
        return c >= 0x3001 && c <= 0x3002 || c >= 0x3008 && c <= 0x3011 || c == 0x3014
                || c == 0x3015 || c == 0xff08 || c == 0xff09 || c == 0xff0c || c == 0xff0e
                || c == 0xff3b || c == 0xff3d || c == 0xff5b || c == 0xff5d;
    }

    /// Whether a line may break between `a` and `b` with no space between them.
    ///
    /// #### Parameters
    ///
    /// - `a`: the character before
    ///
    /// - `b`: the character after
    ///
    /// #### Returns
    ///
    /// true when a break is allowed there
    public static boolean canBreakBetween(char a, char b) {
        if (!isCjk(a) && !isCjk(b)) {
            return false;
        }
        return !isNoEnd(a) && !isNoStart(b);
    }

    /// The offsets inside `word` where it may be hyphenated, ascending. With `auto` false only
    /// the soft hyphens count; an offset is the length of the part before the break.
    ///
    /// #### Parameters
    ///
    /// - `word`: the word, possibly ending in spaces
    ///
    /// - `auto`: true to add the break points the English patterns allow
    ///
    /// #### Returns
    ///
    /// the break offsets, possibly empty
    public static int[] hyphenPoints(String word, boolean auto) {
        int n = word.length();
        while (n > 0 && word.charAt(n - 1) == ' ') {
            n--;
        }
        int[] out = new int[n];
        int count = 0;
        boolean letters = true;
        for (int i = 0; i < n; i++) {
            char c = word.charAt(i);
            if (c == SOFT_HYPHEN) {
                if (i > 0) {
                    out[count++] = i + 1;
                }
            } else if (!isLetter(c)) {
                letters = false;
            }
        }
        if (count > 0 || !auto || !letters || n < 5) {
            int[] r = new int[count];
            System.arraycopy(out, 0, r, 0, count);
            return r;
        }
        // Liang's patterns (Knuth's TeX set) on the folded word
        StringBuilder folded = new StringBuilder(n);
        for (int i = 0; i < n; i++) {
            folded.append(fold(word.charAt(i)));
        }
        return Hyphenator.points(folded.toString());
    }

    private static boolean isLetter(char c) {
        return c >= 'a' && c <= 'z' || c >= 'A' && c <= 'Z';
    }

    private static char fold(char c) {
        return c >= 'A' && c <= 'Z' ? (char) (c - 'A' + 'a') : c;
    }
}
