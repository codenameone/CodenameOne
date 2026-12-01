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

import com.codename1.io.zip.ZipArchiveOutputStream;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.zip.CRC32;
import java.util.zip.ZipEntry;

/// Carries what a writer does not know about from the file that was opened into the file that
/// is saved over it, and names what still cannot be carried.
///
/// The office writers serialize only the model, so a part the reader never parsed -- custom XML
/// data, a VBA project, embedded fonts, a glossary, custom properties, an ODF macro library --
/// would be destroyed by saving an opened file back. [#carry(byte[], byte[])] copies such parts
/// verbatim from the source package, with their own relationships and content types, when they
/// hang only off the package root or the main part, so nothing the writer regenerates refers to
/// them. Parts that something regenerated points at (a pivot table, a sheet's table, a
/// signature) cannot be carried safely and are named by [#losses(byte[], byte[])], as are the
/// element kinds of the source that the saved file no longer contains.
public final class PackagePassthrough {
    private static final String CT = "[Content_Types].xml";
    private static final String ROOT_RELS = "_rels/.rels";
    private static final String MANIFEST = "META-INF/manifest.xml";
    private static final String RELS_HEAD = "<?xml version=\"1.0\" encoding=\"UTF-8\" standalone=\"yes\"?>\n"
            + "<Relationships xmlns=\"http://schemas.openxmlformats.org/package/2006/relationships\">";
    private static final String RELS_END = "</Relationships>";

    /// The relationship types (last path segment) whose target hangs off the root or main part
    /// alone and so survives being copied as it was.
    private static final String[] CARRY = {"customXml", "vbaProject", "people", "fontTable",
        "glossaryDocument", "webSettings", "extended-properties", "custom-properties", "thumbnail",
        "extensibility", "keyMapCustomizations", "attachedToolbars", "presProps", "viewProps",
        "tableStyles", "commentAuthors", "customData", "core-properties"};

    /// Elements that carry content a person would miss, by local name, with what to call them.
    /// Only these are named: a writer spells much of what it keeps differently (a bold run
    /// becomes a style, an extension becomes a model field), so a plain difference of element
    /// names would name a loss for every file and ask before every first save.
    private static final String[][] WATCH = {{"sdt", "content controls"},
        {"customXml", "custom XML markup"}, {"smartTag", "smart tags"},
        {"altChunk", "embedded documents"}, {"object", "embedded objects"},
        {"oleObj", "embedded objects"}, {"oleObject", "embedded objects"},
        {"control", "form controls"}, {"form", "form controls"}, {"permStart", "editing permissions"},
        {"subDoc", "subdocuments"}, {"oMath", "equations"}, {"sparklineGroup", "sparklines"},
        {"slicerList", "slicers"}, {"scenarios", "scenarios"}, {"customSheetView", "custom views"},
        {"dataConsolidate", "data consolidation"}, {"conditionalFormatting", "conditional formatting"},
        {"dataValidation", "data validation"}, {"custDataLst", "custom data"},
        {"data-pilot-table", "pivot tables"}, {"database-range", "database ranges"},
        {"event-listeners", "macro bindings"}, {"tracked-changes", "tracked changes"},
        {"annotation", "comments"}, {"table-of-content", "tables of contents"},
        {"ruby", "ruby text"}, {"protectedRange", "protected ranges"}};

    private PackagePassthrough() {
    }

    /// Returns `written` with the parts of `source` it does not know about carried into it.
    ///
    /// #### Parameters
    ///
    /// - `source`: the package as it was opened
    ///
    /// - `written`: the same document as a writer serialized it
    ///
    /// #### Returns
    ///
    /// the package to save; `written` itself when the two are not the same kind of package
    ///
    /// #### Throws
    ///
    /// - `IOException`: when either package cannot be read
    public static byte[] carry(byte[] source, byte[] written) throws IOException {
        if (!zipped(source) || !zipped(written)) {
            return written;
        }
        Map<String, byte[]> src = parts(source);
        Map<String, byte[]> out = parts(written);
        if (src.containsKey(CT) && out.containsKey(CT)) {
            return ooxml(src, out);
        }
        if (src.containsKey(MANIFEST) && out.containsKey(MANIFEST)) {
            return odf(src, out);
        }
        return written;
    }

