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
import com.codename1.art.ArtImages;
import com.codename1.art.ArtNode;
import com.codename1.art.ArtPaint;
import com.codename1.art.GradientPaint;
import com.codename1.art.GroupNode;
import com.codename1.art.Matrix;
import com.codename1.art.Raster;
import com.codename1.art.RasterNode;
import com.codename1.art.ShapeNode;
import com.codename1.art.SolidPaint;
import com.codename1.art.StrokeStyle;
import com.codename1.art.TextNode;
import com.codename1.art.TextRun;
import com.codename1.io.JSONParser;
import com.codename1.util.Base64;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.io.StringReader;
import java.net.URLDecoder;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.TimeUnit;

/// Reads a React or HTML prototype (one `.html` that loads React and Babel from a CDN, or an
/// `index.html` with `.jsx` files beside it) by running it in headless Chrome and turning the
/// rendered DOM into an [ArtDocument]. Executing the page is what makes this work for any
/// packaging: whatever the prototype does to build its DOM, Chrome has done it.
///
/// The page is rendered twice, at a phone and a desktop viewport, and each becomes one
/// artboard as tall as the page, so the two are offered as variants of one screen.
public final class HtmlPrototypeReader {
    /// The viewports rendered, as name, width, height.
    static final Object[][] VIEWPORTS = {{"Phone", Integer.valueOf(390), Integer.valueOf(844)},
        {"Desktop", Integer.valueOf(1440), Integer.valueOf(900)}};

    private static final long TIMEOUT_SECONDS = 60;
    private static final long MAX_COPY_BYTES = 200L * 1024 * 1024;
    private static final double ARTBOARD_GAP = 200;

    private HtmlPrototypeReader() {
    }

    /// True for a path this reader opens: an `.html`/`.htm`, a directory with an `index.html`,
    /// or a script file with an `index.html` beside it.
    public static boolean handles(String path) {
        return path != null && entry(new File(stripFileUrl(path))) != null;
    }

    static String stripFileUrl(String p) {
        if (p.startsWith("file://")) {
            return p.substring(7);
        }
        if (p.startsWith("file:")) {
            return p.substring(5);
        }
        return p;
    }

    /// The html file to load for a path, or null when the path is not a prototype.
    static File entry(File f) {
        if (f.isDirectory()) {
            File i = new File(f, "index.html");
            return i.isFile() ? i : null;
        }
        String n = Text.lower(f.getName());
        if (n.endsWith(".html") || n.endsWith(".htm")) {
            return f;
        }
        if (n.endsWith(".jsx") || n.endsWith(".tsx") || n.endsWith(".js") || n.endsWith(".ts")) {
            File dir = f.getAbsoluteFile().getParentFile();
            File i = dir == null ? null : new File(dir, "index.html");
            return i != null && i.isFile() ? i : null;
        }
        return null;
    }

    /// Renders the prototype at `path` and converts it.
    public static ArtDocument read(String path) throws IOException {
        File html = entry(new File(stripFileUrl(path)));
        if (html == null) {
            throw new IOException(path + " is not an HTML prototype (an .html file, or a folder with index.html).");
        }
        String chrome = findChrome();
        if (chrome == null) {
            throw new IOException("Importing an HTML or React prototype needs Google Chrome, Chromium or Microsoft Edge. "
                    + "Install one, or point the system property designimport.chrome or the CHROME_PATH environment "
                    + "variable at its executable.");
        }
        File work = Files.createTempDirectory("cn1-html-import").toFile();
        try {
            File srcDir = html.getAbsoluteFile().getParentFile();
            long[] budget = {MAX_COPY_BYTES};
            copyTree(srcDir, work, budget, 0);
            File page = new File(work, html.getName());
            String source = new String(Files.readAllBytes(page.toPath()), "UTF-8");
            Files.write(page.toPath(), inject(source, script()).getBytes("UTF-8"));
            List<Map<String, Object>> dumps = new ArrayList<Map<String, Object>>();
            for (int i = 0; i < VIEWPORTS.length; i++) {
                int w = ((Integer) VIEWPORTS[i][1]).intValue();
                int h = ((Integer) VIEWPORTS[i][2]).intValue();
                Map<String, Object> d = parseDump(render(chrome, frame(page, w, h), w, h, new File(work, ".cn1-profile-" + i)));
                checkRendered(d);
                dumps.add(d);
            }
            ArtDocument doc = build(dumps, work);
            doc.setTitle(html.getName());
            return doc;
        } finally {
            delete(work);
        }
    }

