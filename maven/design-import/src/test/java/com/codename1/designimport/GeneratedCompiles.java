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
public final class GeneratedCompiles {
    private GeneratedCompiles() {
    }

    static void check(String what, GeneratedCode code) throws Exception {
        check(what, code, null);
    }

    /// Compiles and runs what the session emitted, and then builds the compiled form and holds
    /// its pixels to the live preview of the same session: the preview is what a person
    /// approved in the workbench, and the generated code must produce that screen, not just
    /// compile and pass its own structural test.
    static void check(String what, ImportSession session) throws Exception {
        check(what, session.getCode(), session);
    }

    /// The structural similarity the compiled form must reach against the preview. The two
    /// are built by different code (FormWalker into the live sink and into Java source), so a
    /// field the emitter forgets, a style it drops or a layout it gets wrong shows here.
    static final double MIN_MATCH = 0.9;

    private static void check(String what, GeneratedCode code, ImportSession session) throws Exception {
        assertNotNull(code, what + ": nothing was emitted");
        List<JavaFileObject> units = new ArrayList<JavaFileObject>();
        String dir = code.packageName.replace('.', '/');
        add(units, what, dir + "/" + code.className + "Base.java", code.baseSource);
        add(units, what, dir + "/" + code.className + ".java", code.userSource);
        add(units, what, dir + "/" + code.className + "Test.java", code.testSource);
        if (session != null && code.baseSource.contains("protected InputStream resource(String name)")) {
            // The emitted images are not on the test's class path: a subclass serves them from
            // what the import produced, through the one method every image is read through.
            add(units, what, dir + "/" + code.className + "Probe.java", "package " + code.packageName + ";\n"
                    + "public class " + code.className + "Probe extends " + code.className + " {\n"
                    + "    protected java.io.InputStream resource(String name) {\n"
                    + "        return com.codename1.designimport.GeneratedCompiles.image(name);\n    }\n}\n");
        }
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
                failure = runGeneratedTest(code, out, session);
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
    private static String runGeneratedTest(GeneratedCode code, java.io.File classes, final ImportSession session)
            throws Exception {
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
                        if (result[0] == null && session != null) {
                            String probe = code.packageName + "." + code.className
                                    + (code.baseSource.contains("protected InputStream resource(String name)") ? "Probe" : "");
                            IMAGES = code.images;
                            result[0] = compareWithPreview(session, cl.loadClass(probe));
                        }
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

    /// Paints the compiled form and the preview at the design's size and compares them;
    /// returns why they differ, or null.
    static String compareWithPreview(ImportSession s, Class<?> formClass) throws Exception {
        ImportSession.Variant v = s.primary();
        if (v == null || v.root == null) {
            return null;
        }
        int[] size = Fidelity.size(s, v);
        int w = size[0];
        int h = size[1];
        com.codename1.ui.Image preview = Preview.build(s, v.width / s.getEffectiveScale()).snapshot(w, h);
        com.codename1.ui.Form f = (com.codename1.ui.Form) formClass.newInstance();
        com.codename1.ui.Image built = paintContent(f, w, h);
        int[] a = preview.getRGB();
        int[] b = built.getRGB();
        double match = Fidelity.ssim(a, b, w, h);
        LAST_MATCH = match;
        if (match < MIN_MATCH) {
            java.io.File dir = new java.io.File("target/compiled-vs-preview");
            dir.mkdirs();
            String stem = formClass.getSimpleName();
            save(preview, new java.io.File(dir, stem + "-preview.png"));
            save(built, new java.io.File(dir, stem + "-compiled.png"));
            java.io.Writer src = new java.io.OutputStreamWriter(new java.io.FileOutputStream(new java.io.File(dir, stem + "Base.java")), "UTF-8");
            try {
                src.write(s.getCode().baseSource);
            } finally {
                src.close();
            }
            return "the compiled form matches the preview only " + match + " (needs " + MIN_MATCH + ")";
        }
        return null;
    }

    static double LAST_MATCH;

    static java.util.Map<String, com.codename1.ui.Image> IMAGES;

    /// An emitted image as the PNG the resources would hold, for the probe subclass.
    public static java.io.InputStream image(String name) {
        com.codename1.ui.Image img = IMAGES == null ? null : IMAGES.get(name);
        if (img == null) {
            return null;
        }
        try {
            java.io.ByteArrayOutputStream out = new java.io.ByteArrayOutputStream();
            com.codename1.ui.util.ImageIO.getImageIO().save(img, out, com.codename1.ui.util.ImageIO.FORMAT_PNG, 1);
            return new java.io.ByteArrayInputStream(out.toByteArray());
        } catch (java.io.IOException e) {
            throw new IllegalStateException(e);
        }
    }

    private static void save(com.codename1.ui.Image img, java.io.File f) throws java.io.IOException {
        java.io.OutputStream out = new java.io.FileOutputStream(f);
        try {
            com.codename1.ui.util.ImageIO.getImageIO().save(img, out, com.codename1.ui.util.ImageIO.FORMAT_PNG, 1);
        } finally {
            out.close();
        }
    }

    /// Lays the whole form out with its content pane at w by h (the title area above it is
    /// the form's own, not the design's) and returns the content pane's pixels.
    private static com.codename1.ui.Image paintContent(com.codename1.ui.Form f, int w, int h) {
        int top = 0;
        // A form that was never shown paints nothing until it is visible.
        f.setVisible(true);
        for (int round = 0; round < 3; round++) {
            f.setX(0);
            f.setY(0);
            f.setWidth(w);
            f.setHeight(h + top);
            arrange(f);
            f.setShouldCalcPreferredSize(true);
            f.revalidate();
            layoutAll(f);
            layoutAll(f);
            int now = f.getContentPane().getAbsoluteY() - f.getAbsoluteY();
            if (now == top) {
                break;
            }
            top = now;
        }
        com.codename1.ui.Image whole = com.codename1.ui.Image.createImage(w, h + top, 0xffffffff);
        f.paintComponent(whole.getGraphics(), true);
        return whole.subImage(0, top, w, h, true);
    }

    /// The generated form arranges itself when its size changes, which a form that is only
    /// given a size in a test never reports; its arrange() is called as the listener would.
    private static void arrange(com.codename1.ui.Form f) {
        try {
            Class<?> base = f.getClass();
            while (!base.getSimpleName().endsWith("Base")) {
                base = base.getSuperclass();
            }
            java.lang.reflect.Method m = base.getDeclaredMethod("arrange");
            m.setAccessible(true);
            m.invoke(f);
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException(e);
        }
    }

    private static void layoutAll(com.codename1.ui.Container c) {
        c.layoutContainer();
        for (int i = 0; i < c.getComponentCount(); i++) {
            if (c.getComponentAt(i) instanceof com.codename1.ui.Container) {
                layoutAll((com.codename1.ui.Container) c.getComponentAt(i));
            }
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