    /// Names, for a person, what saving `written` over `source` loses.
    ///
    /// #### Parameters
    ///
    /// - `source`: the package as it was opened
    ///
    /// - `written`: what [#carry(byte[], byte[])] returned for it
    ///
    /// #### Returns
    ///
    /// short labels, empty when nothing is lost
    ///
    /// #### Throws
    ///
    /// - `IOException`: when either package cannot be read
    public static List<String> losses(byte[] source, byte[] written) throws IOException {
        List<String> lost = new ArrayList<String>();
        if (!zipped(source) || !zipped(written)) {
            return lost;
        }
        Map<String, byte[]> src = parts(source);
        Map<String, byte[]> out = parts(written);
        Set<String> labels = new LinkedHashSet<String>();
        if (src.containsKey(CT) && out.containsKey(CT)) {
            ooxmlLosses(src, out, labels);
        } else if (src.containsKey(MANIFEST) && out.containsKey(MANIFEST)) {
            odfLosses(src, out, labels);
        }
        lost.addAll(labels);
        return lost;
    }

    // ------------------------------------------------------------------ OOXML

    private static byte[] ooxml(Map<String, byte[]> src, Map<String, byte[]> out) throws IOException {
        String srcMain = mainPart(src);
        String outMain = mainPart(out);
        Map<String, String> moved = new LinkedHashMap<String, String>();
        Map<String, byte[]> carried = new LinkedHashMap<String, byte[]>();
        StringBuilder rootExtra = new StringBuilder();
        StringBuilder mainExtra = new StringBuilder();
        int[] ids = {1};
        carryFrom(src, out, "", ROOT_RELS, out.get(ROOT_RELS), carried, moved, rootExtra, ids);
        if (srcMain != null && outMain != null) {
            carryFrom(src, out, srcMain, relsOf(srcMain), out.get(relsOf(outMain)), carried, moved,
                    mainExtra, ids);
        }
        Map<String, byte[]> result = new LinkedHashMap<String, byte[]>(out);
        if (rootExtra.length() > 0) {
            result.put(ROOT_RELS, insertBefore(out.get(ROOT_RELS), RELS_END, rootExtra));
        }
        if (mainExtra.length() > 0 && outMain != null) {
            String rels = relsOf(outMain);
            byte[] cur = out.get(rels);
            if (cur == null) {
                cur = utf8(RELS_HEAD + RELS_END);
            }
            result.put(rels, insertBefore(cur, RELS_END, mainExtra));
        }
        String types = str(out.get(CT));
        StringBuilder overrides = new StringBuilder();
        Map<String, String> srcOverrides = new HashMap<String, String>();
        Map<String, String> srcDefaults = new HashMap<String, String>();
        contentTypes(src.get(CT), srcOverrides, srcDefaults);
        for (Map.Entry<String, String> e : moved.entrySet()) {
            String type = typeOf(e.getKey(), srcOverrides, srcDefaults);
            if (type != null) {
                overrides.append("<Override PartName=\"/").append(attr(e.getValue()))
                        .append("\" ContentType=\"").append(attr(type)).append("\"/>");
            }
        }
        // a macro-enabled document or a template keeps its own main content type
        if (srcMain != null && srcMain.equals(outMain)) {
            Map<String, String> outOverrides = new HashMap<String, String>();
            contentTypes(out.get(CT), outOverrides, new HashMap<String, String>());
            String want = srcOverrides.get(srcMain);
            String have = outOverrides.get(outMain);
            if (want != null && have != null && !want.equals(have)) {
                types = replaceOnce(types, "\"" + attr(have) + "\"", "\"" + attr(want) + "\"");
            }
        }
        if (overrides.length() > 0) {
            int at = types.lastIndexOf("</Types>");
            if (at >= 0) {
                types = types.substring(0, at) + overrides + types.substring(at);
            }
        }
        result.put(CT, utf8(types));
        result.putAll(carried);
        return zip(result);
    }

