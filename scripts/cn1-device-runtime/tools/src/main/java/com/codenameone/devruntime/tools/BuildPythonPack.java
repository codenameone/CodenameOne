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

import com.codename1.python.transpiler.codegen.ClassPathReader;

import java.io.ByteArrayOutputStream;
import java.io.DataOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.util.Enumeration;
import java.util.Map;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.zip.GZIPOutputStream;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

/**
 * Writes the one resource the on-device Python transpiler reads its data from.
 *
 * <p>The transpiler reads 270-odd resources by path -- the bundled standard
 * library and site packages as {@code .py} source, its code templates, its
 * tables. A device's resources are flat, so those paths do not exist there;
 * this packs them into one gzipped file that the app serves through
 * {@code TranspilerResources.setLoader}. It also stores
 * {@value #POOL_NAMES}: the identifiers in the constant pools of the Python
 * runtime's classes, which the transpiler reads from class files in a build
 * and cannot on a device, where the compiler's stub library strips them.</p>
 *
 * <p>Format: an int count, then per entry a modified-UTF-8 path (no leading
 * slash), an int length and the bytes. Sorted, so the file is reproducible.</p>
 *
 * <p>usage: {@code BuildPythonPack <out> <transpiler-device-jar> <python-runtime-jar>}</p>
 */
public final class BuildPythonPack {
    /** The entry holding the runtime's pool names, one per line. */
    public static final String POOL_NAMES = "cn1-python-runtime-pool-names.txt";
    private static final String RUNTIME_PREFIX = "com/codename1/python/";

    private BuildPythonPack() {
    }

    public static void main(String[] args) throws IOException {
        if (args.length != 3) {
            System.err.println("usage: BuildPythonPack <out> <transpiler-device-jar> <python-runtime-jar>");
            System.exit(2);
        }
        Map<String, byte[]> entries = new TreeMap<String, byte[]>();
        try (ZipFile z = new ZipFile(args[1])) {
            Enumeration<? extends ZipEntry> e = z.entries();
            while (e.hasMoreElements()) {
                ZipEntry ze = e.nextElement();
                String n = ze.getName();
                if (ze.isDirectory() || n.endsWith(".class") || n.startsWith("META-INF/")) {
                    continue;
                }
                entries.put(n, read(z, ze));
            }
        }
        TreeSet<String> names = new TreeSet<String>();
        try (ZipFile z = new ZipFile(args[2])) {
            Enumeration<? extends ZipEntry> e = z.entries();
            while (e.hasMoreElements()) {
                ZipEntry ze = e.nextElement();
                if (ze.getName().startsWith(RUNTIME_PREFIX) && ze.getName().endsWith(".class")) {
                    ClassPathReader.poolNames(read(z, ze), names);
                }
            }
        }
        if (names.isEmpty()) {
            throw new IllegalStateException("no Python runtime classes in " + args[2]);
        }
        StringBuilder sb = new StringBuilder();
        for (String n : names) {
            sb.append(n).append('\n');
        }
        entries.put(POOL_NAMES, sb.toString().getBytes(StandardCharsets.UTF_8));
        if (!entries.containsKey("com/codename1/python/transpiler/parser/UnicodeNames.txt")) {
            throw new IllegalStateException("the transpiler jar has no Unicode name table: " + args[1]);
        }

        File out = new File(args[0]);
        File dir = out.getParentFile();
        if (dir != null && !dir.isDirectory() && !dir.mkdirs()) {
            throw new IOException("cannot create " + dir);
        }
        try (OutputStream fo = new FileOutputStream(out);
             DataOutputStream d = new DataOutputStream(new GZIPOutputStream(fo))) {
            d.writeInt(entries.size());
            for (Map.Entry<String, byte[]> en : entries.entrySet()) {
                d.writeUTF(en.getKey());
                d.writeInt(en.getValue().length);
                d.write(en.getValue());
            }
        }
        System.out.println("packed " + entries.size() + " transpiler resources into " + out
                + " (" + out.length() + " bytes)");
    }

    private static byte[] read(ZipFile z, ZipEntry ze) throws IOException {
        try (InputStream in = z.getInputStream(ze)) {
            ByteArrayOutputStream b = new ByteArrayOutputStream();
            byte[] buf = new byte[8192];
            for (int n = in.read(buf); n > 0; n = in.read(buf)) {
                b.write(buf, 0, n);
            }
            return b.toByteArray();
        }
    }
}
