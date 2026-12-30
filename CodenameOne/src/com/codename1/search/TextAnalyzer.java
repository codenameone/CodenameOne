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
package com.codename1.search;

import java.util.ArrayList;
import java.util.List;

/// Turns text into the terms a search index stores, without regular expressions or the
/// locale sensitive `toLowerCase()`. The client's `SearchIndex` and the knowledge base of
/// `com.codename1.ai.rag` both read words with it, on a device and on a server alike.
///
/// A token is a run of letters and digits. Each is folded: ASCII by hand, the Latin-1 and
/// Latin Extended-A letters to their unaccented base letter (an e with an acute accent searches
/// as `e`, a sharp s as `ss`), and any other letter through `Character.toLowerCase(char)`,
/// which does not consult a locale. A folded term is then stemmed with a small English stemmer,
/// so `running`, `runs` and `run` meet.
@com.codename1.impl.SharedWithBackend
public final class TextAnalyzer {
    // base letter of every code point from U+0100 to U+017F, in runs of one base letter
    private static final String LATIN_A = "aaaaaa" + "cccccccc" + "dddd" + "eeeeeeeeee" + "gggggggg"
            + "hhhh" + "iiiiiiiiii" + "ii" + "jj" + "kkk" + "llllllllll" + "nnnnnnnnn" + "oooooo" + "oo"
            + "rrrrrr" + "ssssssss" + "tttttt" + "uuuuuuuuuuuu" + "ww" + "yyy" + "zzzzzz" + "s";
    // base letters of U+00C0 to U+00FF; '*' marks a non-letter, '#' a two letter fold
    private static final String LATIN_1 = "aaaaaa#ceeeeiiiidnooooo*ouuuuy##"
            + "aaaaaa#ceeeeiiiidnooooo*ouuuuy#y";

    // punctuation outside the Latin blocks, as pairs of first and last character: Greek,
    // Armenian, Hebrew, Arabic, Devanagari, Thai, Myanmar, Ethiopic, Khmer, CJK and the
    // presentation and full width forms
    private static final String PUNCTUATION = "\u037e\u037e\u0387\u0387\u055a\u055f\u0589\u058a"
            + "\u05be\u05be\u05c0\u05c0\u05c3\u05c3\u05c6\u05c6\u05f3\u05f4\u0609\u060d\u061b\u061f"
            + "\u066a\u066d\u06d4\u06d4\u0964\u0965\u0e4f\u0e4f\u0e5a\u0e5b\u104a\u104f\u1360\u1368"
            + "\u17d4\u17da\u3000\u3004\u3008\u3020\u3030\u3030\u303d\u303f\u30a0\u30a0\u30fb\u30fb"
            + "\ufe10\ufe19\ufe30\ufe6b\uff01\uff0f\uff1a\uff20\uff3b\uff40\uff5b\uff65\uffe0\uffff";

    private TextAnalyzer() {
    }

    /// One token of a text.
    public static final class Token {
        /// The folded, unstemmed form.
        public final String surface;
        /// The stemmed form the index ranks by.
        public final String term;
        /// Offset of the first character in the analyzed text.
        public final int start;
        /// Offset after the last character in the analyzed text.
        public final int end;

        Token(String surface, String term, int start, int end) {
            this.surface = surface;
            this.term = term;
            this.start = start;
            this.end = end;
        }
    }

    /// Whether a character is part of a token.
    ///
    /// #### Parameters
    ///
    /// - `c`: the character
    ///
    /// #### Returns
    ///
    /// true for letters and digits
    public static boolean isWordChar(char c) {
        if (c < 0x80) {
            return (c >= 'a' && c <= 'z') || (c >= 'A' && c <= 'Z') || (c >= '0' && c <= '9');
        }
        if (c < 0xC0 || c == 0xD7 || c == 0xF7) {
            return false;
        }
        // general punctuation and symbols
        if (c < 0x37E || c >= 0x2000 && c <= 0x2BFF) {
            return c < 0x37E;
        }
        for (int i = 0; i < PUNCTUATION.length(); i += 2) {
            if (c <= PUNCTUATION.charAt(i + 1)) {
                return c < PUNCTUATION.charAt(i);
            }
        }
        return true;
    }

    private static void fold(char c, StringBuilder out) {
        if (c < 0x80) {
            out.append(c >= 'A' && c <= 'Z' ? (char) (c + 32) : c);
        } else if (c >= 0xC0 && c <= 0xFF) {
            char b = LATIN_1.charAt(c - 0xC0);
            if (b == '#') {
                if (c == 0xC6 || c == 0xE6) {
                    out.append("ae");
                } else if (c == 0xDE || c == 0xFE) {
                    out.append("th");
                } else {
                    out.append("ss");
                }
            } else if (b != '*') {
                out.append(b);
            }
        } else if (c >= 0x100 && c <= 0x17F) {
            out.append(LATIN_A.charAt(c - 0x100));
        } else if (c < 0x300 || c > 0x36F) {
            // the range left out holds combining accents: `e` and U+0301 is the accented letter
            out.append(Character.toLowerCase(c));
        }
    }