    private static void carryFrom(Map<String, byte[]> src, Map<String, byte[]> out, String owner,
            String srcRels, byte[] outRels, Map<String, byte[]> carried, Map<String, String> moved,
            StringBuilder extra, int[] ids) {
        byte[] rels = src.get(srcRels);
        if (rels == null) {
            return;
        }
        Set<String> outTypes = new HashSet<String>();
        for (Map<String, String> r : tags(outRels, "Relationship")) {
            outTypes.add(r.get("Type"));
        }
        for (Map<String, String> r : tags(rels, "Relationship")) {
            String type = r.get("Type");
            String target = r.get("Target");
            if (type == null || target == null || "External".equals(r.get("TargetMode"))) {
                continue;
            }
            String kind = tail(type);
            if (!in(kind, CARRY)) {
                continue;
            }
            String path = ZipParts.resolve(owner, target);
            if (!src.containsKey(path) || moved.containsKey(path)) {
                continue;
            }
            // the writer makes one of these itself; only custom XML data comes in many, and the
            // bibliography among it is the writer's own
            if (outTypes.contains(type)
                    && (!"customXml".equals(kind) || str(src.get(path)).indexOf("/bibliography") >= 0)) {
                continue;
            }
            String placed = carryPart(src, out, path, carried, moved);
            extra.append("<Relationship Id=\"rIdCn1P").append(ids[0]++).append("\" Type=\"")
                    .append(attr(type)).append("\" Target=\"/").append(attr(placed)).append("\"/>");
        }
    }

    /// Copies a part and, depth first, everything its relationships reach, renaming any that
    /// would collide with what the writer wrote.
    private static String carryPart(Map<String, byte[]> src, Map<String, byte[]> out, String path,
            Map<String, byte[]> carried, Map<String, String> moved) {
        String placed = path;
        for (int n = 1; out.containsKey(placed) || carried.containsKey(placed)
                || out.containsKey(relsOf(placed)); n++) {
            int dot = path.lastIndexOf('.');
            int slash = path.lastIndexOf('/');
            placed = dot > slash ? path.substring(0, dot) + "cn1p" + n + path.substring(dot)
                    : path + "cn1p" + n;
        }
        moved.put(path, placed);
        carried.put(placed, src.get(path));
        byte[] rels = src.get(relsOf(path));
        if (rels != null) {
            StringBuilder b = new StringBuilder(RELS_HEAD);
            for (Map<String, String> r : tags(rels, "Relationship")) {
                String target = r.get("Target");
                if (target == null) {
                    continue;
                }
                boolean external = "External".equals(r.get("TargetMode"));
                if (!external) {
                    String child = ZipParts.resolve(path, target);
                    if (src.containsKey(child)) {
                        String to = moved.get(child);
                        target = "/" + (to != null ? to : carryPart(src, out, child, carried, moved));
                    }
                }
                b.append("<Relationship Id=\"").append(attr(r.get("Id"))).append("\" Type=\"")
                        .append(attr(r.get("Type"))).append("\" Target=\"").append(attr(target))
                        .append('"');
                if (external) {
                    b.append(" TargetMode=\"External\"");
                }
                b.append("/>");
            }
            carried.put(relsOf(placed), utf8(b.append(RELS_END).toString()));
        }
        return placed;
    }

    private static void ooxmlLosses(Map<String, byte[]> src, Map<String, byte[]> out,
            Set<String> labels) {
        Map<String, String> so = new HashMap<String, String>();
        Map<String, String> sd = new HashMap<String, String>();
        contentTypes(src.get(CT), so, sd);
        Map<String, String> oo = new HashMap<String, String>();
        Map<String, String> od = new HashMap<String, String>();
        contentTypes(out.get(CT), oo, od);
        Map<String, Set<String>> srcElements = new HashMap<String, Set<String>>();
        Map<String, Set<String>> outElements = new HashMap<String, Set<String>>();
        Set<String> outTypes = new HashSet<String>();
        for (Map.Entry<String, byte[]> e : out.entrySet()) {
            String t = typeOf(e.getKey(), oo, od);
            if (t != null) {
                outTypes.add(t);
                if (xml(t)) {
                    elements(e.getValue(), outElements, t);
                }
            }
        }
        for (Map.Entry<String, byte[]> e : src.entrySet()) {
            String name = e.getKey();
            if (name.startsWith("_xmlsignatures/")) {
                labels.add("the digital signature");
                continue;
            }
            String t = typeOf(name, so, sd);
            if (t == null || t.startsWith("image/") || t.startsWith("video/")
                    || t.startsWith("audio/") || name.endsWith(".rels")) {
                continue;
            }
            if (!outTypes.contains(t)) {
                if (!out.containsKey(name)) {
                    labels.add(partLabel(t));
                }
            } else if (xml(t)) {
                elements(e.getValue(), srcElements, t);
            }
        }
        elementLosses(srcElements, outElements, labels);
    }

