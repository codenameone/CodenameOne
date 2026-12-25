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
package com.codenameone.office.server;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.io.InputStream;

/// File helpers for the tests, written over `java.io` alone so they compile and run in
/// the native test binary, whose class library has no `java.nio.file` and no JUnit
/// `@TempDir`.
public final class TestFiles {
    private TestFiles() {
    }

    /// The whole file, as bytes.
    public static byte[] read(File f) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        byte[] buf = new byte[8192];
        try (InputStream in = new FileInputStream(f)) {
            int n;
            while ((n = in.read(buf)) > 0) {
                out.write(buf, 0, n);
            }
        }
        return out.toByteArray();
    }

    /// The whole file, decoded as UTF-8.
    public static String readUtf8(File f) throws IOException {
        return new String(read(f), "UTF-8");
    }

    /// A new, empty directory under `target`, unique to this call.
    public static File newDirectory(String name) throws IOException {
        File dir = new File("target/test-dirs/" + name + "-" + System.nanoTime());
        if (!dir.mkdirs()) {
            throw new IOException("could not create " + dir);
        }
        return dir;
    }

    /// How many files under `dir`, at any depth, have a path containing `part` and
    /// ending with `suffix`.
    public static int count(File dir, String part, String suffix) {
        File[] files = dir.listFiles();
        int n = 0;
        if (files == null) {
            return 0;
        }
        for (File f : files) {
            if (f.isDirectory()) {
                n += count(f, part, suffix);
            } else if (f.getPath().contains(part) && f.getPath().endsWith(suffix)) {
                n++;
            }
        }
        return n;
    }
}
