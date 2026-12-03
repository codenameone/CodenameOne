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
package com.codename1.wordprocessing;

import com.codename1.impl.office.RawXml;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/// An OpenDocument frame (a `draw:frame` or `draw:custom-shape` in the text) kept as it was
/// read, so an unedited one is written back verbatim: its markup, the automatic styles it
/// uses (renamed so they never meet a name the writer makes) and the package parts it points
/// at, with their manifest types. A [Picture] holds one only while it is unedited; every
/// `with` copy drops it and the writer then writes the model's frame instead.
final class OdfFrames {
    /// The prefix a kept automatic style is renamed with; the writer never makes such a name.
    static final String RENAMED = "cn1o-";

    /// Prefixes kept markup may use, each with the namespace the writer binds it to.
    static final String[] PREFIXES = {
        "office", "urn:oasis:names:tc:opendocument:xmlns:office:1.0",
        "style", "urn:oasis:names:tc:opendocument:xmlns:style:1.0",
        "text", "urn:oasis:names:tc:opendocument:xmlns:text:1.0",
        "table", "urn:oasis:names:tc:opendocument:xmlns:table:1.0",
        "draw", "urn:oasis:names:tc:opendocument:xmlns:drawing:1.0",
        "fo", "urn:oasis:names:tc:opendocument:xmlns:xsl-fo-compatible:1.0",
        "xlink", "http://www.w3.org/1999/xlink",
        "dc", "http://purl.org/dc/elements/1.1/",
        "meta", "urn:oasis:names:tc:opendocument:xmlns:meta:1.0",
        "svg", "urn:oasis:names:tc:opendocument:xmlns:svg-compatible:1.0",
        "config", "urn:oasis:names:tc:opendocument:xmlns:config:1.0",
        "loext", "urn:org:documentfoundation:names:experimental:office:xmlns:loext:1.0",
        "number", "urn:oasis:names:tc:opendocument:xmlns:datastyle:1.0",
        "officeooo", "http://openoffice.org/2009/office",
        "drawooo", "http://openoffice.org/2010/draw",
        "math", "http://www.w3.org/1998/Math/MathML",
        "dr3d", "urn:oasis:names:tc:opendocument:xmlns:dr3d:1.0",
        "chart", "urn:oasis:names:tc:opendocument:xmlns:chart:1.0",
        "form", "urn:oasis:names:tc:opendocument:xmlns:form:1.0",
        "script", "urn:oasis:names:tc:opendocument:xmlns:script:1.0",
        "calcext", "urn:org:documentfoundation:names:experimental:calc:xmlns:calcext:1.0",
        "field", "urn:openoffice:names:experimental:ooo-ms-interop:xmlns:field:1.0",
        "css3t", "http://www.w3.org/TR/css3-text/",
        "xml", "http://www.w3.org/XML/1998/namespace",
    };

    /// The namespace declarations of [#PREFIXES] the writer's own list lacks.
    static final String EXTRA_NS;

    static {
        StringBuilder b = new StringBuilder();
        for (int i = 24; i < PREFIXES.length - 2; i += 2) {
            b.append(" xmlns:").append(PREFIXES[i]).append("=\"").append(PREFIXES[i + 1]).append('"');
        }
        EXTRA_NS = b.toString();
    }

    /// One frame as read.
    static final class Kept {
        final String xml;
        // renamed automatic style name -> its markup
        final Map<String, String> styles;
        // package path -> bytes, and package path (directories too) -> manifest media type
        final Map<String, byte[]> parts;
        final Map<String, String> types;

        Kept(String xml, Map<String, String> styles, Map<String, byte[]> parts,
                Map<String, String> types) {
            this.xml = xml;
            this.styles = styles;
            this.parts = parts;
            this.types = types;
        }
    }

    /// A list style kept as markup, with the label kind and format of each of its ten levels as
    /// the reader gave them to the paragraphs, so a writer can tell an edited list from one that
    /// still matches the style.
    static final class KeptList {
        final Kept kept;
        final String[] kinds;
        final String[] formats;

        KeptList(Kept kept, String[] kinds, String[] formats) {
            this.kept = kept;
            this.kinds = kinds;
            this.formats = formats;
        }

        /// Whether a paragraph of this list kind and format at `level` still matches the style.
        boolean matches(String kind, String format, int level) {
            return level >= 0 && level < kinds.length && kinds[level].equals(kind)
                    && formats[level].equals(format);
        }
    }