    private static String partLabel(String type) {
        String[][] known = {{"vbaProject", "macros"}, {"pivot", "pivot tables"},
            {"spreadsheetml.table+", "tables"}, {"slicer", "slicers"}, {"timeline", "timelines"},
            {"drawingml.chart", "charts"}, {"omments", "comments"},
            {"externalLink", "links to other workbooks"}, {"oleObject", "embedded objects"},
            {"package", "embedded objects"}, {"vmlDrawing", "legacy drawings"},
            {"queryTable", "data queries"}, {"connections", "data connections"},
            {"customXml", "custom XML data"}, {"font", "embedded fonts"},
            {"glossary", "building blocks"}, {"core-properties", "document properties"},
            {"signature", "the digital signature"},
            {"tags", "slide tags"}};
        for (String[] k : known) {
            if (type.indexOf(k[0]) >= 0) {
                return k[1];
            }
        }
        String t = type;
        int dot = t.lastIndexOf('.');
        if (dot >= 0) {
            t = t.substring(dot + 1);
        }
        int plus = t.indexOf('+');
        if (plus > 0) {
            t = t.substring(0, plus);
        }
        return t + " data";
    }

    // ------------------------------------------------------------------ ODF

    /// Whether a source entry may be carried: pictures are the writer's, a thumbnail would show
    /// the old content and the manifest is rewritten.
    private static boolean odfKeeps(String name) {
        return !name.startsWith("Thumbnails/") && !name.startsWith("Pictures/")
                && !name.startsWith("META-INF/") && !"mimetype".equals(name);
    }

    private static byte[] odf(Map<String, byte[]> src, Map<String, byte[]> out) throws IOException {
        Set<String> outDirs = new HashSet<String>();
        for (String name : out.keySet()) {
            int slash = name.indexOf('/');
            if (slash > 0) {
                outDirs.add(name.substring(0, slash));
            }
        }
        Map<String, byte[]> carried = new LinkedHashMap<String, byte[]>();
        for (Map.Entry<String, byte[]> e : src.entrySet()) {
            String name = e.getKey();
            int slash = name.indexOf('/');
            if (odfKeeps(name) && !out.containsKey(name)
                    && (slash < 0 || !outDirs.contains(name.substring(0, slash)))) {
                carried.put(name, e.getValue());
            }
        }
        if (carried.isEmpty()) {
            return zip(out);
        }
        StringBuilder entries = new StringBuilder();
        for (Map<String, String> f : tags(src.get(MANIFEST), "file-entry")) {
            String path = f.get("full-path");
            if (path != null && (carried.containsKey(path) || directoryOf(path, carried))) {
                String type = f.get("media-type");
                entries.append("<manifest:file-entry manifest:full-path=\"").append(attr(path))
                        .append("\" manifest:media-type=\"").append(attr(type == null ? "" : type))
                        .append("\"/>");
            }
        }
        Map<String, byte[]> result = new LinkedHashMap<String, byte[]>(out);
        if (entries.length() > 0) {
            result.put(MANIFEST, insertBefore(out.get(MANIFEST), "</manifest:manifest>", entries));
        }
        result.putAll(carried);
        return zip(result);
    }

    private static boolean directoryOf(String path, Map<String, byte[]> carried) {
        if (!path.endsWith("/") || path.length() < 2) {
            return false;
        }
        for (String c : carried.keySet()) {
            if (c.startsWith(path)) {
                return true;
            }
        }
        return false;
    }

