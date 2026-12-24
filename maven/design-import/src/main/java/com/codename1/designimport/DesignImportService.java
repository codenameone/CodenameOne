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
import com.codename1.art.ArtFormats;
import com.codename1.io.FileSystemStorage;
import com.codename1.io.Util;
import com.codename1.ui.Image;
import com.codename1.ui.util.ImageIO;
import com.codename1.util.Base64;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.HashMap;
import java.util.Map;

/// Everything the tool can do, as named operations over JSON-ready maps.
///
/// The MCP tools, the command line and the tests all go through [#call(String, Map)], so an
/// LLM driving the tool headlessly and a person clicking through it reach the same code.
/// Each operation answers a map with `success` and, on failure, `error`.
public final class DesignImportService {
    /// The operations, in the order an import usually uses them.
    public static final java.util.List<String> OPERATIONS = java.util.Collections.unmodifiableList(java.util.Arrays.asList("open", "frames", "options", "run", "tree", "issues", "set", "resolve",
        "preview", "score", "emit"));

    private ImportSession session;

    /// The session being worked on, or null before `open`.
    public ImportSession getSession() {
        return session;
    }

    /// Starts working on an already-read document.
    public void setSession(ImportSession s) {
        session = s;
    }

    /// Runs one operation; never throws.
    public Map<String, Object> call(String op, Map<String, Object> args) {
        Map<String, Object> a = args == null ? new LinkedHashMap<String, Object>() : args;
        try {
            if ("open".equals(op)) {
                return open(a);
            }
            if (session == null) {
                return error("No design is open; call open first.");
            }
            if ("frames".equals(op)) {
                return frames();
            } else if ("options".equals(op)) {
                return options(a);
            } else if ("run".equals(op)) {
                return run(a);
            } else if ("tree".equals(op)) {
                return tree(a);
            } else if ("issues".equals(op)) {
                return issues(a);
            } else if ("set".equals(op)) {
                return set(a);
            } else if ("resolve".equals(op)) {
                return resolve(a);
            } else if ("preview".equals(op)) {
                return preview(a);
            } else if ("score".equals(op)) {
                return score(a);
            } else if ("emit".equals(op)) {
                return emit(a);
            }
            return error("Unknown operation " + op);
        } catch (IOException ex) {
            return error(ex.getMessage() == null ? ex.toString() : ex.getMessage());
        } catch (IllegalArgumentException ex) {
            // A refused value: the message is meant for the user as it is.
            return error(ex.getMessage() == null ? ex.toString() : ex.getMessage());
        } catch (RuntimeException ex) {
            return error(ex.toString());
        }
    }