    private final Map<String, byte[]> pkg;
    private Map<String, String> auto;
    private Map<String, String> manifest;
    private boolean usable;

    OdfFrames(Map<String, byte[]> pkg) {
        this.pkg = pkg;
    }

    /// The kept form of `raw`, a frame of content.xml, or null when it cannot be written back
    /// as it is (a prefix the writer binds elsewhere, a class-names list).
    Kept keep(String raw) {
        if (auto == null) {
            load();
        }
        if (!usable || raw.indexOf("class-names=") >= 0) {
            return null;
        }
        Map<String, String> styles = new LinkedHashMap<String, String>();
        List<String> todo = new ArrayList<String>();
        names(raw, todo);
        Set<String> seen = new HashSet<String>();
        for (int i = 0; i < todo.size(); i++) { //NOPMD ForLoopCanBeForeach - the list grows while it is walked
            String n = todo.get(i);
            String def = auto.get(n);
            if (def == null || !seen.add(n)) {
                continue;
            }
            if (def.indexOf("class-names=") >= 0) {
                return null;
            }
            names(def, todo);
            styles.put(n, def);
        }
        StringBuilder all = new StringBuilder(raw);
        for (String d : styles.values()) {
            all.append(d);
        }
        if (!prefixesBound(all.toString())) {
            return null;
        }
        Map<String, String> renamed = new LinkedHashMap<String, String>();
        for (Map.Entry<String, String> e : styles.entrySet()) {
            renamed.put(RENAMED + e.getKey(), rename(e.getValue(), styles));
        }
        Map<String, byte[]> parts = new LinkedHashMap<String, byte[]>();
        Map<String, String> types = new LinkedHashMap<String, String>();
        hrefs(all.toString(), parts, types);
        return new Kept(rename(raw, styles), renamed, parts, types);
    }

    private void load() {
        auto = new HashMap<String, String>();
        manifest = new HashMap<String, String>();
        byte[] c = pkg.get("content.xml");
        if (c == null) {
            return;
        }
        String s = com.codename1.util.StringUtil.newString(c);
        int root = s.indexOf("<office:document-content");
        int rootEnd = root < 0 ? -1 : s.indexOf('>', root);
        if (rootEnd < 0) {
            return;
        }
        String head = s.substring(root, rootEnd);
        usable = true;
        for (int i = 0; i < PREFIXES.length; i += 2) {
            String decl = "xmlns:" + PREFIXES[i] + "=\"";
            int at = head.indexOf(decl);
            if (at >= 0) {
                int q = head.indexOf('"', at + decl.length());
                if (q < 0 || !head.substring(at + decl.length(), q).equals(PREFIXES[i + 1])) {
                    // bound elsewhere in the source: markup in it is not ours to write back
                    rebound.add(PREFIXES[i]);
                }
            }
        }
        int a = s.indexOf("<office:automatic-styles", rootEnd);
        int end = a < 0 ? -1 : s.indexOf("</office:automatic-styles>", a);
        if (end > 0) {
            int i = s.indexOf('>', a) + 1;
            while (i > 0 && i < end) {
                int lt = s.indexOf('<', i);
                if (lt < 0 || lt >= end) {
                    break;
                }
                int k = lt + 1;
                while (k < end && (isNameChar(s.charAt(k)) || s.charAt(k) == ':')) {
                    k++;
                }
                String qname = s.substring(lt + 1, k);
                int[] span = RawXml.span(s, qname, lt);
                if (span == null || span[0] != lt || span[1] > end) {
                    break;
                }
                String def = s.substring(lt, span[1]);
                String name = attr(def, "style:name");
                if (name != null) {
                    auto.put(name, def);
                }
                i = span[1];
            }
        }
        byte[] m = pkg.get("META-INF/manifest.xml");
        if (m != null) {
            String ms = com.codename1.util.StringUtil.newString(m);
            int i = 0;
            while (true) {
                int at = ms.indexOf("<manifest:file-entry", i);
                if (at < 0) {
                    break;
                }
                int gt = ms.indexOf('>', at);
                if (gt < 0) {
                    break;
                }
                String tag = ms.substring(at, gt);
                String path = attr(tag, "manifest:full-path");
                String type = attr(tag, "manifest:media-type");
                if (path != null) {
                    manifest.put(path, type == null ? "" : type);
                }
                i = gt;
            }
        }
    }

    // prefixes the source binds to another namespace than the writer does, for this reader
    private final Set<String> rebound = new HashSet<String>();

