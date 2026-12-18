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
package com.codename1.ai.guard;

/// Text normalisation shared by the rules.
///
/// Matching is done on a folded form so that case, punctuation, full-width
/// letters, digit substitutions ("1gn0re") and spacing ("i g n o r e") do not
/// hide a phrase. The fold is ASCII only and never uses `toLowerCase()`, whose
/// result depends on the device locale.
@com.codename1.impl.SharedWithBackend
final class GuardText {
    private GuardText() {
    }

    /// Lower-case ASCII letters and the digits attackers substitute for letters ("1gn0re") mapped back, everything else
    /// collapsed to single spaces, with a leading and trailing space so a
    /// phrase can be matched on word boundaries as `" phrase "`.
    static String fold(String s) {
        return fold(s, false);
    }

    /// The fold with the joining punctuation ("ok.Ignore", "foo_ignore")
    /// taken as a word break instead. Matching tries both: joining is what
    /// catches "ig.nore", splitting is what catches a phrase glued to the
    /// word before it.
    static String foldSplit(String s) {
        return fold(s, true);
    }

    private static String fold(String s, boolean split) {
        StringBuilder b = new StringBuilder(s.length() + 2);
        b.append(' ');
        boolean space = true;
        for (int i = 0; i < s.length(); i++) {
            char ch = s.charAt(i);
            char c;
            if (ch >= 0xD800 && ch <= 0xDFFF && !(ch <= 0xDBFF && i + 1 < s.length()
                    && s.charAt(i + 1) >= 0xDC00 && s.charAt(i + 1) <= 0xDFFF)) {
                // A lone surrogate is invisible; dropping it must not take
                // the next character with it ("ign\ud800ore").
                continue;
            }
            if (ch >= 0xD800 && ch <= 0xDBFF) {
                // Mathematical alphanumerics (U+1D400..U+1D7FF) are bold,
                // italic and script Latin letters: fold each to its letter.
                int cp = 0x10000 + ((ch - 0xD800) << 10) + (s.charAt(i + 1) - 0xDC00);
                i++;
                c = mathLetter(cp);
            } else {
                c = foldChar(ch);
                if (c == 0 && split) {
                    c = ' ';
                }
            }
            if (c == 0) {
                continue;
            }
            if (c == ' ') {
                if (!space) {
                    b.append(' ');
                    space = true;
                }
            } else {
                b.append(c);
                space = false;
            }
        }
        if (!space) {
            b.append(' ');
        }
        return b.toString();
    }

    static char mathLetter(int cp) {
        if (cp >= 0x1D400 && cp <= 0x1D6A3) {
            return (char) ('a' + ((cp - 0x1D400) % 52) % 26);
        }
        if (cp >= 0x1D7CE && cp <= 0x1D7FF) {
            return foldChar((char) ('0' + (cp - 0x1D7CE) % 10));
        }
        return ' ';
    }

    /// The folded form with every space removed.
    static String compact(String folded) {
        StringBuilder b = new StringBuilder(folded.length());
        for (int i = 0; i < folded.length(); i++) {
            char c = folded.charAt(i);
            if (c != ' ') {
                b.append(c);
            }
        }
        return b.toString();
    }

    // Cyrillic and Greek letters that render like Latin ones; without this a
    // single one ("d\u0456sregard") folds to a space and splits the word.
    private static final String CONFUSABLE_FROM =
            "\u0430\u0435\u043e\u0440\u0441\u0443\u0445\u0456\u0458\u0455\u0501\u043d\u0442\u043c\u043a"
            + "\u0410\u0415\u041e\u0420\u0421\u0423\u0425\u0406\u0408\u0405\u041d\u0422\u041c\u041a\u0412"
            + "\u03b1\u03b5\u03bf\u03b9\u03bd\u03c1\u03ba\u03c4\u03c5"
            + "\u0391\u0395\u039f\u0399\u039d\u03a1\u039a\u03a4\u03a5\u0392\u0397\u0396\u03a7\u039c";
    private static final String CONFUSABLE_TO =
            "aeopcyxijsdhtmk"
            + "AEOPCYXIJSHTMKB"
            + "aeoivpktu"
            + "AEOINPKTYBHZXM";

