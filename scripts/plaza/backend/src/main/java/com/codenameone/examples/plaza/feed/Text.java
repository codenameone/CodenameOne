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
package com.codenameone.examples.plaza.feed;

import java.util.ArrayList;
import java.util.List;

/// ASCII text rules for tags and banned words. Never `toLowerCase`: that
/// depends on the device's locale, and a tag is not locale text.
public final class Text {
    private Text() {
    }

    /// Folds A-Z to a-z and touches nothing else.
    public static String fold(String value) {
        StringBuilder out = new StringBuilder(value.length());
        for (int iter = 0; iter < value.length(); iter++) {
            char c = value.charAt(iter);
            out.append(c >= 'A' && c <= 'Z' ? (char) (c + 32) : c);
        }
        return out.toString();
    }

    /// A tag as stored: no `#`, folded, only a-z, 0-9 and underscore. Empty
    /// when nothing is left or something else was in it.
    public static String tag(String value) {
        String t = fold(value == null ? "" : value.trim());
        while (t.startsWith("#")) {
            t = t.substring(1);
        }
        if (t.length() == 0 || t.length() > 40) {
            return "";
        }
        for (int iter = 0; iter < t.length(); iter++) {
            char c = t.charAt(iter);
            if (!(c >= 'a' && c <= 'z' || c >= '0' && c <= '9' || c == '_')) {
                return "";
            }
        }
        return t;
    }

    private static boolean wordChar(char c) {
        return c >= 'a' && c <= 'z' || c >= '0' && c <= '9' || c == '_';
    }

    /// Whether `text` holds one of `words` as a whole word, ignoring ASCII case.
    public static boolean hasWord(String text, List<String> words) {
        if (text == null || text.length() == 0 || words == null) {
            return false;
        }
        String low = fold(text);
        for (int iter = 0; iter < words.size(); iter++) {
            String w = fold(words.get(iter).trim());
            int at = w.length() == 0 ? -1 : low.indexOf(w);
            while (at >= 0) {
                boolean before = at == 0 || !wordChar(low.charAt(at - 1));
                int end = at + w.length();
                boolean after = end >= low.length() || !wordChar(low.charAt(end));
                if (before && after) {
                    return true;
                }
                at = low.indexOf(w, at + 1);
            }
        }
        return false;
    }

    /// Splits on commas, trimming and dropping empties.
    public static List<String> split(String value) {
        List<String> out = new ArrayList<String>();
        if (value == null) {
            return out;
        }
        int start = 0;
        while (start <= value.length()) {
            int comma = value.indexOf(',', start);
            int end = comma < 0 ? value.length() : comma;
            String part = value.substring(start, end).trim();
            if (part.length() > 0) {
                out.add(part);
            }
            start = end + 1;
        }
        return out;
    }

    /// Joins with commas.
    public static String join(List<String> values) {
        StringBuilder out = new StringBuilder();
        for (int iter = 0; iter < values.size(); iter++) {
            if (iter > 0) {
                out.append(',');
            }
            out.append(values.get(iter));
        }
        return out.toString();
    }
}
