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
package com.codename1.impl.office;

/// Splices raw XML that a reader kept verbatim back into what a writer produces, so markup the
/// model does not represent survives a save. Works on the text alone: elements are found by
/// their qualified name as the source spelled it, which is how the readers that keep them see
/// them, and nesting of the same name is counted so a span always closes where it opened.
public final class RawXml {
    private RawXml() {
    }

    /// The span of the first element named `qname` at or after `from`, as `{start, end}` with
    /// `end` just past its closing tag, or null when there is none.
    ///
    /// #### Parameters
    ///
    /// - `xml`: the text to search
    ///
    /// - `qname`: the element's qualified name, such as `a:clrScheme`
    ///
    /// - `from`: where to start looking
    ///
    /// #### Returns
    ///
    /// the span, or null
    public static int[] span(String xml, String qname, int from) {
        int start = open(xml, qname, from);
        if (start < 0) {
            return null;
        }
        int depth = 0;
        int i = start;
        while (i < xml.length()) {
            int lt = xml.indexOf('<', i);
            if (lt < 0) {
                return null;
            }
            if (xml.startsWith("<!", lt)) {
                // markup in a comment or a CDATA section is text
                i = skip(xml, lt);
                continue;
            }
            int gt = xml.indexOf('>', lt);
            if (gt < 0) {
                return null;
            }
            boolean close = lt + 1 < xml.length() && xml.charAt(lt + 1) == '/';
            int nameStart = close ? lt + 2 : lt + 1;
            if (named(xml, nameStart, qname)) {
                if (close) {
                    depth--;
                } else if (xml.charAt(gt - 1) != '/') {
                    depth++;
                }
                if (depth == 0) {
                    return new int[] {start, gt + 1};
                }
            }
            i = gt + 1;
        }
        return null;
    }

    /// The text of the first element named `qname`, or null.
    ///
    /// #### Parameters
    ///
    /// - `xml`: the text to search
    ///
    /// - `qname`: the element's qualified name
    ///
    /// #### Returns
    ///
    /// the element as written, or null
    public static String element(String xml, String qname) {
        int[] s = span(xml, qname, 0);
        return s == null ? null : xml.substring(s[0], s[1]);
    }

    /// `xml` with its first element named `qname` replaced by `with`; unchanged when it has
    /// none.
    ///
    /// #### Parameters
    ///
    /// - `xml`: the text to change
    ///
    /// - `qname`: the element's qualified name
    ///
    /// - `with`: what goes in its place
    ///
    /// #### Returns
    ///
    /// the changed text
    public static String replace(String xml, String qname, String with) {
        int[] s = span(xml, qname, 0);
        if (s == null) {
            return xml;
        }
        return xml.substring(0, s[0]) + with + xml.substring(s[1]);
    }

    /// The namespace prefix of `qname`, empty when it has none.
    ///
    /// #### Parameters
    ///
    /// - `qname`: a qualified name
    ///
    /// #### Returns
    ///
    /// the prefix
    public static String prefix(String qname) {
        int colon = qname.indexOf(':');
        return colon < 0 ? "" : qname.substring(0, colon);
    }

