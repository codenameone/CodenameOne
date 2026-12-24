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

import com.codename1.io.JSONParser;
import com.codename1.ui.Display;
import java.io.File;
import java.io.IOException;
import java.io.PrintStream;
import java.io.StringReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/// A whole design as a playable prototype: every screen imported as a form, the forms linked
/// by an app class, and a picture of each form for a page that shows the idea without
/// running it.
///
/// The forms go into a package of their own and their classes start with the prototype's
/// name, so two prototypes of one idea sit side by side in a project: everything an import
/// writes -- classes, stylesheets, UIIDs, images -- is named after the form.
final class Prototype {
    /// The phone in the pictures: 390 by 844 density independent pixels at three pixels each.
    static final int SHOT_WIDTH = 1170;
    static final int SHOT_HEIGHT = 2532;
    static final double PIXELS_PER_MM = 3 / StyleStage.MM_PER_DP;
    static final double SHOT_WIDTH_DP = 390;

    private static final List<String> OPTIONS = Arrays.asList("prototype", "project", "design", "package", "out", "links");
    private static final String USAGE = "usage: DesignImportCli --prototype NAME --project DIR --design FILE [--package PKG]"
            + " --out DIR [--links FILE]";

    private final DesignImportService service;
    private final PrintStream out;
    private final String name;
    private final String design;
    private final File project;
    private final File output;
    private final String pkg;
    private final Map<String, Object> linksFile;

    private Prototype(DesignImportService service, PrintStream out, String name, String design, File project, File output,
                      String pkg, Map<String, Object> linksFile) {
        this.service = service;
        this.out = out;
        this.name = name;
        this.design = design;
        this.project = project;
        this.output = output;
        this.pkg = pkg;
        this.linksFile = linksFile;
    }

    /// Whether the arguments ask for this mode.
    static boolean asked(String[] args) {
        for (int i = 0; i < args.length; i += 2) {
            if ("--prototype".equals(args[i])) {
                return true;
            }
        }
        return false;
    }

    /// Runs the mode and returns the exit status: 0, 1 when it failed, 2 on bad arguments.
    static int main(DesignImportService service, String[] args, PrintStream out) {
        Map<String, String> o = DesignImportCli.options(args);
        if (o == null) {
            return usage(out, null);
        }
        for (String k : o.keySet()) {
            if (!OPTIONS.contains(k)) {
                return usage(out, "unknown option --" + k);
            }
        }
        if (args.length % 2 != 0) {
            return usage(out, "no value for " + args[args.length - 1]);
        }
        String name = o.get("prototype");
        if (!validName(name)) {
            return usage(out, "--prototype must be a lower case letter and up to 15 more letters or digits, and not a Java"
                    + " word; not \"" + name + "\"");
        }
        if (o.get("project") == null || o.get("design") == null || o.get("out") == null) {
            return usage(out, "--project, --design and --out are needed");
        }
        File project = new File(o.get("project")).getAbsoluteFile();
        if (!project.isDirectory()) {
            return usage(out, "no project at " + project);
        }
        String pkg = o.get("package") != null ? o.get("package") : ImportWizard.appPackage(project, project.getParentFile());
        if (pkg == null || !ImportSession.javaName(pkg, true)) {
            return usage(out, pkg == null ? "--package is needed: the project's settings name none" : "not a Java package: " + pkg);
        }
        Map<String, Object> links = null;
        if (o.get("links") != null) {
            File f = new File(o.get("links"));
            if (!f.isFile()) {
                return usage(out, "no links file at " + f);
            }
            try {
                links = new JSONParser().parseJSON(new StringReader(read(f)));
            } catch (IOException ex) {
                links = null;
            }
            if (links == null || !(links.get("links") instanceof List) && !(links.get("start") instanceof String)) {
                out.println("Design Import failed: " + f + " is not a links file; it looks like {\"start\":\"Home\","
                        + "\"links\":[{\"from\":\"Home\",\"tap\":\"signInButton\",\"to\":\"Details\"}]}");
                return 1;
            }
        }
        Prototype p = new Prototype(service, out, name, DesignImportCli.designPath(o.get("design")), project,
                new File(o.get("out")).getAbsoluteFile(), pkg, links);
        try {
            return p.run() ? 0 : 1;
        } catch (IOException ex) {
            out.println("Design Import failed: " + (ex.getMessage() == null ? ex.toString() : ex.getMessage()));
            return 1;
        } catch (RuntimeException ex) {
            // The display's thread would keep the process alive, so the failure has to be the answer.
            out.println("Design Import failed: " + ex);
            return 1;
        }
    }

