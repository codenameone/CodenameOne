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

package com.codename1.designimport;

import com.codename1.art.ArtDocument;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/// Everything one import knows: the design, the choices made about it (scope, variants,
/// responsive levers, per-node overrides) and what the stages produced from them.
///
/// The choices are the session's state and serialize to JSON ([#optionsToMap()]); the stage
/// output is recomputed from them, so a session saved by the app and opened by an LLM over
/// MCP, or the reverse, reproduces the same result.
public final class ImportSession {
    /// The form factor a scope was designed for.
    public enum Kind {
        PHONE, TABLET, DESKTOP
    }

    /// One frame being imported and what it became.
    public static final class Variant {
        public String scopeId;
        public Kind kind;
        public DNode root;
        public double width;
        public double height;
        /// Where the scope's top left corner is in document space.
        public double originX;
        public double originY;

        Variant(String scopeId, Kind kind) {
            this.scopeId = scopeId;
            this.kind = kind;
        }
    }

    /// A choice made about one node; null fields leave the importer's own decision.
    public static final class Override {
        public DNode.Role role;
        public DNode.Layout layout;
        public DNode.Align align;
        public String uiid;
        public String fieldName;
        public Boolean excluded;
        public Boolean rasterize;
        public Integer columns;
        public Double gap;
        /// Set when a person marked the element as converted wrong: their note, possibly
        /// empty. It is raised as an issue on every run until the flag is cleared, so an LLM
        /// driving the import over MCP sees it as well.
        public String flag;

        /// Takes over what another node's override sets and this one does not, once and for
        /// all: a value cleared here later does not come back from there.
        void take(Override o) {
            takeLayout(o);
            role = role == null ? o.role : role;
            align = align == null ? o.align : align;
            uiid = uiid == null ? o.uiid : uiid;
            fieldName = fieldName == null ? o.fieldName : fieldName;
            excluded = excluded == null ? o.excluded : excluded;
            rasterize = rasterize == null ? o.rasterize : rasterize;
            flag = flag == null ? o.flag : flag;
            o.role = null;
            o.align = null;
            o.uiid = null;
            o.fieldName = null;
            o.excluded = null;
            o.rasterize = null;
            o.flag = null;
        }

        void takeLayout(Override o) {
            layout = layout == null ? o.layout : layout;
            columns = columns == null ? o.columns : columns;
            gap = gap == null ? o.gap : gap;
            o.layout = null;
            o.columns = null;
            o.gap = null;
        }
    }

    private final ArtDocument document;
    private final String sourceName;

    // Choices.
    public String packageName = "com.example.design";
    public String className;
    /// Design pixels per density independent pixel; 0 detects it from the frame width.
    public double designScale;
    public final List<Variant> variants = new ArrayList<Variant>();
    public final Map<String, Override> overrides = new LinkedHashMap<String, Override>();
    /// Responsive levers. They apply to every import and become constants in the generated
    /// form, so they stay tunable after generation.
    public boolean fillWidth = true;
    public int maxContentWidthDp = 640;

    /// The content cap actually applied: never narrower than the widest design frame, which
    /// would squeeze the very layout being imported.
    public double contentCapDp() {
        if (maxContentWidthDp <= 0) {
            return 0;
        }
        double widest = 0;
        for (int i = 0; i < variants.size(); i++) {
            widest = Math.max(widest, variants.get(i).width / getEffectiveScale());
        }
        return Math.max(maxContentWidthDp, widest);
    }
    public boolean scrollable = true;
    public boolean adaptiveGrid = true;
    public int tabletBreakpointDp = 600;
    /// At or above this width a desktop or web variant is used, when there is one.
    public int desktopBreakpointDp = 1024;
    public double snapTolerance = 3;
    public double confidenceThreshold = 0.6;
    /// Issue ids marked resolved; kept across reruns because ids are deterministic.
    public final List<String> resolvedIssues = new ArrayList<String>();

    // Results.
    final List<Issue> issues = new ArrayList<Issue>();
    private final List<String> stageLog = new ArrayList<String>();
    double effectiveScale = 1;
    GeneratedCode code;

    public ImportSession(ArtDocument document, String sourceName) {
        this.document = document;
        this.sourceName = sourceName == null ? "Design" : sourceName;
    }

    public ArtDocument getDocument() {
        return document;
    }

    public String getSourceName() {
        return sourceName;
    }

    /// The design pixels per dp in use after the last run.
    public double getEffectiveScale() {
        return effectiveScale;
    }

    public List<Issue> getIssues() {
        return issues;
    }

    public List<String> getStageLog() {
        return stageLog;
    }

    /// The output of the last emit, or null.
    public GeneratedCode getCode() {
        return code;
    }