    // whether every prefix named in markup is one the writer binds, to the same namespace
    private boolean prefixesBound(String xml) {
        int n = xml.length();
        // names only occur inside a tag and outside its quoted values: a colon in the text
        // ("Figure 2.3: ...") or in a value is not a prefix
        boolean inTag = false;
        char quote = 0;
        for (int i = 0; i < n; i++) {
            char c = xml.charAt(i);
            if (quote != 0) {
                if (c == quote) {
                    quote = 0;
                }
                continue;
            }
            if (c == '<') {
                inTag = true;
                continue;
            }
            if (!inTag) {
                continue;
            }
            if (c == '>') {
                inTag = false;
                continue;
            }
            if (c == '"' || c == '\'') {
                quote = c;
                continue;
            }
            if (c != ':') {
                continue;
            }
            int start = i;
            while (start > 0 && isNameChar(xml.charAt(start - 1))) {
                start--;
            }
            char before = start > 0 ? xml.charAt(start - 1) : ' ';
            if (start == i || (before != '<' && before != '/' && before != ' ')) {
                continue;
            }
            // only names: an attribute value never follows '<', '/' or a space before a colon
            // except inside text, which kept markup escapes; a URL there is still skipped below
            int after = i + 1;
            if (after < n && xml.charAt(after) == '/') {
                continue;
            }
            String prefix = xml.substring(start, i);
            if (rebound.contains(prefix) || !known(prefix)) {
                return false;
            }
        }
        return true;
    }

    private static boolean known(String prefix) {
        for (int i = 0; i < PREFIXES.length; i += 2) {
            if (PREFIXES[i].equals(prefix)) {
                return true;
            }
        }
        return false;
    }

    // adds every value of an attribute named *style-name to `into`
    private static void names(String xml, List<String> into) {
        int i = 0;
        while (true) {
            int at = xml.indexOf("style-name=\"", i);
            if (at < 0) {
                return;
            }
            int v = at + 12;
            int q = xml.indexOf('"', v);
            if (q < 0) {
                return;
            }
            into.add(unescape(xml.substring(v, q)));
            i = q;
        }
    }

    // `xml` with every *style-name value naming one of `styles` renamed, and the style:name
    // of a definition too
    private static String rename(String xml, Map<String, String> styles) {
        StringBuilder b = new StringBuilder(xml.length() + 64);
        int i = 0;
        while (true) {
            int at = nextName(xml, i);
            if (at < 0) {
                b.append(xml.substring(i));
                return b.toString();
            }
            int v = xml.indexOf('"', at) + 1;
            int q = xml.indexOf('"', v);
            if (v <= 0 || q < 0) {
                b.append(xml.substring(i));
                return b.toString();
            }
            b.append(xml.substring(i, v));
            String value = xml.substring(v, q);
            if (styles.containsKey(unescape(value))) {
                b.append(RENAMED);
            }
            b.append(value);
            i = q;
        }
    }

    // the next "style-name=" or " style:name=" at or after `from`
    private static int nextName(String xml, int from) {
        int a = xml.indexOf("style-name=\"", from);
        int b = xml.indexOf(" style:name=\"", from);
        return a < 0 ? b : b < 0 ? a : Math.min(a, b);
    }

    private void hrefs(String xml, Map<String, byte[]> parts, Map<String, String> types) {
        int i = 0;
        while (true) {
            int at = xml.indexOf("xlink:href=\"", i);
            if (at < 0) {
                return;
            }
            int v = at + 12;
            int q = xml.indexOf('"', v);
            if (q < 0) {
                return;
            }
            String href = unescape(xml.substring(v, q));
            i = q;
            if (href.startsWith("./")) {
                href = href.substring(2);
            }
            if (href.length() == 0 || href.charAt(0) == '#' || href.charAt(0) == '/'
                    || href.indexOf(':') >= 0 || href.startsWith("../")) {
                continue;
            }
            byte[] d = pkg.get(href);
            if (d != null) {
                parts.put(href, d);
                types.put(href, type(href));
                continue;
            }
            String dir = href.endsWith("/") ? href : href + "/";
            for (Map.Entry<String, byte[]> e : pkg.entrySet()) {
                String k = e.getKey();
                if (k.startsWith(dir)) {
                    parts.put(k, e.getValue());
                    String t = manifest.get(k);
                    if (t != null) {
                        types.put(k, t);
                    }
                }
            }
            String t = manifest.get(dir);
            if (t != null) {
                types.put(dir, t);
            }
        }
    }