    /// `out` with the children of the source root element that it lacks put back in, each after
    /// the child that preceded it in the source, so schema order holds when both files follow
    /// one schema. A child is put back only when its local name is not in `known` (what the
    /// reader represents, so its absence may be an edit; a default style is the exception, as
    /// an edit cannot delete one), no child of `out` has the same identity, and it refers to no relationship, which would not survive the copy.
    /// Namespace declarations of the source root that `out` lacks come along.
    ///
    /// #### Parameters
    ///
    /// - `src`: the part as it was read
    ///
    /// - `out`: the part as the writer wrote it
    ///
    /// - `known`: local names never put back
    ///
    /// #### Returns
    ///
    /// the merged part, or `out` when nothing was missing
    public static String mergeChildren(String src, String out, String[] known) {
        int[] sr = root(src);
        int[] or = root(out);
        if (sr == null || or == null || or[2] < 0) {
            return out;
        }
        java.util.List<int[]> sc = children(src, sr);
        java.util.List<int[]> oc = children(out, or);
        java.util.List<String> on = new java.util.ArrayList<String>();
        for (int[] c : oc) {
            on.add(key(out, c[0]));
        }
        // insertion point in out for each source child, then the text to put there
        java.util.Map<Integer, StringBuilder> at = new java.util.TreeMap<Integer, StringBuilder>();
        int anchor = or[1];
        boolean added = false;
        for (int i = 0; i < sc.size(); i++) {
            int[] c = sc.get(i);
            String q = name(src, c[0]);
            int k = on.lastIndexOf(key(src, c[0]));
            if (k >= 0) {
                anchor = oc.get(k)[1];
                continue;
            }
            String text = src.substring(c[0], c[1]);
            String local = q.substring(q.indexOf(':') + 1);
            // a default style is never deleted by an edit, only left out by a writer
            boolean dflt = text.startsWith("<w:style ") && text.indexOf(" w:default=\"1\"") >= 0
                    && text.indexOf('>') > text.indexOf(" w:default=\"1\"");
            if ((in(local, known) && !dflt) || text.indexOf("r:id=") >= 0 || text.indexOf("r:embed=") >= 0
                    || text.indexOf("r:link=") >= 0 || text.indexOf("r:pict=") >= 0) {
                // an OpenDocument picture href is fine: it names a part, not a
                // relationship
                continue;
            }
            Integer key = Integer.valueOf(anchor);
            StringBuilder b = at.get(key);
            if (b == null) {
                b = new StringBuilder();
                at.put(key, b);
            }
            b.append(text);
            added = true;
        }
        if (!added) {
            return out;
        }
        StringBuilder r = new StringBuilder(out.length() + 256);
        int pos = 0;
        for (java.util.Map.Entry<Integer, StringBuilder> e : at.entrySet()) {
            int p = e.getKey().intValue();
            r.append(out, pos, p).append(e.getValue());
            pos = p;
        }
        r.append(out.substring(pos));
        return declare(src, sr, r.toString(), or);
    }

    /// [#mergeChildren(String, String, String[])] at the root and inside each element that
    /// a path of `descend` leads to in both parts. A path is qualified names separated by `/`,
    /// each step the first such child of the last; a step ending in `$` takes the last such
    /// child, and a step starting with `*` takes every such child of `out` together with the
    /// source child of the same identity (see [#key(String, int)]).
    ///
    /// #### Parameters
    ///
    /// - `src`: the part as it was read
    ///
    /// - `out`: the part as the writer wrote it
    ///
    /// - `known`: local names never put back
    ///
    /// - `descend`: element paths whose children are merged too
    ///
    /// #### Returns
    ///
    /// the merged part
    public static String merge(String src, String out, String[] known, String[] descend) {
        String r = out;
        for (String path : descend) {
            r = mergeAt(src, r, path, known);
        }
        r = mergeChildren(src, r, known);
        if (r.equals(out)) {
            return out;
        }
        int[] sr = root(src);
        int[] or = root(r);
        return sr == null || or == null ? r : declare(src, sr, r, or);
    }

