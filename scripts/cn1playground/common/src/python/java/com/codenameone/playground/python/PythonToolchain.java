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
package com.codenameone.playground.python;

import com.codename1.io.gzip.GZIPInputStream;
import com.codename1.python.runtime.Builtins;
import com.codename1.python.runtime.PyException;
import com.codename1.python.runtime.PyModule;
import com.codename1.python.transpiler.api.ClassSource;
import com.codename1.python.transpiler.api.PythonSyntaxError;
import com.codename1.python.transpiler.api.PythonTranspiler;
import com.codename1.python.transpiler.api.TranspilerResources;
import com.codenameone.playground.PlaygroundContext;
import com.codenameone.playground.PlaygroundPythonError;
import com.codenameone.playground.PlaygroundPythonToolchain;

import java.io.ByteArrayInputStream;
import java.io.DataInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * The Playground's Python tool chain: the transpiler a Python application's build
 * runs, over the Playground's own API stubs. Compiled and translated on its own by
 * {@code tools/BuildPythonToolchain.java}, together with the transpiler and the
 * Python runtime, and loaded into the running application on first use.
 */
public final class PythonToolchain implements PlaygroundPythonToolchain {
    /** The runtime's constant pool names, one per line; {@code BuildPythonToolchain} writes them. */
    private static final String POOL_NAMES = "cn1-python-runtime-pool-names.txt";
    private static final String RUNTIME_PREFIX = "com/codename1/python/";
    private static final String MAIN_MODULE = "main";
    private static final String MAIN_PATH = "com/codename1/generated/python/py_main.java";
    /** What the transpiler writes before a statement: a comment with its Python line. */
    private static final String MARK = "/* line ";

    private LineOutput output;
    private static final String LINE = "com.codenameone.playground.PlaygroundPythonLine";

    private final Map<String, byte[]> resources = new HashMap<String, byte[]>();

    @Override
    public void initialize(byte[] pack) throws IOException {
        DataInputStream in = new DataInputStream(new GZIPInputStream(new ByteArrayInputStream(pack)));
        try {
            int n = in.readInt();
            for (int i = 0; i < n; i++) {
                String path = in.readUTF();
                byte[] b = new byte[in.readInt()];
                in.readFully(b);
                resources.put(path, b);
            }
        } finally {
            in.close();
        }
        TranspilerResources.setLoader(new TranspilerResources.Loader() {
            @Override
            public InputStream open(String path) {
                byte[] b = resources.get(path.startsWith("/") ? path.substring(1) : path);
                return b == null ? null : new ByteArrayInputStream(b);
            }
        });
    }

    @Override
    public Map<String, String> transpile(String source, Classes api) throws Exception {
        Map<String, String> py = new LinkedHashMap<String, String>();
        py.put(MAIN_MODULE + ".py", source);
        Map<String, String> out;
        try {
            out = new LinkedHashMap<String, String>(PythonTranspiler.transpile(py, MAIN_MODULE, new Api(api)));
        } catch (PythonSyntaxError e) {
            throw new PlaygroundPythonError(Math.max(1, e.line), Math.max(1, e.col), e.reason);
        }
        String main = out.get(MAIN_PATH);
        if (main != null) {
            out.put(MAIN_PATH, trackLines(main));
        }
        out.put(ENTRY_CLASS.replace('.', '/') + ".java", ENTRY_SOURCE);
        return out;
    }

    /**
     * Makes the program say which Python line it is on, without moving any Java line. The
     * transpiler names it in a comment on a line of its own before each statement; those
     * become assignments. A function puts its caller's line back when it returns, and one
     * that an exception leaves reports it first.
     */
    static String trackLines(String java) {
        StringBuilder out = new StringBuilder(java.length() + java.length() / 4);
        // The functions around the current line, outermost first: where the body begins, whether
        // a statement of it was marked, and how far in the brace that ends it is. A nested one
        // is a class of its own, written where it is made or, when its instances are reused,
        // beside the methods.
        List<int[]> functions = new ArrayList<int[]>();
        int start = 0;
        while (start < java.length()) {
            int end = java.indexOf('\n', start);
            if (end < 0) {
                end = java.length();
            }
            String line = java.substring(start, end);
            start = end + 1;
            String code = line.trim();
            int indent = code.length() == 0 ? -1 : line.indexOf(code.charAt(0));
            int[] function = functions.isEmpty() ? null : functions.get(functions.size() - 1);
            if (function != null && function[2] < 0 && indent >= 4) {
                function[2] = indent - 4;
            }
            boolean inline = line.indexOf("{ public Object run(") >= 0;
            if (code.endsWith(") {") && (indent == 4 || inline || line.startsWith("        public Object run("))) {
                if (indent == 4) {
                    functions.clear();
                }
                functions.add(new int[] {out.length() + line.length(), 0, inline ? -1 : indent});
            } else if (function != null && indent == function[2] && code.charAt(0) == '}') {
                functions.remove(functions.size() - 1);
                if (function[1] != 0) {
                    out.insert(function[0], " final int cn1Line = " + LINE + ".current; try {");
                    line = "    } catch (RuntimeException cn1Ex) { " + LINE + ".raised(cn1Ex); throw cn1Ex; } finally { "
                            + LINE + ".current = cn1Line; } " + code;
                }
            } else if (function != null && code.startsWith(MARK) && code.endsWith(" */")) {
                line = LINE + ".current = " + code.substring(MARK.length(), code.length() - 3) + ";";
                function[1] = 1;
            }
            out.append(line).append('\n');
        }
        return out.toString();
    }

