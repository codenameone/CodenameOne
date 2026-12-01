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
package com.codename1.tools.codemodel;

import com.codename1.tools.javac.SourceOutliner;

import java.io.File;
import java.io.IOException;
import java.io.OutputStream;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;

/// The code model's command line. The visualizer forks it, and an LLM can run it
/// directly and read the JSON it prints.
///
/// ```
/// index --root DIR [--base REF] [--depth N] [--no-tests] [--exclude PREFIX]... [--out FILE]
/// serve --root DIR [--base REF] [--depth N] [--no-tests] [--exclude PREFIX]...
/// flow  --file FILE --line N [--out FILE]
/// ```
///
/// `index` writes the whole model (`CodeModel.toJson`); with `--base` it also marks
/// what the branch changed since its merge base with `REF` and how far that reaches.
/// `flow` writes the flow chart of the method declared on line `N` of `FILE`.
///
/// `serve` indexes once and then answers requests, one per line on standard input,
/// each with one line of JSON on standard output; the first line it prints is the
/// `summary`, once the index is ready. The requests are those of `ModelQueries`
/// (`summary`, `packages [MODULE]`, `package NAME`, `type NAME|ID`, `method ID|Type#name`,
/// `callgraph ID [DEPTH]`, `diff`, `search TEXT`) plus `flow LINE PATH` (a path
/// relative to the root, or absolute), `history [WEEKS]`, `reload [REF|-]` (index
/// again, against another base or none) and `quit`. This is how the visualizer talks
/// to the model: a framework-sized tree is tens of megabytes of JSON as a whole, and a
/// view needs a few kilobytes of it.
///
/// Exit status is 0 on success, 1 when the work failed and 2 for a bad command line.
public final class CodeModelCLI {
    private CodeModelCLI() {
    }

    /// Runs the command line.
    public static void main(String[] args) {
        int code;
        try {
            code = run(args, System.out, System.err);
        } catch (IOException e) {
            System.err.println("code-model: " + e.getMessage());
            code = 1;
        }
        if (code != 0) {
            System.exit(code);
        }
    }

    static int run(String[] args, PrintStream out, PrintStream err) throws IOException {
        if (args.length == 0) {
            usage(err);
            return 2;
        }
        String command = args[0];
        String root = ".";
        String base = null;
        String file = null;
        String output = null;
        int line = -1;
        int depth = Impact.DEFAULT_DEPTH;
        boolean tests = true;
        java.util.List<String> excludes = new java.util.ArrayList<String>();
        for (int i = 1; i < args.length; i++) {
            String a = args[i];
            boolean hasValue = i + 1 < args.length;
            if ("--no-tests".equals(a)) {
                tests = false;
            } else if (!hasValue) {
                err.println("code-model: " + a + " needs a value");
                return 2;
            } else if ("--root".equals(a)) {
                root = args[++i];
            } else if ("--base".equals(a)) {
                base = args[++i];
            } else if ("--file".equals(a)) {
                file = args[++i];
            } else if ("--line".equals(a)) {
                line = parseInt(args[++i]);
            } else if ("--depth".equals(a)) {
                depth = parseInt(args[++i]);
            } else if ("--exclude".equals(a)) {
                excludes.add(args[++i]);
            } else if ("--out".equals(a)) {
                output = args[++i];
            } else {
                err.println("code-model: unknown option " + a);
                return 2;
            }
        }
        String json;
        if ("index".equals(command)) {
            json = build(root, base, depth, tests, excludes).toJson();
        } else if ("serve".equals(command)) {
            serve(root, base, depth, tests, excludes, out);
            return 0;
        } else if ("flow".equals(command)) {
            if (file == null || line < 1) {
                err.println("code-model: flow needs --file and --line");
                return 2;
            }
            String text = new String(Files.readAllBytes(new File(file).toPath()), StandardCharsets.UTF_8);
            FlowNode flow = SourceOutliner.flow(file, text, line);
            if (flow == null) {
                err.println("code-model: no method is declared on line " + line + " of " + file);
                return 1;
            }
            StringBuilder sb = new StringBuilder();
            flow.toJson(new Json.Writer(sb));
            json = sb.toString();
        } else {
            usage(err);
            return 2;
        }
        byte[] bytes = json.getBytes(StandardCharsets.UTF_8);
        if (output == null) {
            OutputStream o = out;
            o.write(bytes);
            o.flush();
        } else {
            Files.write(new File(output).toPath(), bytes);
        }
        return 0;
    }

    static CodeModel build(String root, String base, int depth, boolean tests, java.util.List<String> excludes)
            throws IOException {
        ProjectScanner scanner = new ProjectScanner(new File(root)).includeTests(tests);
        for (String e : excludes) {
            scanner.exclude(e);
        }
        CodeModel model = scanner.scan();
        if (base != null) {
            new GitChanges(model).apply(base);
            Impact.compute(model, depth);
        }
        return model;
    }

    private static void serve(String root, String base, int depth, boolean tests, java.util.List<String> excludes,
                              PrintStream rawOut) throws IOException {
        PrintStream out = new PrintStream(rawOut, false, "UTF-8");
        java.io.BufferedReader in = new java.io.BufferedReader(
                new java.io.InputStreamReader(System.in, StandardCharsets.UTF_8));
        CodeModelSession session = CodeModelSession.open(root, base, depth, tests, excludes);
        reply(out, session.ask("summary"));
        String line;
        while ((line = in.readLine()) != null) {
            String req = line.trim();
            if (req.length() == 0) {
                continue;
            }
            if ("quit".equals(req)) {
                break;
            }
            reply(out, session.ask(req));
        }
        out.flush();
    }

    private static void reply(PrintStream out, String json) {
        // The writer escapes every control character, so a document is always one line.
        out.print(json);
        out.print('\n');
        out.flush();
    }

    private static int parseInt(String s) {
        try {
            return Integer.parseInt(s);
        } catch (NumberFormatException e) {
            return -1;
        }
    }

    private static void usage(PrintStream err) {
        err.println("usage: code-model index --root DIR [--base REF] [--depth N] [--no-tests] "
                + "[--exclude PREFIX]... [--out FILE]");
        err.println("       code-model serve --root DIR [--base REF] [--depth N] [--no-tests] [--exclude PREFIX]...");
        err.println("       code-model flow --file FILE --line N [--out FILE]");
    }
}