    /// Like [#mergeChildren(String, String, String[])] at the root, for a part whose children
    /// follow a fixed schema order: each source child `out` lacks goes before the first child of
    /// `out` that `order` ranks after it, so a child the writer added that the source never had
    /// cannot end up on the wrong side of it. Children that refer to relationships are put back
    /// too; the caller carries what they refer to. A name absent from `order` is put back at the
    /// end of the children.
    ///
    /// #### Parameters
    ///
    /// - `src`: the part as it was read
    ///
    /// - `out`: the part as the writer wrote it
    ///
    /// - `known`: local names never put back
    ///
    /// - `order`: local names in schema order
    ///
    /// #### Returns
    ///
    /// the merged part, or `out` when nothing was missing
    public static String mergeOrdered(String src, String out, String[] known, String[] order) {
        int[] sr = root(src);
        int[] or = root(out);
        if (sr == null || or == null || or[2] < 0) {
            return out;
        }
        java.util.List<int[]> sc = children(src, sr);
        java.util.List<int[]> oc = children(out, or);
        java.util.List<String> on = new java.util.ArrayList<String>();
        for (int[] c : oc) {
            on.add(key(out, c[0]));
        }
        java.util.Map<Integer, StringBuilder> at = new java.util.TreeMap<Integer, StringBuilder>();
        for (int[] c : sc) {
            if (on.contains(key(src, c[0]))) {
                continue;
            }
            String q = name(src, c[0]);
            String local = q.substring(q.indexOf(':') + 1);
            if (in(local, known)) {
                continue;
            }
            int rank = rank(local, order);
            int pos = or[2];
            for (int[] o : oc) {
                String oq = name(out, o[0]);
                if (rank(oq.substring(oq.indexOf(':') + 1), order) > rank) {
                    pos = o[0];
                    break;
                }
            }
            Integer k = Integer.valueOf(pos);
            StringBuilder b = at.get(k);
            if (b == null) {
                b = new StringBuilder();
                at.put(k, b);
            }
            b.append(src, c[0], c[1]);
        }
        if (at.isEmpty()) {
            return out;
        }
        StringBuilder r = new StringBuilder(out.length() + 256);
        int pos = 0;
        for (java.util.Map.Entry<Integer, StringBuilder> e : at.entrySet()) {
            int p = e.getKey().intValue();
            r.append(out, pos, p).append(e.getValue());
            pos = p;
        }
        r.append(out.substring(pos));
        String merged = r.toString();
        int[] mr = root(merged);
        return mr == null ? merged : declare(src, sr, merged, mr);
    }

    private static int rank(String local, String[] order) {
        for (int i = 0; i < order.length; i++) {
            if (order[i].equals(local)) {
                return i;
            }
        }
        return order.length;
    }

    private static String mergeAt(String src, String out, String path, String[] known) {
        if (path.length() == 0) {
            return mergeChildren(src, out, known);
        }
        int slash = path.indexOf('/');
        String step = slash < 0 ? path : path.substring(0, slash);
        String rest = slash < 0 ? "" : path.substring(slash + 1);
        int[] sr = root(src);
        int[] or = root(out);
        if (sr == null || or == null || sr[2] < 0 || or[2] < 0) {
            return out;
        }
        java.util.List<int[]> sc = children(src, sr);
        java.util.List<int[]> oc = children(out, or);
        boolean every = step.charAt(0) == '*';
        boolean last = step.charAt(step.length() - 1) == '$';
        String q = step.substring(every ? 1 : 0, step.length() - (last ? 1 : 0));
        StringBuilder r = new StringBuilder(out.length() + 64);
        int pos = 0;
        boolean done = false;
        for (int oi = last ? oc.size() - 1 : 0; last ? oi >= 0 : oi < oc.size(); oi += last ? -1 : 1) {
            int[] o = oc.get(oi);
            if (!q.equals(name(out, o[0]))) {
                continue;
            }
            int[] s = null;
            String k = key(out, o[0]);
            for (int si = last ? sc.size() - 1 : 0; last ? si >= 0 : si < sc.size(); si += last ? -1 : 1) {
                int[] c = sc.get(si);
                if (q.equals(name(src, c[0])) && (!every || k.equals(key(src, c[0])))) {
                    s = c;
                    break;
                }
            }
            if (s == null && every && count(sc, src, q) == 1 && count(oc, out, q) == 1) {
                // a writer that renames the only one (a page layout) still writes the same
                // element; any other part of its identity must still agree
                String bare = unnamed(out, o[0]);
                for (int[] c : sc) {
                    if (q.equals(name(src, c[0])) && bare.equals(unnamed(src, c[0]))) {
                        s = c;
                    }
                }
            }
            if (s != null) {
                String now = mergeAt(src.substring(s[0], s[1]), out.substring(o[0], o[1]), rest,
                        known);
                if (last) {
                    return out.substring(0, o[0]) + now + out.substring(o[1]);
                }
                r.append(out, pos, o[0]).append(now);
                pos = o[1];
                done = true;
            }
            if (!every) {
                break;
            }
        }
        if (!done) {
            return out;
        }
        return r.append(out.substring(pos)).toString();
    }