    /// Folds a word the way the index stores it, without stemming.
    ///
    /// #### Parameters
    ///
    /// - `word`: the text
    ///
    /// #### Returns
    ///
    /// the folded form of every word character in it
    public static String fold(String word) {
        StringBuilder sb = new StringBuilder(word.length());
        int n = word.length();
        for (int i = 0; i < n; i++) {
            char c = word.charAt(i);
            if (isWordChar(c)) {
                fold(c, sb);
            }
        }
        return sb.toString();
    }

    /// Splits a text into folded and stemmed tokens.
    ///
    /// #### Parameters
    ///
    /// - `text`: the text, or null
    ///
    /// #### Returns
    ///
    /// the tokens in order
    public static List<Token> tokenize(String text) {
        List<Token> out = new ArrayList<Token>();
        if (text == null) {
            return out;
        }
        int n = text.length();
        int i = 0;
        StringBuilder sb = new StringBuilder();
        while (i < n) {
            while (i < n && !isWordChar(text.charAt(i))) {
                i++;
            }
            int start = i;
            sb.setLength(0);
            while (i < n && isWordChar(text.charAt(i))) {
                fold(text.charAt(i), sb);
                i++;
            }
            if (sb.length() > 0) {
                String s = sb.toString();
                out.add(new Token(s, stem(s), start, i));
            }
        }
        return out;
    }

    /// Reduces an English word to a stem: plurals, `-ing`, `-ed` and `-ly`. A word that is not
    /// plain ASCII letters is returned as it is.
    ///
    /// #### Parameters
    ///
    /// - `w`: a folded word
    ///
    /// #### Returns
    ///
    /// the stem
    public static String stem(String w) {
        int n = w.length();
        if (n < 4) {
            return w;
        }
        for (int i = 0; i < n; i++) {
            char c = w.charAt(i);
            if (c < 'a' || c > 'z') {
                return w;
            }
        }
        // the plural first, so that "settings" goes on to lose its "ing" as "setting" does
        String s = w;
        if (w.endsWith("sses")) {
            s = w.substring(0, n - 2);
        } else if (w.endsWith("ies") && n > 4) {
            s = w.substring(0, n - 3) + "y";
        } else if (w.charAt(n - 1) == 's' && !w.endsWith("ss") && !w.endsWith("us") && !w.endsWith("is")) {
            s = w.substring(0, n - 1);
        }
        n = s.length();
        if (s.endsWith("ied") && n > 4) {
            return s.substring(0, n - 3) + "y";
        }
        if (s.endsWith("ie") && n > 4) {
            // "movies" reads as the plural of "movy", as "studies" is of "study"
            return s.substring(0, n - 2) + "y";
        }
        if (s.endsWith("ing") && n > 5 && hasVowel(s, n - 3)) {
            return dropE(undouble(s.substring(0, n - 3)));
        }
        if (s.endsWith("eed") && hasVowel(s, n - 3) && !isBaseEed(s)) {
            // "agreed", of "agree"
            return dropE(s.substring(0, n - 1));
        }
        if (s.endsWith("ed") && !s.endsWith("eed") && n > 4 && hasVowel(s, n - 2)) {
            return dropE(undouble(s.substring(0, n - 2)));
        }
        if (s.endsWith("ly") && n > 4) {
            return dropE(s.substring(0, n - 2));
        }
        return dropE(s);
    }

    /// Whether the word is `proceed`, `linseed` or the like, whose last letters are no ending.
    private static boolean isBaseEed(String s) {
        for (String w : new String[] {"ceed", "seed", "feed", "need", "weed", "heed", "deed", "breed",
                "bleed", "speed"}) {
            if (s.endsWith(w)) {
                return true;
            }
        }
        return false;
    }

    /// Whether one of the first `n` letters is a vowel: "string" is not a form of "str".
    private static boolean hasVowel(String s, int n) {
        for (int i = 0; i < n; i++) {
            if ("aeiouy".indexOf(s.charAt(i)) >= 0) {
                return true;
            }
        }
        return false;
    }

    /// Without a final silent e, which endings replace: "making", "makes" and "make" meet at
    /// "mak", and "boxes" at "box".
    private static String dropE(String s) {
        int n = s.length();
        return n > 3 && s.charAt(n - 1) == 'e' ? s.substring(0, n - 1) : s;
    }

    private static String undouble(String s) {
        int n = s.length();
        if (n > 3 && s.charAt(n - 1) == s.charAt(n - 2)) {
            char c = s.charAt(n - 1);
            if (c != 'l' && c != 's' && c != 'z' && "aeiou".indexOf(c) < 0) {
                return s.substring(0, n - 1);
            }
        }
        return s;
    }
}
