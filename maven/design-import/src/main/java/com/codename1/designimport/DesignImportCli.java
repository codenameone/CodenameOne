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
import com.codename1.mcp.MCP;
import com.codename1.ui.Display;
import java.io.File;
import java.io.FileInputStream;
import java.io.InputStreamReader;
import java.io.Reader;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import javax.swing.JPanel;

/// The tool without a window.
///
/// - `--mcp-stdio`: serves the `designimport_*` tools over MCP on standard input and output,
///   which is how an LLM client launches it.
/// - `--script ops.json`: plays a JSON array of `{"op": ..., "args": {...}}` and prints the
///   results as a JSON array; stops at the first failure and exits 1.
/// - `DESIGN OUT_DIR [ClassName]`: open, run, emit into `OUT_DIR`, write the preview and
///   the design render beside it, and print the score.
/// - `--gui [--project DIR] [--design FILE] [--class NAME] [--package PKG] [--frame SCOPE]`: the
///   import wizard in a window ([ImportWizard]); exits 0 once it wrote the form and
///   [DesignImportWindow#CLOSED_WITHOUT_IMPORT] when the window was closed first.
/// - `--project DIR --design FILE [--class NAME] [--package PKG] [--frame SCOPE] [--preview DIR]`:
///   what `cn1:import-design` and the Gradle `importDesign` task fork. Imports into the
///   Codename One project at `DIR` (the module with `src/main/css/theme.css`), reports each
///   step on standard error as it happens and a summary on standard output, and exits 1 when
///   the import failed.
/// - `--prototype NAME --project DIR --design FILE [--package PKG] --out DIR [--links FILE]`:
///   imports every screen of the design as a playable prototype ([Prototype]): forms linked by
///   an app class, with a picture of each form and a `prototype.json` in the output directory.
///   Exits 1 on failure and 2 on bad arguments.
public final class DesignImportCli {
    private DesignImportCli() {
    }

    public static void main(String[] args) throws Exception {
        if (args.length > 0 && "--gui".equals(args[0])) {
            // The wizard: a window, so none of the headless set-up below.
            ImportWizard.Config c = new ImportWizard.Config();
            for (int i = 1; i + 1 < args.length; i += 2) {
                String v = args[i + 1];
                if ("--project".equals(args[i])) {
                    c.project = new File(v).getAbsolutePath();
                } else if ("--design".equals(args[i])) {
                    c.design = designPath(v);
                } else if ("--class".equals(args[i])) {
                    c.className = v;
                } else if ("--package".equals(args[i])) {
                    c.packageName = v;
                } else if ("--frame".equals(args[i])) {
                    c.frame = v;
                }
            }
            DesignImportWindow.wizard(c);
            return;
        }
        System.setProperty("java.awt.headless", "true");
        boolean prototype = Prototype.asked(args);
        if (prototype) {
            // Before the display starts, which reads it once: the pictures are a phone's.
            System.setProperty("cn1.javase.pixelMilliRatio", String.valueOf(Prototype.PIXELS_PER_MM));
        }
        // Standard output carries the answer (or the MCP stream) and nothing else; the port's
        // own chatter goes to standard error.
        java.io.PrintStream answer = System.out;
        boolean mcp = args.length == 1 && "--mcp-stdio".equals(args[0]);
        System.setOut(System.err);
        if (!Display.isInitialized()) {
            Display.init(new JPanel());
        }
        DesignImportService service = new DesignImportService();
        if (mcp) {
            // The transport takes standard output when it starts, and keeps it for the protocol.
            System.setOut(answer);
            new DesignImportMcpTools(service).register();
            MCP.startStdioServer();
            // Serves until the transport stops (the client closed standard input).
            while (MCP.isRunning()) {
                Thread.sleep(200);
            }
            System.exit(0);
            return;
        }
        List<Object> results = new ArrayList<Object>();
        boolean ok;
        if (prototype) {
            System.exit(Prototype.main(service, args, answer));
            return;
        } else if (args.length == 2 && "--script".equals(args[0])) {
            ok = script(service, new File(args[1]), results);
        } else if (args.length >= 2 && args[0].startsWith("--")) {
            int code = project(service, args, answer);
            System.exit(code);
            return;
        } else if (args.length >= 2) {
            ok = oneShot(service, args, results);
        } else {
            System.err.println("usage: DesignImportCli --mcp-stdio | --script ops.json | DESIGN OUT_DIR [ClassName]");
            System.exit(2);
            return;
        }
        answer.println(JSONParser.toJson(results));
        answer.flush();
        System.exit(ok ? 0 : 1);
    }