    /// The first variant, which is the one shown when only one is imported.
    public Variant primary() {
        return variants.isEmpty() ? null : variants.get(0);
    }

    public Variant variant(Kind k) {
        for (int i = 0; i < variants.size(); i++) {
            if (variants.get(i).kind == k) {
                return variants.get(i);
            }
        }
        return null;
    }

    /// The override for a node, created on first use.
    public Override override(String nodeId) {
        Override o = overrides.get(nodeId);
        if (o == null) {
            o = new Override();
            overrides.put(nodeId, o);
        }
        return o;
    }

    /// The generated class name: the option when set, else one made from the scope's name.
    public String effectiveClassName() {
        if (className != null && className.length() > 0) {
            return className;
        }
        Variant v = primary();
        String base = v == null || v.root == null ? sourceName : v.root.name;
        String p = Text.pascal(base);
        return p.endsWith("Form") ? p : p + "Form";
    }

    /// Receives each stage's summary line as the stage finishes; null for none.
    public interface Progress {
        /// Called on the importing thread with a line such as `detect: 35 nodes in "Login"`.
        void step(String line);
    }

    /// Where stage lines go as they happen, as well as into the stage log.
    public Progress progress;

    void log(String line) {
        stageLog.add(line);
        if (progress != null) {
            progress.step(line);
        }
    }

    void clearResults() {
        issues.clear();
        stageLog.clear();
        code = null;
    }

    /// Raises an issue. The id is derived from the stage, kind and node so the same problem
    /// keeps its id across runs and a resolution survives a rerun.
    Issue issue(String stage, Issue.Severity sev, DNode node, String kind, String message, String fix) {
        String nodeId = node == null ? null : node.id;
        String id = stage + ":" + kind + (nodeId == null ? "" : ":" + nodeId);
        for (int i = 0; i < issues.size(); i++) {
            if (issues.get(i).id.equals(id)) {
                return issues.get(i);
            }
        }
        Issue is = new Issue(id, stage, sev, nodeId, kind, message, fix);
        is.resolved = resolvedIssues.contains(id);
        if (node != null && node.w > 0 && node.h > 0) {
            is.bounds = new double[]{node.x, node.y, node.w, node.h};
        }
        issues.add(is);
        return is;
    }

    /// The count of issues not yet resolved.
    public int openIssueCount() {
        int c = 0;
        for (int i = 0; i < issues.size(); i++) {
            if (!issues.get(i).resolved) {
                c++;
            }
        }
        return c;
    }

    /// The session's choices as JSON-ready values.
    public Map<String, Object> optionsToMap() {
        Map<String, Object> m = new LinkedHashMap<String, Object>();
        m.put("packageName", packageName);
        if (className != null) {
            m.put("className", className);
        }
        m.put("designScale", Double.valueOf(designScale));
        List<Object> vs = new ArrayList<Object>();
        for (int i = 0; i < variants.size(); i++) {
            Map<String, Object> vm = new LinkedHashMap<String, Object>();
            vm.put("scope", variants.get(i).scopeId);
            vm.put("kind", Text.lower(variants.get(i).kind.name()));
            vs.add(vm);
        }
        m.put("variants", vs);
        m.put("fillWidth", Boolean.valueOf(fillWidth));
        m.put("maxContentWidthDp", Integer.valueOf(maxContentWidthDp));
        m.put("scrollable", Boolean.valueOf(scrollable));
        m.put("adaptiveGrid", Boolean.valueOf(adaptiveGrid));
        m.put("tabletBreakpointDp", Integer.valueOf(tabletBreakpointDp));
        m.put("desktopBreakpointDp", Integer.valueOf(desktopBreakpointDp));
        m.put("snapTolerance", Double.valueOf(snapTolerance));
        m.put("confidenceThreshold", Double.valueOf(confidenceThreshold));
        Map<String, Object> om = new LinkedHashMap<String, Object>();
        for (Map.Entry<String, Override> e : overrides.entrySet()) {
            Override o = e.getValue();
            Map<String, Object> x = new LinkedHashMap<String, Object>();
            putEnum(x, "role", o.role);
            putEnum(x, "layout", o.layout);
            putEnum(x, "align", o.align);
            if (o.uiid != null) {
                x.put("uiid", o.uiid);
            }
            if (o.fieldName != null) {
                x.put("field", o.fieldName);
            }
            if (o.excluded != null) {
                x.put("excluded", o.excluded);
            }
            if (o.rasterize != null) {
                x.put("rasterize", o.rasterize);
            }
            if (o.columns != null) {
                x.put("columns", o.columns);
            }
            if (o.gap != null) {
                x.put("gap", o.gap);
            }
            if (o.flag != null) {
                x.put("flag", o.flag);
            }
            om.put(e.getKey(), x);
        }
        m.put("overrides", om);
        m.put("resolved", new ArrayList<Object>(resolvedIssues));
        return m;
    }

