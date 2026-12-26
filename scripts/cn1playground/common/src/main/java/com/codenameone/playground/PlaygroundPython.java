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
package com.codenameone.playground;

import com.codename1.io.Util;
import com.codename1.tools.javac.ClassLibrary;
import com.codename1.tools.javac.Diagnostic;
import com.codename1.tools.javac.JavaCompiler;
import com.codename1.tools.javac.StubLibrary;
import com.codename1.ui.CN;
import com.codename1.ui.Display;
import com.codename1.ui.Form;
import com.codename1.ui.util.UITimer;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Python in the Playground. A program is transpiled to Java here, by the transpiler a
 * Python application's build runs, and the Java then goes through the Playground's own
 * compiler and translator like any Java the user wrote.
 *
 * <p>The transpiler and the Python runtime are a separate download
 * ({@link PlaygroundPythonToolchain}); {@link #load} fetches them without blocking the
 * UI and must finish before {@link #compile}.
 */
final class PlaygroundPython {
    private static final String TOOLCHAIN_CLASS = "com.codenameone.playground.python.PythonToolchain";
    private static final String STUBS = "/playground-python.cn1stubs";
    private static final String PACK = "/playground-python.pack";
    private static final String PACKAGE = "com/codename1/generated/python/";
    private static final String BRIDGE_PATH = PACKAGE + "JavaInterop.java";
    /** The program itself; the bundled modules it imports are {@code py_<name>} beside it. */
    private static final String MAIN_CLASS = PACKAGE + "py_main";
    private static final String MODULE_PREFIX = PACKAGE + "py_";
    private static final String LINE_TABLE = "$cn1PyLines = \"";
    private static final int POLL_MILLIS = 60;

    private static final int CHUNK_LOADED = 2;
    private static final int CHUNK_FAILED = 3;

    /** Hears how a {@link PlaygroundPython#load} ended; {@code error} is null when it worked. */
    interface LoadListener {
        void loaded(String error);
    }

    private static PlaygroundPythonToolchain toolchain;
    private static StubLibrary runtimeStubs;
    /** What the program last compiled needs besides itself: sources by path. */
    private static Map<String, String> compiledSupport = Collections.<String, String>emptyMap();
    /** The same of the program last loaded, whose classes are still in the VM. */
    private static Map<String, String> loadedSupport = Collections.<String, String>emptyMap();
    private static Map<String, byte[]> loadedClasses = Collections.<String, byte[]>emptyMap();
    private static final List<LoadListener> waiting = new ArrayList<LoadListener>();

    private PlaygroundPython() {
    }

    static boolean isLoaded() {
        return toolchain != null;
    }

    /** Loads the tool chain, once; every caller hears the outcome on the EDT. */
    static void load(Form form, LoadListener listener) {
        if (toolchain != null) {
            listener.loaded(null);
            return;
        }
        waiting.add(listener);
        if (waiting.size() > 1) {
            return;
        }
        if (!"HTML5".equals(Display.getInstance().getPlatformName())) {
            // On the simulator the tool chain is on the class path.
            CN.callSerially(PlaygroundPython::initialize);
            return;
        }
        PlaygroundJs.startChunk("playground-python.chunk");
        awaitChunk(form);
    }

    /** The application's own form carries the timer: one on a dialog ends with the dialog. */
    private static void awaitChunk(Form form) {
        UITimer.timer(POLL_MILLIS, false, form, () -> {
            int state = PlaygroundJs.chunkState();
            if (state == CHUNK_LOADED) {
                initialize();
            } else if (state == CHUNK_FAILED) {
                finish("Could not download Python: " + PlaygroundJs.chunkError());
            } else {
                awaitChunk(form);
            }
        });
    }

    private static void initialize() {
        String error = null;
        try {
            loadNow();
        } catch (Throwable t) {
            error = "Could not start Python: " + t;
        }
        finish(error);
    }

    /** Loads the tool chain in place. For the JVM, where nothing has to be downloaded. */
    static void loadNow() throws Exception {
        if (toolchain != null) {
            return;
        }
        PlaygroundPythonToolchain t = (PlaygroundPythonToolchain) Class.forName(TOOLCHAIN_CLASS).newInstance();
        runtimeStubs = new StubLibrary(resource(STUBS));
        t.initialize(resource(PACK));
        toolchain = t;
    }

    private static void finish(String error) {
        List<LoadListener> listeners = new ArrayList<LoadListener>(waiting);
        waiting.clear();
        for (LoadListener l : listeners) {
            l.loaded(error);
        }
    }

    private static byte[] resource(String name) throws IOException {
        InputStream in = Display.getInstance().getResourceAsStream(PlaygroundPython.class, name);
        if (in == null) {
            throw new IOException("Missing " + name + " (the Playground build generates it)");
        }
        try {
            ByteArrayOutputStream bytes = new ByteArrayOutputStream();
            byte[] buf = new byte[65536];
            int n;
            while ((n = in.read(buf)) > 0) {
                bytes.write(buf, 0, n);
            }
            return bytes.toByteArray();
        } finally {
            in.close();
        }
    }

    /** A class file of the Playground's API or of the Python runtime. */
    static byte[] classBytes(String internalName) throws IOException {
        byte[] b = PlaygroundApi.library().classBytes(internalName);
        return b != null || runtimeStubs == null ? b : runtimeStubs.classBytes(internalName);
    }

    /** Transpiles and compiles a program; {@link #load} has finished. */
    static PlaygroundRunner.Compiled compile(String script) throws Exception {
        final StubLibrary api = PlaygroundApi.library();
        Map<String, String> java;
        try {
            java = toolchain.transpile(script, new PlaygroundPythonToolchain.Classes() {
                @Override
                public byte[] classBytes(String internalName) {
                    byte[] b = api.classBytes(internalName);
                    return b != null ? b : runtimeStubs.classBytes(internalName);
                }
            });
        } catch (PlaygroundPythonError e) {
            throw failure(e.getLine(), e.getColumn(), e.getMessage());
        }
        // The bridge to the Java classes the program names and the library modules it
        // imports are most of the generated code, and change only when the program uses
        // something new. The modules call each other, so they are kept all or none.
        Map<String, String> support = new LinkedHashMap<String, String>();
        Map<String, String> modules = new LinkedHashMap<String, String>();
        for (Map.Entry<String, String> e : java.entrySet()) {
            String path = e.getKey();
            if (path.equals(BRIDGE_PATH)) {
                support.put(path, e.getValue());
            } else if (path.startsWith(MODULE_PREFIX) && !path.equals(MAIN_CLASS + ".java")) {
                modules.put(path, e.getValue());
            }
        }
        support.putAll(modules);
        Set<String> keep = new HashSet<String>();
        if (support.get(BRIDGE_PATH) != null && support.get(BRIDGE_PATH).equals(loadedSupport.get(BRIDGE_PATH))) {
            keep.add(BRIDGE_PATH);
        }
        boolean sameModules = true;
        for (Map.Entry<String, String> e : modules.entrySet()) {
            // One specialized for the program's own classes goes with the program.
            sameModules &= e.getValue().equals(loadedSupport.get(e.getKey())) && !e.getValue().contains("py_main");
        }
        if (sameModules) {
            keep.addAll(modules.keySet());
        }
        final Map<String, byte[]> reused = new LinkedHashMap<String, byte[]>();
        for (Map.Entry<String, byte[]> e : loadedClasses.entrySet()) {
            if (keep.contains(sourcePath(e.getKey()))) {
                reused.put(e.getKey(), e.getValue());
            }
        }
        JavaCompiler compiler = PlaygroundRunner.redirectShow(new JavaCompiler(new ClassLibrary() {
            @Override
            public byte[] classBytes(String internalName) {
                byte[] b = reused.get(internalName);
                if (b != null) {
                    return b;
                }
                b = api.classBytes(internalName);
                return b != null ? b : runtimeStubs.classBytes(internalName);
            }
        }));
        for (Map.Entry<String, String> e : java.entrySet()) {
            if (!keep.contains(e.getKey())) {
                compiler.addSource(e.getKey(), e.getValue());
            }
        }
        JavaCompiler.Result result = compiler.compile();
        if (!result.isSuccess()) {
            for (Diagnostic d : result.getDiagnostics()) {
                if (d.error) {
                    throw failure(pythonLine(d, java), 1, d.message);
                }
            }
        }
        Map<String, byte[]> classes = new LinkedHashMap<String, byte[]>(result.getClasses());
        classes.putAll(reused);
        Set<String> cold = new HashSet<String>();
        for (String name : classes.keySet()) {
            if (support.containsKey(sourcePath(name))) {
                cold.add(name);
            }
        }
        // The module's body: one long method that runs once.
        cold.add(MAIN_CLASS + "#exec");
        compiledSupport = support;
        return new PlaygroundRunner.Compiled(classes, PlaygroundPythonToolchain.ENTRY_CLASS, cold,
                new HashSet<String>(reused.keySet()));
    }

    /** The compiled program's classes are in the VM: the next run can keep all but the program. */
    static void started(PlaygroundRunner.Compiled compiled) {
        Map<String, byte[]> kept = new LinkedHashMap<String, byte[]>();
        for (Map.Entry<String, byte[]> e : compiled.classes.entrySet()) {
            if (compiled.cold.contains(e.getKey())) {
                kept.put(e.getKey(), e.getValue());
            }
        }
        loadedSupport = compiledSupport;
        loadedClasses = kept;
    }

    /** The generated file a class came from. */
    private static String sourcePath(String internalName) {
        int nested = internalName.indexOf('$', PACKAGE.length());
        return (nested < 0 ? internalName : internalName.substring(0, nested)) + ".java";
    }

    /**
     * The Python line generated code came from: the transpiler writes a table of
     * {@code javaLine:pythonLine} pairs into each class, as a string constant.
     */
    private static int pythonLine(Diagnostic d, Map<String, String> java) {
        String src = null;
        for (Map.Entry<String, String> e : java.entrySet()) {
            if (e.getKey().endsWith(d.file)) {
                src = e.getValue();
            }
        }
        int at = src == null ? -1 : src.indexOf(LINE_TABLE);
        int from = at < 0 ? -1 : src.indexOf("\\n", at);
        int to = from < 0 ? -1 : src.indexOf('"', from);
        if (to < 0) {
            return 1;
        }
        int python = 1;
        for (String pair : Util.split(src.substring(from + 2, to), ",")) {
            int colon = pair.indexOf(':');
            if (colon < 0 || Integer.parseInt(pair.substring(0, colon)) > d.line) {
                break;
            }
            python = Integer.parseInt(pair.substring(colon + 1));
        }
        return python;
    }

    private static PlaygroundRunner.CompileFailure failure(int line, int column, String message) {
        List<PlaygroundRunner.Diagnostic> d = new ArrayList<PlaygroundRunner.Diagnostic>();
        d.add(new PlaygroundRunner.Diagnostic(line, column, line, column + 1, message, "error"));
        return new PlaygroundRunner.CompileFailure(d, true);
    }

    static void beginRun(PlaygroundContext context) {
        PlaygroundPythonLine.reset();
        // Until the new classes are in, nothing is known about the ones in the VM.
        loadedSupport = Collections.<String, String>emptyMap();
        loadedClasses = Collections.<String, byte[]>emptyMap();
        toolchain.beginRun(context::log);
    }

    static void endRun() {
        toolchain.endRun();
    }

    /** What a Python program raised, as Python prints it; null for anything else. */
    static String describe(Throwable t) {
        return toolchain == null ? null : toolchain.describe(t);
    }
}