    private String type(String path) {
        String t = manifest.get(path);
        return t == null ? "" : t;
    }

    static String attr(String tag, String name) {
        String k = " " + name + "=\"";
        int at = tag.indexOf(k);
        if (at < 0) {
            return null;
        }
        int v = at + k.length();
        int q = tag.indexOf('"', v);
        return q < 0 ? null : unescape(tag.substring(v, q));
    }

    private static String unescape(String s) {
        if (s.indexOf('&') < 0) {
            return s;
        }
        StringBuilder b = new StringBuilder(s.length());
        int n = s.length();
        for (int i = 0; i < n; i++) {
            char c = s.charAt(i);
            if (c == '&') {
                int semi = s.indexOf(';', i);
                if (semi > i) {
                    String e = s.substring(i + 1, semi);
                    String r = "amp".equals(e) ? "&" : "lt".equals(e) ? "<" : "gt".equals(e) ? ">"
                            : "quot".equals(e) ? "\"" : "apos".equals(e) ? "'" : null;
                    if (r != null) {
                        b.append(r);
                        i = semi;
                        continue;
                    }
                }
            }
            b.append(c);
        }
        return b.toString();
    }

    private static boolean isNameChar(char c) {
        return c >= 'a' && c <= 'z' || c >= 'A' && c <= 'Z' || c >= '0' && c <= '9' || c == '-'
                || c == '_' || c == '.';
    }

    /// The writer's side: collects what kept frames need, and gives a kept part a new name
    /// when one the writer already used would collide.
    static final class Sink {
        private final Map<String, String> styles = new LinkedHashMap<String, String>();
        private final Map<String, byte[]> parts = new LinkedHashMap<String, byte[]>();
        private final Map<String, String> types = new LinkedHashMap<String, String>();
        private final Set<String> used;
        private int renamed;

        Sink(Set<String> used) {
            this.used = used;
        }

        /// Writes `k` into `b`, registering its styles and parts.
        void write(StringBuilder b, Kept k) {
            String xml = k.xml;
            for (Map.Entry<String, byte[]> e : k.parts.entrySet()) {
                String path = e.getKey();
                byte[] have = parts.get(path);
                if (have == e.getValue()) { //NOPMD CompareObjectsWithEquals - the same array is the same part
                    continue;
                }
                if (have != null || used.contains(path)) {
                    String fresh = fresh(path);
                    xml = replaceHref(xml, path, fresh);
                    parts.put(fresh, e.getValue());
                    types.put(fresh, k.types.containsKey(path) ? k.types.get(path) : "");
                    used.add(fresh);
                } else {
                    parts.put(path, e.getValue());
                    String t = k.types.get(path);
                    types.put(path, t == null ? "" : t);
                    used.add(path);
                }
            }
            for (Map.Entry<String, String> e : k.types.entrySet()) {
                if (e.getKey().endsWith("/") && !types.containsKey(e.getKey())) {
                    types.put(e.getKey(), e.getValue());
                }
            }
            for (Map.Entry<String, String> e : k.styles.entrySet()) {
                if (!styles.containsKey(e.getKey())) {
                    styles.put(e.getKey(), e.getValue());
                }
            }
            b.append(xml);
        }

        private String fresh(String path) {
            int slash = path.lastIndexOf('/');
            String c;
            do {
                renamed++;
                c = path.substring(0, slash + 1) + RENAMED + renamed + "-" + path.substring(slash + 1);
            } while (used.contains(c) || parts.containsKey(c));
            return c;
        }

        private static String replaceHref(String xml, String from, String to) {
            StringBuilder b = new StringBuilder(xml.length() + 16);
            String a = "\"" + from + "\"";
            String a2 = "\"./" + from + "\"";
            int i = 0;
            while (true) {
                int x = xml.indexOf(a, i);
                int y = xml.indexOf(a2, i);
                int at = x < 0 ? y : y < 0 ? x : Math.min(x, y);
                if (at < 0) {
                    b.append(xml.substring(i));
                    return b.toString();
                }
                b.append(xml.substring(i, at)).append('"').append(to).append('"');
                i = at + (at == x ? a.length() : a2.length());
            }
        }

        void styles(StringBuilder b) {
            for (String s : styles.values()) {
                b.append(s);
            }
        }

        Map<String, byte[]> parts() {
            return parts;
        }

        Map<String, String> types() {
            return types;
        }
    }
}