    /// Fails loudly on a page that rendered nothing: an empty screen is never what was meant.
    static void checkRendered(Map<String, Object> d) throws IOException {
        Map<String, Object> root = obj(d.get("root"));
        boolean empty = root == null || (list(root.get("ch")).isEmpty() && root.get("runs") == null);
        if (!empty && num(d.get("textLength"), 0) > 0) {
            return;
        }
        if (!empty && hasVisual(root)) {
            return;
        }
        List<Object> failed = list(d.get("failed"));
        List<Object> scripts = list(d.get("scripts"));
        if (!failed.isEmpty()) {
            throw new IOException("The prototype loads scripts from " + failed.get(0) + ", which could not be reached. "
                    + "Importing it needs a network connection.");
        }
        List<Object> errors = list(d.get("errors"));
        String first = scripts.isEmpty() ? null : String.valueOf(scripts.get(0));
        if (!errors.isEmpty()) {
            throw new IOException("The prototype rendered nothing; a script failed: " + errors.get(0)
                    + (first == null ? "" : " (it loads scripts from " + first + ")"));
        }
        throw new IOException("The prototype rendered nothing"
                + (first == null ? "." : "; it loads scripts from " + first + ", which may not have been reachable."));
    }

    private static boolean hasVisual(Map<String, Object> e) {
        String t = str(e, "t");
        if ("img".equals(t) || "svg".equals(t) || "canvas".equals(t) || "input".equals(t)) {
            return true;
        }
        List<Object> ch = list(e.get("ch"));
        for (int i = 0; i < ch.size(); i++) {
            Map<String, Object> c = obj(ch.get(i));
            if (c != null && hasVisual(c)) {
                return true;
            }
        }
        return false;
    }

    static String script() throws IOException {
        InputStream in = HtmlPrototypeReader.class.getResourceAsStream("html-dump.js");
        if (in == null) {
            throw new IOException("html-dump.js is missing from the design import jar.");
        }
        try {
            return new String(readAll(in), "UTF-8");
        } finally {
            in.close();
        }
    }

    /// Puts the script first in the document so it sees every script error, including a CDN
    /// script that fails to load.
    static String inject(String html, String js) {
        String tag = "<script>" + js + "</script>";
        String low = Text.lower(html);
        int head = low.indexOf("<head");
        if (head >= 0) {
            int end = low.indexOf('>', head);
            if (end > 0) {
                return html.substring(0, end + 1) + tag + html.substring(end + 1);
            }
        }
        int h = low.indexOf("<html");
        if (h >= 0) {
            int end = low.indexOf('>', h);
            if (end > 0) {
                return html.substring(0, end + 1) + "<head>" + tag + "</head>" + html.substring(end + 1);
            }
        }
        return tag + html;
    }

    /// Headless Chrome will not make a window narrower than about 500 pixels, so a phone
    /// width is rendered in an iframe of exactly that size; its media queries then see 390.
    static File frame(File page, int w, int h) throws IOException {
        File f = new File(page.getParentFile(), ".cn1-frame-" + w + ".html");
        String html = "<!doctype html><html><head><style>html,body{margin:0}iframe{border:0;display:block}</style>"
                + "<script>window.addEventListener('message',function(e){if(!e.data||!e.data.cn1dump){return;}"
                + "var s=document.createElement('script');s.type='application/json';s.id='cn1-dump';"
                + "s.textContent=e.data.cn1dump;document.body.appendChild(s);});</script></head><body>"
                + "<iframe width=\"" + w + "\" height=\"" + h + "\" src=\"" + page.getName().replace("\"", "%22") + "\"></iframe>"
                + "</body></html>";
        Files.write(f.toPath(), html.getBytes("UTF-8"));
        return f;
    }

    static String findChrome() {
        String p = System.getProperty("designimport.chrome");
        if (p != null && new File(p).canExecute()) {
            return p;
        }
        p = System.getenv("CHROME_PATH");
        if (p != null && new File(p).canExecute()) {
            return p;
        }
        String[] fixed = {"/Applications/Google Chrome.app/Contents/MacOS/Google Chrome",
            "/Applications/Chromium.app/Contents/MacOS/Chromium",
            "/Applications/Microsoft Edge.app/Contents/MacOS/Microsoft Edge",
            "C:\\Program Files\\Google\\Chrome\\Application\\chrome.exe",
            "C:\\Program Files (x86)\\Google\\Chrome\\Application\\chrome.exe",
            "C:\\Program Files (x86)\\Microsoft\\Edge\\Application\\msedge.exe"};
        for (int i = 0; i < fixed.length; i++) {
            if (new File(fixed[i]).canExecute()) {
                return fixed[i];
            }
        }
        String path = System.getenv("PATH");
        if (path != null) {
            String[] names = {"google-chrome", "google-chrome-stable", "chromium", "chromium-browser", "microsoft-edge"};
            String[] dirs = path.split(File.pathSeparator);
            for (int n = 0; n < names.length; n++) {
                for (int d = 0; d < dirs.length; d++) {
                    File f = new File(dirs[d], names[n]);
                    if (f.canExecute()) {
                        return f.getPath();
                    }
                }
            }
        }
        return null;
    }