    private Map<String, Object> open(Map<String, Object> a) throws IOException {
        String path = str(a, "path");
        String data = str(a, "base64");
        // Every page of an HTML design as a screen, rather than the one page it opens at.
        boolean pages = ImportSession.bool(a.get("pages"), false);
        byte[] bytes = null;
        String name;
        ArtDocument doc = null;
        String figmaKey = data == null ? figmaKey(path) : null;
        if (figmaKey != null) {
            // A Figma link: the file is fetched from Figma's API with the user's token. The
            // token comes with the call or from FIGMA_TOKEN, and is never stored or logged.
            String token = str(a, "figmaToken");
            if (token == null || token.length() == 0) {
                token = System.getenv("FIGMA_TOKEN");
            }
            if (token == null || token.length() == 0) {
                return error("A Figma link needs a personal access token: Figma > Settings > Security >"
                        + " Personal access tokens, with file content read access.");
            }
            doc = fetchFigma(token, figmaKey);
            name = figmaName(path, figmaKey);
        } else if (data == null && path != null && HtmlPrototypeReader.handles(path, pages)) {
            // A prototype is a program, not a file format: it is run in Chrome, not parsed.
            // Chrome runs for up to a minute per viewport; on the EDT that waits in
            // invokeAndBlock so the wizard keeps painting its status.
            if (com.codename1.ui.CN.isEdt()) {
                Object[] out = new Object[1];
                com.codename1.ui.CN.invokeAndBlock(new HtmlRead(path, pages, out));
                if (out[0] instanceof IOException) {
                    throw (IOException) out[0];
                }
                if (out[0] instanceof RuntimeException) {
                    throw (RuntimeException) out[0];
                }
                if (out[0] instanceof Exception) {
                    throw new IOException(((Exception) out[0]).getMessage(), (Exception) out[0]);
                }
                doc = out[0] instanceof ArtDocument ? (ArtDocument) out[0] : null;
            } else {
                doc = HtmlPrototypeReader.read(path, pages);
            }
            int slash = Math.max(path.lastIndexOf('/'), path.lastIndexOf('\\'));
            name = path.substring(slash + 1);
        } else if (data != null) {
            bytes = Base64.decode(data.getBytes("UTF-8"));
            name = str(a, "name") == null ? "design" : str(a, "name");
        } else if (path != null) {
            bytes = read(path);
            int slash = Math.max(path.lastIndexOf('/'), path.lastIndexOf('\\'));
            name = path.substring(slash + 1);
        } else {
            return error("open needs path or base64.");
        }
        if (doc == null) {
            if (isFigmaCopy(bytes)) {
                throw new IOException("This is a local copy of a Figma file, which only Figma opens. Use the design's link"
                        + " instead: choose Share, then Copy link in Figma, and set FIGMA_TOKEN to an access token.");
            }
            doc = ArtFormats.read(bytes);
        }
        ImportSession opened = new ImportSession(doc, name);
        if (a.get("options") instanceof Map) {
            // Before the session is kept, so a refused option leaves the last one open.
            opened.applyOptions(cast(a.get("options")));
        }
        session = opened;
        Map<String, Object> r = ok();
        if (figmaNote != null) {
            r.put("note", figmaNote);
            figmaNote = null;
        }
        r.put("source", name);
        r.put("size", list(Double.valueOf(doc.getWidth()), Double.valueOf(doc.getHeight())));
        r.put("frames", frameList());
        return r;
    }

    /// Set by `fetchFigma` when the design came from the local copy, for `open` to report.
    private String figmaNote;

    /// Whether a file is what Figma's "Save local copy" writes: its own binary format, by itself or in
    /// a ZIP. What its API answers is JSON.
    static boolean isFigmaCopy(byte[] data) {
        // A ZIP has the names of what is in it as they are.
        return at(data, 0, "fig-") || at(data, 0, "PK") && indexOf(data, "canvas.fig") > 0
                && indexOf(data, "document.json") < 0;
    }

    private static int indexOf(byte[] data, String ascii) {
        for (int i = 0; i <= data.length - ascii.length(); i++) {
            if (at(data, i, ascii)) {
                return i;
            }
        }
        return -1;
    }

    private static boolean at(byte[] data, int from, String ascii) {
        if (data.length - from < ascii.length()) {
            return false;
        }
        for (int i = 0; i < ascii.length(); i++) {
            if (data[from + i] != ascii.charAt(i)) {
                return false;
            }
        }
        return true;
    }

    /// Reads a Figma file, keeping a copy of what Figma sent. Figma's quota on whole-file
    /// reads is small (on the Starter plan a few reads can lock a token out for days), so when
    /// Figma refuses, the copy from the last successful read is opened instead and the reply
    /// says so. The copy holds the design only, never the token.
    private ArtDocument fetchFigma(String token, String key) throws IOException {
        String dir = figmaCacheDir(key);
        Map<String, byte[]> images = new HashMap<String, byte[]>();
        byte[] json;
        try {
            json = new com.codename1.art.FigmaClient(token).fetchJson(key, images);
        } catch (IOException e) {
            // Only a refusal to serve (the rate limit) or no connection opens the copy. A
            // token Figma rejects (403) or a file it no longer has (404) must not quietly
            // import an old design; FigmaClient names those statuses in its message.
            String m = String.valueOf(e.getMessage());
            if (m.contains("(403)") || m.contains("(404)")) {
                throw e;
            }
            if (dir == null || !exists(join(dir, "file.json"))) {
                throw new IOException(e.getMessage() + (dir == null ? "" : "; no copy of this file is kept at " + dir), e);
            }
            json = read(join(dir, "file.json"));
            images.clear();
            String[] names = FileSystemStorage.getInstance().listFiles(fsPath(join(dir, "images")));
            for (int i = 0; names != null && i < names.length; i++) {
                String n = names[i].endsWith("/") ? null : names[i];
                if (n != null) {
                    images.put(n, read(join(join(dir, "images"), n)));
                }
            }
            figmaNote = e.getMessage() + ". Opened the copy kept from the last time this file was read.";
            return com.codename1.art.FigmaReader.read(json, images);
        }
        if (dir != null) {
            try {
                write(join(dir, "file.json"), json);
                for (Map.Entry<String, byte[]> en : images.entrySet()) {
                    if (safeName(en.getKey())) {
                        write(join(join(dir, "images"), en.getKey()), en.getValue());
                    }
                }
            } catch (IOException e) {
                // The copy is a convenience; the design was read either way.
                com.codename1.io.Log.e(e);
            }
        }
        return com.codename1.art.FigmaReader.read(json, images);
    }