    private static void putEnum(Map<String, Object> m, String k, Enum<?> v) {
        if (v != null) {
            m.put(k, Text.lower(v.name()));
        }
    }

    private static final String[] KEYWORDS = {"abstract", "assert", "boolean", "break", "byte", "case", "catch",
        "char", "class", "const", "continue", "default", "do", "double", "else", "enum", "extends", "final",
        "finally", "float", "for", "goto", "if", "implements", "import", "instanceof", "int", "interface", "long",
        "native", "new", "package", "private", "protected", "public", "return", "short", "static", "strictfp",
        "super", "switch", "synchronized", "this", "throw", "throws", "transient", "try", "void", "volatile",
        "while", "true", "false", "null", "var", "record", "yield"};

    /// An ASCII Java identifier that is not a keyword, or with `dotted` a dot-separated list
    /// of them (a package name).
    static boolean javaName(String s, boolean dotted) {
        int start = 0;
        while (true) {
            int dot = dotted ? s.indexOf('.', start) : -1;
            String part = dot < 0 ? s.substring(start) : s.substring(start, dot);
            if (part.length() == 0) {
                return false;
            }
            for (int i = 0; i < part.length(); i++) {
                char c = part.charAt(i);
                boolean letter = c >= 'a' && c <= 'z' || c >= 'A' && c <= 'Z' || c == '_' || c == '$';
                if (!letter && !(i > 0 && c >= '0' && c <= '9')) {
                    return false;
                }
            }
            for (int i = 0; i < KEYWORDS.length; i++) {
                if (KEYWORDS[i].equals(part)) {
                    return false;
                }
            }
            if (dot < 0) {
                return true;
            }
            start = dot + 1;
        }
    }

    /// Applies choices read back from [#optionsToMap()]; keys that are absent keep their value.
    public void applyOptions(Map<String, Object> m) {
        if (m == null) {
            return;
        }
        if (m.get("packageName") instanceof String) {
            String p = ((String) m.get("packageName")).trim();
            // Both end up in file paths and in Java source, so anything that is not a Java
            // name is refused here rather than written outside the sources or left to the
            // next build to reject.
            // An empty package would emit "package ;", so it is refused like any other.
            if (!javaName(p, true)) {
                throw new IllegalArgumentException("Not a Java package name: \"" + p + "\"");
            }
        }
        if (m.get("className") instanceof String) {
            String c = ((String) m.get("className")).trim();
            if (c.length() > 0 && !javaName(c, false)) {
                throw new IllegalArgumentException("Not a Java class name: " + c);
            }
        }
        // Both checked before either is kept, so a refusal changes nothing.
        if (m.get("packageName") instanceof String) {
            packageName = ((String) m.get("packageName")).trim();
        }
        if (m.get("className") instanceof String) {
            className = ((String) m.get("className")).trim();
        }
        designScale = dbl(m.get("designScale"), designScale);
        if (m.get("variants") instanceof List) {
            variants.clear();
            List<?> vs = (List<?>) m.get("variants");
            for (int i = 0; i < vs.size(); i++) {
                if (!(vs.get(i) instanceof Map) || !(((Map<?, ?>) vs.get(i)).get("scope") instanceof String)) {
                    // A bare id here was once ignored, and the default screen was imported instead.
                    throw new IllegalArgumentException("variants[" + i + "] must be {\"scope\": <frame id or path>,"
                            + " \"kind\": <phone|tablet|...>}, not " + vs.get(i));
                }
                Map<?, ?> vm = (Map<?, ?>) vs.get(i);
                Kind k = kind(String.valueOf(vm.get("kind")));
                variants.add(new Variant((String) vm.get("scope"), k));
            }
        }
        fillWidth = bool(m.get("fillWidth"), fillWidth);
        maxContentWidthDp = (int) dbl(m.get("maxContentWidthDp"), maxContentWidthDp);
        scrollable = bool(m.get("scrollable"), scrollable);
        adaptiveGrid = bool(m.get("adaptiveGrid"), adaptiveGrid);
        tabletBreakpointDp = (int) dbl(m.get("tabletBreakpointDp"), tabletBreakpointDp);
        desktopBreakpointDp = (int) dbl(m.get("desktopBreakpointDp"), desktopBreakpointDp);
        snapTolerance = dbl(m.get("snapTolerance"), snapTolerance);
        confidenceThreshold = dbl(m.get("confidenceThreshold"), confidenceThreshold);
        if (m.get("overrides") instanceof Map) {
            Map<?, ?> om = (Map<?, ?>) m.get("overrides");
            for (Map.Entry<?, ?> e : om.entrySet()) {
                if (e.getValue() instanceof Map) {
                    applyOverride(String.valueOf(e.getKey()), (Map<?, ?>) e.getValue());
                }
            }
        }
        if (m.get("resolved") instanceof List) {
            List<?> r = (List<?>) m.get("resolved");
            for (int i = 0; i < r.size(); i++) {
                String id = String.valueOf(r.get(i));
                if (!resolvedIssues.contains(id)) {
                    resolvedIssues.add(id);
                }
            }
        }
    }

