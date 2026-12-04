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
package com.codename1.wordprocessing;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/// A BibTeX database read for `TexFormat`: entries by key, formatted in the plain numeric
/// style. `article`, `book`, `inproceedings` and `misc` get their own layout; any other type
/// is laid out as `misc`.
final class TexBib {
    /// One entry: its type in lower case, its key and its fields by lower case name.
    static final class Entry {
        final String type;
        final String key;
        final Map<String, String> fields = new HashMap<String, String>();
        final List<String> order = new ArrayList<String>();
        int start;
        int end;

        Entry(String type, String key) {
            this.type = type;
            this.key = key;
        }

        String get(String name) {
            String v = fields.get(name);
            return v == null ? "" : v;
        }
    }

    private final Map<String, Entry> entries = new HashMap<String, Entry>();
    private final List<Entry> inOrder = new ArrayList<Entry>();

    private TexBib() {
    }

    /// Parses BibTeX source; malformed entries are skipped.
    static TexBib parse(String src) {
        TexBib b = new TexBib();
        if (src == null) {
            return b;
        }
        int i = 0;
        while (true) {
            int at = src.indexOf('@', i);
            if (at < 0) {
                break;
            }
            int open = at + 1;
            while (open < src.length() && src.charAt(open) != '{' && src.charAt(open) != '(') {
                open++;
            }
            if (open >= src.length()) {
                break;
            }
            String type = Ids.asciiLower(src.substring(at + 1, open).trim());
            int close = TexFormat.matchBrace(src, open);
            if (src.charAt(open) == '(') {
                close = src.indexOf(')', open);
                close = close < 0 ? src.length() : close;
            }
            String body = src.substring(open + 1, Math.min(close, src.length()));
            i = Math.min(src.length(), close + 1);
            if ("comment".equals(type) || "string".equals(type) || "preamble".equals(type)) {
                continue;
            }
            int comma = body.indexOf(',');
            if (comma < 0) {
                continue;
            }
            Entry e = new Entry(type, body.substring(0, comma).trim());
            e.start = at;
            e.end = i;
            fields(body, comma + 1, e);
            b.entries.put(e.key, e);
            b.inOrder.add(e);
        }
        return b;
    }

    private static void fields(String body, int from, Entry e) {
        int p = from;
        while (p < body.length()) {
            int eq = body.indexOf('=', p);
            if (eq < 0) {
                return;
            }
            String name = Ids.asciiLower(body.substring(p, eq).trim());
            int v = eq + 1;
            while (v < body.length() && body.charAt(v) <= ' ') {
                v++;
            }
            if (v >= body.length()) {
                return;
            }
            String value;
            int end;
            char c = body.charAt(v);
            if (c == '{') {
                end = TexFormat.matchBrace(body, v);
                value = body.substring(v + 1, Math.min(end, body.length()));
                end++;
            } else if (c == '"') {
                end = v + 1;
                int depth = 0;
                while (end < body.length() && (body.charAt(end) != '"' || depth > 0)) {
                    depth += body.charAt(end) == '{' ? 1 : body.charAt(end) == '}' ? -1 : 0;
                    end++;
                }
                value = body.substring(v + 1, Math.min(end, body.length()));
                end++;
            } else {
                end = v;
                while (end < body.length() && body.charAt(end) != ',') {
                    end++;
                }
                value = body.substring(v, end).trim();
            }
            if (!e.fields.containsKey(name)) {
                e.order.add(name);
            }
            e.fields.put(name, collapse(value));
            int comma = body.indexOf(',', Math.min(end, body.length()));
            if (comma < 0) {
                return;
            }
            p = comma + 1;
        }
    }

