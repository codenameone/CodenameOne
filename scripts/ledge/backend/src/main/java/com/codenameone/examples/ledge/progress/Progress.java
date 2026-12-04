/*
 * Copyright (c) 2026, Codename One and/or its affiliates.
 *
 * Permission is hereby granted, free of charge, to any person obtaining a copy
 * of this software and associated documentation files (the "Software"), to
 * deal in the Software without restriction, including without limitation the
 * rights to use, copy, modify, merge, publish, distribute, sublicense, and/or
 * sell copies of the Software, and to permit persons to whom the Software is
 * furnished to do so.
 *
 * THE SOFTWARE IS PROVIDED "AS IS", WITHOUT WARRANTY OF ANY KIND, EXPRESS OR
 * IMPLIED, INCLUDING BUT NOT LIMITED TO THE WARRANTIES OF MERCHANTABILITY,
 * FITNESS FOR A PARTICULAR PURPOSE AND NONINFRINGEMENT. IN NO EVENT SHALL THE
 * AUTHORS OR COPYRIGHT HOLDERS BE LIABLE FOR ANY CLAIM, DAMAGES OR OTHER
 * LIABILITY, WHETHER IN AN ACTION OF CONTRACT, TORT OR OTHERWISE, ARISING
 * FROM, OUT OF OR IN CONNECTION WITH THE SOFTWARE OR THE USE OR OTHER DEALINGS
 * IN THE SOFTWARE.
 */
package com.codenameone.examples.ledge.progress;

import com.codenameone.examples.ledge.levels.LevelPack;

/// A player's stars per level, kept as one digit per `LevelPack` index.
public final class Progress {
    /// No stars anywhere.
    public static final String EMPTY = of("");

    private Progress() {
    }

    /// `progress` padded (or cut) to one digit per level.
    public static String of(String progress) {
        StringBuilder b = new StringBuilder();
        int n = LevelPack.IDS.length;
        for (int i = 0; i < n; i++) {
            b.append(digit(progress, i));
        }
        return b.toString();
    }

    /// The stars recorded for level `index`.
    public static int at(String progress, int index) {
        return digit(progress, index) - '0';
    }

    /// `progress` with level `index` raised to `stars`, never lowered.
    public static String raise(String progress, int index, int stars) {
        String p = of(progress);
        if (index < 0 || index >= p.length() || stars <= at(p, index)) {
            return p;
        }
        return p.substring(0, index) + (char) ('0' + Math.min(3, stars)) + p.substring(index + 1);
    }

    /// Every star earned, across all levels.
    public static int stars(String progress) {
        int total = 0;
        for (int i = 0; i < LevelPack.IDS.length; i++) {
            total += at(progress, i);
        }
        return total;
    }

    /// How many levels have been finished at least once.
    public static int cleared(String progress) {
        int total = 0;
        for (int i = 0; i < LevelPack.IDS.length; i++) {
            if (at(progress, i) > 0) {
                total++;
            }
        }
        return total;
    }

    private static char digit(String progress, int i) {
        if (progress == null || i < 0 || i >= progress.length()) {
            return '0';
        }
        char c = progress.charAt(i);
        return c >= '0' && c <= '3' ? c : '0';
    }
}