    /// Applies one override given as JSON-ready values; returns an error or null.
    public String applyOverride(String nodeId, Map<?, ?> x) {
        Override o = override(nodeId);
        try {
            if (x.get("role") != null) {
                o.role = DNode.Role.valueOf(upper(String.valueOf(x.get("role"))));
            }
            if (x.get("layout") != null) {
                o.layout = DNode.Layout.valueOf(upper(String.valueOf(x.get("layout"))));
            }
            if (x.get("align") != null) {
                o.align = DNode.Align.valueOf(upper(String.valueOf(x.get("align"))));
            }
        } catch (IllegalArgumentException ex) {
            return "Unknown value: " + ex.getMessage();
        }
        if (x.get("uiid") instanceof String) {
            o.uiid = (String) x.get("uiid");
        }
        if (x.get("field") instanceof String) {
            o.fieldName = (String) x.get("field");
        }
        if (x.get("excluded") != null) {
            o.excluded = Boolean.valueOf(bool(x.get("excluded"), false));
        }
        if (x.containsKey("flag")) {
            // false or null clears it; anything else is the note (true is a flag without one).
            Object f = x.get("flag");
            o.flag = f == null || Boolean.FALSE.equals(f) ? null : Boolean.TRUE.equals(f) ? "" : String.valueOf(f);
        }
        if (x.get("rasterize") != null) {
            o.rasterize = Boolean.valueOf(bool(x.get("rasterize"), false));
        }
        if (x.get("columns") != null) {
            o.columns = Integer.valueOf((int) dbl(x.get("columns"), 1));
        }
        if (x.get("gap") != null) {
            o.gap = Double.valueOf(dbl(x.get("gap"), 0));
        }
        return null;
    }

    /// The narrowest width, in dp, at which a variant of this kind is used.
    public int minWidthDp(Kind k) {
        return k == Kind.DESKTOP ? desktopBreakpointDp : k == Kind.TABLET ? tabletBreakpointDp : 0;
    }

    /// The variants from the narrowest screen they serve to the widest.
    public List<Variant> byWidth() {
        List<Variant> out = new ArrayList<Variant>();
        for (int i = 0; i < variants.size(); i++) {
            Variant v = variants.get(i);
            int at = 0;
            while (at < out.size() && minWidthDp(out.get(at).kind) <= minWidthDp(v.kind)) {
                at++;
            }
            out.add(at, v);
        }
        return out;
    }

    /// The variant a screen `widthDp` wide shows: the widest whose breakpoint it reaches, or
    /// the narrowest when it reaches none.
    public Variant variantFor(double widthDp) {
        List<Variant> vs = byWidth();
        if (vs.isEmpty()) {
            return null;
        }
        Variant best = vs.get(0);
        for (int i = 1; i < vs.size(); i++) {
            if (widthDp >= minWidthDp(vs.get(i).kind)) {
                best = vs.get(i);
            }
        }
        return best;
    }

    static Kind kind(String s) {
        String k = Text.lower(s);
        if ("tablet".equals(k)) {
            return Kind.TABLET;
        }
        if ("desktop".equals(k)) {
            return Kind.DESKTOP;
        }
        return Kind.PHONE;
    }

    static String upper(String s) {
        StringBuilder sb = new StringBuilder(s.length());
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (c >= 'a' && c <= 'z') {
                c = (char) (c - 32);
            } else if (c == '-' || c == ' ') {
                c = '_';
            }
            sb.append(c);
        }
        return sb.toString();
    }

    static double dbl(Object o, double def) {
        if (o instanceof Number) {
            return ((Number) o).doubleValue();
        }
        if (o instanceof String) {
            try {
                return Double.parseDouble((String) o);
            } catch (NumberFormatException e) {
                return def;
            }
        }
        return def;
    }

    static boolean bool(Object o, boolean def) {
        if (o instanceof Boolean) {
            return ((Boolean) o).booleanValue();
        }
        if (o instanceof String) {
            return "true".equals(o);
        }
        return def;
    }
}
