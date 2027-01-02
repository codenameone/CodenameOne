/*
 * Copyright (c) 2012, Codename One and/or its affiliates. All rights reserved.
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
package reviewrules;

import com.sun.source.tree.CompilationUnitTree;
import com.sun.source.util.Trees;
import com.sun.tools.javac.api.JavacTaskImpl;
import com.sun.tools.javac.code.Types;
import java.io.File;
import java.io.PrintStream;
import java.io.Writer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.ForkJoinPool;
import javax.lang.model.element.Element;
import javax.tools.JavaCompiler;
import javax.tools.StandardJavaFileManager;
import javax.tools.StandardLocation;
import javax.tools.ToolProvider;

/// Runs javac up to attribution over every module, and the rules over what it resolved.
///
/// The list has a line for each run of the compiler: "set|source path|files", each part separated by ':'.
/// Every set is joined with the facts of the set "base" and judged by itself.
public final class Main {
    /// Files of other projects: what is wrong with them is theirs to fix.
    static final Set<String> THIRD_PARTY = new java.util.HashSet<String>();

    private Main() {
    }

    public static void main(String[] a) throws Exception {
        List<String> units = Files.readAllLines(Paths.get(a[0]));
        int threads = Integer.parseInt(a[2]);
        for (String l : Files.readAllLines(Paths.get(a[3]))) {
            if (!l.startsWith("#") && l.contains(" | ")) {
                THIRD_PARTY.add(l.substring(0, l.indexOf(" | ")));
            }
        }
        record Done(String set, Facts facts) { }
        ConcurrentLinkedQueue<Done> done = new ConcurrentLinkedQueue<Done>();
        long start = System.nanoTime();
        ForkJoinPool pool = new ForkJoinPool(threads);
        ConcurrentLinkedQueue<String> todo = new ConcurrentLinkedQueue<String>(units);
        List<java.util.concurrent.Future<?>> all = new ArrayList<java.util.concurrent.Future<?>>();
        for (int i = 0; i < threads; i++) {
            all.add(pool.submit(() -> {
                for (String u = todo.poll(); u != null; u = todo.poll()) {
                    String[] x = u.split("\\|");
                    try {
                        done.add(new Done(x[0], read(x[1].split(":"), x[2].split(":"), x[3] + "/")));
                    } catch (Exception e) {
                        throw new IllegalStateException(x[0], e);
                    }
                }
            }));
        }
        for (java.util.concurrent.Future<?> f : all) {
            f.get();
        }
        pool.shutdown();
        System.err.printf("read in %.1f s%n", (System.nanoTime() - start) / 1e9);
        Set<String> sets = new LinkedHashSet<String>();
        List<Facts> base = new ArrayList<Facts>();
        for (Done d : done) {
            sets.add(d.set);
            if ("base".equals(d.set)) {
                base.add(d.facts);
            }
        }
        List<String> lines = java.util.Collections.synchronizedList(new ArrayList<String>());
        ForkJoinPool judges = new ForkJoinPool(Math.min(threads, 6));
        judges.submit(() -> sets.parallelStream().forEach(s -> {
            List<Facts> own = new ArrayList<Facts>();
            for (Done d : done) {
                if (d.set.equals(s)) {
                    own.add(d.facts);
                }
            }
            List<Facts> joined = new ArrayList<Facts>(base);
            if (!"base".equals(s)) {
                joined.addAll(own);
            }
            Graph g = new Graph(joined);
            Set<String> once = new LinkedHashSet<String>();
            for (Facts f : own) {
                for (Facts.Candidate c : f.candidates) {
                    if (g.holds(c) && once.add(c.path() + "\t" + c.line() + "\t" + c.rule())) {
                        lines.add(s + "\t" + c.path() + "\t" + c.line() + "\t" + c.rule() + "\t" + c.say().replace('\n', ' '));
                    }
                }
            }
        })).get();
        judges.shutdown();
        java.util.Collections.sort(lines);
        try (PrintStream out = new PrintStream(a[1], "UTF-8")) {
            lines.forEach(out::println);
        }
        System.err.printf("judged at %.1f s, %d findings%n", (System.nanoTime() - start) / 1e9, lines.size());
    }

    private static Facts read(String[] sources, String[] files, String top) throws Exception {
        JavaCompiler compiler = ToolProvider.getSystemJavaCompiler();
        Facts out = new Facts();
        try (StandardJavaFileManager fm = compiler.getStandardFileManager(null, null, StandardCharsets.UTF_8)) {
            List<File> path = new ArrayList<File>();
            for (String s : sources) {
                path.add(new File(s));
            }
            fm.setLocation(StandardLocation.SOURCE_PATH, path);
            fm.setLocation(StandardLocation.CLASS_PATH, List.of());
            List<Path> own = Arrays.stream(files).map(Paths::get).toList();
            JavacTaskImpl task = (JavacTaskImpl) compiler.getTask(Writer.nullWriter(), fm, d -> { },
                    List.of("-proc:none", "-XDshould-stop.ifError=ATTR"), null, fm.getJavaFileObjectsFromPaths(own));
            List<CompilationUnitTree> units = new ArrayList<CompilationUnitTree>();
            for (CompilationUnitTree u : task.parse()) {
                units.add(u);
            }
            List<Element> types = new ArrayList<Element>();
            for (Element e : task.enter(units)) {
                types.add(e);
            }
            task.analyze(types);
            Trees trees = Trees.instance(task);
            Types t = Types.instance(task.getContext());
            for (CompilationUnitTree u : units) {
                String p = Paths.get(u.getSourceFile().toUri()).toString();
                new Extract(u, trees.getSourcePositions(), t, task.getContext(), p.startsWith(top) ? p.substring(top.length()) : p, out).run();
            }
        }
        return out;
    }
}
