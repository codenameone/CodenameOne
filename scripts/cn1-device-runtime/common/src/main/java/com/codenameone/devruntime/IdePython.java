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
package com.codenameone.devruntime;

import com.codename1.io.Util;
import com.codename1.io.gzip.GZIPInputStream;
import com.codename1.python.transpiler.api.ClassSource;
import com.codename1.python.transpiler.api.PythonSyntaxError;
import com.codename1.python.transpiler.api.PythonTranspiler;
import com.codename1.python.transpiler.api.TranspilerResources;
import com.codename1.tools.javac.Diagnostic;
import com.codename1.tools.javac.StubLibrary;
import com.codename1.ui.Display;

import java.io.ByteArrayInputStream;
import java.io.DataInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/// Python in the on-device IDE: the project's `.py` files are transpiled to
/// Java here, on the device, by the same transpiler a Python application's
/// build runs, and the Java then goes through [IdeBuild]'s compiler and
/// bundle writer like a Java project.
///
/// The transpiler reads its data -- the bundled standard library as Python
/// source, its templates and tables -- as resources by path. A device's
/// resources are flat, so the app build packs them into one file,
/// `/cn1-python-transpiler.pack` (`BuildPythonPack`), served from here.
final class IdePython {
    /// The class every Python run starts in. Its source is part of the
    /// bundle, as every class's must be.
    static final String MAIN_CLASS = PythonTranspiler.PACKAGE + ".InstantMain";
    private static final String MAIN_PATH = MAIN_CLASS.replace('.', '/') + ".java";
    private static final String POOL_NAMES = "cn1-python-runtime-pool-names.txt";
    private static final String RUNTIME_PREFIX = "com/codename1/python/";

    private static Map<String, byte[]> pack;

    private IdePython() {
    }

    /// Whether `project` is a Python project: it has a `.py` file and no
    /// `.java` file of its own.
    static boolean isPython(IdeProject project) {
        boolean py = false;
        for (String path : project.getPaths()) {
            if (path.endsWith(".java")) {
                return false;
            }
            py |= path.endsWith(".py");
        }
        return py;
    }

    /// The module run as `__main__`: the shallowest `main.py` (a received
    /// tree may keep its `src/main/python/` prefix), else the only `.py`
    /// file; null when that is ambiguous. So `main.py` beside a
    /// `pkg/main.py` is the entry, as it is to `cn1-push.sh`.
    static String mainModule(List<String> pyPaths) {
        String best = null;
        String only = null;
        for (String p : pyPaths) {
            if ((p.equals("main.py") || p.endsWith("/main.py"))
                    && (best == null || depth(p) < depth(best))) {
                best = p;
            }
            only = only == null ? p : "";
        }
        if (best != null) {
            return moduleOf(best);
        }
        return only == null || only.length() == 0 ? null : moduleOf(only);
    }

    private static int depth(String path) {
        int n = 0;
        for (int i = 0; i < path.length(); i++) {
            if (path.charAt(i) == '/') {
                n++;
            }
        }
        return n;
    }

    private static String moduleOf(String path) {
        String m = path.substring(0, path.length() - 3);
        // A package's __init__.py is the package itself to the transpiler.
        if (m.endsWith("/__init__")) {
            m = m.substring(0, m.length() - "/__init__".length());
        }
        return m.replace('/', '.');
    }

    /// Transpiles the project. Answers path to Java source (the launcher
    /// included), or null with the reason in `r`.
    static Map<String, String> transpile(IdeProject project, IdeBuild.Result r) throws IOException {
        try {
            installResources();
        } catch (RuntimeException e) {
            throw new IllegalStateException("cannot load the Python tool chain: " + e, e);
        }
        Map<String, String> py = new LinkedHashMap<String, String>();
        for (String path : project.getPaths()) {
            if (path.endsWith(".py")) {
                py.put(path, project.getText(path));
            }
        }
        String main = project.getEntryModule() != null ? project.getEntryModule()
                : mainModule(new java.util.ArrayList<String>(py.keySet()));
        if (main == null) {
            r.failure = "Nothing to run: name the program's entry file main.py";
            return null;
        }
        Map<String, String> java;
        try {
            java = PythonTranspiler.transpile(py, main, new StubClassSource(IdeBuild.library()));
        } catch (PythonSyntaxError e) {
            r.diagnostics.add(new Diagnostic(e.file, e.line, e.col, e.reason, true));
            return null;
        }
        Map<String, String> out = new LinkedHashMap<String, String>(java);
        // A console cell is not an application: no lifecycle start(), which
        // a replayed cell defining one would otherwise run, and print into
        // the console, every time.
        out.put(MAIN_PATH, launcher(project.getEntryModule() == null));
        return out;
    }

    /// Runs the main module as `__main__` (the host has reset the runtime's
    /// modules; see `DeviceRuntimeService.runProgram`), then calls its
    /// `start()` when it defines one -- what an application's lifecycle class
    /// does, so a program written as an app runs here unchanged.
    private static String launcher(boolean callStart) {
        String pkg = PythonTranspiler.PACKAGE;
        return "package " + pkg + ";\n"
                + "\n"
                + "public final class InstantMain {\n"
                + "    public static void main(String[] args) {\n"
                // runMain has printed the traceback; failing here makes the
                // run report it, and keeps a console cell that raised from
                // being kept. start() goes through callMain, which reports on
                // stderr only: a program that got that far already ran.
                + "        int status = PythonModules.runMain();\n"
                + "        if (status != 0) {\n"
                + "            throw new RuntimeException(\"Python program exited with status \" + status);\n"
                + "        }\n"
                + (callStart ? "        PythonModules.callMain(\"start\");\n" : "")
                + "    }\n"
                + "}\n";
    }

