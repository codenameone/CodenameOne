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
package com.codename1.python.transpiler;

import com.codename1.python.transpiler.api.PythonTranspiler;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.DynamicTest;
import org.junit.jupiter.api.TestFactory;

import javax.tools.JavaCompiler;
import javax.tools.ToolProvider;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.IOException;
import java.io.PrintStream;
import java.lang.reflect.InvocationTargetException;
import java.net.URL;
import java.net.URLClassLoader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/// Transpiles each program under `conformance/`, compiles the Java against
/// the runtime, runs it and compares its output with what CPython printed
/// for the same program (the `.out` file beside it). A directory is a
/// multi-module program whose entry module is `main`.
///
/// Every program runs in a class loader of its own that also holds the
/// runtime, so the module registry starts empty each time.
class ConformanceTest {
    private static final Path ROOT = Paths.get("src/test/resources/conformance");
    private static final java.time.Duration PROGRAM_LIMIT = java.time.Duration.ofMinutes(5);

    @TestFactory
    List<DynamicTest> programs() throws IOException {
        List<DynamicTest> tests = new ArrayList<DynamicTest>();
        try (Stream<Path> s = Files.list(ROOT)) {
            for (Path p : s.sorted().collect(Collectors.toList())) {
                String n = p.getFileName().toString();
                // -Dconformance.only=name runs that one program.
                String only = System.getProperty("conformance.only");
                if (only != null && !only.isEmpty() && !n.equals(only) && !n.equals(only + ".py")) {
                    continue;
                }
                if (Files.isDirectory(p) || n.endsWith(".py")) {
                    final Path program = p;
                    // A program that deadlocks (a thread died holding what main
                    // waits for) fails here instead of holding the whole run:
                    // one once held it for nine hours.
                    tests.add(DynamicTest.dynamicTest(n, () -> Assertions.assertTimeoutPreemptively(PROGRAM_LIMIT,
                            () -> run(program))));
                }
            }
        }
        return tests;
    }

    private static void run(Path program) throws Exception {
        String name = program.getFileName().toString();
        String stem = name.endsWith(".py") ? name.substring(0, name.length() - 3) : name;
        Map<String, String> sources = new TreeMap<String, String>();
        // A directory program may stand in for a C extension: natives.properties
        // maps a module to the Java class (a .java file beside it) that
        // replaces it. The module's .py there is what CPython ran for the
        // expected output, and is left out here.
        Map<String, String> natives = new TreeMap<String, String>();
        List<String> javaSources = new ArrayList<String>();
        Path nativesFile = program.resolve("natives.properties");
        if (Files.isDirectory(program) && Files.isRegularFile(nativesFile)) {
            for (String line : Files.readAllLines(nativesFile, StandardCharsets.UTF_8)) {
                int eq = line.indexOf('=');
                if (eq > 0 && !line.startsWith("#")) {
                    natives.put(line.substring(0, eq).trim(), line.substring(eq + 1).trim());
                }
            }
            try (Stream<Path> s = Files.walk(program)) {
                for (Path p : s.filter(x -> x.toString().endsWith(".java")).collect(Collectors.toList())) {
                    javaSources.add(p.toAbsolutePath().toString());
                }
            }
        }
        if (Files.isDirectory(program)) {
            try (Stream<Path> s = Files.walk(program)) {
                for (Path p : s.filter(x -> x.toString().endsWith(".py")
                        || com.codename1.python.transpiler.codegen.Jinja2Lowering.isTemplateFile(
                                program.relativize(x).toString().replace(File.separatorChar, '/')))
                        .collect(Collectors.toList())) {
                    String rel = program.relativize(p).toString().replace(File.separatorChar, '/');
                    if (!rel.endsWith(".py")) {
                        // A template jinja2's loaders read, as the build passes it.
                        sources.put(rel, read(p));
                        continue;
                    }
                    if (natives.containsKey(rel.substring(0, rel.length() - 3).replace('/', '.'))) {
                        continue;
                    }
                    sources.put(program.relativize(p).toString().replace(File.separatorChar, '/'), read(p));
                }
            }
        } else {
            sources.put("main.py", read(program));
        }
        // An http_ program talks to HttpTestServer, whose address it reads
        // from the module _testbase.
        HttpTestServer server = stem.startsWith("http_") ? new HttpTestServer(0) : null;
        if (server != null) {
            sources.put("_testbase.py", "BASE = \"http://127.0.0.1:" + server.port() + "\"\n");
        }
        try {
            run(stem, sources, server != null, natives, javaSources);
        } finally {
            if (server != null) {
                server.stop();
            }
        }
    }