    private static void odfLosses(Map<String, byte[]> src, Map<String, byte[]> out,
            Set<String> labels) {
        Set<String> objects = new HashSet<String>();
        for (String name : src.keySet()) {
            if (name.startsWith("META-INF/") && name.indexOf("signatures") >= 0) {
                labels.add("the digital signature");
            } else if (odfKeeps(name) && !out.containsKey(name)) {
                int slash = name.indexOf('/');
                objects.add(slash > 0 ? name.substring(0, slash) : name);
            }
        }
        if (!objects.isEmpty()) {
            labels.add(objects.size() == 1 ? "an embedded object" : "embedded objects");
        }
        Map<String, Set<String>> se = new HashMap<String, Set<String>>();
        Map<String, Set<String>> oe = new HashMap<String, Set<String>>();
        String[] names = {"content.xml", "styles.xml"};
        for (String p : names) {
            if (src.containsKey(p) && out.containsKey(p)) {
                elements(src.get(p), se, p);
                elements(out.get(p), oe, p);
            }
        }
        elementLosses(se, oe, labels);
    }

    // ------------------------------------------------------------------ elements

    private static void elementLosses(Map<String, Set<String>> src, Map<String, Set<String>> out,
            Set<String> labels) {
        Set<String> names = new LinkedHashSet<String>();
        for (Map.Entry<String, Set<String>> e : src.entrySet()) {
            Set<String> have = out.get(e.getKey());
            for (String q : e.getValue()) {
                if (have == null || !have.contains(q)) {
                    names.add(q);
                }
            }
        }
        for (String q : names) {
            String local = q.substring(q.indexOf('}') + 1);
            for (String[] w : WATCH) {
                if (w[0].equals(local)) {
                    labels.add(w[1]);
                }
            }
        }
    }

    /// Adds `{namespace}local` for every element of an XML part to the set kept under `key`.
    private static void elements(byte[] data, Map<String, Set<String>> into, String key) {
        Set<String> set = into.get(key);
        if (set == null) {
            set = new HashSet<String>();
            into.put(key, set);
        }
        String s = str(data);
        List<Map<String, String>> scopes = new ArrayList<Map<String, String>>();
        int i = 0;
        int n = s.length();
        while (true) {
            int lt = s.indexOf('<', i);
            if (lt < 0 || lt + 1 >= n) {
                return;
            }
            char c = s.charAt(lt + 1);
            if (c == '?' || c == '!') {
                int end;
                if (s.startsWith("<!--", lt)) {
                    end = s.indexOf("-->", lt);
                } else if (s.startsWith("<![CDATA[", lt)) {
                    end = s.indexOf("]]>", lt);
                } else {
                    end = s.indexOf('>', lt);
                }
                if (end < 0) {
                    return;
                }
                i = end + 1;
                continue;
            }
            int gt = tagEnd(s, lt);
            if (gt < 0) {
                return;
            }
            i = gt + 1;
            if (c == '/') {
                if (!scopes.isEmpty()) {
                    scopes.remove(scopes.size() - 1);
                }
                continue;
            }
            Map<String, String> attrs = new HashMap<String, String>();
            String name = parseTag(s, lt + 1, gt, attrs);
            Map<String, String> ns = new HashMap<String, String>();
            for (Map.Entry<String, String> a : attrs.entrySet()) {
                if ("xmlns".equals(a.getKey())) {
                    ns.put("", a.getValue());
                } else if (a.getKey().startsWith("xmlns:")) {
                    ns.put(a.getKey().substring(6), a.getValue());
                }
            }
            int colon = name.indexOf(':');
            String prefix = colon < 0 ? "" : name.substring(0, colon);
            String uri = ns.get(prefix);
            for (int k = scopes.size() - 1; uri == null && k >= 0; k--) {
                uri = scopes.get(k).get(prefix);
            }
            set.add("{" + (uri == null ? prefix : uri) + "}" + name.substring(colon + 1));
            if (s.charAt(gt - 1) != '/') {
                scopes.add(ns);
            }
        }
    }