    /**
     * Runs the module as {@code __main__}, then its {@code start()} when it has one,
     * as an application's lifecycle does. Answers the module's globals the way a Java
     * script answers its variables, so a program that builds a form without showing it
     * previews as well. An exception goes to the Playground, not to stderr.
     */
    private static final String ENTRY_SOURCE = "package com.codename1.generated.python;\n"
            + "import com.codename1.python.runtime.*;\n"
            + "public final class PlaygroundPythonEntry implements com.codenameone.playground.PlaygroundEntry {\n"
            + "    public Object run(com.codenameone.playground.PlaygroundContext ctx) throws Throwable {\n"
            + "        PythonModules.registerAll();\n"
            + "        Gil.enter();\n"
            + "        try {\n"
            + "            PyModule m = py_main.exec(\"__main__\");\n"
            + "            Object result = null;\n"
            + "            Object start = m.getGlobal(\"start\");\n"
            + "            if (start != null) {\n"
            + "                result = JavaBridge.unwrap(Py.call(start));\n"
            + "            }\n"
            + "            Object[] values = new Object[m.slots.length + 2];\n"
            + "            values[0] = SCRIPT_VALUES;\n"
            + "            values[1] = result instanceof com.codename1.ui.Component ? result : null;\n"
            + "            for (int i = 0; i < m.slots.length; i++) {\n"
            + "                values[i + 2] = m.slots[i] == null ? null : JavaBridge.unwrap(m.slots[i]);\n"
            + "            }\n"
            + "            return values;\n"
            + "        } finally {\n"
            + "            try {\n"
            + "                StdModules.runExitHandlers();\n"
            + "            } finally {\n"
            + "                Gil.exit();\n"
            + "            }\n"
            + "        }\n"
            + "    }\n"
            + "}\n";

    @Override
    public void beginRun(PlaygroundContext.Logger out) {
        PyModule.resetAll();
        // One interpreter has one stdout: a timer an earlier program left running prints
        // to the program on show, as it does in Python's own prompt.
        output = new LineOutput(out);
        Builtins.setOutput(output);
    }

    @Override
    public void endRun() {
        if (output.line.length() > 0) {
            output.write("\n");
        }
    }

    /** print writes its arguments and the newline one by one; the log takes lines. */
    private static final class LineOutput implements Builtins.Output {
        private final StringBuilder line = new StringBuilder();
        private final PlaygroundContext.Logger out;

        LineOutput(PlaygroundContext.Logger out) {
            this.out = out;
        }

        @Override
        public void write(String s) {
            line.append(s);
            int from = 0;
            for (int nl = line.indexOf("\n"); nl >= 0; nl = line.indexOf("\n", from)) {
                out.log(line.substring(from, nl));
                from = nl + 1;
            }
            line.delete(0, from);
        }
    }

    @Override
    public String describe(Throwable t) {
        return t instanceof PyException ? t.getMessage() : null;
    }

    /** What a program may import from Java, read from the Playground's stubs. */
    private final class Api implements ClassSource {
        private final Classes classes;

        Api(Classes classes) {
            this.classes = classes;
        }

        @Override
        public byte[] classFile(String path) {
            return path.endsWith(".class") ? classes.classBytes(path.substring(0, path.length() - 6)) : null;
        }

        /** The stubs are already exactly what compiles, so nothing needs filtering. */
        @Override
        public byte[] jdkClass(String path) {
            return null;
        }

        @Override
        public Set<String> poolNames(String prefix) {
            byte[] b = RUNTIME_PREFIX.equals(prefix) ? resources.get(POOL_NAMES) : null;
            if (b == null) {
                return null;
            }
            Set<String> names = new HashSet<String>();
            StringBuilder name = new StringBuilder();
            for (byte c : b) {
                if (c == '\n') {
                    names.add(name.toString());
                    name.setLength(0);
                } else {
                    name.append((char) c);
                }
            }
            return names;
        }

        @Override
        public void close() {
            // nothing is open
        }
    }
}
