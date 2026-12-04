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
package com.codenameone.office.voice;

import java.util.ArrayList;
import java.util.List;

/// Turns a transcript into a [VoiceAction]: a small deterministic grammar over the
/// commands every editor shares, so the common phrases work with no model at all and
/// the same words always do the same thing.
///
/// Words are compared after an ASCII fold by hand (no locale is consulted), polite
/// framing ("please", "can you") is dropped, and numbers may be spoken as words
/// ("table three by four"), including the usual mishearings of "for" and "to".
public final class VoiceGrammar {
    private static final String[] ONES = {"zero", "one", "two", "three", "four", "five", "six", "seven", "eight",
        "nine", "ten", "eleven", "twelve", "thirteen", "fourteen", "fifteen", "sixteen", "seventeen", "eighteen",
        "nineteen"};
    private static final String[] TENS = {"", "", "twenty", "thirty", "forty", "fifty", "sixty", "seventy",
        "eighty", "ninety"};
    private static final String[] ORDINALS = {"", "first", "second", "third", "fourth", "fifth", "sixth", "seventh",
        "eighth", "ninth", "tenth", "eleventh", "twelfth"};
    private static final String[] POLITE = {"please", "can", "could", "would", "will", "you", "hey", "ok", "okay",
        "now", "just"};
    private static final String[] DICTATE = {"type", "write", "dictate", "say", "insert text", "add text"};

    private VoiceGrammar() {
    }

    /// Parses a transcript.
    ///
    /// #### Parameters
    ///
    /// - `said`: what the recognizer heard
    ///
    /// #### Returns
    ///
    /// the action, never null
    public static VoiceAction parse(String said) {
        String heard = said == null ? "" : said.trim();
        List<String> raw = words(heard, false);
        List<String> w = words(heard, true);
        // the same words split the same way, but with the speaker's casing, for named text
        List<String> cased = words(heard, true, true);
        int start = 0;
        while (start < w.size() && in(w.get(start), POLITE)) {
            start++;
        }
        int end = w.size();
        while (end > start && in(w.get(end - 1), POLITE)) {
            end--;
        }
        if (start >= end) {
            return VoiceAction.unmatched(heard);
        }
        List<String> t = w.subList(start, end);
        String p = join(t, 0, t.size());
        for (String d : DICTATE) {
            int n = count(d);
            if (t.size() > n && p.startsWith(d + " ")) {
                // the raw words keep case and punctuation; skip the same framing among them
                int r = 0;
                while (r < raw.size() && in(fold(raw.get(r)), POLITE)) {
                    r++;
                }
                return VoiceAction.dictation(join(raw, Math.min(raw.size(), r + n), raw.size()));
            }
        }
        VoiceAction a = commands(t, p, cased.subList(start, end));
        return a != null ? a : VoiceAction.unmatched(heard);
    }

    private static VoiceAction commands(List<String> t, String p, List<String> cased) {
        if (is(p, "undo", "undo that", "undo it", "take that back")) {
            return VoiceAction.command("edit.undo", null);
        }
        if (is(p, "redo", "redo that", "redo it")) {
            return VoiceAction.command("edit.redo", null);
        }
        if (is(p, "new paragraph", "next paragraph", "new line", "next line", "enter")) {
            return VoiceAction.command("text.newParagraph", null);
        }
        if (is(p, "new slide", "add slide", "add a slide", "insert slide", "insert a slide")) {
            return VoiceAction.command("slide.new", null);
        }
        if (is(p, "select all", "select everything")) {
            return VoiceAction.command("edit.selectAll", null);
        }
        String[] toggles = {"bold", "italic", "underline"};
        for (String f : toggles) {
            if (is(p, f, f + " that", f + " this", f + " it", "make that " + f, "make this " + f, "make it " + f,
                    "make " + f)) {
                return VoiceAction.command("format." + f, null);
            }
        }
        if (is(p, "center that", "center this", "center it", "center", "align center")) {
            return VoiceAction.command("para.alignCenter", null);
        }
        if (is(p, "bullets", "add bullets", "bullet list", "make a list", "make this a list", "make that a list")) {
            return VoiceAction.command("para.bullets", null);
        }
        VoiceAction a = style(t);
        if (a == null) {
            a = table(t);
        }
        if (a == null) {
            a = column(t, p, cased);
        }
        if (a == null) {
            a = slide(t);
        }
        if (a == null) {
            a = goTo(t);
        }
        return a;
    }