    private static String unnamed(String xml, int lt) {
        int gt = xml.indexOf('>', lt);
        String tag = gt < 0 ? "" : xml.substring(lt, gt);
        String n = attrValue(tag, "style:name");
        String k = key(xml, lt);
        return n.length() == 0 ? k : k.replace('|' + n + '|', "||");
    }

    private static int count(java.util.List<int[]> list, String xml, String qname) {
        int n = 0;
        for (int[] c : list) {
            if (qname.equals(name(xml, c[0]))) {
                n++;
            }
        }
        return n;
    }

    /// An element's identity among its siblings: its qualified name and the attributes that
    /// name a style or a note class, so repeated children such as styles match one to one.
    private static String key(String xml, int lt) {
        int gt = xml.indexOf('>', lt);
        String tag = gt < 0 ? "" : xml.substring(lt, gt);
        return name(xml, lt) + '|' + attrValue(tag, "w:styleId") + '|' + attrValue(tag, "w:type")
                + '|' + attrValue(tag, "style:name") + '|' + attrValue(tag, "style:family") + '|'
                + attrValue(tag, "text:note-class") + '|' + attrValue(tag, "w:abstractNumId");
    }

    private static String attrValue(String tag, String attr) {
        int i = tag.indexOf(' ' + attr + '=');
        if (i < 0) {
            return "";
        }
        int q = i + attr.length() + 2;
        if (q >= tag.length()) {
            return "";
        }
        int end = tag.indexOf(tag.charAt(q), q + 1);
        return end < 0 ? "" : tag.substring(q + 1, end);
    }

    /// `out` with every namespace declaration (and an `mc:Ignorable`) of the root of `src`
    /// that its own root lacks, for markup of `src` spliced into it.
    ///
    /// #### Parameters
    ///
    /// - `src`: the part the markup came from
    ///
    /// - `out`: the part it went into
    ///
    /// #### Returns
    ///
    /// `out`, declaring what the spliced markup may use
    public static String declareFrom(String src, String out) {
        int[] sr = root(src);
        int[] or = root(out);
        return sr == null || or == null ? out : declare(src, sr, out, or);
    }

    /// Adds to the root start tag of `out` every namespace declaration (and an `mc:Ignorable`)
    /// of the source root that it lacks.
    private static String declare(String src, int[] sr, String out, int[] or) {
        String stag = src.substring(sr[0], sr[1]);
        String otag = out.substring(or[0], or[1]);
        StringBuilder extra = new StringBuilder();
        int i = name(stag, 0).length() + 1;
        while (i < stag.length()) {
            while (i < stag.length() && space(stag.charAt(i))) {
                i++;
            }
            int eq = stag.indexOf('=', i);
            if (eq < 0 || eq + 1 >= stag.length()) {
                break;
            }
            String attrName = stag.substring(i, eq).trim();
            int q = eq + 1;
            while (q < stag.length() && space(stag.charAt(q))) {
                q++;
            }
            if (q >= stag.length()) {
                break;
            }
            int end = stag.indexOf(stag.charAt(q), q + 1);
            if (end < 0) {
                break;
            }
            if ((attrName.startsWith("xmlns") || "mc:Ignorable".equals(attrName))
                    && !declares(otag, attrName)) {
                extra.append(' ').append(attrName).append('=').append(stag, q, end + 1);
            }
            i = end + 1;
        }
        if (extra.length() == 0) {
            return out;
        }
        int close = or[1] - 1;
        return out.substring(0, close) + extra + out.substring(close);
    }

