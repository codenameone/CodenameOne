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
package com.demo;

import java.io.File;
import java.net.URI;

/// java.io.File and the process properties on the native build, against what
/// the JDK answers: user.home/user.dir/java.io.tmpdir set, getenv, and
/// File <-> file: URI both ways.
public class FileCheck {
    static int failures;

    static void check(String what, Object got, Object want) {
        boolean ok = want == null ? got == null : want.equals(got);
        System.out.println((ok ? "OK   " : "FAIL ") + what + " = " + got
                + (ok ? "" : " (want " + want + ")"));
        if (!ok) {
            failures++;
        }
    }

    public static void main(String[] args) throws Exception {
        String home = System.getenv("HOME");
        check("getenv(HOME) set", home != null, Boolean.TRUE);
        check("user.home", System.getProperty("user.home"), home);
        check("user.dir", System.getProperty("user.dir"), args[0]);
        check("java.io.tmpdir set", System.getProperty("java.io.tmpdir") != null, Boolean.TRUE);
        check("getenv(unset)", System.getenv("CN1_SURELY_UNSET_VAR"), null);
        File dir = new File(args[0]);
        check("dir.toURI", dir.toURI().toString(), "file:" + args[0] + "/");
        File f = new File(args[0], "a b.txt");
        check("file.toURI", f.toURI().toString(), "file:" + args[0] + "/a%20b.txt");
        check("new File(URI)", new File(new URI("file:" + args[0] + "/a%20b.txt")).getPath(),
                args[0] + "/a b.txt");
        check("round trip", new File(f.toURI()).getPath(), f.getPath());
        try {
            new File(new URI("http://x/y"));
            check("http URI refused", "accepted", "refused");
        } catch (IllegalArgumentException expected) {
            check("http URI refused", "refused", "refused");
        }
        System.out.println(failures == 0 ? "FILECHECK PASS" : "FILECHECK FAIL " + failures);
        System.exit(failures == 0 ? 0 : 1);
    }
}