    private static String render(String chrome, File page, int w, int h, File profile) throws IOException {
        List<String> cmd = new ArrayList<String>();
        cmd.add(chrome);
        cmd.add("--headless=new");
        cmd.add("--disable-gpu");
        cmd.add("--hide-scrollbars");
        cmd.add("--no-first-run");
        cmd.add("--no-default-browser-check");
        // file:// pages may load their own .jsx with fetch (Babel standalone does).
        cmd.add("--allow-file-access-from-files");
        cmd.add("--user-data-dir=" + profile.getAbsolutePath());
        cmd.add("--window-size=" + Math.max(w, 600) + "," + (h + 40));
        cmd.add("--virtual-time-budget=15000");
        cmd.add("--dump-dom");
        cmd.add(page.toURI().toString());
        ProcessBuilder pb = new ProcessBuilder(cmd);
        pb.redirectErrorStream(false);
        pb.redirectError(ProcessBuilder.Redirect.to(new File(page.getParentFile(), ".cn1-chrome-" + w + ".log")));
        final Process proc = pb.start();
        final ByteArrayOutputStream out = new ByteArrayOutputStream();
        final InputStream in = proc.getInputStream();
        Thread reader = new Thread(new Runnable() {
            @Override
            public void run() {
                byte[] buf = new byte[65536];
                try {
                    int n;
                    while ((n = in.read(buf)) > 0) {
                        synchronized (out) {
                            out.write(buf, 0, n);
                        }
                    }
                } catch (IOException ex) {
                    // The process was killed; what was read is all there is.
                }
            }
        }, "cn1-chrome-reader");
        reader.setDaemon(true);
        reader.start();
        boolean done;
        try {
            done = proc.waitFor(TIMEOUT_SECONDS, TimeUnit.SECONDS);
            if (done) {
                reader.join(5000);
            }
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
            done = false;
        }
        if (!done) {
            proc.destroyForcibly();
            throw new IOException("Chrome did not finish rendering the prototype within " + TIMEOUT_SECONDS + " seconds.");
        }
        synchronized (out) {
            return new String(out.toByteArray(), "UTF-8");
        }
    }

    /// Pulls the JSON the injected script wrote out of Chrome's DOM dump.
    static Map<String, Object> parseDump(String dom) throws IOException {
        int at = dom.indexOf("id=\"cn1-dump\"");
        int start = at < 0 ? -1 : dom.indexOf('>', at);
        int end = start < 0 ? -1 : dom.indexOf("</script>", start);
        if (end < 0) {
            throw new IOException("The prototype did not finish loading in Chrome (it never fired its load event "
                    + "within the time budget).");
        }
        return parseJson(dom.substring(start + 1, end));
    }

    static Map<String, Object> parseJson(String json) throws IOException {
        JSONParser p = new JSONParser();
        return p.parseJSON(new StringReader(json));
    }

    /// Converts rendered dumps (one per viewport, in [#VIEWPORTS] order) into a document.
    /// `base` resolves relative and `file:` image sources; it may be null.
    static ArtDocument build(List<Map<String, Object>> dumps, File base) {
        GroupNode page = new GroupNode();
        page.setName("Prototype");
        page.setAttribute("sourceType", "page");
        double x = 0;
        double maxH = 0;
        for (int i = 0; i < dumps.size(); i++) {
            Map<String, Object> d = dumps.get(i);
            String name = i < VIEWPORTS.length ? (String) VIEWPORTS[i][0] : "Viewport " + (i + 1);
            double w = num(d.get("w"), 390);
            double h = num(d.get("h"), 844);
            GroupNode board = new GroupNode();
            board.setName(name);
            board.setAttribute("sourceType", "FRAME");
            board.setFrame(0, 0, w, h, true);
            board.setTransform(Matrix.translate(x, 0));
            int bg = color(d.get("bg"));
            ShapeNode back = ShapeNode.rect(0, 0, w, h, 0);
            back.fill(new SolidPaint((bg >>> 24) == 0 ? 0xffffffff : bg));
            back.setName("Background");
            board.add(back);
            Map<String, Object> root = obj(d.get("root"));
            if (root != null) {
                List<Object> ch = list(root.get("ch"));
                for (int c = 0; c < ch.size(); c++) {
                    ArtNode n = node(obj(ch.get(c)), base, root);
                    if (n != null) {
                        board.add(n);
                    }
                }
                if (root.get("runs") != null) {
                    ArtNode t = text(root);
                    if (t != null) {
                        board.add(t);
                    }
                }
            }
            page.add(board);
            x += w + ARTBOARD_GAP;
            maxH = Math.max(maxH, h);
        }
        ArtDocument doc = new ArtDocument(Math.max(1, x - ARTBOARD_GAP), Math.max(1, maxH));
        doc.getRoot().add(page);
        return doc;
    }