    // "make this a heading", "make that heading two", "make it the title", "make this normal text"
    private static VoiceAction style(List<String> t) {
        if (t.size() < 2 || !"make".equals(t.get(0))) {
            return null;
        }
        int i = 1;
        if (i < t.size() && in(t.get(i), new String[] {"this", "that", "it"})) {
            i++;
        }
        if (i < t.size() && in(t.get(i), new String[] {"a", "an", "the", "into"})) {
            i++;
        }
        if (i >= t.size()) {
            return null;
        }
        String s = t.get(i);
        if ("heading".equals(s) || "header".equals(s)) {
            int[] n = number(t, i + 1);
            int level = n.length == 0 ? 1 : n[0];
            if (level < 1 || level > 9 || (n.length > 0 ? n[1] : i + 1) != t.size()) {
                return null;
            }
            return VoiceAction.command("para.style", "Heading " + level);
        }
        if ("title".equals(s) && i + 1 == t.size()) {
            return VoiceAction.command("para.style", "Title");
        }
        if ("normal".equals(s) && (i + 1 == t.size() || i + 2 == t.size() && "text".equals(t.get(i + 1)))) {
            return VoiceAction.command("para.normal", null);
        }
        return null;
    }

    // "insert table 3 by 4", "add a three by four table", "create a table with 3 rows and 4 columns"
    private static VoiceAction table(List<String> t) {
        if (t.isEmpty() || !in(t.get(0), new String[] {"insert", "add", "create", "make", "new"})) {
            return null;
        }
        int i = 1;
        if (i < t.size() && in(t.get(i), new String[] {"a", "an", "the"})) {
            i++;
        }
        boolean named = i < t.size() && "table".equals(t.get(i));
        if (named) {
            i++;
            if (i < t.size() && in(t.get(i), new String[] {"of", "with", "sized"})) {
                i++;
            }
        }
        int[] r = number(t, i);
        if (r.length == 0) {
            return null;
        }
        i = r[1];
        if (i < t.size() && in(t.get(i), new String[] {"rows", "row"})) {
            i++;
            if (i < t.size() && "and".equals(t.get(i))) {
                i++;
            }
        } else if (i < t.size() && in(t.get(i), new String[] {"by", "x", "times"})) {
            i++;
        } else {
            return null;
        }
        int[] c = number(t, i);
        if (c.length == 0) {
            return null;
        }
        i = c[1];
        if (i < t.size() && in(t.get(i), new String[] {"columns", "column"})) {
            i++;
        }
        if (!named && i < t.size() && "table".equals(t.get(i))) {
            named = true;
            i++;
        }
        if (!named || i != t.size() || r[0] < 1 || c[0] < 1) {
            return null;
        }
        return VoiceAction.command("insert.table", r[0] + "x" + c[0]);
    }

    // "add a column called tax", "add a column", "add a row", "delete this row"
    private static VoiceAction column(List<String> t, String p, List<String> cased) {
        if (is(p, "add a column", "add column", "insert a column", "insert column", "new column")) {
            return VoiceAction.command("column.insertRight", null);
        }
        if (is(p, "add a row", "add row", "insert a row", "insert row", "new row")) {
            return VoiceAction.command("row.insertBelow", null);
        }
        if (is(p, "delete this row", "delete the row", "delete row", "remove this row")) {
            return VoiceAction.command("row.delete", null);
        }
        if (is(p, "delete this column", "delete the column", "delete column", "remove this column")) {
            return VoiceAction.command("column.delete", null);
        }
        if (t.size() < 4 || !in(t.get(0), new String[] {"add", "insert", "new", "create"})) {
            return null;
        }
        int i = 1;
        if (in(t.get(i), new String[] {"a", "an", "the"})) {
            i++;
        }
        if (i >= t.size() || !"column".equals(t.get(i))) {
            return null;
        }
        i++;
        if (i < t.size() && in(t.get(i), new String[] {"called", "named", "for", "titled", "labeled"})) {
            i++;
        }
        if (i >= t.size()) {
            return null;
        }
        return VoiceAction.command("column.addNamed", join(cased, i, cased.size()));
    }