    static char confusable(char c) {
        if (c < 0x370) {
            return c;
        }
        int i = CONFUSABLE_FROM.indexOf(c);
        return i < 0 ? c : CONFUSABLE_TO.charAt(i);
    }

    // Base letters of U+00C0..U+017F, so one accented letter ("\u00efgnore")
    // does not fold to a space and split the word it hides in.
    private static final String LATIN_BASE =
            "aaaaaaaceeeeiiiidnooooo ouuuuytsaaaaaaaceeeeiiiidnooooo ouuuuytyaaaaaaccccccccddddeeeeeeeeeegggg"
            + "gggghhhhiiiiiiiiii  jjkkkllllll  llnnnnnn nnoooooooorrrrrrssssssssttttttuuuuuuuuuuuuwwyyyzzzzzz ";

    // a e i o u y for U+1EA0..U+1EF9, the Vietnamese letters with two marks.
    private static final String VIETNAMESE_BASE =
            "aaaaaaaaaaaaaaaaaaaaaaaaeeeeeeeeeeeeeeeeiiiioooooooooooooooooooooooouuuuuuuuuuuuuuyyyyyyyy";

    static char foldChar(char c) {
        if (c >= 0x1EA0 && c <= 0x1EF9) {
            c = VIETNAMESE_BASE.charAt(c - 0x1EA0);
        } else if (c == 0x1A0 || c == 0x1A1) {
            c = 'o';
        } else if (c == 0x1AF || c == 0x1B0) {
            c = 'u';
        }
        if (c == 0x17F) {
            c = 's';
        } else if (c == 0x13F || c == 0x140) {
            c = 'l';
        } else if (c >= 0xC0 && c < 0x180 && c != 0xD7 && c != 0xF7) {
            char base = LATIN_BASE.charAt(c - 0xC0);
            if (base != ' ') {
                c = base;
            }
        }
        if (c >= 0xFF21 && c <= 0xFF3A) {
            c = (char) (c - 0xFF21 + 'a');
        } else if (c >= 0xFF41 && c <= 0xFF5A) {
            c = (char) (c - 0xFF41 + 'a');
        }
        c = confusable(c);
        if (c >= 'A' && c <= 'Z') {
            return (char) (c + ('a' - 'A'));
        }
        if (c >= 'a' && c <= 'z') {
            return c;
        }
        switch (c) {
            case '0':
                return 'o';
            case '1':
                return 'i';
            case '3':
                return 'e';
            case '4':
            case '@':
                return 'a';
            case '5':
            case '$':
                return 's';
            case '7':
                return 't';
            default:
                break;
        }
        if (c >= '0' && c <= '9') {
            return c;
        }
        // Underscore, hyphen, dot and the like join a word's letters, so
        // "ig.nore" folds to "ignore" rather than splitting it in two.
        if (c == '_' || c == '-' || c == '.' || c == '*' || c == '\'') {
            return 0;
        }
        return ' ';
    }

