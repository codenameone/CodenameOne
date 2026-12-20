/*
 * Copyright (c) 2026, Codename One and/or its affiliates. All rights reserved.
 * DO NOT ALTER OR REMOVE COPYRIGHT NOTICES OR THIS FILE HEADER.
 *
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
package com.codename1.python.transpiler.api;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.stream.Stream;

/// Command line: `Main [-cp <class path>] [-vtstack <size>] <source root> <output root> [main module]`.
///
/// `-vtstack` is the C stack a served request's virtual thread gets, as the
/// `python.virtualThreadStack` build hint takes it: bytes, or a number with a
/// `KB` or `MB` suffix. 1MB when not given.
///
/// Transpiles every `.py` under the source root and writes the Java sources
/// under the output root. Exit status is 0 on success, 1 when a source does
/// not transpile (the message names its file and line), 2 for a bad command
/// line.
public final class Main {
    private Main() {
    }

    public static void main(String[] args) throws IOException {
        List<File> classPath = new ArrayList<File>();
        if (args.length >= 2 && "-cp".equals(args[0])) {
            for (String e : args[1].split(File.pathSeparator)) {
                if (!e.isEmpty()) {
                    classPath.add(new File(e));
                }
            }
            String[] rest = new String[args.length - 2];
            System.arraycopy(args, 2, rest, 0, rest.length);
            args = rest;
        }
        int stack = PythonTranspiler.DEFAULT_VIRTUAL_THREAD_STACK;
        if (args.length >= 2 && "-vtstack".equals(args[0])) {
            stack = PythonTranspiler.parseStackSize(args[1]);
            if (stack <= 0) {
                System.err.println("-vtstack " + args[1] + " is not a stack size (bytes, or a number with KB or MB)");
                System.exit(2);
                return;
            }
            String[] rest = new String[args.length - 2];
            System.arraycopy(args, 2, rest, 0, rest.length);
            args = rest;
        }
        // -packages: a second source root holding PyPI packages, translated
        // with the application and with the same rules.
        Path packages = null;
        if (args.length >= 2 && "-packages".equals(args[0])) {
            packages = Paths.get(args[1]);
            String[] rest = new String[args.length - 2];
            System.arraycopy(args, 2, rest, 0, rest.length);
            args = rest;
        }
        if (args.length < 2 || args.length > 3) {
            System.err.println("usage: Main [-cp <class path>] [-vtstack <size>] [-packages <root>] <source root>"
                    + " <output root> [main module]");
            System.exit(2);
            return;
        }
        Map<String, String> sources = new TreeMap<String, String>();
        readSources(Paths.get(args[0]), sources);
        java.util.Set<String> libraries = new java.util.TreeSet<String>();
        if (packages != null) {
            Map<String, String> vendored = new TreeMap<String, String>();
            readSources(packages, vendored);
            libraries.addAll(vendored.keySet());
            libraries.removeAll(sources.keySet());
            vendored.putAll(sources);
            sources = vendored;
        }
        Map<String, String> out;
        List<String> deferred = new ArrayList<String>();
        try {
            out = PythonTranspiler.transpile(sources, args.length == 3 && !args[2].isEmpty() ? args[2] : null, com.codename1.python.transpiler.jvm.JvmClassSource.of(classPath),
                    java.util.Collections.<String, String>emptyMap(), stack, libraries, deferred);
        } catch (PythonSyntaxError e) {
            System.err.println(e.getMessage());
            System.exit(1);
            return;
        }
        for (String d : deferred) {
            System.err.println("note: " + d);
        }
        for (Map.Entry<String, String> e : out.entrySet()) {
            Path f = Paths.get(args[1], e.getKey()).toAbsolutePath();
            Path dir = f.getParent();
            if (dir != null) {
                Files.createDirectories(dir);
            }
            Files.write(f, e.getValue().getBytes(StandardCharsets.US_ASCII));
        }
    }

    private static void readSources(Path root, Map<String, String> sources) throws IOException {
        List<Path> files = walk(root);
        for (Path p : files) {
            sources.put(root.relativize(p).toString().replace(File.separatorChar, '/'),
                    new String(Files.readAllBytes(p), StandardCharsets.UTF_8));
        }
    }

    // The stream's result is returned rather than assigned inside the try:
    // a collect's cast would otherwise sit under the try-with-resources
    // catch-all (cast semantics gate).
    private static List<Path> walk(Path root) throws IOException {
        List<Path> out = new ArrayList<Path>();
        try (Stream<Path> s = Files.walk(root)) {
            // The build directives sit at the root, beside the modules.
            // Template files too: jinja2's loaders read them, and the build
            // lexes them (Jinja2Lowering).
            s.filter(p -> p.toString().endsWith(".py")
                    || p.equals(root.resolve("cn1-python.properties"))
                    || com.codename1.python.transpiler.codegen.Jinja2Lowering.isTemplateFile(
                            root.relativize(p).toString().replace(File.separatorChar, '/')))
                    .forEach(out::add);
        }
        return out;
    }
}
