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
package com.codename1.impl.javase;

import java.awt.Color;
import java.awt.Font;
import java.awt.Graphics2D;
import java.awt.image.BufferedImage;

/// Finds the emoji in a string and the installed font that draws them in colour.
///
/// Java2D picks a glyph by asking each font in turn whether it has the character,
/// and Unicode's presentation rules mean nothing to it. A text font that has a
/// glyph for the heart, the sun, the check mark or the star -- most do, as a
/// black dingbat -- therefore drew `U+2764 U+FE0F` as a black heart, where Pages,
/// Keynote and every browser draw the red one: the variation selector `U+FE0F`
/// asks for the emoji, and characters such as the star default to it. A keycap
/// (`1 U+FE0F U+20E3`) drew a digit beside an empty box, and a ZWJ family drew
/// three people, because the text font took the first code point and the
/// fallback font the rest. Only a sequence drawn whole in one colour font comes
/// out as one emoji.
///
/// The port assigns each sequence this class finds to `colorFont()`. That font
/// is chosen by drawing an emoji with each candidate and keeping the first that
/// leaves ink: Apple Color Emoji draws in colour on every JDK from 17 on macOS;
/// a JDK that cannot draw a colour font leaves nothing, and the old behaviour
/// (the bundled monochrome Noto Emoji) stays.
final class EmojiText {
    private static final String[] COLOR_FAMILIES = {
        "Apple Color Emoji", "Segoe UI Emoji", "Noto Color Emoji"
    };

    /// The BMP characters whose default presentation is the emoji (Unicode's
    /// Emoji_Presentation property), as inclusive ranges. Everything else in the
    /// BMP needs `U+FE0F` (or a keycap) to be drawn as an emoji.
    private static final int[] BMP_PRESENTATION = {
        0x231a, 0x231b, 0x23e9, 0x23ec, 0x23f0, 0x23f0, 0x23f3, 0x23f3,
        0x25fd, 0x25fe, 0x2614, 0x2615, 0x2648, 0x2653, 0x267f, 0x267f,
        0x2693, 0x2693, 0x26a1, 0x26a1, 0x26aa, 0x26ab, 0x26bd, 0x26be,
        0x26c4, 0x26c5, 0x26ce, 0x26ce, 0x26d4, 0x26d4, 0x26ea, 0x26ea,
        0x26f2, 0x26f3, 0x26f5, 0x26f5, 0x26fa, 0x26fa, 0x26fd, 0x26fd,
        0x2705, 0x2705, 0x270a, 0x270b, 0x2728, 0x2728, 0x274c, 0x274c,
        0x274e, 0x274e, 0x2753, 0x2755, 0x2757, 0x2757, 0x2795, 0x2797,
        0x27b0, 0x27b0, 0x27bf, 0x27bf, 0x2b1b, 0x2b1c, 0x2b50, 0x2b50,
        0x2b55, 0x2b55
    };

    private static boolean probed;
    private static Font colorFont;

    private EmojiText() {
    }

    /// The installed font that draws emoji, or null when this JDK draws none of
    /// the candidates.
    ///
    /// #### Returns
    ///
    /// a 1pt font to derive sizes from, or null
    static Font colorFont() {
        if (!probed) {
            probed = true;
            for (String family : COLOR_FAMILIES) {
                Font f = new Font(family, Font.PLAIN, 32);
                if (family.equals(f.getFamily()) && f.canDisplay(0x1f600) && drawsInk(f)) {
                    colorFont = f;
                    break;
                }
            }
        }
        return colorFont;
    }

    private static boolean drawsInk(Font f) {
        try {
            BufferedImage img = new BufferedImage(48, 48, BufferedImage.TYPE_INT_ARGB);
            Graphics2D g = img.createGraphics();
            g.setColor(Color.BLACK);
            g.setFont(f);
            g.drawString(new String(Character.toChars(0x1f600)), 4, 40);
            g.dispose();
            for (int y = 0; y < 48; y++) {
                for (int x = 0; x < 48; x++) {
                    if ((img.getRGB(x, y) >>> 24) != 0) {
                        return true;
                    }
                }
            }
        } catch (Throwable t) {
            // a broken font peer is a font we do not use
        }
        return false;
    }

    /// True when `str` holds at least one emoji sequence and there is a colour
    /// font to draw it with.
    ///
    /// #### Parameters
    ///
    /// - `str`: the text
    ///
    /// #### Returns
    ///
    /// whether the string needs `colorFont()` for part of it
    static boolean hasEmoji(String str) {
        int n = str.length();
        for (int i = 0; i < n; i++) {
            char c = str.charAt(i);
            boolean candidate = c >= 0x2000 || i + 1 < n
                    && (str.charAt(i + 1) == 0xfe0f || str.charAt(i + 1) == 0x20e3);
            if (candidate && sequenceEnd(str, i) > i) {
                return colorFont() != null;
            }
        }
        return false;
    }

    /// The end of the emoji sequence that starts at `i`, or `i` when none starts
    /// there. A sequence is an emoji code point with what binds to it: a
    /// variation selector, a keycap, skin tone modifiers, tag characters, a
    /// second regional indicator, and further code points joined by ZWJ.
    ///
    /// #### Parameters
    ///
    /// - `s`: the text
    ///
    /// - `i`: the index of a code point's first char
    ///
    /// #### Returns
    ///
    /// the index after the sequence, or `i`
    static int sequenceEnd(String s, int i) {
        int n = s.length();
        int cp = s.codePointAt(i);
        int next = i + Character.charCount(cp);
        int after = next < n ? s.codePointAt(next) : -1;
        boolean emoji;
        if (after == 0xfe0e) {
            // the text presentation was asked for
            return i;
        }
        if (after == 0xfe0f || after == 0x20e3) {
            emoji = true;
        } else if (cp >= 0x1f000 && cp <= 0x1faff) {
            emoji = true;
        } else {
            emoji = inPresentationRanges(cp);
        }
        if (!emoji) {
            return i;
        }
        int end = next;
        if (cp >= 0x1f1e6 && cp <= 0x1f1ff && after >= 0x1f1e6 && after <= 0x1f1ff) {
            // a flag is a pair of regional indicators
            end += Character.charCount(after);
        }
        while (end < n) {
            int c = s.codePointAt(end);
            if (c == 0xfe0f || c == 0x20e3 || c >= 0x1f3fb && c <= 0x1f3ff
                    || c >= 0xe0020 && c <= 0xe007f) {
                end += Character.charCount(c);
            } else if (c == 0x200d && end + 1 < n) {
                int joined = s.codePointAt(end + 1);
                end += 1 + Character.charCount(joined);
            } else {
                break;
            }
        }
        return end;
    }

    private static boolean inPresentationRanges(int cp) {
        if (cp < 0x231a || cp > 0x2b55) {
            return false;
        }
        for (int i = 0; i < BMP_PRESENTATION.length; i += 2) {
            if (cp >= BMP_PRESENTATION[i] && cp <= BMP_PRESENTATION[i + 1]) {
                return true;
            }
        }
        return false;
    }
}