    private static ArtNode node(Map<String, Object> e, File base, Map<String, Object> parent) {
        if (e == null || Boolean.TRUE.equals(bool(e.get("hidden")))) {
            return null;
        }
        Map<String, Object> s = obj(e.get("s"));
        if (s == null) {
            return null;
        }
        String tag = str(e, "t");
        double x = num(e.get("x"), 0);
        double y = num(e.get("y"), 0);
        double w = num(e.get("w"), 0);
        double h = num(e.get("h"), 0);
        GroupNode g = new GroupNode();
        if (e.get("id") instanceof String) {
            g.setId("html-" + e.get("id"));
        }
        g.setAttribute("html.tag", tag);
        String pos = str(s, "pos");
        if ("fixed".equals(pos) || "sticky".equals(pos)) {
            g.setAttribute("fixed", "true");
            g.setAttribute("css.position", pos);
        }
        if ("absolute".equals(pos) || "fixed".equals(pos)) {
            g.setAttribute("layoutPositioning", "ABSOLUTE");
        }
        if (num(s.get("fg"), 0) > 0) {
            g.setAttribute("layoutGrow", "1");
        }
        float op = (float) num(s.get("op"), 1);
        if (op < 1) {
            g.setOpacity(op);
        }
        layout(g, s);
        String oy = str(s, "oy");
        if ("auto".equals(oy) || "scroll".equals(oy)) {
            g.setAttribute("scrollY", "true");
        }
        String ox = str(s, "ox");
        if ("auto".equals(ox) || "scroll".equals(ox)) {
            g.setAttribute("scrollX", "true");
        }
        if (w > 0 && h > 0) {
            ShapeNode box = box(s, x, y, w, h);
            if (box != null) {
                g.add(box);
            }
        }
        String label = label(e);
        if ("img".equals(tag) || "canvas".equals(tag)) {
            ArtNode img = image(str(e, "src"), base, x, y, w, h);
            if (img != null) {
                g.add(img);
            }
            g.setName((w <= 48 && h <= 48 ? "Icon " : "Image ") + label);
            return g.getChildren().isEmpty() ? null : g;
        }
        if ("svg".equals(tag)) {
            ArtNode v = svg(str(e, "svg"), x, y, w, h);
            if (v != null) {
                g.add(v);
            }
            g.setName((w <= 48 && h <= 48 ? "Icon " : "Image ") + label);
            return g.getChildren().isEmpty() ? null : g;
        }
        if (e.get("itype") instanceof String) {
            return field(e, g, s, x, y, w, h);
        }
        if (e.get("runs") != null) {
            ArtNode t = text(e);
            if (t != null) {
                g.add(t);
            }
        }
        List<Object> ch = list(e.get("ch"));
        for (int i = 0; i < ch.size(); i++) {
            ArtNode c = node(obj(ch.get(i)), base, e);
            if (c != null) {
                g.add(c);
            }
        }
        if (g.getChildren().isEmpty()) {
            return null;
        }
        g.setName(name(e, tag, label, ch, parent));
        if (g.getChildren().size() > 1 || g.getChildren().get(0) instanceof GroupNode
                || g.getAttribute("layoutMode") != null || g.getAttribute("fixed") != null) {
            g.setFrame(x, y, w, h, false);
        }
        return g;
    }

    /// Flex and grid are the author's own layout, so they are recorded the way Figma's auto
    /// layout is and the layout stage uses them instead of guessing from positions.
    private static void layout(GroupNode g, Map<String, Object> s) {
        String display = str(s, "display");
        if (display == null) {
            return;
        }
        g.setAttribute("css.display", display);
        boolean flex = display.indexOf("flex") >= 0;
        boolean grid = display.indexOf("grid") >= 0;
        if (!flex && !grid) {
            return;
        }
        String fd = str(s, "fd");
        boolean row;
        if (flex) {
            row = fd == null || fd.startsWith("row");
            if ("wrap".equals(str(s, "fw")) || "wrap-reverse".equals(str(s, "fw"))) {
                g.setAttribute("layoutWrap", "WRAP");
            }
        } else {
            int cols = gridColumns(str(s, "gtc"));
            g.setAttribute("gridColumns", String.valueOf(cols));
            row = cols > 1;
            if (row) {
                g.setAttribute("layoutWrap", "WRAP");
            }
        }
        g.setAttribute("layoutMode", row ? "HORIZONTAL" : "VERTICAL");
        g.setAttribute("itemSpacing", Text.num(num(s.get(row ? "cg" : "rg"), 0)));
        g.setAttribute("paddingTop", Text.num(num(s.get("pt"), 0)));
        g.setAttribute("paddingRight", Text.num(num(s.get("pr"), 0)));
        g.setAttribute("paddingBottom", Text.num(num(s.get("pb"), 0)));
        g.setAttribute("paddingLeft", Text.num(num(s.get("pl"), 0)));
        String ai = str(s, "ai");
        if ("center".equals(ai)) {
            g.setAttribute("counterAxisAlignItems", "CENTER");
        }
        String jc = str(s, "jc");
        if (jc != null) {
            g.setAttribute("css.justifyContent", jc);
        }
    }

    static int gridColumns(String gtc) {
        if (gtc == null || "none".equals(gtc) || gtc.trim().length() == 0) {
            return 1;
        }
        // Computed style resolves repeat() to one length per track.
        int n = 0;
        int depth = 0;
        boolean inToken = false;
        for (int i = 0; i < gtc.length(); i++) {
            char c = gtc.charAt(i);
            if (c == '(' || c == '[') {
                depth++;
            } else if (c == ')' || c == ']') {
                depth--;
            }
            boolean space = c == ' ' && depth == 0;
            if (!space && !inToken && depth <= 1 && c != ']') {
                if (c != '[') {
                    n++;
                }
                inToken = c != '[';
            } else if (space) {
                inToken = false;
            }
        }
        return Math.max(1, n);
    }