    private static void run(String stem, Map<String, String> sources, boolean http, Map<String, String> natives,
            List<String> javaSources) throws Exception {
        Path work = Files.createTempDirectory("py-conf-" + stem);
        Path gen = work.resolve("gen");
        Path cls = work.resolve("classes");
        Files.createDirectories(cls);
        List<String> args = new ArrayList<String>();
        String runtime = location(com.codename1.python.runtime.Py.class);
        String core = location(com.codename1.io.Util.class);
        // Programs may import Java classes: the JDK's, and the core's. The
        // pil_ programs are built as a server is (the backend on the class
        // path), so PIL runs on com.codename1.backend.image and its output
        // stays Pillow's exact bytes.
        // cli_ programs are built as a command-line tool is, with the backend's
        // console (com.codename1.cli) behind _cn1term; standard output is
        // captured, so they see no terminal and take the piped path.
        String backend = stem.startsWith("pil_") || stem.startsWith("cli_")
                ? location(com.codename1.backend.image.RasterImage.class) : null;
        // A pilclient_ program is built as a client app is (no backend), so
        // PIL runs on PyImageNative over a headless Display; a uiclient_
        // program gets the same Display, without the JDK image codecs.
        boolean pilClient = stem.startsWith("pilclient_");
        boolean client = pilClient || stem.startsWith("uiclient_");
        List<File> classPath = new ArrayList<File>();
        classPath.add(new File(core));
        // The runtime too, as an application has it: the build then leaves
        // out what the program does not reach, and every program here runs
        // without it.
        classPath.add(new File(runtime));
        if (backend != null) {
            classPath.add(new File(backend));
        }
        // A program written to exercise runtime reflection cannot compile in
        // strict mode. Its `.strict` file lists the refusals, one per line
        // (`module:line` and what was refused), and the build must fail with
        // exactly those: one accepted silently, or refused differently, fails
        // here. The `.out` beside it stays CPython's output, for the day the
        // construct gets a compliant lowering.
        Path strict = ROOT.resolve(stem + ".strict");
        if (Files.isRegularFile(strict)) {
            IllegalStateException e = org.junit.jupiter.api.Assertions.assertThrows(IllegalStateException.class,
                    () -> PythonTranspiler.transpile(sources, "main", com.codename1.python.transpiler.jvm.JvmClassSource.of(classPath), natives),
                    "strict mode accepted a program it must refuse");
            String[] lines = String.valueOf(e.getMessage()).split("\n");
            assertTrue(lines[0].startsWith("cn1.python.strict: "), e.getMessage());
            List<String> actual = new ArrayList<String>();
            for (int i = 1; i < lines.length; i++) {
                actual.add(lines[i].trim());
            }
            java.util.Collections.sort(actual);
            List<String> expected = new ArrayList<String>();
            for (String l : Files.readAllLines(strict, StandardCharsets.UTF_8)) {
                if (!l.trim().isEmpty()) {
                    expected.add(l.trim());
                }
            }
            java.util.Collections.sort(expected);
            assertEquals(String.join("\n", expected), String.join("\n", actual), "strict refusals differ");
            return;
        }
        Map<String, String> generated = PythonTranspiler.transpile(sources, "main", com.codename1.python.transpiler.jvm.JvmClassSource.of(classPath), natives);
        if ("liveness_".equals(stem)) {
            // What nothing live imports is left out: neither emitted nor
            // registered.
            for (String k : generated.keySet()) {
                if (k.contains("unused")) {
                    throw new AssertionError("a module nothing imports was emitted: " + k);
                }
            }
        }
        if ("impure_leaf_store_".equals(stem)) {
            // The other module's method call is hoisted as a long pair, not
            // boxed through Typed.unret into the generic remainder.
            boolean pair = false;
            for (String v : generated.values()) {
                pair |= java.util.regex.Pattern.compile("long t\\d+ = \\((?:v_r\\.cls\\.patched|false) \\? Typed\\.retObj\\(")
                        .matcher(v).find();
            }
            if (!pair) {
                throw new AssertionError("an impure call under a stored remainder was boxed");
            }
        }
        if ("field_receiver_call".equals(stem)) {
            // The receiver read from a field is put in a local and the typed
            // method called directly behind the patched test.
            boolean direct = false;
            for (String v : generated.values()) {
                direct |= java.util.regex.Pattern.compile("\\((?:t\\d+\\.cls\\.patched|false) \\? pt_TM_\\w+_run\\(t\\d+\\) : TM_\\w+_run\\(t\\d+\\)\\)")
                        .matcher(v).find();
            }
            if (!direct) {
                throw new AssertionError("a method called on a field's value went through the bridge");
            }
        }
        if ("closure_entry_call".equals(stem)) {
            // The stored closures are entered through the body class test
            // (TypedEmit.throughCall), the fast path the Richards tasks take.
            boolean entered = false;
            for (String v : generated.values()) {
                entered |= v.contains("entry instanceof TB_");
            }
            if (!entered) {
                throw new AssertionError("a closure called through a field was not entered by its body class");
            }
        }
        if ("inline_twin_order".equals(stem)) {
            // The callee is emitted after its caller and its twin is
            // inlined there all the same (TypedEmit.emitLong).
            boolean inlined = false;
            for (String v : generated.values()) {
                inlined |= java.util.regex.Pattern.compile("_b: \\{").matcher(v).find();
            }
            if (!inlined) {
                throw new AssertionError("a twin emitted after its call site was not inlined there");
            }
        }
        for (Map.Entry<String, String> e : generated.entrySet()) {
            Path f = gen.resolve(e.getKey());
            Files.createDirectories(f.getParent());
            Files.write(f, e.getValue().getBytes(StandardCharsets.US_ASCII));
            args.add(f.toString());
        }
        args.addAll(javaSources);
        args.add(0, "-nowarn");
        args.add(1, "--release");
        args.add(2, "17");
        args.add(3, "-cp");
        args.add(4, runtime + File.pathSeparator + core + (backend == null ? "" : File.pathSeparator + backend));
        args.add(5, "-d");
        args.add(6, cls.toString());
        JavaCompiler javac = ToolProvider.getSystemJavaCompiler();
        ByteArrayOutputStream diagnostics = new ByteArrayOutputStream();
        int rc = javac.run(null, diagnostics, diagnostics, args.toArray(new String[0]));
        assertEquals(0, rc, "generated Java did not compile:\n" + diagnostics.toString("UTF-8"));

        URL[] urls = {cls.toUri().toURL(), new File(runtime).toURI().toURL(), new File(core).toURI().toURL(),
                new File(location(JvmFileSystem.class)).toURI().toURL(),
                new File(location(org.sqlite.JDBC.class)).toURI().toURL(),
                new File(location(org.slf4j.LoggerFactory.class)).toURI().toURL(),
                new File(backend == null ? core : backend).toURI().toURL(),
                new File(client ? location(com.codename1.compat.testing.HeadlessImplementation.class) : core)
                        .toURI().toURL()};
        Path fsRoot = work.resolve("fs");
        Files.createDirectories(fsRoot.resolve("home"));
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        ByteArrayOutputStream err = new ByteArrayOutputStream();
        PrintStream saved = System.out;
        PrintStream savedErr = System.err;
        java.io.InputStream savedIn = System.in;
        String failure = null;
        try (URLClassLoader loader = new URLClassLoader(urls, ClassLoader.getPlatformClassLoader())) {
            System.setOut(new PrintStream(out, true, "UTF-8"));
            System.setErr(new PrintStream(err, true, "UTF-8"));
            // Surefire holds the forked JVM's standard input open, so a read
            // would block for ever; a cli_ program reads an empty one.
            System.setIn(new java.io.ByteArrayInputStream(new byte[0]));
            try {
                Class<?> fsType = loader.loadClass("com.codename1.python.runtime.PyFileSystem");
                Object fs = loader.loadClass(JvmFileSystem.class.getName()).getConstructor(String.class)
                        .newInstance(fsRoot.toString());
                fsType.getMethod("install", fsType).invoke(null, fs);
                Class<?> sqlType = loader.loadClass("com.codename1.python.runtime.PySql");
                sqlType.getMethod("install", sqlType).invoke(null, loader.loadClass(JvmSql.class.getName())
                        .getConstructor(String.class).newInstance(fsRoot.resolve("home").toString()));
                if (client) {
                    // A Display over compat-testing's headless implementation,
                    // which decodes with the JDK's image readers, keeps
                    // pixels, scales and rasterizes text as boxes -- no window.
                    // The JDK's image readers and writers must not start a
                    // toolkit (a Dock icon on macOS) for it.
                    System.setProperty("java.awt.headless", "true");
                    Class<?> hi =loader.loadClass("com.codename1.compat.testing.HeadlessImplementation");
                    hi.getField("pixelImages").setBoolean(null, true);
                    hi.getField("rasterImages").setBoolean(null, true);
                    if (pilClient) {
                        hi.getField("imageIO").set(null, loader.loadClass("pilclienttest.JdkImageIO")
                                .getConstructor().newInstance());
                    }
                    hi.getMethod("install").invoke(null);
                }
                if (http) {
                    Class<?> httpType = loader.loadClass("com.codename1.python.runtime.PyHttp");
                    httpType.getMethod("install", httpType)
                            .invoke(null, loader.loadClass(JvmHttp.class.getName()).getConstructor().newInstance());
                }
                Object status = loader.loadClass(PythonTranspiler.PACKAGE + ".PythonModules").getMethod("runMain")
                        .invoke(null);
                // runMain reports an uncaught Python exception on stderr and
                // answers the status the interpreter would exit with.
                if (!Integer.valueOf(0).equals(status)) {
                    failure = "exit status " + status + ":\n" + err.toString("UTF-8");
                } else if (stem.startsWith("lifecycle_")) {
                    // What an application's entry class does when the app is
                    // put away and closed: the main module's stop() and
                    // destroy(), and a hook the module does not define.
                    java.lang.reflect.Method call = loader.loadClass(PythonTranspiler.PACKAGE + ".PythonModules")
                            .getMethod("callMain", String.class);
                    for (String hook : new String[] {"stop", "destroy", "pause"}) {
                        System.out.println(hook + " defined: " + call.invoke(null, hook));
                    }
                }
            } catch (InvocationTargetException e) {
                failure = String.valueOf(e.getCause());
                if (System.getProperty("conformance.only") != null) {
                    // One program asked for by name: the whole trace.
                    e.getCause().printStackTrace(savedErr);
                }
                if (!failure.startsWith("com.codename1.python.runtime.PyException")) {
                    // A Java failure: name the frames that recur, which is
                    // where a runaway recursion is.
                    StackTraceElement[] st = e.getCause().getStackTrace();
                    Map<String, Integer> seen = new TreeMap<String, Integer>();
                    for (int i = 0; i < Math.min(st.length, 400); i++) {
                        seen.merge(st[i].toString(), 1, Integer::sum);
                    }
                    StringBuilder b = new StringBuilder(failure);
                    for (Map.Entry<String, Integer> en : seen.entrySet()) {
                        if (en.getValue() > 3 || st.length < 60) {
                            b.append("\n    ").append(en.getValue()).append(" x ").append(en.getKey());
                        }
                    }
                    failure = b.toString();
                }
            }
        } finally {
            System.out.flush();
            System.setOut(saved);
            System.setErr(savedErr);
            System.setIn(savedIn);
        }
        String expected = read(ROOT.resolve(stem + ".out"));
        String actual = out.toString("UTF-8");
        assertEquals(expected, actual, failure == null ? "output differs from CPython" : "raised " + failure);
        assertTrue(failure == null, "raised " + failure);
    }

    private static String location(Class<?> c) throws Exception {
        return new File(c.getProtectionDomain().getCodeSource().getLocation().toURI()).getPath();
    }

    private static String read(Path p) throws IOException {
        return new String(Files.readAllBytes(p), StandardCharsets.UTF_8);
    }
}