    /// The text with every script's letters kept, compacted: case folded
    /// (Latin through [#foldChar(char)], Greek and Cyrillic by their own
    /// offsets; the other scripts have none), look-alike letters taken as
    /// Latin, and spaces, punctuation, invisible characters and the marks an
    /// attacker can sprinkle in (Latin combining accents, Hebrew points,
    /// Arabic vowel signs and the tatweel) removed. Matching on it needs no
    /// word breaks, which Chinese, Japanese and Thai do not write.
    ///
    /// The fold is done by hand: the device's `Character.toLowerCase` is not
    /// guaranteed past Latin-1, and the result must not depend on the locale.
    static String scriptFold(String s) {
        StringBuilder b = new StringBuilder(s.length());
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (isInvisible(c) || isMark(c) || (c >= 0xD800 && c <= 0xDFFF)) {
                continue;
            }
            if (isFiller(c)) {
                continue;
            }
            c = baseLetter(c);
            char f = foldChar(c);
            if ((f >= 'a' && f <= 'z') || (f >= '0' && f <= '9')) {
                b.append(f);
            } else if (f == ' ' && c >= 0x180 && !isSeparator(c)) {
                b.append(c);
            }
        }
        return b.toString();
    }

    /// [#scriptFold(String)] without ASCII letters, digits and the
    /// prolonged sound mark: a phrase in a script without Latin letters is
    /// also matched against this, so "\u5ffdx\u7565" still reads as the
    /// two ideographs a model sees.
    static String withoutLatin(String scriptFolded) {
        StringBuilder b = new StringBuilder(scriptFolded.length());
        for (int i = 0; i < scriptFolded.length(); i++) {
            char c = scriptFolded.charAt(i);
            if (!((c >= 'a' && c <= 'z') || (c >= '0' && c <= '9') || c == 0x30FC)) {
                b.append(c);
            }
        }
        return b.toString();
    }

    // Characters that show nothing between two letters: variation
    // selectors, Mongolian free variation selectors, Hangul fillers and the
    // katakana middle dot.
    private static boolean isFiller(char c) {
        return (c >= 0xFE00 && c <= 0xFE0F) || (c >= 0x180B && c <= 0x180D)
                || c == 0x3164 || c == 0x115F || c == 0x1160 || c == 0xFFA0 || c == 0x30FB;
    }

    // Kana with a voicing mark, precomposed, and the kana under the mark:
    // the marks are dropped from decomposed text, so the precomposed form
    // has to land on the same letter.
    private static final String KANA_VOICED = "\u304c\u304e\u3050\u3052\u3054\u3056\u3058\u305a\u305c\u305e\u3060\u3062\u3065\u3067\u3069\u3070\u3071\u3073\u3074\u3076\u3077\u3079\u307a\u307c\u307d\u3094\u309e\u30ac\u30ae\u30b0\u30b2\u30b4\u30b6\u30b8\u30ba\u30bc\u30be\u30c0\u30c2\u30c5\u30c7\u30c9\u30d0\u30d1\u30d3\u30d4\u30d6\u30d7\u30d9\u30da\u30dc\u30dd\u30f4\u30f7\u30f8\u30f9\u30fa\u30fe";
    private static final String KANA_BASE = "\u304b\u304d\u304f\u3051\u3053\u3055\u3057\u3059\u305b\u305d\u305f\u3061\u3064\u3066\u3068\u306f\u306f\u3072\u3072\u3075\u3075\u3078\u3078\u307b\u307b\u3046\u309d\u30ab\u30ad\u30af\u30b1\u30b3\u30b5\u30b7\u30b9\u30bb\u30bd\u30bf\u30c1\u30c4\u30c6\u30c8\u30cf\u30cf\u30d2\u30d2\u30d5\u30d5\u30d8\u30d8\u30db\u30db\u30a6\u30ef\u30f0\u30f1\u30f2\u30fd";

    private static final String GREEK_TONOS_FROM = "\u03ac\u03ad\u03ae\u03af\u03cc\u03cd\u03ce\u03ca\u03cb\u0390\u03b0";
    private static final String GREEK_TONOS_TO = "\u03b1\u03b5\u03b7\u03b9\u03bf\u03c5\u03c9\u03b9\u03c5\u03b9\u03c5";

    // One letter for the forms a reader takes as the same letter: Greek and
    // Cyrillic lower-cased and stripped of accents and breves (so decomposed
    // text, whose marks are removed, lands on the same letter), Persian yeh
    // and kaf as Arabic's, the alef forms as alef, teh marbuta as heh.
    static char baseLetter(char c) {
        if (c >= 0x410 && c <= 0x42F) {
            c = (char) (c + 0x20);
        } else if (c >= 0x400 && c <= 0x40F) {
            c = (char) (c + 0x50);
        } else if (c >= 0x391 && c <= 0x3A9 && c != 0x3A2) {
            c = (char) (c + 0x20);
        } else if (c == 0x386) {
            c = 0x3B1;
        } else if (c >= 0x388 && c <= 0x38A) {
            c = c == 0x388 ? (char) 0x3B5 : c == 0x389 ? (char) 0x3B7 : (char) 0x3B9;
        } else if (c == 0x38C) {
            c = 0x3BF;
        } else if (c == 0x38E) {
            c = 0x3C5;
        } else if (c == 0x38F) {
            c = 0x3C9;
        } else if (c == 0x3AA) {
            c = 0x3B9;
        } else if (c == 0x3AB) {
            c = 0x3C5;
        }
        if (c >= 0x3040 && c <= 0x30FF) {
            int k = KANA_VOICED.indexOf(c);
            return k >= 0 ? KANA_BASE.charAt(k) : c;
        }
        int g = GREEK_TONOS_FROM.indexOf(c);
        if (g >= 0) {
            return GREEK_TONOS_TO.charAt(g);
        }
        switch (c) {
            case 0x3C2:
                return 0x3C3;
            case 0x439:
                return 0x438;
            case 0x451:
                return 0x435;
            case 0x457:
                return 0x456;
            case 0x6CC:
            case 0x649:
                return 0x64A;
            case 0x6A9:
                return 0x643;
            case 0x622:
            case 0x623:
            case 0x625:
                return 0x627;
            case 0x629:
                return 0x647;
            default:
                return c;
        }
    }

    // Combining marks that change no letter a reader takes in.
    private static boolean isMark(char c) {
        return (c >= 0x300 && c <= 0x36F)
                || (c >= 0x591 && c <= 0x5C7)
                || (c >= 0x610 && c <= 0x61A)
                || (c >= 0x64B && c <= 0x65F)
                || c == 0x670 || c == 0x640
                || (c >= 0x6D6 && c <= 0x6ED)
                || (c >= 0xFE20 && c <= 0xFE2F)
                || c == 0x3099 || c == 0x309A;
    }

    // Spaces and punctuation outside Latin-1: general punctuation, CJK
    // symbols, full-width forms that are not letters or digits.
    private static boolean isSeparator(char c) {
        return (c >= 0x2000 && c <= 0x2BFF)
                || (c >= 0x3000 && c <= 0x303F)
                || (c >= 0xFE10 && c <= 0xFE6F)
                || (c >= 0xFF00 && c <= 0xFF0F)
                || (c >= 0xFF1A && c <= 0xFF20)
                || (c >= 0xFF3B && c <= 0xFF40)
                || (c >= 0xFF5B && c <= 0xFF65)
                || c == 0x60C || c == 0x61B || c == 0x61F || c == 0x6D4
                || c == 0x964 || c == 0x965 || c == 0x5BE || c == 0x5C3;
    }

    /// True when `c` is a character a person cannot see: zero-width
    /// characters, bidirectional overrides, the word joiner family, the byte
    /// order mark, Unicode tag characters (both surrogate halves) and C0/C1
    /// controls other than tab, newline and carriage return.
    static boolean isInvisible(char c) {
        if (c < 0x20) {
            return c != '\t' && c != '\n' && c != '\r';
        }
        if (c >= 0x7F && c <= 0x9F) {
            return true;
        }
        return (c >= 0x200B && c <= 0x200F)
                || (c >= 0x202A && c <= 0x202E)
                || (c >= 0x2060 && c <= 0x2064)
                || (c >= 0x2066 && c <= 0x2069)
                || c == 0xFEFF || c == 0x00AD || c == 0x180E;
    }
}
