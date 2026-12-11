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
package com.codename1.backend.ai.guard;

/// Text normalisation shared by the rules.
///
/// Matching is done on a folded form so that case, punctuation, full-width
/// letters, digit substitutions ("1gn0re") and spacing ("i g n o r e") do not
/// hide a phrase. The fold is ASCII only and never uses `toLowerCase()`, whose
/// result depends on the device locale.
final class GuardText {
    private GuardText() {
    }

    /// Lower-case ASCII letters and the digits attackers substitute for letters ("1gn0re") mapped back, everything else
    /// collapsed to single spaces, with a leading and trailing space so a
    /// phrase can be matched on word boundaries as `" phrase "`.
    static String fold(String s) {
        StringBuilder b = new StringBuilder(s.length() + 2);
        b.append(' ');
        boolean space = true;
        for (int i = 0; i < s.length(); i++) {
            char c = foldChar(s.charAt(i));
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

    static char foldChar(char c) {
        if (c >= 0xFF21 && c <= 0xFF3A) {
            c = (char) (c - 0xFF21 + 'a');
        } else if (c >= 0xFF41 && c <= 0xFF5A) {
            c = (char) (c - 0xFF41 + 'a');
        }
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