    private static ShapeNode box(Map<String, Object> s, double x, double y, double w, double h) {
        int bg = color(s.get("bg"));
        ArtPaint fill = null;
        Map<String, Object> grad = obj(s.get("grad"));
        if (grad != null) {
            fill = gradient(grad, x, y, w, h);
        }
        if (fill == null && (bg >>> 24) != 0) {
            fill = new SolidPaint(bg);
        }
        double bw = Math.max(Math.max(num(s.get("bt"), 0), num(s.get("bb"), 0)), Math.max(num(s.get("bl"), 0), num(s.get("br"), 0)));
        int bc = color(s.get("bc"));
        if ((bc >>> 24) == 0) {
            bc = color(s.get("bbc"));
        }
        boolean stroke = bw > 0 && (bc >>> 24) != 0;
        boolean shadow = s.get("shadow") instanceof String;
        if (fill == null && !stroke && !shadow) {
            return null;
        }
        List<Object> rad = list(s.get("rad"));
        double r = 0;
        for (int i = 0; i < rad.size(); i++) {
            r = Math.max(r, num(rad.get(i), 0));
        }
        r = Math.min(r, Math.min(w, h) / 2);
        ShapeNode sh = ShapeNode.rect(x, y, w, h, r);
        sh.setName("Background");
        if (fill != null) {
            sh.fill(fill);
        }
        if (stroke) {
            StrokeStyle st = new StrokeStyle(new SolidPaint(bc), (float) bw);
            st.setAlignment(StrokeStyle.ALIGN_INSIDE);
            sh.stroke(st);
        }
        if (r > 0) {
            sh.setAttribute("cornerRadius", Text.num(r));
        }
        if (shadow) {
            sh.setAttribute("css.boxShadow", (String) s.get("shadow"));
        }
        if (stroke && fill == null && num(s.get("bt"), 0) == 0 && num(s.get("bl"), 0) == 0) {
            // Only a bottom border: the classic divider under a row.
            sh.setAttribute("css.borderBottomOnly", "true");
        }
        return sh;
    }

    private static ArtPaint gradient(Map<String, Object> g, double x, double y, double w, double h) {
        List<Object> stops = list(g.get("stops"));
        if (stops.size() < 2) {
            return null;
        }
        int[] colors = new int[stops.size()];
        float[] pos = new float[stops.size()];
        for (int i = 0; i < colors.length; i++) {
            colors[i] = color(stops.get(i));
            pos[i] = (float) i / (colors.length - 1);
        }
        // CSS angles: 0deg points up, 90deg right.
        double a = Math.toRadians(num(g.get("angle"), 180));
        double dx = Math.sin(a);
        double dy = -Math.cos(a);
        double half = (Math.abs(w * dx) + Math.abs(h * dy)) / 2;
        double cx = x + w / 2;
        double cy = y + h / 2;
        return GradientPaint.linear(cx - dx * half, cy - dy * half, cx + dx * half, cy + dy * half, pos, colors);
    }

    private static ArtNode field(Map<String, Object> e, GroupNode g, Map<String, Object> s, double x, double y, double w, double h) {
        String type = str(e, "itype");
        String ph = str(e, "ph");
        String val = str(e, "val");
        if ("checkbox".equals(type) || "radio".equals(type)) {
            if (g.getChildren().isEmpty()) {
                ShapeNode b = "radio".equals(type) ? ShapeNode.ellipse(x + w / 2, y + h / 2, w / 2, h / 2)
                        : ShapeNode.rect(x, y, w, h, Math.min(w, h) / 5);
                b.stroke(new StrokeStyle(new SolidPaint(0xff767676), 1));
                g.add(b);
            }
            g.setName(("radio".equals(type) ? "Radio " : "Checkbox ") + label(e));
            g.setAttribute("checked", String.valueOf(Boolean.TRUE.equals(bool(e.get("checked")))));
            return g;
        }
        if ("range".equals(type)) {
            g.setName("Slider " + label(e));
            if (g.getChildren().isEmpty()) {
                g.add(ShapeNode.rect(x, y + h / 2 - 2, w, 4, 2).fill(new SolidPaint(0xffcccccc)));
            }
            return g;
        }
        boolean button = "button".equals(type) || "submit".equals(type) || "reset".equals(type);
        String shown = val != null && val.length() > 0 ? val : ph;
        if (g.getChildren().isEmpty()) {
            g.add(ShapeNode.rect(x, y, w, h, 0).stroke(new StrokeStyle(new SolidPaint(0xff767676), 1)));
        }
        if (shown != null && shown.length() > 0) {
            Map<String, Object> f = obj(e.get("f"));
            float size = (float) num(f == null ? null : f.get("fs"), 14);
            int c = color(f == null ? null : f.get("c"));
            if (!button && (val == null || val.length() == 0)) {
                // A placeholder is drawn at a lighter shade.
                c = (c & 0x00ffffff) | 0x80000000;
            }
            TextNode t = new TextNode(shown, size, (c >>> 24) == 0 ? 0xff000000 : c);
            TextRun run = t.getRuns().get(0);
            run.setFontFamily(family(f == null ? null : str(f, "ff")));
            double padL = num(s.get("pl"), 0);
            t.setPosition(x + padL, baseline(y + (h - size * 1.2) / 2, size * 1.2, size));
            if (button) {
                t.setAlign(TextNode.ALIGN_CENTER);
                t.setPosition(x, t.getY());
                t.setBoxWidth(w);
            }
            g.add(t);
            if (!button && (val == null || val.length() == 0)) {
                g.setAttribute("placeholder", ph);
            }
        }
        String what = button ? "Button " : "textarea".equals(type) ? "Input multiline " : "select".equals(type) ? "Input dropdown "
                : "search".equals(type) ? "Search input " : "password".equals(type) ? "Input password " : "Input ";
        g.setName(what + (shown == null ? label(e) : shown));
        g.setAttribute("inputType", type);
        g.setFrame(x, y, w, h, false);
        return g;
    }

