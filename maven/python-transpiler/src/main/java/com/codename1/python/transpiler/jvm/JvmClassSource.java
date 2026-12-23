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
package com.codename1.python.transpiler.jvm;

import com.codename1.python.transpiler.api.ClassSource;
import com.codename1.python.transpiler.codegen.ClassPathReader;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.net.URI;
import java.nio.file.FileSystem;
import java.nio.file.FileSystems;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

/// A [ClassSource] over a class path of jars and directories, with the
/// running JDK for `java.*`: what a build hands the transpiler.
///
/// This package is the part of the transpiler that needs a JVM's file system.
/// Everything else runs on a device too, so the device build leaves this
/// package out, and nothing outside it may name `java.io.File`, a zip or
/// `java.nio.file`.
public final class JvmClassSource implements ClassSource {
    private final List<File> classPath;
    /// The open roots, a `File` per directory and a `ZipFile` per jar, or
    /// null until the first read and after [#close()].
    private List<Object> roots;
    /// The names in each class directory, read once, for [#exactName(File)].
    private final Map<String, Set<String>> dirNames = new HashMap<String, Set<String>>();
    private FileSystem jrt;
    private ZipFile rtJar;
    private ZipFile ctSym;
    /// `java/lang/Math.class` to its Java 17 entry in `ct.sym`.
    private Map<String, ZipEntry> release17;

    /// The release the generated Java is compiled for (`javac --release
    /// 17`), as `ct.sym` spells releases: one base-36 digit each.
    private static final char RELEASE = Character.toUpperCase(Character.forDigit(17, 36));

    private JvmClassSource(List<File> classPath) {
        this.classPath = new ArrayList<File>(classPath);
    }

    /// The classes in `classPath`, jars and directories, plus the running JDK.
    public static ClassSource of(List<File> classPath) {
        return new JvmClassSource(classPath);
    }

    private List<Object> roots() throws IOException {
        if (roots == null) {
            List<Object> r = new ArrayList<Object>();
            for (File f : classPath) {
                if (f.isDirectory()) {
                    r.add(f);
                } else if (f.isFile() && !f.getName().endsWith(".pom")) {
                    // A cn1lib reaches a project's class path as a pom-type
                    // dependency (cn1-app-kit-lib), and Maven lists the .pom file
                    // itself; it holds no classes, and is no archive to open.
                    r.add(new ZipFile(f));
                }
            }
            roots = r;
        }
        return roots;
    }

    @Override
    public byte[] classFile(String path) throws IOException {
        for (Object r : roots()) {
            if (r instanceof File) {
                File f = new File((File) r, path);
                if (f.isFile() && exactName(f)) {
                    return Files.readAllBytes(f.toPath());
                }
            } else {
                ZipFile z = (ZipFile) r; // NOPMD CloseResource - a class path root, closed by close()
                ZipEntry e = z.getEntry(path);
                if (e != null) {
                    try (InputStream in = z.getInputStream(e)) {
                        return readAll(in);
                    }
                }
            }
        }
        return null;
    }

    // The class files under `dir`, collected before any is read, so no cast
    // sits under the walk's try-with-resources catch-all (cast semantics gate).
    private static List<Path> classFiles(File dir) throws IOException {
        List<Path> out = new ArrayList<Path>();
        try (java.util.stream.Stream<Path> w = Files.walk(dir.toPath())) {
            w.filter(c -> c.toString().endsWith(".class")).forEach(out::add);
        }
        return out;
    }

    @Override
    public Set<String> poolNames(String prefix) throws IOException {
        Set<String> out = new HashSet<String>();
        boolean any = false;
        for (Object r : roots()) {
            if (r instanceof File) {
                File d = new File((File) r, prefix);
                if (d.isDirectory()) {
                    for (Path c : classFiles(d)) {
                        ClassPathReader.poolNames(Files.readAllBytes(c), out);
                        any = true;
                    }
                }
            } else {
                ZipFile z = (ZipFile) r; // NOPMD CloseResource - a class path root, closed by close()
                java.util.Enumeration<? extends ZipEntry> en = z.entries();
                while (en.hasMoreElements()) {
                    ZipEntry e = en.nextElement();
                    if (e.getName().startsWith(prefix) && e.getName().endsWith(".class")) {
                        try (InputStream in = z.getInputStream(e)) {
                            ClassPathReader.poolNames(readAll(in), out);
                            any = true;
                        }
                    }
                }
            }
        }
        return any ? out : null;
    }

