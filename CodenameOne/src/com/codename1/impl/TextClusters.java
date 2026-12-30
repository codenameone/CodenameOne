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
package com.codename1.impl;

/// Where the characters a reader sees begin and end: a letter with its points or accents, an
/// emoji of several code points and a flag are each one to the caret and to a deletion.
@com.codename1.impl.SharedWithBackend
public final class TextClusters {
    private TextClusters() {
    }

    /// The start of the cluster that ends at `i`, or 0.
    public static int previous(CharSequence t, int i) {
        // a cluster is read forward: from far enough back, at a place that starts one
        int from = Math.max(0, i - 64);
        while (from > 0 && t.charAt(from - 1) != ' ' && t.charAt(from - 1) != '\n' && i - from < 256) {
            from--;
        }
        int at = from;
        while (at < i) {
            int next = next(t, at, i);
            if (next >= i) {
                return at;
            }
            at = next;
        }
        return at;
    }

    /// The index after the cluster starting at `i`: a character with its
    /// low surrogate, and any combining marks, joiners and variation
    /// selectors after it.
    public static int next(CharSequence t, int i, int end) {
        int j = i + 1;
        if (j + 2 < end && isFlag(t, i) && isFlag(t, i + 2)) {
            // two regional indicators are one flag
            return i + 4;
        }
        if (j < end && isHigh(t.charAt(i)) && isLow(t.charAt(j))) {
            j++;
        }
        while (j < end) {
            char c = t.charAt(j);
            boolean extend = c >= 0x0300 && c <= 0x036f || c >= 0x0483 && c <= 0x0489 || c >= 0x0591 && c <= 0x05bd || c == 0x05bf || c == 0x05c1 || c == 0x05c2 || c == 0x05c4 || c == 0x05c5 || c == 0x05c7
                    || c >= 0x0610 && c <= 0x061a || c >= 0x064b && c <= 0x065f || c == 0x0670
                    || c >= 0x06d6 && c <= 0x06ed || c == 0x200c || c == 0x200d || c >= 0xfe00 && c <= 0xfe0f
                    || c >= 0x20d0 && c <= 0x20ff;
            if (c == 0x200d && j + 1 < end) {
                // A joiner glues the next character (and its own low
                // surrogate) onto this cluster, as in emoji sequences.
                j++;
                if (j + 1 < end && isHigh(t.charAt(j))) {
                    j++;
                }
                j++;
                continue;
            }
            if (c == 0xd83c && j + 1 < end && t.charAt(j + 1) >= 0xdffb && t.charAt(j + 1) <= 0xdfff) {
                // an emoji's skin tone
                j += 2;
                continue;
            }
            if (!extend) {
                break;
            }
            j++;
        }
        return Math.min(j, end);
    }

    private static boolean isHigh(char c) {
        return c >= 0xd800 && c <= 0xdbff;
    }

    private static boolean isLow(char c) {
        return c >= 0xdc00 && c <= 0xdfff;
    }

    private static boolean isFlag(CharSequence t, int i) {
        return t.charAt(i) == 0xd83c && t.charAt(i + 1) >= 0xdde6 && t.charAt(i + 1) <= 0xddff;
    }
}