    private static ArtNode text(Map<String, Object> e) {
        List<Object> rs = list(e.get("runs"));
        Map<String, Object> tb = obj(e.get("tb"));
        if (rs.isEmpty() || tb == null) {
            return null;
        }
        TextNode t = new TextNode();
        float first = 0;
        StringBuilder all = new StringBuilder();
        for (int i = 0; i < rs.size(); i++) {
            Map<String, Object> r = obj(rs.get(i));
            if (r == null) {
                continue;
            }
            String s = str(r, "text");
            if (s == null) {
                continue;
            }
            if (all.length() == 0) {
                s = ltrim(s);
            }
            if (i == rs.size() - 1) {
                s = rtrim(s);
            }
            if (s.length() == 0) {
                continue;
            }
            all.append(s);
            float size = (float) num(r.get("fs"), 16);
            int c = color(r.get("c"));
            TextRun run = new TextRun(s, family(str(r, "ff")), size, new SolidPaint((c >>> 24) == 0 ? 0xff000000 : c));
            run.setBold(num(r.get("fw"), 400) >= 600);
            run.setItalic(Boolean.TRUE.equals(bool(r.get("fi"))));
            run.setUnderline(Boolean.TRUE.equals(bool(r.get("u"))));
            float ls = (float) num(r.get("ls"), 0);
            if (ls != 0) {
                run.setLetterSpacing(ls);
            }
            if (first == 0) {
                first = size;
            }
            t.getRuns().add(run);
        }
        if (t.getRuns().isEmpty()) {
            return null;
        }
        Map<String, Object> s = obj(e.get("s"));
        double tx = num(tb.get("x"), 0);
        double ty = num(tb.get("y"), 0);
        double tw = num(tb.get("w"), 0);
        double th = num(tb.get("h"), 0);
        int lines = (int) num(tb.get("lines"), 1);
        String ta = s == null ? null : str(s, "ta");
        double lineH = lines > 0 ? th / lines : th;
        if (s != null) {
            double lh = parsePx(str(s, "lh"));
            if (lh > 0 && first > 0) {
                t.setLineHeight((float) (lh / first));
                lineH = lh;
            }
        }
        int align = TextNode.ALIGN_LEFT;
        if ("center".equals(ta)) {
            align = TextNode.ALIGN_CENTER;
        } else if ("right".equals(ta) || "end".equals(ta)) {
            align = TextNode.ALIGN_RIGHT;
        }
        double boxX = tx;
        double boxW = 0;
        if (lines > 1 || align != TextNode.ALIGN_LEFT) {
            // Wrapped or aligned text keeps the width of the element it sits in.
            boxX = num(e.get("x"), tx) + (s == null ? 0 : num(s.get("pl"), 0));
            boxW = Math.max(tw, num(e.get("w"), tw) - (s == null ? 0 : num(s.get("pl"), 0) + num(s.get("pr"), 0)));
        }
        t.setAlign(align);
        t.setBoxWidth(boxW);
        t.setPosition(boxX, baseline(ty, lineH, first));
        t.setName(clip(all.toString(), 40));
        return t;
    }

    /// The first baseline of a line box: half the leading, then the ascent (about 0.8 em).
    private static double baseline(double top, double lineH, double size) {
        return top + Math.max(0, (lineH - size) / 2) + size * 0.8;
    }

    private static ArtNode image(String src, File base, double x, double y, double w, double h) {
        if (src == null || w <= 0 || h <= 0) {
            return null;
        }
        byte[] data = imageBytes(src, base);
        if (data.length == 0) {
            return null;
        }
        Raster r = ArtImages.decode(data);
        if (r != null && r.getWidth() > 0 && r.getHeight() > 0) {
            RasterNode n = new RasterNode(r);
            n.setTransform(Matrix.translate(x, y).multiply(Matrix.scale(w / r.getWidth(), h / r.getHeight())));
            n.setName("Image");
            return n;
        }
        // An .svg used as an image.
        String head = new String(data, 0, Math.min(data.length, 512), java.nio.charset.StandardCharsets.ISO_8859_1);
        if (head.indexOf("<svg") >= 0) {
            return svgBytes(data, x, y, w, h);
        }
        return null;
    }