    /// The reason goes where the results go, since the build tools show little of the other stream.
    private static int usage(PrintStream out, String why) {
        if (why != null) {
            out.println("Design Import failed: " + why);
        }
        System.err.println(USAGE);
        return 2;
    }

    /// `[a-z][a-z0-9]{0,15}`, and a name a package can have.
    static boolean validName(String s) {
        if (s == null || s.length() == 0 || s.length() > 16 || !ImportSession.javaName(s, false)) {
            return false;
        }
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (!(c >= 'a' && c <= 'z') && !(i > 0 && c >= '0' && c <= '9')) {
                return false;
            }
        }
        return true;
    }

    private boolean run() throws IOException {
        long began = System.currentTimeMillis();
        String prefix = Text.pascal(name);
        String appClass = "Prototype" + prefix;
        File app = new File(project, "src/main/java/" + pkg.replace('.', '/') + "/" + appClass + ".java");
        File kotlin = new File(project, "src/main/kotlin/" + pkg.replace('.', '/') + "/" + appClass + ".kt");
        if (kotlin.exists() || app.exists() && !read(app).contains(PrototypeEmitter.MARK)) {
            out.println("Design Import failed: " + (kotlin.exists() ? kotlin : app)
                    + " was not made by this tool; use another prototype name.");
            return false;
        }
        boolean link = DesignImportService.figmaKey(design) != null;
        DesignImportCli.progress(link ? "reading the design from Figma" : "reading " + new File(design).getName());
        Map<String, Object> open = new LinkedHashMap<String, Object>();
        open.put("path", design);
        open.put("pages", Boolean.TRUE);
        if (!DesignImportCli.project(service, "open", open, out)) {
            return false;
        }
        ImportSession session = service.getSession();
        List<ImportWizard.Screen> found = screens(ImportWizard.frames(call("frames", new LinkedHashMap<String, Object>())));
        ImportWizard.name(found, prefix);
        avoidOthers(found);

        List<PrototypeLinks.Screen> screens = new ArrayList<PrototypeLinks.Screen>();
        List<String> shots = new ArrayList<String>();
        List<Issue> issues = new ArrayList<Issue>();
        forgetShots();
        for (int i = 0; i < found.size(); i++) {
            ImportWizard.Screen f = found.get(i);
            DesignImportCli.progress("importing " + (i + 1) + " of " + found.size() + ": " + f.name);
            String shot = shotName(i, found.size(), f.name);
            if (!importScreen(f, shot)) {
                return false;
            }
            PrototypeLinks.Screen s = new PrototypeLinks.Screen(f.name, formPackage() + "." + f.className);
            s.read(session);
            screens.add(s);
            shots.add(shot);
            issues(f.name, session.getIssues(), issues);
        }

        DesignImportCli.progress("linking the screens");
        PrototypeLinks links = new PrototypeLinks(session.getDocument(), screens);
        link(links);
        write(app, PrototypeEmitter.app(pkg, appClass, name, session.getSourceName(), links, screens));
        write(new File(output, "prototype.json"), JSONParser.toJson(manifest(session, appClass, links, screens, shots)) + "\n");

        out.println("Imported " + new File(design).getName() + " as the prototype " + pkg + "." + appClass + " in "
                + (System.currentTimeMillis() - began) + " ms");
        out.println("  forms in " + formPackage() + ", pictures and prototype.json in " + output);
        summary(links, screens, shots);
        for (int i = 0; i < links.problems.size(); i++) {
            issues.add(new Issue("links:" + i, "links", Issue.Severity.WARNING, null, "links", links.problems.get(i), null));
        }
        DesignImportCli.issues(issues, out);
        return true;
    }

    /// Links the screens on the EDT, where the icons' pixels may be read.
    private void link(final PrototypeLinks links) {
        final RuntimeException[] failure = new RuntimeException[1];
        Runnable r = new Runnable() {
            @Override
            public void run() {
                try {
                    links.run(linksFile);
                } catch (RuntimeException ex) {
                    failure[0] = ex;
                }
            }
        };
        if (Display.getInstance().isEdt()) {
            r.run();
        } else {
            Display.getInstance().callSeriallyAndWait(r);
        }
        if (failure[0] != null) {
            throw failure[0];
        }
    }

    private Map<String, Object> call(String op, Map<String, Object> args) {
        return new DesignImportMcpTools(service).invokeOnEdt(op, args);
    }

    private String formPackage() {
        return pkg + ".prototype." + name;
    }

    /// Imports one screen, writes its form and takes the form's picture.
    private boolean importScreen(ImportWizard.Screen s, String shot) {
        Map<String, Object> emit = new LinkedHashMap<String, Object>();
        emit.put("dir", project.getPath());
        Map<String, Object> picture = new LinkedHashMap<String, Object>();
        picture.put("widthDp", Double.valueOf(SHOT_WIDTH_DP));
        picture.put("widthPx", Integer.valueOf(SHOT_WIDTH));
        picture.put("heightPx", Integer.valueOf(SHOT_HEIGHT));
        picture.put("path", new File(output, shot).getPath());
        return DesignImportCli.project(service, "options", ImportWizard.scopeOptions(s, formPackage()), out)
                && DesignImportCli.project(service, "run", new LinkedHashMap<String, Object>(), out)
                && DesignImportCli.project(service, "emit", emit, out)
                && DesignImportCli.project(service, "preview", picture, out);
    }

    /// Adds a screen's issues to the prototype's. One about an element says which screen it is
    /// on; one about the design as a whole comes back with every screen and is kept once.
    private static void issues(String screen, List<Issue> from, List<Issue> into) {
        Set<String> had = new HashSet<String>();
        for (Issue i : into) {
            had.add(i.message);
        }
        for (Issue i : from) {
            if (!i.resolved && (i.nodeId != null || !had.contains(i.message))) {
                into.add(new Issue(i.id, i.stage, i.severity, i.nodeId, i.kind,
                        i.nodeId == null ? i.message : screen + ": " + i.message, i.fix));
            }
        }
    }

    private void summary(PrototypeLinks links, List<PrototypeLinks.Screen> screens, List<String> shots) {
        for (int i = 0; i < screens.size(); i++) {
            PrototypeLinks.Screen s = screens.get(i);
            out.println("  " + (i + 1) + ". " + s.name + ": " + s.className.substring(s.className.lastIndexOf('.') + 1) + ", "
                    + shots.get(i) + (s == links.start() ? " (start)" : "")); // NOPMD CompareObjectsWithEquals - identity
            for (int j = 0; j < s.links.size(); j++) {
                PrototypeLinks.Link l = s.links.get(j);
                out.println("       " + l.tap + (l.to == null ? " goes back" : " opens " + l.to.name) + " (" + Text.lower(l.source.name()) + ")");
            }
        }
        List<PrototypeLinks.Screen> lost = links.unreachable();
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < lost.size(); i++) {
            sb.append(i == 0 ? "" : ", ").append(lost.get(i).name);
        }
        if (!lost.isEmpty()) {
            out.println("  no tap leads to: " + sb + "; link " + (lost.size() == 1 ? "it" : "them") + " in the design or in a links file");
        }
    }

    private Map<String, Object> manifest(ImportSession session, String appClass, PrototypeLinks links,
                                         List<PrototypeLinks.Screen> screens, List<String> shots) {
        Map<String, Object> m = new LinkedHashMap<String, Object>();
        m.put("name", name);
        m.put("title", title(session));
        m.put("mainClass", pkg + "." + appClass);
        m.put("start", links.start().name);
        List<Object> ss = new ArrayList<Object>();
        List<Object> ls = new ArrayList<Object>();
        for (int i = 0; i < screens.size(); i++) {
            PrototypeLinks.Screen s = screens.get(i);
            Map<String, Object> sm = new LinkedHashMap<String, Object>();
            sm.put("name", s.name);
            sm.put("class", s.className);
            sm.put("shot", shots.get(i));
            ss.add(sm);
            for (int j = 0; j < s.links.size(); j++) {
                PrototypeLinks.Link l = s.links.get(j);
                Map<String, Object> lm = new LinkedHashMap<String, Object>();
                lm.put("from", s.name);
                lm.put("tap", l.tap);
                lm.put("to", l.target());
                lm.put("source", Text.lower(l.source.name()));
                ls.add(lm);
            }
        }
        m.put("screens", ss);
        m.put("links", ls);
        return m;
    }

    /// What the design calls itself, else its file's name without the extension.
    private static String title(ImportSession session) {
        String t = session.getDocument().getTitle();
        if (t == null || t.trim().length() == 0) {
            t = session.getSourceName();
        }
        int dot = t.lastIndexOf('.');
        return dot > 0 && ImportWizard.isDesign(t) ? t.substring(0, dot) : t;
    }

    // ---- the screens ----

    /// The design's screens, a phone frame with its tablet twin, in the order a person reads
    /// the canvas: row by row, left to right.
    static List<ImportWizard.Screen> screens(List<Map<String, Object>> frames) {
        List<ImportWizard.Screen> out = new ArrayList<ImportWizard.Screen>();
        Set<String> used = new HashSet<String>();
        for (ImportWizard.Screen g : inOrder(ImportWizard.group(frames))) {
            String base = screenName(g.name);
            String n = base;
            for (int i = 2; !used.add(PrototypeLinks.norm(n)); i++) {
                n = base + " " + i;
            }
            ImportWizard.Screen s = new ImportWizard.Screen(n);
            s.frames.addAll(g.frames);
            out.add(s);
        }
        return out;
    }

    private static List<ImportWizard.Screen> inOrder(List<ImportWizard.Screen> screens) {
        List<ImportWizard.Screen> left = new ArrayList<ImportWizard.Screen>(screens);
        List<ImportWizard.Screen> out = new ArrayList<ImportWizard.Screen>();
        while (!left.isEmpty()) {
            // The row is what starts in the upper half of the topmost frame that is left.
            ImportWizard.Screen top = left.get(0);
            for (ImportWizard.Screen s : left) {
                if (bound(s, 1) < bound(top, 1)) {
                    top = s;
                }
            }
            double limit = bound(top, 1) + bound(top, 3) / 2;
            List<ImportWizard.Screen> row = new ArrayList<ImportWizard.Screen>();
            for (ImportWizard.Screen s : left) {
                if (bound(s, 1) <= limit) {
                    int at = 0;
                    while (at < row.size() && bound(row.get(at), 0) <= bound(s, 0)) {
                        at++;
                    }
                    row.add(at, s);
                }
            }
            left.removeAll(row);
            out.addAll(row);
        }
        return out;
    }

    private static double bound(ImportWizard.Screen s, int i) {
        Object b = s.first().get("bounds");
        return b instanceof List && i < ((List<?>) b).size() ? ImportSession.dbl(((List<?>) b).get(i), 0) : 0;
    }

    /// A frame's name without the form factor beside it: "Login / Phone" and "Mobile - Login"
    /// are both "Login". A name that is only a form factor stays.
    static String screenName(String frame) {
        String n = frame == null ? "" : frame.trim();
        String[] kinds = {"phone", "mobile", "tablet", "desktop", "iphone", "ipad", "android"};
        String separators = " /-_|:,()";
        for (String k : kinds) {
            String low = Text.lower(n);
            int end = low.endsWith(")") ? n.length() - 1 : n.length();
            int at = end - k.length();
            if (at > 0 && low.startsWith(k, at) && separators.indexOf(n.charAt(at - 1)) >= 0) {
                n = trim(n.substring(0, at), separators);
            } else if (low.startsWith(k) && n.length() > k.length()) {
                String rest = n.substring(k.length()).trim();
                // "Mobile - Login", but not "Phone number".
                if (rest.length() > 1 && separators.indexOf(rest.charAt(0)) > 0 && trim(rest, separators).length() > 1) {
                    n = trim(rest, separators);
                }
            }
        }
        return n.length() == 0 ? "Screen" : n;
    }

    private static String trim(String s, String chars) {
        int a = 0;
        int b = s.length();
        while (a < b && chars.indexOf(s.charAt(a)) >= 0) {
            a++;
        }
        while (b > a && chars.indexOf(s.charAt(b - 1)) >= 0) {
            b--;
        }
        return s.substring(a, b);
    }

    /// Prototype `a` with a screen "B Home" and prototype `ab` with "Home" would make
    /// `ABHomeForm` and `AbHomeForm`: one file on some disks, and one set of image names on
    /// all. A stylesheet that is there without its form in this package belongs to someone
    /// else, and its name is taken, in any case.
    private void avoidOthers(List<ImportWizard.Screen> screens) {
        Set<String> taken = new HashSet<String>();
        Set<String> mine = new HashSet<String>();
        String[] css = new File(project, "src/main/css").list();
        String[] java = new File(project, "src/main/java/" + formPackage().replace('.', '/')).list();
        for (int i = 0; java != null && i < java.length; i++) {
            mine.add(java[i]);
        }
        for (int i = 0; css != null && i < css.length; i++) {
            if (css[i].endsWith("Form.css") && !mine.contains(css[i].substring(0, css[i].length() - 4) + "Base.java")) {
                taken.add(Text.lower(css[i]));
            }
        }
        Set<String> used = new HashSet<String>();
        for (ImportWizard.Screen s : screens) {
            used.add(Text.lower(s.className));
        }
        for (ImportWizard.Screen s : screens) {
            String stem = s.className.substring(0, s.className.length() - "Form".length());
            int i = 2;
            while (taken.contains(Text.lower(s.className) + ".css")) {
                do {
                    s.className = stem + i++ + "Form";
                } while (!used.add(Text.lower(s.className)));
            }
        }
    }

    // ---- the output directory ----

    /// `shots/02-details.png`: numbered, so a directory listing is in the design's order.
    static String shotName(int index, int count, String screen) {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < screen.length() && sb.length() < 40; i++) {
            char c = screen.charAt(i);
            if (Text.isAlnum(c)) {
                sb.append(c);
            } else if (sb.length() > 0 && sb.charAt(sb.length() - 1) != '-') {
                sb.append('-');
            }
        }
        while (sb.length() > 0 && sb.charAt(sb.length() - 1) == '-') {
            sb.setLength(sb.length() - 1);
        }
        String number = String.valueOf(index + 1);
        while (number.length() < Math.max(2, String.valueOf(count).length())) {
            number = "0" + number;
        }
        return "shots/" + number + "-" + (sb.length() == 0 ? "screen" : Text.lower(sb.toString())) + ".png";
    }

    /// Removes the pictures the last run listed, and no other file: with a screen added or
    /// renamed their numbers change, and an old one would stay beside the new.
    private void forgetShots() throws IOException {
        File old = new File(output, "prototype.json");
        if (!old.isFile()) {
            return;
        }
        Object all = new JSONParser().parseJSON(new StringReader(read(old))).get("screens");
        if (!(all instanceof List)) {
            return;
        }
        for (Object s : (List<?>) all) {
            Object shot = s instanceof Map ? ((Map<?, ?>) s).get("shot") : null;
            if (shot instanceof String && ((String) shot).startsWith("shots/") && ((String) shot).endsWith(".png")
                    && ((String) shot).indexOf("..") < 0) {
                Files.deleteIfExists(new File(output, (String) shot).toPath());
            }
        }
    }

    private static String read(File f) throws IOException {
        return new String(Files.readAllBytes(f.toPath()), StandardCharsets.UTF_8);
    }

    private static void write(File f, String text) throws IOException {
        Files.createDirectories(f.getParentFile().toPath());
        Files.write(f.toPath(), text.getBytes(StandardCharsets.UTF_8));
    }
}