    // ------------------------------------------------------------------ small XML helpers

    private static int tagEnd(String s, int from) {
        char quote = 0;
        for (int i = from + 1; i < s.length(); i++) {
            char c = s.charAt(i);
            if (quote != 0) {
                if (c == quote) {
                    quote = 0;
                }
            } else if (c == '"' || c == '\'') {
                quote = c;
            } else if (c == '>') {
                return i;
            }
        }
        return -1;
    }

    /// Reads the name and attributes of the tag between `start` (after the `<`) and `end`.
    private static String parseTag(String s, int start, int end, Map<String, String> attrs) {
        int i = start;
        while (i < end && !space(s.charAt(i)) && s.charAt(i) != '/') {
            i++;
        }
        String name = s.substring(start, i);
        while (i < end) {
            while (i < end && (space(s.charAt(i)) || s.charAt(i) == '/')) {
                i++;
            }
            int eq = s.indexOf('=', i);
            if (eq < 0 || eq >= end) {
                break;
            }
            String key = s.substring(i, eq).trim();
            int q = eq + 1;
            while (q < end && space(s.charAt(q))) {
                q++;
            }
            if (q >= end) {
                break;
            }
            char quote = s.charAt(q);
            int close = s.indexOf(quote, q + 1);
            if (close < 0 || close > end) {
                break;
            }
            attrs.put(key, unescape(s.substring(q + 1, close)));
            i = close + 1;
        }
        return name;
    }

    private static boolean space(char c) {
        return c == ' ' || c == '\t' || c == '\n' || c == '\r';
    }

    /// The attributes, prefixes stripped, of every element whose local name is `local`.
    private static List<Map<String, String>> tags(byte[] data, String local) {
        List<Map<String, String>> list = new ArrayList<Map<String, String>>();
        if (data == null) {
            return list;
        }
        String s = str(data);
        int i = 0;
        while (true) {
            int lt = s.indexOf('<', i);
            if (lt < 0) {
                return list;
            }
            int gt = tagEnd(s, lt);
            if (gt < 0) {
                return list;
            }
            i = gt + 1;
            Map<String, String> raw = new HashMap<String, String>();
            String name = parseTag(s, lt + 1, gt, raw);
            if (local.equals(name.substring(name.indexOf(':') + 1))) {
                Map<String, String> a = new HashMap<String, String>();
                for (Map.Entry<String, String> e : raw.entrySet()) {
                    String k = e.getKey();
                    a.put(k.substring(k.indexOf(':') + 1), e.getValue());
                }
                list.add(a);
            }
        }
    }

    private static void contentTypes(byte[] ct, Map<String, String> overrides,
            Map<String, String> defaults) {
        for (Map<String, String> o : tags(ct, "Override")) {
            String part = o.get("PartName");
            if (part != null && o.get("ContentType") != null) {
                overrides.put(part.startsWith("/") ? part.substring(1) : part, o.get("ContentType"));
            }
        }
        for (Map<String, String> d : tags(ct, "Default")) {
            String ext = d.get("Extension");
            if (ext != null && d.get("ContentType") != null) {
                defaults.put(asciiLower(ext), d.get("ContentType"));
            }
        }
    }

    private static String typeOf(String part, Map<String, String> overrides,
            Map<String, String> defaults) {
        String t = overrides.get(part);
        if (t != null) {
            return t;
        }
        int dot = part.lastIndexOf('.');
        return dot < 0 ? null : defaults.get(asciiLower(part.substring(dot + 1)));
    }

    private static boolean xml(String type) {
        return type.endsWith("xml");
    }

    private static String mainPart(Map<String, byte[]> parts) {
        for (Map<String, String> r : tags(parts.get(ROOT_RELS), "Relationship")) {
            String type = r.get("Type");
            if (type != null && type.endsWith("/officeDocument") && r.get("Target") != null) {
                return ZipParts.resolve("", r.get("Target"));
            }
        }
        return null;
    }

    private static String relsOf(String part) {
        int slash = part.lastIndexOf('/');
        return part.substring(0, slash + 1) + "_rels/" + part.substring(slash + 1) + ".rels";
    }