    static byte[] imageBytes(String src, File base) {
        try {
            if (src.startsWith("data:")) {
                int comma = src.indexOf(',');
                if (comma < 0) {
                    return new byte[0];
                }
                String meta = src.substring(5, comma);
                String body = src.substring(comma + 1);
                if (meta.endsWith(";base64")) {
                    return Base64.decode(body.getBytes("US-ASCII"));
                }
                return URLDecoder.decode(body, "UTF-8").getBytes("UTF-8");
            }
            File f;
            if (src.startsWith("file:")) {
                f = new File(new java.net.URI(src));
            } else if (src.startsWith("http:") || src.startsWith("https:")) {
                // Remote images are not fetched; the box imports without them.
                return new byte[0];
            } else if (base != null) {
                f = new File(base, src);
            } else {
                return new byte[0];
            }
            return f.isFile() ? Files.readAllBytes(f.toPath()) : new byte[0];
        } catch (IOException ex) {
            return new byte[0];
        } catch (java.net.URISyntaxException ex) {
            return new byte[0];
        } catch (IllegalArgumentException ex) {
            return new byte[0];
        }
    }

    private static ArtNode svg(String markup, double x, double y, double w, double h) {
        if (markup == null || w <= 0 || h <= 0) {
            return null;
        }
        String m = markup;
        if (m.indexOf("xmlns=") < 0) {
            m = m.replaceFirst("<svg", "<svg xmlns=\"http://www.w3.org/2000/svg\"");
        }
        try {
            return svgBytes(m.getBytes("UTF-8"), x, y, w, h);
        } catch (IOException ex) {
            return null;
        }
    }

    private static ArtNode svgBytes(byte[] data, double x, double y, double w, double h) {
        try {
            ArtDocument d = ArtFormats.read(data);
            GroupNode root = d.getRoot();
            double dw = d.getWidth() > 0 ? d.getWidth() : w;
            double dh = d.getHeight() > 0 ? d.getHeight() : h;
            root.setTransform(Matrix.translate(x, y).multiply(Matrix.scale(w / dw, h / dh)).multiply(root.getTransform()));
            root.setName("Vector");
            return root;
        } catch (IOException ex) {
            return null;
        } catch (RuntimeException ex) {
            // A malformed inline icon must not sink the whole import.
            return null;
        }
    }

    /// A name the classifier understands, from the element's semantics.
    private static String name(Map<String, Object> e, String tag, String label, List<Object> children, Map<String, Object> parent) {
        String role = str(e, "role");
        Map<String, Object> s = obj(e.get("s"));
        boolean fixed = s != null && ("fixed".equals(str(s, "pos")) || "sticky".equals(str(s, "pos")));
        if ("button".equals(tag) || "button".equals(role)) {
            return "Button " + label;
        }
        if ("a".equals(tag)) {
            return (s != null && box(s, 0, 0, 10, 10) != null ? "Button " : "Link ") + label;
        }
        if ("switch".equals(role)) {
            return "Switch " + label;
        }
        if ("checkbox".equals(role)) {
            return "Checkbox " + label;
        }
        if ("tablist".equals(role)) {
            return "Tabs " + label;
        }
        if (tag.length() == 2 && tag.charAt(0) == 'h' && tag.charAt(1) >= '1' && tag.charAt(1) <= '6') {
            return "Heading " + label;
        }
        if ("nav".equals(tag) || "navigation".equals(role)) {
            double y = num(e.get("y"), 0);
            double ph = parent == null ? 0 : num(parent.get("h"), 0);
            boolean bottom = fixed && s != null && (ph <= 0 || y > ph / 2 || "0px".equals(str(s, "bottom")));
            if ((bottom || fixed && y > 200) && children.size() >= 3) {
                return "Tab bar " + label;
            }
            return "Nav bar " + label;
        }
        if ("header".equals(tag) || "banner".equals(role)) {
            return "Header " + label;
        }
        if ("footer".equals(tag)) {
            return "Footer " + label;
        }
        if ("ul".equals(tag) || "ol".equals(tag) || "list".equals(role)) {
            return "List " + label;
        }
        if ("hr".equals(tag)) {
            return "Divider";
        }
        if ("img".equals(role)) {
            return "Image " + label;
        }
        return label.length() > 0 ? label : tag;
    }

    /// What the element says it is: aria-label, then its text, then its id.
    private static String label(Map<String, Object> e) {
        String a = str(e, "aria");
        if (a != null && a.trim().length() > 0) {
            return clip(a.trim(), 40);
        }
        String alt = str(e, "alt");
        if (alt != null && alt.trim().length() > 0) {
            return clip(alt.trim(), 40);
        }
        StringBuilder sb = new StringBuilder();
        collectText(e, sb);
        String t = sb.toString().trim();
        if (t.length() > 0) {
            return clip(t, 40);
        }
        String id = str(e, "id");
        return id == null ? "" : id;
    }

