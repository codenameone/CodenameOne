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
package com.codename1.ui;

/// Formats text as it is typed against a pattern: a phone number, a card expiry, a
/// postal code. In the pattern `9` stands for a digit, `a` for a letter, `*` for
/// a letter or a digit, and every other character is a literal the mask inserts itself.
/// A backslash makes the next character literal.
///
/// ```java
/// TextField phone = new TextField();
/// phone.setInputMask(new InputMask("(999) 999-9999"));
/// // typing 5551234567 shows (555) 123-4567; getText() answers the formatted text
/// String digits = phone.getInputMask().unmask(phone.getText()); // 5551234567
/// ```
///
/// Characters that do not fit the next slot are dropped, and input past the end of the
/// pattern is ignored. A mask is immutable and may be shared between fields.
public final class InputMask {
    private final char[] slots;
    private final boolean[] literal;
    private final int length;

    /// Creates a mask.
    ///
    /// #### Parameters
    ///
    /// - `pattern`: the pattern, for example `99/99` or `(999) 999-9999`
    public InputMask(String pattern) {
        if (pattern == null || pattern.length() == 0) {
            throw new IllegalArgumentException("An input mask needs a pattern");
        }
        char[] s = new char[pattern.length()];
        boolean[] l = new boolean[pattern.length()];
        int n = 0;
        for (int i = 0; i < pattern.length(); i++) {
            char c = pattern.charAt(i);
            if (c == '\\' && i + 1 < pattern.length()) {
                s[n] = pattern.charAt(++i);
                l[n++] = true;
            } else {
                s[n] = c;
                l[n++] = c != '9' && c != 'a' && c != '*';
            }
        }
        slots = s;
        literal = l;
        length = n;
    }

    /// The length of fully formatted text.
    ///
    /// #### Returns
    ///
    /// the number of characters a complete entry has
    public int getLength() {
        return length;
    }

    private static boolean fits(char slot, char c) {
        boolean digit = c >= '0' && c <= '9';
        boolean letter = Character.isLetter(c);
        if (slot == '9') {
            return digit;
        }
        if (slot == 'a') {
            return letter;
        }
        return digit || letter;
    }

    /// Formats text against the mask. Literals already present are recognised, so
    /// formatting formatted text answers it unchanged.
    ///
    /// #### Parameters
    ///
    /// - `text`: raw or partly formatted text
    ///
    /// #### Returns
    ///
    /// the formatted text; it stops after the last character typed, so a literal is
    /// added only once the character after it arrives
    public String apply(String text) {
        StringBuilder out = new StringBuilder(length);
        if (text == null) {
            return "";
        }
        int slot = 0;
        int pendingLiterals = 0;
        for (int i = 0; i < text.length() && slot < length; i++) {
            char c = text.charAt(i);
            while (slot < length && literal[slot]) {
                if (slots[slot] == c) {
                    break;
                }
                out.append(slots[slot++]);
                pendingLiterals++;
            }
            if (slot >= length) {
                break;
            }
            if (literal[slot]) {
                out.append(c);
                slot++;
                pendingLiterals = 0;
                continue;
            }
            if (fits(slots[slot], c)) {
                out.append(c);
                slot++;
                pendingLiterals = 0;
            } else {
                out.setLength(out.length() - pendingLiterals);
                slot -= pendingLiterals;
                pendingLiterals = 0;
            }
        }
        out.setLength(out.length() - pendingLiterals);
        return out.toString();
    }

    /// Maps a caret in raw text to the same place in its formatted text: after as
    /// many typed characters as preceded it, so a literal the mask inserted does
    /// not leave the caret behind the character just typed.
    ///
    /// #### Parameters
    ///
    /// - `raw`: the text before formatting
    ///
    /// - `rawCaret`: the caret in `raw`
    ///
    /// - `formatted`: `apply(raw)`
    ///
    /// #### Returns
    ///
    /// the caret in `formatted`
    int caretFor(String raw, int rawCaret, String formatted) {
        // Format the text before the caret with apply()'s own slot logic and count
        // what landed in input slots: a literal the user typed (or a pasted one
        // matching the mask) and a rejected character do not move the caret.
        int end = Math.max(0, Math.min(rawCaret, raw.length()));
        String before = apply(raw.substring(0, end));
        int typed = 0;
        for (int i = 0; i < before.length(); i++) {
            if (!literal[i]) {
                typed++;
            }
        }
        if (typed == 0) {
            return 0;
        }
        int seen = 0;
        int n = Math.min(formatted.length(), length);
        for (int i = 0; i < n; i++) {
            if (!literal[i]) {
                seen++;
                if (seen == typed) {
                    return i + 1;
                }
            }
        }
        return formatted.length();
    }

    /// Removes the literals of the mask, leaving what the user typed.
    ///
    /// #### Parameters
    ///
    /// - `formatted`: text formatted by this mask
    ///
    /// #### Returns
    ///
    /// the characters typed into the slots
    public String unmask(String formatted) {
        String f = apply(formatted);
        StringBuilder out = new StringBuilder(f.length());
        for (int i = 0; i < f.length(); i++) {
            if (!literal[i]) {
                out.append(f.charAt(i));
            }
        }
        return out.toString();
    }

    /// Whether text fills every slot of the mask.
    ///
    /// #### Parameters
    ///
    /// - `formatted`: the text
    ///
    /// #### Returns
    ///
    /// true when the entry is complete
    public boolean isComplete(String formatted) {
        return apply(formatted).length() == length;
    }
}
