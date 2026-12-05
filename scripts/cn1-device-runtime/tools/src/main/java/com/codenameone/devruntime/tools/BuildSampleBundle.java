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
package com.codenameone.devruntime.tools;

import com.codename1.tools.translator.InterpBundleFiles;
import com.codename1.tools.translator.InterpBundleWriter;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.util.ArrayList;
import java.util.List;
import javax.tools.JavaCompiler;
import javax.tools.ToolProvider;

/// Builds the bundle "Try a sample push" sends, at app build time, from the
/// sample project's sources -- the same compile and the same writer a desktop
/// push uses, so the sample is a real push and not a hand-made binary.
///
/// `BuildSampleBundle <source-dir> <core.jar> <work-dir> <out.cn1ip> <main-class> <cn1-version>`
///
/// The classes are compiled into a directory of their own, never the app's
/// classes: the sample has an entry point of its own, and the app's iOS
/// translation must see exactly one.
public final class BuildSampleBundle {
    private BuildSampleBundle() {
    }

    public static void main(String[] args) throws IOException {
        if (args.length != 6) {
            throw new IllegalArgumentException("usage: BuildSampleBundle <source-dir> <core.jar>"
                    + " <work-dir> <out.cn1ip> <main-class> <cn1-version>");
        }
        File sources = new File(args[0]);
        File classes = new File(args[2]);
        File out = new File(args[3]);
        List<File> javaFiles = new ArrayList<File>();
        collect(sources, ".java", javaFiles);
        if (javaFiles.isEmpty()) {
            throw new IOException("no .java files under " + sources);
        }
        if (!classes.isDirectory() && !classes.mkdirs()) {
            throw new IOException("cannot create " + classes);
        }
        JavaCompiler javac = ToolProvider.getSystemJavaCompiler();
        if (javac == null) {
            throw new IOException("no system Java compiler; run the build on a JDK");
        }
        List<String> cmd = new ArrayList<String>();
        cmd.add("-g");
        cmd.add("-nowarn");
        cmd.add("-cp");
        cmd.add(args[1]);
        cmd.add("-d");
        cmd.add(classes.getPath());
        for (File f : javaFiles) {
            cmd.add(f.getPath());
        }
        if (javac.run(null, null, null, cmd.toArray(new String[0])) != 0) {
            throw new IOException("the sample push project did not compile");
        }
        InterpBundleWriter w = new InterpBundleWriter();
        List<File> classFiles = new ArrayList<File>();
        collect(classes, ".class", classFiles);
        for (File f : classFiles) {
            InterpBundleFiles.addClassFile(w, f);
        }
        InterpBundleFiles.addSourceTree(w, sources);
        InterpBundleFiles.addResourceTree(w, sources);
        w.setMainClass(args[4].replace('.', '/'));
        w.setFrameworkVersion(args[5]);
        File parent = out.getParentFile();
        if (parent != null && !parent.isDirectory() && !parent.mkdirs()) {
            throw new IOException("cannot create " + parent);
        }
        OutputStream os = new FileOutputStream(out);
        try {
            w.write(os);
        } finally {
            os.close();
        }
        System.out.println("sample push bundle: " + out + " (" + out.length() + " bytes)");
    }

    private static void collect(File dir, String suffix, List<File> out) {
        File[] files = dir.listFiles();
        if (files == null) {
            return;
        }
        for (File f : files) {
            if (f.isDirectory()) {
                collect(f, suffix, out);
            } else if (f.getName().endsWith(suffix)) {
                out.add(f);
            }
        }
    }
}