    private static void collectText(Map<String, Object> e, StringBuilder sb) {
        if (sb.length() > 60 || e == null) {
            return;
        }
        List<Object> rs = list(e.get("runs"));
        for (int i = 0; i < rs.size(); i++) {
            Map<String, Object> r = obj(rs.get(i));
            String s = r == null ? null : str(r, "text");
            if (s != null) {
                sb.append(s);
            }
        }
        List<Object> ch = list(e.get("ch"));
        for (int i = 0; i < ch.size(); i++) {
            if (sb.length() > 0 && sb.charAt(sb.length() - 1) != ' ') {
                sb.append(' ');
            }
            collectText(obj(ch.get(i)), sb);
        }
    }

    /// The first family of a CSS font stack, unquoted.
    static String family(String ff) {
        if (ff == null) {
            return "Roboto";
        }
        int comma = ff.indexOf(',');
        String f = (comma < 0 ? ff : ff.substring(0, comma)).trim();
        if (f.length() > 1 && (f.charAt(0) == '"' || f.charAt(0) == '\'')) {
            f = f.substring(1, f.length() - 1);
        }
        return f.length() == 0 ? "Roboto" : f;
    }

    private static double parsePx(String v) {
        if (v == null || !v.endsWith("px")) {
            return 0;
        }
        try {
            return Double.parseDouble(v.substring(0, v.length() - 2));
        } catch (NumberFormatException ex) {
            return 0;
        }
    }

    private static String clip(String s, int n) {
        String t = s.replace('\n', ' ');
        return t.length() <= n ? t : t.substring(0, n);
    }

    private static String ltrim(String s) {
        int i = 0;
        while (i < s.length() && s.charAt(i) == ' ') {
            i++;
        }
        return s.substring(i);
    }

    private static String rtrim(String s) {
        int i = s.length();
        while (i > 0 && s.charAt(i - 1) == ' ') {
            i--;
        }
        return s.substring(0, i);
    }

    static int color(Object o) {
        if (o instanceof Number) {
            return (int) ((Number) o).longValue();
        }
        return 0;
    }

    @SuppressWarnings("unchecked")
    static Map<String, Object> obj(Object o) {
        return o instanceof Map ? (Map<String, Object>) o : null;
    }

    @SuppressWarnings("unchecked")
    static List<Object> list(Object o) {
        return o instanceof List ? (List<Object>) o : new ArrayList<Object>();
    }

    static String str(Map<String, Object> m, String k) {
        Object o = m.get(k);
        return o instanceof String ? (String) o : null;
    }

    static double num(Object o, double def) {
        if (o instanceof Number) {
            return ((Number) o).doubleValue();
        }
        if (o instanceof String) {
            try {
                return Double.parseDouble((String) o);
            } catch (NumberFormatException ex) {
                return def;
            }
        }
        return def;
    }

    /// The parser hands booleans back as Boolean or as the strings it read.
    static Boolean bool(Object o) {
        if (o instanceof Boolean) {
            return (Boolean) o;
        }
        if (o instanceof String) {
            return Boolean.valueOf("true".equals(o));
        }
        return Boolean.FALSE;
    }

    private static byte[] readAll(InputStream in) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        byte[] b = new byte[8192];
        int n;
        while ((n = in.read(b)) > 0) {
            out.write(b, 0, n);
        }
        return out.toByteArray();
    }

    private static void copyTree(File from, File to, long[] budget, int depth) throws IOException {
        File[] fs = from.listFiles();
        if (fs == null || depth > 4) {
            return;
        }
        for (int i = 0; i < fs.length; i++) {
            File f = fs[i];
            String n = f.getName();
            if (n.equals("node_modules") || n.equals(".git") || n.equals("target") || n.equals("build")) {
                continue;
            }
            File t = new File(to, n);
            if (f.isDirectory()) {
                if (!t.mkdirs() && !t.isDirectory()) {
                    throw new IOException("Could not create " + t);
                }
                copyTree(f, t, budget, depth + 1);
            } else if (f.isFile() && web(n) && f.length() < 20L * 1024 * 1024) {
                budget[0] -= f.length();
                if (budget[0] < 0) {
                    throw new IOException("The prototype's folder holds more than " + (MAX_COPY_BYTES >> 20)
                            + " MB; open the html file from a folder of its own.");
                }
                Files.copy(f.toPath(), t.toPath());
            }
        }
    }

    /// Only what a page loads is copied, so a prototype saved in Downloads does not copy all of it.
    private static boolean web(String name) {
        String n = Text.lower(name);
        String[] ext = {".html", ".htm", ".js", ".mjs", ".jsx", ".ts", ".tsx", ".css", ".json", ".png", ".jpg", ".jpeg",
            ".gif", ".webp", ".svg", ".ico", ".woff", ".woff2", ".ttf", ".otf"};
        for (int i = 0; i < ext.length; i++) {
            if (n.endsWith(ext[i])) {
                return true;
            }
        }
        return false;
    }

    private static void delete(File f) {
        File[] fs = f.listFiles();
        if (fs != null) {
            for (int i = 0; i < fs.length; i++) {
                delete(fs[i]);
            }
        }
        if (!f.delete() && f.exists()) {
            f.deleteOnExit();
        }
    }
}