    /// Where the copy of a Figma file is kept, under the app's home directory, or null when
    /// there is none.
    private static String figmaCacheDir(String key) {
        String home = FileSystemStorage.getInstance().getAppHomePath();
        if (home == null || !safeName(key)) {
            return null;
        }
        // A port may answer a virtual root ("file://home/"), kept as it is, or a file URL of a
        // real path ("file:/Users/me/.cn1/"), which the helpers here take as a plain path.
        if (home.startsWith("file:/") && !home.startsWith("file://")) {
            home = home.substring("file:".length());
        }
        return join(join(home, "design-import/figma"), key);
    }

    private static boolean safeName(String s) {
        if (s == null || s.length() == 0) {
            return false;
        }
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (!(c >= 'a' && c <= 'z' || c >= 'A' && c <= 'Z' || c >= '0' && c <= '9' || c == '-' || c == '_')) {
                return false;
            }
        }
        return true;
    }

    /// The file key of a Figma link (`figma.com/design/KEY/Name`, also `file/` and `proto/`),
    /// or null when `path` is not one.
    static String figmaKey(String path) {
        if (path == null) {
            return null;
        }
        String p = path.trim();
        int at = p.indexOf("figma.com/");
        if (at < 0 || !(p.startsWith("https://") || p.startsWith("http://") || at == 0
                || p.startsWith("www.figma.com/"))) {
            return null;
        }
        String rest = p.substring(at + "figma.com/".length());
        String[] kinds = {"design/", "file/", "proto/"};
        for (int i = 0; i < kinds.length; i++) {
            if (rest.startsWith(kinds[i])) {
                String k = rest.substring(kinds[i].length());
                int end = 0;
                // ASCII only, the same test FigmaClient and the cache apply to a key.
                while (end < k.length() && (k.charAt(end) >= 'a' && k.charAt(end) <= 'z'
                        || k.charAt(end) >= 'A' && k.charAt(end) <= 'Z' || k.charAt(end) >= '0' && k.charAt(end) <= '9'
                        || k.charAt(end) == '-' || k.charAt(end) == '_')) {
                    end++;
                }
                return end == 0 ? null : k.substring(0, end);
            }
        }
        return null;
    }

    /// The file's name as its link spells it, `Mobile-Kit` in `.../design/KEY/Mobile-Kit?...`.
    static String figmaName(String path, String key) {
        int at = path.indexOf(key) + key.length();
        if (at < path.length() && path.charAt(at) == '/') {
            String n = path.substring(at + 1);
            int q = n.indexOf('?');
            if (q >= 0) {
                n = n.substring(0, q);
            }
            int slash = n.indexOf('/');
            if (slash >= 0) {
                n = n.substring(0, slash);
            }
            if (n.length() > 0) {
                return n.replace('-', ' ');
            }
        }
        return "Figma " + key;
    }

    private Map<String, Object> frames() {
        Map<String, Object> r = ok();
        r.put("frames", frameList());
        return r;
    }

    private List<Object> frameList() {
        List<Object> l = new ArrayList<Object>();
        List<ScopeStage.Frame> fs = ScopeStage.candidates(session.getDocument());
        for (int i = 0; i < fs.size(); i++) {
            l.add(fs.get(i).toMap());
        }
        return l;
    }

    private Map<String, Object> options(Map<String, Object> a) {
        if (a.get("set") instanceof Map) {
            session.applyOptions(cast(a.get("set")));
        }
        Map<String, Object> r = ok();
        r.put("options", session.optionsToMap());
        return r;
    }

    private Map<String, Object> run(Map<String, Object> a) {
        String last = str(a, "stage");
        Pipeline.run(session, last);
        return summary();
    }

    private Map<String, Object> summary() {
        Map<String, Object> r = ok();
        r.put("log", new ArrayList<Object>(session.getStageLog()));
        r.put("issues", Integer.valueOf(session.getIssues().size()));
        r.put("openIssues", Integer.valueOf(session.openIssueCount()));
        r.put("variants", Integer.valueOf(session.variants.size()));
        if (session.getCode() != null) {
            r.put("className", session.getCode().className);
        }
        return r;
    }

    private Map<String, Object> tree(Map<String, Object> a) {
        ImportSession.Variant v = variant(a);
        if (v == null || v.root == null) {
            return error("Nothing imported yet; call run first.");
        }
        DNode n = v.root;
        if (str(a, "node") != null) {
            n = v.root.find(str(a, "node"));
            if (n == null) {
                return error("No node " + str(a, "node"));
            }
        }
        int depth = (int) ImportSession.dbl(a.get("depth"), 64);
        Map<String, Object> r = ok();
        r.put("tree", node(n, depth));
        return r;
    }

    private ImportSession.Variant variant(Map<String, Object> a) {
        if (session.variants.isEmpty()) {
            return null;
        }
        String k = str(a, "variant");
        if (k != null) {
            ImportSession.Variant v = session.variant(ImportSession.kind(k));
            if (v != null) {
                return v;
            }
        }
        return session.primary();
    }

    static Map<String, Object> node(DNode n, int depth) {
        Map<String, Object> m = new LinkedHashMap<String, Object>();
        m.put("id", n.id);
        m.put("name", n.name);
        m.put("role", Text.lower(n.role.name()));
        m.put("confidence", Double.valueOf(Math.round(n.confidence * 100) / 100.0));
        if (n.reason != null) {
            m.put("reason", n.reason);
        }
        m.put("layout", Text.lower(n.layout.name()));
        m.put("bounds", list(Double.valueOf(Math.round(n.x)), Double.valueOf(Math.round(n.y)),
                Double.valueOf(Math.round(n.w)), Double.valueOf(Math.round(n.h))));
        if (n.text != null) {
            m.put("text", n.text);
        }
        if (n.uiid != null) {
            m.put("uiid", n.uiid);
        }
        if (n.rasterize) {
            m.put("rasterize", Boolean.TRUE);
        }
        if (!n.children.isEmpty()) {
            if (depth <= 0) {
                m.put("childCount", Integer.valueOf(n.children.size()));
            } else {
                List<Object> c = new ArrayList<Object>();
                for (int i = 0; i < n.children.size(); i++) {
                    c.add(node(n.children.get(i), depth - 1));
                }
                m.put("children", c);
            }
        }
        return m;
    }

    private Map<String, Object> issues(Map<String, Object> a) {
        boolean open = ImportSession.bool(a.get("openOnly"), false);
        String stage = str(a, "stage");
        List<Object> l = new ArrayList<Object>();
        List<Issue> is = session.getIssues();
        for (int i = 0; i < is.size(); i++) {
            Issue x = is.get(i);
            if ((open && x.resolved) || (stage != null && !stage.equals(x.stage))) {
                continue;
            }
            l.add(x.toMap());
        }
        Map<String, Object> r = ok();
        r.put("issues", l);
        return r;
    }

    private Map<String, Object> set(Map<String, Object> a) {
        String node = str(a, "node");
        if (node == null) {
            return error("set needs node.");
        }
        String err = session.applyOverride(node, a);
        if (err != null) {
            return error(err);
        }
        Pipeline.run(session);
        return summary();
    }

    private Map<String, Object> resolve(Map<String, Object> a) {
        String id = str(a, "issue");
        if (id == null) {
            return error("resolve needs issue.");
        }
        if (!session.resolvedIssues.contains(id)) {
            session.resolvedIssues.add(id);
        }
        List<Issue> is = session.getIssues();
        for (int i = 0; i < is.size(); i++) {
            if (id.equals(is.get(i).id)) {
                is.get(i).resolved = true;
            }
        }
        Map<String, Object> r = ok();
        r.put("openIssues", Integer.valueOf(session.openIssueCount()));
        return r;
    }

    private Preview build(Map<String, Object> a) {
        if (session.getCode() == null) {
            Pipeline.run(session);
        }
        ImportSession.Variant v = variant(a);
        double width = ImportSession.dbl(a.get("widthDp"), v.width / session.getEffectiveScale());
        return Preview.build(session, width);
    }

    private Map<String, Object> preview(Map<String, Object> a) throws IOException {
        Preview p = build(a);
        ImportSession.Variant v = variant(a);
        int[] size = Fidelity.size(session, v);
        double widthDp = ImportSession.dbl(a.get("widthDp"), v.width / session.getEffectiveScale());
        int w = (int) ImportSession.dbl(a.get("widthPx"),
                Math.round(size[0] * widthDp / (v.width / session.getEffectiveScale())));
        int h = (int) ImportSession.dbl(a.get("heightPx"), size[1]);
        p.hideScrollBars();
        Image built = p.snapshot(w, h);
        Map<String, Object> r = ok();
        r.put("size", list(Integer.valueOf(w), Integer.valueOf(h)));
        if (p.cssError != null) {
            r.put("cssError", p.cssError);
        }
        String path = str(a, "path");
        byte[] png = png(built);
        if (path != null) {
            write(path, png);
            r.put("path", path);
            if (str(a, "designPath") != null) {
                write(str(a, "designPath"), png(Preview.designImage(session, v, size[0], size[1])));
                r.put("designPath", str(a, "designPath"));
            }
        } else {
            r.put("png", Base64.encodeNoNewline(png));
        }
        return r;
    }

    private Map<String, Object> score(Map<String, Object> a) {
        Preview p = build(a);
        Map<String, Object> r = ok();
        r.put("fidelity", Fidelity.measure(session, p).toMap());
        if (p.cssError != null) {
            r.put("cssError", p.cssError);
        }
        return r;
    }

    private Map<String, Object> emit(Map<String, Object> a) throws IOException {
        if (session.getCode() == null) {
            Pipeline.run(session);
        }
        GeneratedCode code = session.getCode();
        String dir = str(a, "dir");
        Map<String, Object> r = ok();
        List<Object> written = new ArrayList<Object>();
        Map<String, Object> inline = new LinkedHashMap<String, Object>();
        for (Map.Entry<String, String> e : code.textFiles().entrySet()) {
            if (dir == null) {
                inline.put(e.getKey(), e.getValue());
            } else {
                String p = join(dir, e.getKey());
                if (e.getKey().endsWith("/" + code.className + ".java") && exists(p)) {
                    // The user's own subclass is written once and then belongs to them.
                    continue;
                }
                write(p, e.getValue().getBytes("UTF-8"));
                written.add(e.getKey());
            }
        }
        if (dir != null) {
            String css = null;
            for (String k : code.textFiles().keySet()) {
                if (k.startsWith("src/main/css/") && k.endsWith(".css")) {
                    css = k.substring("src/main/css/".length());
                }
            }
            if (css != null && importInTheme(join(dir, "src/main/css/theme.css"), css)) {
                written.add("src/main/css/theme.css");
            }
        }
        for (Map.Entry<String, Image> e : code.images.entrySet()) {
            if (dir != null) {
                String p = join(dir, "src/main/resources/" + e.getKey());
                write(p, png(e.getValue()));
                written.add("src/main/resources/" + e.getKey());
            }
        }
        if (dir == null) {
            r.put("files", inline);
        } else {
            r.put("written", written);
        }
        r.put("className", code.className);
        return r;
    }

    /// Only `theme.css` is compiled by a project build; the form's own stylesheet reaches the
    /// theme through an `@import`, which the build-time compiler inlines. Answers whether the
    /// theme file was changed.
    static boolean importInTheme(String themePath, String cssFile) throws IOException {
        String line = "@import \"" + cssFile + "\";";
        String theme = exists(themePath) ? new String(read(themePath), "UTF-8") : "";
        if (theme.indexOf(line) >= 0) {
            return false;
        }
        // An @import must precede every rule, so it goes first; only a leading @charset,
        // which must stay the very first thing in the file, comes before it.
        String out;
        if (theme.startsWith("@charset")) {
            int nl = theme.indexOf('\n');
            out = nl < 0 ? theme + "\n" + line + "\n" : theme.substring(0, nl + 1) + line + "\n" + theme.substring(nl + 1);
        } else {
            out = line + "\n" + theme;
        }
        write(themePath, out.getBytes("UTF-8"));
        return true;
    }

    // ---- small helpers ----

    private static byte[] png(Image img) throws IOException {
        java.io.ByteArrayOutputStream out = new java.io.ByteArrayOutputStream();
        ImageIO.getImageIO().save(img, out, ImageIO.FORMAT_PNG, 1);
        return out.toByteArray();
    }

    static String fsPath(String p) {
        if (p.startsWith("file:")) {
            return p;
        }
        return p.startsWith("/") ? "file://" + p : p;
    }

    private static byte[] read(String path) throws IOException {
        InputStream in = FileSystemStorage.getInstance().openInputStream(fsPath(path));
        try {
            return Util.readInputStream(in);
        } finally {
            Util.cleanup(in);
        }
    }

    private static boolean exists(String path) {
        return FileSystemStorage.getInstance().exists(fsPath(path));
    }

    private static void write(String path, byte[] data) throws IOException {
        FileSystemStorage fs = FileSystemStorage.getInstance();
        String p = fsPath(path);
        int slash = p.lastIndexOf('/');
        if (slash > "file://".length()) {
            mkdirs(p.substring(0, slash));
        }
        OutputStream out = fs.openOutputStream(p);
        try {
            out.write(data);
        } finally {
            Util.cleanup(out);
        }
    }

    private static void mkdirs(String dir) {
        FileSystemStorage fs = FileSystemStorage.getInstance();
        if (fs.exists(dir)) {
            return;
        }
        int slash = dir.lastIndexOf('/');
        if (slash > "file://".length()) {
            mkdirs(dir.substring(0, slash));
        }
        fs.mkdir(dir);
    }

    private static String join(String dir, String rel) {
        return dir.endsWith("/") ? dir + rel : dir + "/" + rel;
    }

    @SuppressWarnings("unchecked")
    private static Map<String, Object> cast(Object o) {
        return (Map<String, Object>) o; // NOPMD - checked with instanceof Map by every caller
    }

    private static String str(Map<String, Object> a, String k) {
        Object v = a.get(k);
        return v instanceof String && ((String) v).length() > 0 ? (String) v : null;
    }

    private static List<Object> list(Object... v) {
        List<Object> l = new ArrayList<Object>();
        for (int i = 0; i < v.length; i++) {
            l.add(v[i]);
        }
        return l;
    }

    private static Map<String, Object> ok() {
        Map<String, Object> m = new LinkedHashMap<String, Object>();
        m.put("success", Boolean.TRUE);
        return m;
    }

    static Map<String, Object> error(String message) {
        Map<String, Object> m = new LinkedHashMap<String, Object>();
        m.put("success", Boolean.FALSE);
        m.put("error", message);
        return m;
    }

    /// Runs Chrome off the EDT; the document, or what it threw, lands in `out[0]`.
    private static final class HtmlRead implements Runnable {
        private final String path;
        private final boolean pages;
        private final Object[] out;

        HtmlRead(String path, boolean pages, Object[] out) {
            this.path = path;
            this.pages = pages;
            this.out = out;
        }

        @Override
        public void run() {
            try {
                out[0] = HtmlPrototypeReader.read(path, pages);
            } catch (Exception ex) {
                out[0] = ex;
            }
        }
    }
}