    /// `--name value` pairs, or null, having said why, when the arguments are not that.
    static Map<String, String> options(String[] args) {
        Map<String, String> o = new LinkedHashMap<String, String>();
        for (int i = 0; i + 1 < args.length; i += 2) {
            if (!args[i].startsWith("--")) {
                System.err.println("unexpected argument " + args[i]);
                return null;
            }
            o.put(args[i].substring(2), args[i + 1]);
        }
        return o;
    }

    /// A design file as an absolute path; a Figma link is not a path and stays as written.
    static String designPath(String v) {
        return DesignImportService.figmaKey(v) != null ? v : new File(v).getAbsolutePath();
    }

    /// The build tools' mode. Returns the exit status.
    private static int project(DesignImportService s, String[] args, java.io.PrintStream out) {
        Map<String, String> o = options(args);
        if (o == null) {
            return 2;
        }
        String design = o.get("design");
        String dir = o.get("project");
        if (design == null || dir == null) {
            System.err.println("usage: DesignImportCli --project DIR --design FILE [--class NAME] [--package PKG]"
                    + " [--frame SCOPE] [--preview DIR]");
            return 2;
        }
        long start = System.currentTimeMillis();
        boolean link = DesignImportService.figmaKey(design) != null;
        progress(link ? "reading the design from Figma" : "reading " + new File(design).getName());
        Map<String, Object> a = new LinkedHashMap<String, Object>();
        a.put("path", designPath(design));
        Map<String, Object> opts = new LinkedHashMap<String, Object>();
        if (o.get("class") != null) {
            opts.put("className", o.get("class"));
        }
        if (o.get("package") != null) {
            opts.put("packageName", o.get("package"));
        }
        a.put("options", opts);
        if (!project(s, "open", a, out)) {
            return 1;
        }
        if (o.get("frame") != null) {
            // A frame id, an index path (#0/2) or a name path (Page 1/Login), imported as the
            // kind of screen the scope stage takes it for.
            String frame = o.get("frame");
            String kind = "phone";
            Object fs = new DesignImportMcpTools(s).invokeOnEdt("frames", new LinkedHashMap<String, Object>()).get("frames");
            if (fs instanceof List) {
                for (Object f : (List<?>) fs) {
                    if (f instanceof Map && (frame.equals(((Map<?, ?>) f).get("path"))
                            || frame.equals(((Map<?, ?>) f).get("id")))) {
                        kind = String.valueOf(((Map<?, ?>) f).get("kind"));
                    }
                }
            }
            Map<String, Object> v = new LinkedHashMap<String, Object>();
            v.put("scope", frame);
            v.put("kind", kind);
            List<Object> vs = new ArrayList<Object>();
            vs.add(v);
            Map<String, Object> set = new LinkedHashMap<String, Object>();
            set.put("variants", vs);
            Map<String, Object> oa = new LinkedHashMap<String, Object>();
            oa.put("set", set);
            if (!project(s, "options", oa, out)) {
                return 1;
            }
        }
        s.getSession().progress = new ImportSession.Progress() {
            @Override
            public void step(String line) {
                progress(line);
            }
        };
        if (!project(s, "run", new LinkedHashMap<String, Object>(), out)) {
            return 1;
        }
        progress("writing sources into " + dir);
        Map<String, Object> e = new LinkedHashMap<String, Object>();
        e.put("dir", new File(dir).getAbsolutePath());
        Map<String, Object> written = new DesignImportMcpTools(s).invokeOnEdt("emit", e);
        if (!Boolean.TRUE.equals(written.get("success"))) {
            out.println("Design Import failed: " + written.get("error"));
            return 1;
        }
        Map<String, Object> score = null;
        if (o.get("preview") != null) {
            progress("rendering the design and the form to compare them");
            File pd = new File(o.get("preview"));
            if (!pd.isDirectory() && !pd.mkdirs()) {
                out.println("Design Import failed: cannot create " + pd);
                return 1;
            }
            Map<String, Object> p = new LinkedHashMap<String, Object>();
            p.put("path", new File(pd, "preview.png").getPath());
            p.put("designPath", new File(pd, "design.png").getPath());
            new DesignImportMcpTools(s).invokeOnEdt("preview", p);
            score = new DesignImportMcpTools(s).invokeOnEdt("score", new LinkedHashMap<String, Object>());
        }
        ImportSession session = s.getSession();
        out.println("Imported " + new File(design).getName() + " as " + session.getCode().packageName + "."
                + session.getCode().className + " in " + (System.currentTimeMillis() - start) + " ms");
        if (written.get("written") instanceof List) {
            for (Object f : (List<?>) written.get("written")) {
                out.println("  wrote " + f);
            }
        }
        if (score != null && score.get("fidelity") instanceof Map) {
            Map<?, ?> f = (Map<?, ?>) score.get("fidelity");
            out.println("  matches the design: layout overlap " + f.get("layoutOverlap") + ", pixel similarity " + f.get("pixelSimilarity")
                    + " (renders in " + o.get("preview") + ")");
        }
        issues(session.getIssues(), out);
        return 0;
    }