    /// Whether `f` is spelled on disk the way it was asked for. A case
    /// insensitive file system (macOS, Windows) answers `isFile` for
    /// `CityRoute$LANDMARK.class` with `CityRoute$Landmark.class`, so a
    /// constant read off a class that has a nested class of the same letters
    /// was taken for that class, and the generated interop named a class
    /// that does not exist. A jar's entries are matched exactly already.
    private boolean exactName(File f) {
        File dir = f.getParentFile();
        String key = dir.getPath();
        Set<String> names = dirNames.get(key);
        if (names == null) {
            names = new HashSet<String>();
            String[] listed = dir.list();
            if (listed != null) {
                Collections.addAll(names, listed);
            }
            dirNames.put(key, names);
        }
        return names.contains(f.getName());
    }

    /// A JDK class, as Java 17 declares it. The generated Java is compiled
    /// with `--release 17`, which checks it against the JDK's own record of
    /// each release's API (`lib/ct.sym`); a member read from a newer
    /// running JDK instead (`Math.TAU`, from 19) would be bridged and then
    /// fail to compile. Without `ct.sym`, from the module image on JDK 9 and
    /// newer and from `rt.jar` on JDK 8.
    @Override
    public byte[] jdkClass(String path) throws IOException {
        if (jrt == null && rtJar == null) {
            File home = new File(System.getProperty("java.home"));
            File rt = new File(home, "lib/rt.jar");
            File ct = new File(home, "lib/ct.sym");
            if (rt.isFile()) {
                rtJar = new ZipFile(rt);
            } else {
                jrt = FileSystems.getFileSystem(URI.create("jrt:/"));
                if (ct.isFile()) {
                    ctSym = new ZipFile(ct);
                    release17 = indexRelease(ctSym);
                }
            }
        }
        if (release17 != null && !release17.isEmpty()) {
            ZipEntry e = release17.get(path);
            if (e == null) {
                return null;
            }
            try (InputStream in = ctSym.getInputStream(e)) {
                return readAll(in);
            }
        }
        if (rtJar != null) {
            ZipEntry e = rtJar.getEntry(path);
            if (e == null) {
                return null;
            }
            try (InputStream in = rtJar.getInputStream(e)) {
                return readAll(in);
            }
        }
        Path p = jrt.getPath("modules", "java.base", path);
        return Files.isRegularFile(p) ? Files.readAllBytes(p) : null;
    }

    /// The `java.base` classes of Java 17 in `ct.sym`, whose entries are
    /// `<releases>/java.base/java/lang/Math.sig`: the directory names every
    /// release that class file holds for.
    private static Map<String, ZipEntry> indexRelease(ZipFile ct) {
        Map<String, ZipEntry> out = new HashMap<String, ZipEntry>();
        java.util.Enumeration<? extends ZipEntry> en = ct.entries();
        String module = "/java.base/";
        while (en.hasMoreElements()) {
            ZipEntry e = en.nextElement();
            String n = e.getName();
            int slash = n.indexOf('/');
            if (slash < 0 || !n.endsWith(".sig") || !n.startsWith(module, slash)
                    || n.substring(0, slash).indexOf(RELEASE) < 0) {
                continue;
            }
            out.put(n.substring(slash + module.length(), n.length() - 4) + ".class", e);
        }
        return out;
    }

    private static byte[] readAll(InputStream in) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        byte[] buf = new byte[8192];
        int n;
        while ((n = in.read(buf)) > 0) {
            out.write(buf, 0, n);
        }
        return out.toByteArray();
    }

    @Override
    public void close() throws IOException {
        if (roots != null) {
            for (Object r : roots) {
                if (r instanceof ZipFile) {
                    ((ZipFile) r).close();
                }
            }
            roots = null;
        }
        if (rtJar != null) {
            rtJar.close();
            rtJar = null;
        }
        if (ctSym != null) {
            ctSym.close();
            ctSym = null;
            release17 = null;
        }
        jrt = null;
    }
}
