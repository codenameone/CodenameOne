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
import java.util.Arrays;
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
///
/// Reading every page of a folder ([#read(String, boolean)]) makes each `.html` file a screen,
/// a row of two artboards named after the file. An anchor to another of the pages keeps where
/// it goes in the layer's `linkTarget` attribute, as a Figma prototype's interaction does.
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
        return handles(path, false);
    }

    /// As [#handles(String)]; with `pages`, a directory of `.html` files needs no `index.html`.
    static boolean handles(String path, boolean pages) {
        if (path == null) {
            return false;
        }
        File f = new File(stripFileUrl(path));
        return entry(f) != null || pages && !pages(f).isEmpty();
    }

    /// The pages of a prototype: every `.html` file of a directory, its `index.html` first and
    /// the others by name, or the one page any other path opens.
    static List<File> pages(File f) {
        List<File> out = new ArrayList<File>();
        String[] names = f.isDirectory() ? f.list() : null;
        if (names == null) {
            File e = entry(f);
            if (e != null) {
                out.add(e);
            }
            return out;
        }
        Arrays.sort(names);
        for (String name : names) {
            String n = Text.lower(name);
            File p = new File(f, name);
            if (!n.startsWith(".") && (n.endsWith(".html") || n.endsWith(".htm")) && p.isFile()) {
                out.add(isIndex(p) ? 0 : out.size(), p);
            }
        }
        return out;
    }

    private static boolean isIndex(File page) {
        return "index".equals(stem(page.getName()));
    }

    /// The lower cased file name without its extension.
    private static String stem(String file) {
        String n = Text.lower(file);
        int dot = n.lastIndexOf('.');
        return dot < 0 ? n : n.substring(0, dot);
    }

    /// The screen a page is called: `order-details.html` is "Order details", and `index.html`
    /// is "Home" unless another page has that name.
    static String screenName(File page, List<File> pages) {
        String n = page.getName();
        n = n.substring(0, stem(n).length()).replace('-', ' ').replace('_', ' ').trim();
        if (isIndex(page)) {
            n = "home";
            for (File p : pages) {
                if ("home".equals(stem(p.getName()))) {
                    n = "index";
                }
            }
        }
        char c = n.length() == 0 ? 'P' : n.charAt(0);
        return n.length() == 0 ? "Page" : (c >= 'a' && c <= 'z' ? String.valueOf((char) (c - 32)) : String.valueOf(c)) + n.substring(1);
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
        return read(path, false);
    }

    /// Renders the page at `path`, or with `pages` each of its pages as a screen of its own.
    static ArtDocument read(String path, boolean pages) throws IOException {
        File given = new File(stripFileUrl(path));
        List<File> all = pages ? pages(given) : new ArrayList<File>();
        File html = pages ? all.isEmpty() ? null : all.get(0) : entry(given);
        if (html == null) {
            throw new IOException(path + " is not an HTML prototype (an .html file, or a folder with index.html).");
        }
        File work = Files.createTempDirectory("cn1-html-import").toFile();
        try {
            if (pages) {
                ArtDocument doc = buildPages(all, renderPages(all, true, work), work);
                doc.setTitle(given.isDirectory() ? given.getAbsoluteFile().getName() : html.getName());
                return doc;
            }
            all.add(html);
            ArtDocument doc = build(renderPages(all, false, work).get(0), work);
            doc.setTitle(html.getName());
            return doc;
        } finally {
            delete(work);
        }
    }

    /// What the browser showed for each page of a prototype, per viewport.
    static List<List<Map<String, Object>>> renderPages(File given, boolean pages) throws IOException {
        File work = Files.createTempDirectory("cn1-html-import").toFile();
        try {
            return renderPages(pages(given), pages, work);
        } finally {
            delete(work);
        }
    }

    /// Copies the pages' folder to `work` and renders every page there at every viewport, all in
    /// one run of the browser: starting it takes seconds, and longer on a busy machine, while a
    /// page takes a fraction of one. `named` puts the page's name before what went wrong with it.
    private static List<List<Map<String, Object>>> renderPages(List<File> pages, boolean named, File work) throws IOException {
        String chrome = findChrome();
        if (chrome == null) {
            throw new IOException("Importing an HTML or React prototype needs Google Chrome, Chromium or Microsoft Edge. "
                    + "Install one, or point the system property designimport.chrome or the CHROME_PATH environment "
                    + "variable at its executable.");
        }
        long[] budget = {MAX_COPY_BYTES};
        copyTree(pages.get(0).getAbsoluteFile().getParentFile(), work, budget, 0);
        String script = script();
        for (File p : pages) {
            File page = new File(work, p.getName());
            String source = new String(Files.readAllBytes(page.toPath()), "UTF-8");
            Files.write(page.toPath(), inject(source, script).getBytes("UTF-8"));
        }
        String dom = render(chrome, frames(pages, work), TIMEOUT_SECONDS + 5L * pages.size(), new File(work, ".cn1-profile"));
        List<List<Map<String, Object>>> out = new ArrayList<List<Map<String, Object>>>();
        for (int i = 0; i < pages.size(); i++) {
            List<Map<String, Object>> dumps = new ArrayList<Map<String, Object>>();
            try {
                for (int v = 0; v < VIEWPORTS.length; v++) {
                    Map<String, Object> d = parseDump(dom, i * VIEWPORTS.length + v);
                    checkRendered(d);
                    dumps.add(d);
                }
            } catch (IOException ex) {
                throw named ? new IOException(pages.get(i).getName() + ": " + ex.getMessage(), ex) : ex;
            }
            out.add(dumps);
        }
        return out;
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

    /// A page showing every page at every viewport, each in an iframe of exactly that size, and
    /// writing out what each reports. Headless Chrome will not make a window narrower than
    /// about 500 pixels; in a frame the page's media queries see 390. The frames lie on top of
    /// each other because the browser holds back the scripts of a frame that is out of view.
    private static File frames(List<File> pages, File work) throws IOException {
        StringBuilder html = new StringBuilder("<!doctype html><html><head><style>html,body{margin:0}"
                + "iframe{border:0;position:absolute;left:0;top:0}</style>"
                + "<script>window.addEventListener('message',function(e){if(!e.data||!e.data.cn1dump){return;}"
                + "var f=document.getElementsByTagName('iframe');for(var i=0;i<f.length;i++){"
                + "if(f[i].contentWindow===e.source){"
                + "var s=document.createElement('script');s.type='application/json';s.id='cn1-dump-'+i;"
                + "s.textContent=e.data.cn1dump;document.body.appendChild(s);}}});</script></head><body>");
        for (File p : pages) {
            for (Object[] v : VIEWPORTS) {
                // The name as a relative address: a '#' or '?' in it is part of the file's name.
                html.append("<iframe width=\"").append(v[1]).append("\" height=\"").append(v[2]).append("\" src=\"")
                        .append(new File(work, p.getName()).toURI().getRawPath().replaceAll("^.*/", "./").replace("&", "&amp;")
                                .replace("\"", "%22")).append("\"></iframe>");
            }
        }
        File f = new File(work, ".cn1-frames.html");
        Files.write(f.toPath(), html.append("</body></html>").toString().getBytes("UTF-8"));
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

    private static String render(String chrome, File page, long seconds, File profile) throws IOException {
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
        cmd.add("--window-size=1440,940");
        cmd.add("--virtual-time-budget=15000");
        cmd.add("--dump-dom");
        cmd.add(page.toURI().toString());
        ProcessBuilder pb = new ProcessBuilder(cmd);
        pb.redirectErrorStream(false);
        pb.redirectError(ProcessBuilder.Redirect.to(new File(page.getParentFile(), ".cn1-chrome.log")));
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
            done = proc.waitFor(seconds, TimeUnit.SECONDS);
            if (done) {
                reader.join(5000);
            }
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
            done = false;
        }
        if (!done) {
            proc.destroyForcibly();
            throw new IOException("Chrome did not finish rendering the prototype within " + seconds + " seconds.");
        }
        synchronized (out) {
            return new String(out.toByteArray(), "UTF-8");
        }
    }

    /// Pulls the JSON the injected script of one frame wrote out of Chrome's DOM dump.
    static Map<String, Object> parseDump(String dom, int frame) throws IOException {
        int at = dom.indexOf("id=\"cn1-dump-" + frame + "\"");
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
        GroupNode page = page();
        double[] size = boards(page, dumps, base, 0, "", null);
        ArtDocument doc = new ArtDocument(Math.max(1, size[0]), Math.max(1, size[1]));
        doc.getRoot().add(page);
        return doc;
    }

    /// Converts the dumps of several pages: a row of artboards each, in the order given.
    static ArtDocument buildPages(List<File> pages, List<List<Map<String, Object>>> dumps, File base) {
        GroupNode page = page();
        double y = 0;
        double maxW = 0;
        for (int i = 0; i < pages.size(); i++) {
            double[] size = boards(page, dumps.get(i), base, y, screenName(pages.get(i), pages) + " ",
                    boardId(pages.get(i).getName()));
            maxW = Math.max(maxW, size[0]);
            y += size[1] + ARTBOARD_GAP;
        }
        for (int i = 0; i < page.getChildren().size(); i++) {
            links(page.getChildren().get(i), pages);
        }
        ArtDocument doc = new ArtDocument(Math.max(1, maxW), Math.max(1, y - ARTBOARD_GAP));
        doc.getRoot().add(page);
        return doc;
    }

    private static GroupNode page() {
        GroupNode page = new GroupNode();
        page.setName("Prototype");
        page.setAttribute("sourceType", "page");
        return page;
    }

    private static String boardId(String file) {
        return "page:" + file;
    }

    /// Whether an anchor in a page beside `page` leads to it: by its name, or through their own
    /// folder's, `../week/task.html`. The top of the site is that folder or the one above it.
    private static boolean names(String path, File page) {
        File folder = page.getAbsoluteFile().getParentFile();
        String own = folder == null ? "" : folder.getName();
        List<String> at = new ArrayList<String>();
        if (!path.startsWith("/")) {
            at.add(own);
        }
        for (String step : path.split("/")) {
            if ("..".equals(step)) {
                if (at.isEmpty()) {
                    return false;
                }
                at.remove(at.size() - 1);
            } else if (!step.isEmpty() && !".".equals(step)) {
                at.add(step);
            }
        }
        int last = at.size() - 1;
        return last >= 0 && last <= 1 && at.get(last).equalsIgnoreCase(page.getName())
                && (last == 1 ? at.get(0).equalsIgnoreCase(own) : path.startsWith("/"));
    }

    /// Turns the page an anchor names into the id of that page's artboard, and drops the
    /// anchors to pages that are not here: `../index.html` is another folder's page, whatever
    /// this one has of that name.
    private static void links(ArtNode n, List<File> pages) {
        String to = n.getAttribute("linkTarget");
        if (to != null && !"back".equals(to)) {
            String file;
            try {
                // A plus sign is itself in a path; only a form's query has it for a space.
                file = URLDecoder.decode(to.replace("+", "%2B"), "UTF-8");
            } catch (IOException ex) {
                file = to;
            } catch (IllegalArgumentException ex) {
                // A stray percent sign: the name as it is written.
                file = to;
            }
            String id = null;
            for (File p : pages) {
                if (names(file, p)) {
                    id = boardId(p.getName());
                }
            }
            n.setAttribute("linkTarget", id);
        }
        if (n instanceof GroupNode) {
            List<ArtNode> ch = ((GroupNode) n).getChildren();
            for (ArtNode c : ch) {
                links(c, pages);
            }
        }
    }

    /// Adds one artboard per dump at `y`, side by side, and answers the row's size. `prefix`
    /// goes before the viewport's name; the first board gets the id `id`, unless it is null.
    private static double[] boards(GroupNode page, List<Map<String, Object>> dumps, File base, double y, String prefix,
                                   String id) {
        double x = 0;
        double maxH = 0;
        for (int i = 0; i < dumps.size(); i++) {
            Map<String, Object> d = dumps.get(i);
            String name = prefix + (i < VIEWPORTS.length ? (String) VIEWPORTS[i][0] : "Viewport " + (i + 1));
            double w = num(d.get("w"), 390);
            double h = num(d.get("h"), 844);
            GroupNode board = new GroupNode();
            board.setName(name);
            if (id != null) {
                board.setId(i == 0 ? id : id + ":" + (i + 1));
            }
            board.setAttribute("sourceType", "FRAME");
            board.setFrame(0, 0, w, h, true);
            board.setTransform(Matrix.translate(x, y));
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
        return new double[]{x - ARTBOARD_GAP, maxH};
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
        g.setAttribute("linkTarget", str(e, "href"));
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
        children(g, e, s, ch, base);
        if (g.getChildren().isEmpty()) {
            return null;
        }
        g.setName(name(e, tag, label, ch, parent));
        if (w > 0 && h > 0) {
            g.setFrame(x, y, w, h, false);
        }
        if (g.getChildren().size() == 1 && g.getChildren().get(0) instanceof TextNode && !"button".equals(tag)
                && str(e, "role") == null) {
            // A paragraph or a heading: an element that is only its text.
            g.setAttribute("html.text", "true");
        }
        return g;
    }

    /// Adds an element's children. In a column the space the page leaves free -- an empty
    /// element that grows, an automatic margin, a justified column -- goes to the child after
    /// it, or to the group when nothing follows, as `freeBefore` and `freeAfter`: the element
    /// that makes it draws nothing, and the gap alone would be a fixed distance.
    private static void children(GroupNode g, Map<String, Object> e, Map<String, Object> s, List<Object> ch, File base) {
        String display = str(s, "display");
        String fd = str(s, "fd");
        boolean column = display != null && display.indexOf("flex") >= 0 && fd != null && fd.startsWith("column");
        String jc = str(s, "jc");
        boolean around = "space-around".equals(jc) || "space-evenly".equals(jc);
        boolean free = column && ("center".equals(jc) || "flex-end".equals(jc) || "end".equals(jc) || around);
        boolean between = column && ("space-between".equals(jc) || around);
        for (Object child : ch) {
            Map<String, Object> k = obj(child);
            ArtNode c = node(k, base, e);
            Map<String, Object> ks = k == null ? null : obj(k.get("s"));
            if (c == null) {
                free |= column && ks != null && num(ks.get("fg"), 0) > 0;
                continue;
            }
            if (free || column && ks != null && Boolean.TRUE.equals(bool(ks.get("mta")))) {
                c.setAttribute("freeBefore", "true");
            }
            free = between;
            g.add(c);
        }
        if (column && ("center".equals(jc) || around || free && !between)) {
            g.setAttribute("freeAfter", "true");
        }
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
        // cn1-rule: BracketsByHand - the text is the list of columns the browser computed, which holds no texts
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
                // The hint has a colour of its own; what is typed over it has the field's.
                g.setAttribute("textColor", String.valueOf(c & 0xffffff));
                int bg = color(s.get("bg"));
                c = over(e.get("phc") == null ? c & 0xffffff | 0x80000000 : color(e.get("phc")), (bg >>> 24) == 0 ? 0xffffffff : bg);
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

    /// A colour that lets some of what is behind it through, as it looks on `bg`.
    private static int over(int c, int bg) {
        double a = (c >>> 24) / 255.0;
        int out = 0xff;
        for (int shift = 16; shift >= 0; shift -= 8) {
            out = out << 8 | (int) Math.round(((c >> shift) & 0xff) * a + ((bg >> shift) & 0xff) * (1 - a));
        }
        return out;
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
        // The lines as the page spaces them, which the letters alone do not say. The browser
        // counts a line once for every style on it.
        boolean spaced = s != null && parsePx(str(s, "lh")) > 0;
        long rows = Math.max(1, Math.round(th / (spaced ? lineH : first * 1.2)));
        double boxH = spaced ? rows * lineH : th;
        t.setAttribute("html.box", (boxW > 0 ? boxX : tx) + " " + (ty + (th - boxH) / 2) + " " + (boxW > 0 ? boxW : tw) + " " + boxH);
        t.setAttribute("html.ink", String.valueOf(tw));
        t.setAttribute("html.lines", String.valueOf(rows));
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
