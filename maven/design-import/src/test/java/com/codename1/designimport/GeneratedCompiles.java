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

import java.net.URI;
import java.util.ArrayList;
import java.util.List;
import javax.tools.Diagnostic;
import javax.tools.DiagnosticCollector;
import javax.tools.JavaCompiler;
import javax.tools.JavaFileObject;
import javax.tools.SimpleJavaFileObject;
import javax.tools.ToolProvider;

import static org.junit.jupiter.api.Assertions.*;

/// Puts what the importer emitted through javac, the way an application build would.
final class GeneratedCompiles {
    private GeneratedCompiles() {
    }

    static void check(String what, GeneratedCode code) throws Exception {
        assertNotNull(code, what + ": nothing was emitted");
        List<JavaFileObject> units = new ArrayList<JavaFileObject>();
        String dir = code.packageName.replace('.', '/');
        add(units, what, dir + "/" + code.className + "Base.java", code.baseSource);
        add(units, what, dir + "/" + code.className + ".java", code.userSource);
        add(units, what, dir + "/" + code.className + "Test.java", code.testSource);
        assertTrue(isAscii(code.css), what + ": theme.css is not ASCII");
        JavaCompiler javac = ToolProvider.getSystemJavaCompiler();
        assertNotNull(javac, "tests need a JDK, not a JRE");
        DiagnosticCollector<JavaFileObject> diags = new DiagnosticCollector<JavaFileObject>();
        List<String> opts = new ArrayList<String>();
        opts.add("-classpath");
        opts.add(System.getProperty("java.class.path"));
        opts.add("-proc:none");
        opts.add("-encoding");
        opts.add("ascii");
        opts.add("-d");
        java.io.File out = java.nio.file.Files.createTempDirectory("designimport-javac").toFile();
        opts.add(out.getAbsolutePath());
        boolean ok;
        String failure = null;
        try {
            ok = javac.getTask(null, null, diags, opts, null, units).call().booleanValue();
            if (ok) {
                failure = runGeneratedTest(code, out);
            }
        } finally {
            delete(out);
        }
        StringBuilder sb = new StringBuilder();
        for (Diagnostic<? extends JavaFileObject> d : diags.getDiagnostics()) {
            if (d.getKind() == Diagnostic.Kind.ERROR) {
                sb.append(d.getSource() == null ? "?" : d.getSource().getName()).append(':').append(d.getLineNumber())
                        .append(' ').append(d.getMessage(null)).append('\n');
            }
        }
        assertTrue(ok, what + ": generated code does not compile\n" + sb);
        assertNull(failure, what + ": the generated test fails against the generated form");
    }

    /// Runs the emitted test against the emitted form, on the EDT as the test asks, with the
    /// emitted stylesheet installed. Returns why it failed, or null.
    private static String runGeneratedTest(GeneratedCode code, java.io.File classes) throws Exception {
        final java.net.URLClassLoader cl = new java.net.URLClassLoader(new java.net.URL[]{classes.toURI().toURL()},
                GeneratedCompiles.class.getClassLoader());
        try {
            com.codename1.ui.util.MutableResource res = new com.codename1.ui.util.MutableResource();
            new com.codename1.ui.css.CSSThemeCompiler().compile(code.css, res, "Theme");
            if (res.getTheme("Theme") != null) {
                com.codename1.ui.plaf.UIManager.getInstance().addThemeProps(res.getTheme("Theme"));
            }
            final Class<?> t = cl.loadClass(code.packageName + "." + code.className + "Test");
            final String[] result = new String[1];
            com.codename1.ui.Display.getInstance().callSeriallyAndWait(new Runnable() {
                public void run() {
                    try {
                        com.codename1.testing.UnitTest test = (com.codename1.testing.UnitTest) t.newInstance();
                        test.prepare();
                        if (!test.runTest()) {
                            result[0] = "runTest returned false";
                        }
                        test.cleanup();
                    } catch (Throwable e) {
                        result[0] = e.toString();
                    }
                }
            });
            return result[0];
        } finally {
            cl.close();
        }
    }

    private static void add(List<JavaFileObject> units, String what, String path, final String src) {
        assertNotNull(src, what + ": " + path + " was not emitted");
        assertTrue(isAscii(src), what + ": " + path + " is not ASCII");
        units.add(new SimpleJavaFileObject(URI.create("string:///" + path), JavaFileObject.Kind.SOURCE) {
            @Override
            public CharSequence getCharContent(boolean ignoreEncodingErrors) {
                return src;
            }
        });
    }

    static boolean isAscii(String s) {
        if (s == null) {
            return true;
        }
        for (int i = 0; i < s.length(); i++) {
            if (s.charAt(i) > 126 || (s.charAt(i) < 32 && s.charAt(i) != '\n' && s.charAt(i) != '\r' && s.charAt(i) != '\t')) {
                return false;
            }
        }
        return true;
    }

    private static void delete(java.io.File f) {
        java.io.File[] kids = f.listFiles();
        if (kids != null) {
            for (java.io.File k : kids) {
                delete(k);
            }
        }
        if (!f.delete()) {
            f.deleteOnExit();
        }
    }
}
