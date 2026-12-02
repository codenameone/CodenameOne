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
package com.codenameone.examples.lingo.api;

/// The names of the languages courses are taught in, by BCP 47 tag.
public final class Languages {
    private static final String[][] NAMES = {
        {"es", "Spanish"}, {"fr", "French"}, {"de", "German"}, {"it", "Italian"},
        {"pt", "Portuguese"}, {"ja", "Japanese"}, {"en", "English"}, {"nl", "Dutch"},
    };

    private Languages() {
    }

    /// `Spanish` for `es-ES` or `es`; the tag itself for one not listed.
    public static String name(String tag) {
        String base = tag == null ? "" : tag;
        int dash = base.indexOf('-');
        if (dash > 0) {
            base = base.substring(0, dash);
        }
        for (String[] row : NAMES) {
            if (row[0].equals(base)) {
                return row[1];
            }
        }
        return tag == null ? "" : tag;
    }

    /// The flag-free short label a course card shows: `ES` for `es-ES`.
    /// Folded by hand: a tag is ASCII, and `toUpperCase()` follows the
    /// device's locale.
    public static String code(String tag) {
        StringBuilder out = new StringBuilder();
        for (int iter = 0; tag != null && iter < tag.length() && tag.charAt(iter) != '-'; iter++) {
            char c = tag.charAt(iter);
            out.append(c >= 'a' && c <= 'z' ? (char) (c - ('a' - 'A')) : c);
        }
        return out.toString();
    }
}