    // "move slide 4 after 2", "move slide four before slide two", "move the third slide to the end"
    private static VoiceAction slide(List<String> t) {
        if (t.size() < 4 || !"move".equals(t.get(0))) {
            return null;
        }
        int i = 1;
        if ("the".equals(t.get(i))) {
            i++;
        }
        int from;
        if (i < t.size() && "slide".equals(t.get(i))) {
            int[] n = number(t, i + 1);
            if (n.length == 0) {
                return null;
            }
            from = n[0];
            i = n[1];
        } else {
            int[] n = number(t, i);
            if (n.length == 0 || n[1] >= t.size() || !"slide".equals(t.get(n[1]))) {
                return null;
            }
            from = n[0];
            i = n[1] + 1;
        }
        if (i >= t.size()) {
            return null;
        }
        String where = t.get(i++);
        if (i < t.size() && "the".equals(t.get(i))) {
            i++;
        }
        if ("to".equals(where) && i < t.size() && ("end".equals(t.get(i)) || "start".equals(t.get(i))
                || "beginning".equals(t.get(i))) && i + 1 == t.size()) {
            return VoiceAction.command("slide.moveTo", from + ("end".equals(t.get(i)) ? " end" : " 1"));
        }
        if (i < t.size() && "slide".equals(t.get(i))) {
            i++;
        }
        int[] m = number(t, i);
        if (m.length == 0 || m[1] != t.size() || from < 1 || m[0] < 1) {
            return null;
        }
        int to;
        if ("after".equals(where)) {
            to = from > m[0] ? m[0] + 1 : m[0];
        } else if ("before".equals(where)) {
            to = from > m[0] ? m[0] : m[0] - 1;
        } else if ("to".equals(where)) {
            to = m[0];
        } else {
            return null;
        }
        return VoiceAction.command("slide.moveTo", from + " " + to);
    }

    // "go to cell b seven", "go to b7"
    private static VoiceAction goTo(List<String> t) {
        if (t.size() < 3 || !"go".equals(t.get(0)) || !"to".equals(t.get(1))) {
            return null;
        }
        int i = 2;
        if ("cell".equals(t.get(i))) {
            i++;
        }
        if (i >= t.size()) {
            return null;
        }
        String col = t.get(i);
        String rest = "";
        int split = 0;
        while (split < col.length() && col.charAt(split) >= 'a' && col.charAt(split) <= 'z') {
            split++;
        }
        if (split == 0 || split > 3) {
            return null;
        }
        if (split < col.length()) {
            rest = col.substring(split);
            col = col.substring(0, split);
            i++;
        } else {
            int[] n = number(t, i + 1);
            if (n.length == 0) {
                return null;
            }
            rest = String.valueOf(n[0]);
            i = n[1];
        }
        if (i != t.size() || number(single(rest), 0).length == 0) {
            return null;
        }
        return VoiceAction.command("edit.goTo", upper(col) + rest);
    }

    /// Reads a number spoken as digits or words starting at a word: "7", "seven",
    /// "twenty one", "one hundred and five", "third", and "for"/"to" heard for four
    /// and two.
    ///
    /// #### Parameters
    ///
    /// - `w`: folded words
    /// - `at`: where the number starts
    ///
    /// #### Returns
    ///
    /// the value and the index after it, or an empty array when no number starts there
    public static int[] number(List<String> w, int at) {
        int i = at;
        int total = 0;
        int current = 0;
        boolean any = false;
        while (i < w.size()) {
            String s = w.get(i);
            int v = digits(s);
            if (v < 0) {
                v = index(s, ONES);
            }
            if (v < 0 && !any) {
                v = "for".equals(s) ? 4 : "to".equals(s) || "too".equals(s) ? 2 : index(s, ORDINALS);
                if (v == 0) {
                    v = -1;
                }
                if (v > 0) {
                    return new int[] {v, i + 1};
                }
            }
            int tens = index(s, TENS);
            if (v >= 0) {
                if (any && current % 10 != 0 || any && current >= 10 && v >= 10) {
                    break;
                }
                current += v;
            } else if (tens >= 2) {
                if (any && current % 100 != 0) {
                    break;
                }
                current += tens * 10;
            } else if ("hundred".equals(s) && any) {
                current = (current == 0 ? 1 : current) * 100;
            } else if ("thousand".equals(s) && any) {
                total += (current == 0 ? 1 : current) * 1000;
                current = 0;
            } else if ("and".equals(s) && any && i + 1 < w.size()
                    && (index(w.get(i + 1), ONES) >= 0 || index(w.get(i + 1), TENS) >= 2)) {
                i++;
                continue;
            } else {
                break;
            }
            any = true;
            i++;
            if (digits(s) >= 0) {
                break;
            }
        }
        return any ? new int[] {total + current, i} : new int[0];
    }