    private static String tail(String type) {
        return type.substring(type.lastIndexOf('/') + 1);
    }

    private static boolean in(String s, String[] list) {
        for (String l : list) {
            if (l.equals(s)) {
                return true;
            }
        }
        return false;
    }

    private static String asciiLower(String s) {
        StringBuilder b = new StringBuilder(s.length());
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            b.append(c >= 'A' && c <= 'Z' ? (char) (c + 32) : c);
        }
        return b.toString();
    }

    private static String unescape(String s) {
        if (s.indexOf('&') < 0) {
            return s;
        }
        String r = replaceAll(s, "&quot;", "\"");
        r = replaceAll(r, "&apos;", "'");
        r = replaceAll(r, "&lt;", "<");
        r = replaceAll(r, "&gt;", ">");
        return replaceAll(r, "&amp;", "&");
    }

    private static String attr(String s) {
        String r = replaceAll(s == null ? "" : s, "&", "&amp;");
        r = replaceAll(r, "\"", "&quot;");
        return replaceAll(r, "<", "&lt;");
    }

    private static String replaceAll(String s, String from, String to) {
        int at = s.indexOf(from);
        if (at < 0) {
            return s;
        }
        StringBuilder b = new StringBuilder();
        int i = 0;
        while (at >= 0) {
            b.append(s.substring(i, at)).append(to);
            i = at + from.length();
            at = s.indexOf(from, i);
        }
        return b.append(s.substring(i)).toString();
    }

    private static String replaceOnce(String s, String from, String to) {
        int at = s.indexOf(from);
        return at < 0 ? s : s.substring(0, at) + to + s.substring(at + from.length());
    }

    private static byte[] insertBefore(byte[] data, String close, CharSequence extra) {
        String s = str(data);
        int at = s.lastIndexOf(close);
        if (at < 0) {
            return data;
        }
        return utf8(s.substring(0, at) + extra + s.substring(at));
    }

    private static String str(byte[] data) {
        if (data == null) {
            return "";
        }
        try {
            return new String(data, "UTF-8");
        } catch (java.io.UnsupportedEncodingException e) {
            throw new IllegalStateException("UTF-8 is required"); //NOPMD PreserveStackTrace - the device library has no constructor that takes a cause
        }
    }

    private static byte[] utf8(String s) {
        try {
            return s.getBytes("UTF-8");
        } catch (java.io.UnsupportedEncodingException e) {
            throw new IllegalStateException("UTF-8 is required"); //NOPMD PreserveStackTrace - the device library has no constructor that takes a cause
        }
    }

    // ------------------------------------------------------------------ zip

    /// Whether the bytes start like a ZIP package; text formats and encrypted files do not.
    private static boolean zipped(byte[] data) {
        return data != null && data.length > 4 && data[0] == 'P' && data[1] == 'K';
    }

    private static Map<String, byte[]> parts(byte[] data) throws IOException {
        return ZipParts.read(new ByteArrayInputStream(data), "office package");
    }

    private static byte[] zip(Map<String, byte[]> parts) throws IOException {
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        ZipArchiveOutputStream zip = new ZipArchiveOutputStream(bytes);
        byte[] mime = parts.get("mimetype");
        if (mime != null) {
            // ODF wants it first and stored, so its type can be read at a fixed offset
            ZipEntry first = new ZipEntry("mimetype");
            first.setMethod(ZipArchiveOutputStream.STORED);
            first.setSize(mime.length);
            first.setCompressedSize(mime.length);
            CRC32 crc = new CRC32();
            crc.update(mime, 0, mime.length);
            first.setCrc(crc.getValue());
            zip.putNextEntry(first);
            zip.write(mime, 0, mime.length);
            zip.closeEntry();
        }
        for (Map.Entry<String, byte[]> e : parts.entrySet()) {
            if (!"mimetype".equals(e.getKey())) {
                byte[] d = e.getValue();
                zip.putNextEntry(new ZipEntry(e.getKey()));
                zip.write(d, 0, d.length);
                zip.closeEntry();
            }
        }
        zip.finish();
        return bytes.toByteArray();
    }
}