    /// The root element as `{start, end of start tag, start of end tag}`; the last is -1 for
    /// an empty root.
    private static int[] root(String xml) {
        int i = 0;
        int lt = xml.indexOf('<', i);
        while (lt >= 0 && lt + 1 < xml.length()
                && (xml.charAt(lt + 1) == '?' || xml.charAt(lt + 1) == '!')) {
            i = skip(xml, lt);
            lt = xml.indexOf('<', i);
        }
        if (lt < 0 || lt + 1 >= xml.length()) {
            return null;
        }
        int gt = xml.indexOf('>', lt);
        if (gt < 0) {
            return null;
        }
        if (xml.charAt(gt - 1) == '/') {
            return new int[] {lt, gt + 1, -1};
        }
        int endTag = xml.lastIndexOf("</" + name(xml, lt));
        return endTag < 0 ? null : new int[] {lt, gt + 1, endTag};
    }

    /// The child elements of a root as `{start, end}` spans.
    private static java.util.List<int[]> children(String xml, int[] root) {
        java.util.List<int[]> r = new java.util.ArrayList<int[]>();
        if (root[2] < 0) {
            return r;
        }
        int i = root[1];
        while (i < root[2]) {
            int lt = xml.indexOf('<', i);
            if (lt < 0 || lt >= root[2]) {
                break;
            }
            char c = xml.charAt(lt + 1);
            if (c == '?' || c == '!') {
                i = skip(xml, lt);
                continue;
            }
            int[] s = span(xml, name(xml, lt), lt);
            if (s == null) {
                break;
            }
            r.add(s);
            i = s[1];
        }
        return r;
    }

    private static int skip(String xml, int lt) {
        String endMark = xml.startsWith("<!--", lt) ? "-->" : xml.startsWith("<![CDATA[", lt) ? "]]>"
                : ">";
        int e = xml.indexOf(endMark, lt);
        return e < 0 ? xml.length() : e + endMark.length();
    }

    private static String name(String xml, int lt) {
        int i = lt + 1;
        while (i < xml.length()) {
            char c = xml.charAt(i);
            if (c == '>' || c == '/' || c == ' ' || c == '\t' || c == '\n' || c == '\r') {
                break;
            }
            i++;
        }
        return xml.substring(lt + 1, i);
    }

    private static boolean space(char c) {
        return c == ' ' || c == '\t' || c == '\n' || c == '\r';
    }

    private static boolean declares(String tag, String attrName) {
        int i = tag.indexOf(attrName);
        while (i > 0) {
            int after = i + attrName.length();
            if (space(tag.charAt(i - 1)) && after < tag.length()
                    && (tag.charAt(after) == '=' || space(tag.charAt(after)))) {
                return true;
            }
            i = tag.indexOf(attrName, i + 1);
        }
        return false;
    }

    private static boolean in(String s, String[] list) {
        for (String l : list) {
            if (l.equals(s)) {
                return true;
            }
        }
        return false;
    }

    private static int open(String xml, String qname, int from) {
        int i = from;
        while (true) {
            int lt = xml.indexOf("<" + qname, i);
            if (lt < 0) {
                return -1;
            }
            int hidden = xml.indexOf("<!", i);
            if (hidden >= 0 && hidden < lt) {
                i = skip(xml, hidden);
                continue;
            }
            if (named(xml, lt + 1, qname)) {
                return lt;
            }
            i = lt + 1;
        }
    }

    private static boolean named(String xml, int at, String qname) {
        if (!xml.startsWith(qname, at)) {
            return false;
        }
        int end = at + qname.length();
        if (end >= xml.length()) {
            return false;
        }
        char c = xml.charAt(end);
        return c == '>' || c == '/' || c == ' ' || c == '\t' || c == '\n' || c == '\r';
    }
}