    /// Prints the open issues, and how many there are.
    static void issues(List<Issue> issues, java.io.PrintStream out) {
        // Several layers can raise the same line (five copies of one screenshot, each masked);
        // the build log shows it once, with a count. The tree and the window keep them apart.
        Map<String, Integer> lines = new LinkedHashMap<String, Integer>();
        int open = 0;
        for (Issue i : issues) {
            if (i.resolved) {
                continue;
            }
            open++;
            String line = i.severity + " [" + i.stage + "] " + i.message + (i.fix == null ? "" : " -- " + i.fix);
            Integer n = lines.get(line);
            lines.put(line, Integer.valueOf(n == null ? 1 : n.intValue() + 1));
        }
        for (Map.Entry<String, Integer> l : lines.entrySet()) {
            out.println("  " + l.getKey() + (l.getValue().intValue() > 1 ? " (" + l.getValue() + " layers)" : ""));
        }
        out.println(open == 0 ? "  no open issues" : "  " + open + " open issue(s); see above");
    }

    static boolean project(DesignImportService s, String op, Map<String, Object> a, java.io.PrintStream out) {
        Map<String, Object> r = new DesignImportMcpTools(s).invokeOnEdt(op, a);
        if (!Boolean.TRUE.equals(r.get("success"))) {
            out.println("Design Import failed: " + r.get("error"));
            return false;
        }
        return true;
    }

    /// One line on standard error per step: the build tools pass it on as it happens.
    static void progress(String line) {
        System.err.println("[design-import] " + line);
        System.err.flush();
    }

    private static boolean step(DesignImportService s, String op, Map<String, Object> args, List<Object> results) {
        Map<String, Object> r = new DesignImportMcpTools(s).invokeOnEdt(op, args);
        Map<String, Object> entry = new LinkedHashMap<String, Object>();
        entry.put("op", op);
        entry.put("result", r);
        results.add(entry);
        return Boolean.TRUE.equals(r.get("success"));
    }

    private static boolean script(DesignImportService s, File f, List<Object> results) throws Exception {
        Reader r = new InputStreamReader(new FileInputStream(f), "UTF-8");
        Map<String, Object> root;
        try {
            root = new JSONParser().parseJSON(r);
        } finally {
            r.close();
        }
        Object ops = root.get("root") instanceof List ? root.get("root") : root.get("ops");
        if (!(ops instanceof List)) {
            System.err.println("expected a JSON array of {op, args}");
            return false;
        }
        for (Object o : (List<?>) ops) {
            if (!(o instanceof Map)) {
                continue;
            }
            Map<?, ?> m = (Map<?, ?>) o;
            Map<String, Object> a = new LinkedHashMap<String, Object>();
            if (m.get("args") instanceof Map) {
                for (Map.Entry<?, ?> e : ((Map<?, ?>) m.get("args")).entrySet()) {
                    a.put(String.valueOf(e.getKey()), e.getValue());
                }
            }
            if (!step(s, String.valueOf(m.get("op")), a, results)) {
                return false;
            }
        }
        return true;
    }

    private static boolean oneShot(DesignImportService s, String[] args, List<Object> results) {
        String design = new File(args[0]).getAbsolutePath();
        File out = new File(args[1]).getAbsoluteFile();
        Map<String, Object> a = new LinkedHashMap<String, Object>();
        a.put("path", design);
        if (args.length > 2) {
            Map<String, Object> o = new LinkedHashMap<String, Object>();
            o.put("className", args[2]);
            a.put("options", o);
        }
        if (!step(s, "open", a, results) || !step(s, "run", new LinkedHashMap<String, Object>(), results)) {
            return false;
        }
        Map<String, Object> e = new LinkedHashMap<String, Object>();
        e.put("dir", out.getPath());
        Map<String, Object> p = new LinkedHashMap<String, Object>();
        p.put("path", new File(out, "preview.png").getPath());
        p.put("designPath", new File(out, "design.png").getPath());
        Map<String, Object> issues = new LinkedHashMap<String, Object>();
        issues.put("openOnly", Boolean.TRUE);
        return step(s, "emit", e, results) && step(s, "preview", p, results)
                && step(s, "score", new LinkedHashMap<String, Object>(), results) && step(s, "issues", issues, results);
    }
}