    private static String collapse(String s) {
        StringBuilder b = new StringBuilder(s.length());
        boolean space = false;
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (c <= ' ') {
                space = b.length() > 0;
            } else {
                if (space) {
                    b.append(' ');
                    space = false;
                }
                b.append(c);
            }
        }
        return b.toString();
    }

    Entry get(String key) {
        return entries.get(key);
    }

    /// Every entry as a document source, in database order.
    List<Source> sources() {
        List<Source> out = new ArrayList<Source>();
        for (Entry e : inOrder) {
            out.add(source(e));
        }
        return out;
    }

    static Source source(Entry e) {
        String type = "article".equals(e.type) ? Source.ARTICLE
                : e.get("url").length() > 0 && ("misc".equals(e.type) || "online".equals(e.type))
                ? Source.WEB : Source.BOOK;
        String publisher = Source.ARTICLE.equals(type) ? e.get("journal") : e.get("publisher");
        return new Source(e.key, type, e.get("author"), e.get("title"), e.get("year"), publisher, e.get("url"));
    }

    /// `original` with each source that differs from its entry rewritten in place and each
    /// source the database lacks appended; `original` itself when nothing differs.
    static String write(String original, List<Source> sources) {
        TexBib b = parse(original);
        List<Entry> replaced = new ArrayList<Entry>();
        List<String> texts = new ArrayList<String>();
        StringBuilder appended = new StringBuilder();
        for (Source s : sources) {
            Entry e = b.entries.get(s.tag);
            if (e == null) {
                appended.append('\n').append(entry(s, null)).append('\n');
            } else if (!source(e).equals(s)) {
                replaced.add(e);
                texts.add(entry(s, e));
            }
        }
        if (replaced.isEmpty() && appended.length() == 0) {
            return original;
        }
        StringBuilder out = new StringBuilder();
        int at = 0;
        for (Entry e : b.inOrder) {
            int k = replaced.indexOf(e);
            if (k >= 0) {
                out.append(original, at, e.start).append(texts.get(k));
                at = e.end;
            }
        }
        out.append(original, at, original.length());
        if (appended.length() > 0 && out.length() > 0 && out.charAt(out.length() - 1) != '\n') {
            out.append('\n');
        }
        return out.append(appended).toString();
    }

    // A source in BibTeX form; fields of `was` the model does not hold are kept.
    private static String entry(Source s, Entry was) {
        boolean article = Source.ARTICLE.equals(s.type);
        String type = article ? "article" : Source.WEB.equals(s.type) ? "misc" : "book";
        if (was != null && source(was).type.equals(s.type)) {
            type = was.type;
        }
        Map<String, String> f = new HashMap<String, String>();
        List<String> order = new ArrayList<String>();
        if (was != null) {
            for (String n : was.order) {
                order.add(n);
                f.put(n, was.get(n));
            }
        }
        put(f, order, "author", s.author);
        put(f, order, "title", s.title);
        put(f, order, article ? "journal" : "publisher", s.publisher);
        put(f, order, "year", s.year);
        put(f, order, "url", s.url);
        StringBuilder b = new StringBuilder("@").append(type).append('{').append(s.tag);
        for (String n : order) {
            String v = f.get(n);
            if (v.length() > 0) {
                b.append(",\n  ").append(n).append(" = {").append(v).append('}');
            }
        }
        return b.append("\n}").toString();
    }

    private static void put(Map<String, String> f, List<String> order, String name, String value) {
        if (!f.containsKey(name)) {
            order.add(name);
        }
        f.put(name, value);
    }

    /// The entry in the plain style as LaTeX source, without its number: the caller reads it
    /// as inline LaTeX so accents and braces resolve.
    static String format(Entry e) {
        StringBuilder b = new StringBuilder();
        String authors = authors(e.get("author").length() > 0 ? e.get("author") : e.get("editor"));
        sentence(b, authors);
        sentence(b, e.get("title"));
        if ("article".equals(e.type)) {
            StringBuilder j = new StringBuilder("\\emph{" + e.get("journal") + "}");
            if (e.get("volume").length() > 0) {
                j.append(", ").append(e.get("volume"));
                if (e.get("number").length() > 0) {
                    j.append('(').append(e.get("number")).append(')');
                }
                if (e.get("pages").length() > 0) {
                    j.append(':').append(e.get("pages"));
                }
            }
            if (e.get("year").length() > 0) {
                j.append(", ").append(e.get("year"));
            }
            sentence(b, j.toString());
        } else if ("book".equals(e.type)) {
            sentence(b, join(e.get("publisher"), e.get("year")));
        } else if ("inproceedings".equals(e.type) || "incollection".equals(e.type)) {
            String in = e.get("booktitle").length() > 0 ? "In \\emph{" + e.get("booktitle") + "}" : "";
            if (e.get("pages").length() > 0) {
                in = join(in, "pages " + e.get("pages"));
            }
            sentence(b, join(in, e.get("year")));
        } else {
            sentence(b, join(e.get("howpublished"), e.get("year")));
        }
        sentence(b, e.get("note"));
        return b.toString().trim();
    }

    private static String join(String a, String c) {
        if (a.length() == 0) {
            return c;
        }
        return c.length() == 0 ? a : a + ", " + c;
    }

    private static void sentence(StringBuilder b, String s) {
        if (s.length() == 0) {
            return;
        }
        b.append(s);
        if (s.charAt(s.length() - 1) != '.') {
            b.append('.');
        }
        b.append(' ');
    }

    private static String authors(String all) {
        List<String> names = new ArrayList<String>();
        int from = 0;
        while (true) {
            int and = all.indexOf(" and ", from);
            if (and < 0) {
                names.add(all.substring(from).trim());
                break;
            }
            names.add(all.substring(from, and).trim());
            from = and + 5;
        }
        StringBuilder b = new StringBuilder();
        for (int i = 0; i < names.size(); i++) {
            if (i > 0) {
                b.append(names.size() == 2 ? " and " : i == names.size() - 1 ? ", and " : ", ");
            }
            b.append(names.get(i));
        }
        return b.toString();
    }
}
