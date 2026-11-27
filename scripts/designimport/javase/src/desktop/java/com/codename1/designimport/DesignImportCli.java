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
public final class DesignImportCli {
    private DesignImportCli() {
    }

    public static void main(String[] args) throws Exception {
        System.setProperty("java.awt.headless", "true");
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
        if (args.length == 2 && "--script".equals(args[0])) {
            ok = script(service, new File(args[1]), results);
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