    /// A compiler diagnostic in generated Java, moved to the Python line it
    /// came from when the class carries the transpiler's line table
    /// (`$cn1PyLines`); otherwise left where it is. A diagnostic in generated
    /// code is a transpiler defect, but naming the Python line still tells the
    /// reader which of their statements to change.
    static Diagnostic toPython(Diagnostic d, Map<String, String> java) {
        String src = java.get(d.file);
        if (src == null) {
            for (Map.Entry<String, String> e : java.entrySet()) {
                if (e.getKey().endsWith("/" + d.file)) {
                    src = e.getValue();
                    break;
                }
            }
        }
        String table = src == null ? null : lineTable(src);
        if (table == null) {
            return d;
        }
        int nl = table.indexOf('\n');
        String file = table.substring(0, nl);
        int pyLine = 0;
        for (String pair : Util.split(table.substring(nl + 1), ",")) {
            int colon = pair.indexOf(':');
            if (colon < 0) {
                continue;
            }
            int jl = Integer.parseInt(pair.substring(0, colon));
            if (jl > d.line) {
                break;
            }
            pyLine = Integer.parseInt(pair.substring(colon + 1));
        }
        if (pyLine == 0) {
            return d;
        }
        return new Diagnostic(file, pyLine, 0, d.message, d.error);
    }

    /// The joined `$cn1PyLines`, `$cn1PyLines$1`... literals of a generated
    /// class, unescaped, or null.
    static String lineTable(String src) {
        StringBuilder out = new StringBuilder();
        String key = "$cn1PyLines";
        int at = src.indexOf(key);
        while (at >= 0) {
            int q = src.indexOf('"', at);
            int eq = src.indexOf('=', at);
            if (q < 0 || eq < 0 || eq > q) {
                break;
            }
            for (int i = q + 1; i < src.length(); i++) {
                char c = src.charAt(i);
                if (c == '"') {
                    break;
                }
                if (c == '\\' && i + 1 < src.length()) {
                    char n = src.charAt(++i);
                    out.append(n == 'n' ? '\n' : n);
                } else {
                    out.append(c);
                }
            }
            at = src.indexOf(key, q);
        }
        return out.indexOf("\n") > 0 ? out.toString() : null;
    }

    private static synchronized void installResources() throws IOException {
        if (pack != null) {
            return;
        }
        InputStream raw = Display.getInstance().getResourceAsStream(IdePython.class, "/cn1-python-transpiler.pack");
        if (raw == null) {
            throw new IOException("the Python transpiler's data is missing from this build");
        }
        Map<String, byte[]> m = new HashMap<String, byte[]>();
        DataInputStream in = new DataInputStream(new GZIPInputStream(raw));
        try {
            int n = in.readInt();
            for (int i = 0; i < n; i++) {
                String path = in.readUTF();
                byte[] b = new byte[in.readInt()]; // NOPMD InputSizedArray - packed into the app by its build
                in.readFully(b);
                m.put(path, b);
            }
        } finally {
            Util.cleanup(in);
        }
        pack = m;
        TranspilerResources.setLoader(new TranspilerResources.Loader() {
            @Override
            public InputStream open(String path) {
                byte[] b = pack.get(path.startsWith("/") ? path.substring(1) : path);
                return b == null ? null : new ByteArrayInputStream(b);
            }
        });
    }

    /// The classes a program may call, from the compiler's stub library: the
    /// device's `java.*`, Codename One and the Python runtime. There is no
    /// JDK record of Java 17 here, which only means a member is not filtered
    /// against it -- the stub library is already exactly what compiles.
    static final class StubClassSource implements ClassSource {
        private final StubLibrary library;

        StubClassSource(StubLibrary library) {
            this.library = library;
        }

        @Override
        public byte[] classFile(String path) {
            if (!path.endsWith(".class")) {
                return null;
            }
            return library.classBytes(path.substring(0, path.length() - 6));
        }

        @Override
        public byte[] jdkClass(String path) {
            return null;
        }

        /// Stubs keep no constant pool to read, so the runtime's names were
        /// read when the app was built and packed with the transpiler's data.
        @Override
        public Set<String> poolNames(String prefix) {
            if (!RUNTIME_PREFIX.equals(prefix)) {
                return null;
            }
            byte[] b = pack.get(POOL_NAMES);
            if (b == null) {
                return null;
            }
            Set<String> names = new HashSet<String>();
            try {
                for (String n : Util.split(new String(b, "UTF-8"), "\n")) {
                    if (n.length() > 0) {
                        names.add(n);
                    }
                }
            } catch (java.io.UnsupportedEncodingException e) {
                throw new IllegalStateException(e.toString());
            }
            return names;
        }

        @Override
        public void close() {
            // nothing is open
        }
    }
}