    private static int digits(String s) {
        if (s.length() == 0 || s.length() > 6) {
            return -1;
        }
        int v = 0;
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (c < '0' || c > '9') {
                return -1;
            }
            v = v * 10 + (c - '0');
        }
        return v;
    }

    private static int index(String s, String[] table) {
        for (int i = 0; i < table.length; i++) {
            if (table[i].length() > 0 && table[i].equals(s)) {
                return i;
            }
        }
        return -1;
    }

    private static boolean in(String s, String[] table) {
        return index(s, table) >= 0;
    }

    private static boolean is(String p, String... options) {
        for (String o : options) {
            if (o.equals(p)) {
                return true;
            }
        }
        return false;
    }

    private static int count(String phrase) {
        int n = 1;
        for (int i = 0; i < phrase.length(); i++) {
            if (phrase.charAt(i) == ' ') {
                n++;
            }
        }
        return n;
    }

    private static List<String> single(String s) {
        List<String> l = new ArrayList<String>();
        l.add(s);
        return l;
    }

    private static String join(List<String> w, int from, int to) {
        StringBuilder b = new StringBuilder();
        for (int i = from; i < to; i++) {
            if (b.length() > 0) {
                b.append(' ');
            }
            b.append(w.get(i));
        }
        return b.toString();
    }

    private static String fold(String s) {
        List<String> w = words(s, true);
        return w.size() == 1 ? w.get(0) : "";
    }

    private static String upper(String s) {
        StringBuilder b = new StringBuilder(s.length());
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            b.append(c >= 'a' && c <= 'z' ? (char) (c - 32) : c);
        }
        return b.toString();
    }

    /// Splits a transcript into words. Folded, a word is lower-case ASCII letters and
    /// digits, letters and digits side by side ("3x4", "b7") are split apart, and every
    /// other character separates words; raw, words keep their case and punctuation so
    /// dictated text is typed as heard.
    private static List<String> words(String s, boolean fold) {
        return words(s, fold, false);
    }

    /// As `words(s, fold)`; with `keepCase` a folded split keeps each letter's case, so
    /// its words line up one for one with the folded ones and name text as spoken.
    private static List<String> words(String s, boolean fold, boolean keepCase) {
        List<String> out = new ArrayList<String>();
        StringBuilder b = new StringBuilder();
        int last = 0;
        for (int i = 0; i <= s.length(); i++) {
            char c = i < s.length() ? s.charAt(i) : ' ';
            if (!fold) {
                if (c == ' ' || c == '\t' || c == '\n' || c == '\r') {
                    flush(b, out);
                } else {
                    b.append(c);
                }
                continue;
            }
            char low = c >= 'A' && c <= 'Z' ? (char) (c + 32) : c;
            if (!keepCase) {
                c = low;
            }
            int kind = low >= 'a' && low <= 'z' ? 1 : c >= '0' && c <= '9' ? 2 : c == '\'' ? 3 : 0;
            if (kind == 3) {
                continue;
            }
            if (kind == 0 || last != 0 && kind != last) {
                flush(b, out);
            }
            if (kind != 0) {
                b.append(c);
            }
            last = kind;
        }
        return out;
    }

    private static void flush(StringBuilder b, List<String> out) {
        if (b.length() > 0) {
            out.add(b.toString());
            b.setLength(0);
        }
    }
}
