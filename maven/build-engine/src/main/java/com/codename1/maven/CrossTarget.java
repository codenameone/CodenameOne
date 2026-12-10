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
package com.codename1.maven;

import com.codename1.build.BuildFailureException;
import java.io.File;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/// A static musl Linux binary built on another machine: the host clang with
/// --target and a sysroot from vm/backend/tools/musl-sysroot.sh. Nothing runs
/// emulated. libcurl is linked statically (no dlopen: a static binary cannot
/// dlopen), with nghttp2, because FCM and APNs refuse HTTP/1.1.
final class CrossTarget {
    final String name;
    final String triple;
    final File sysroot;
    final File gccDir;

    private CrossTarget(String name, String triple, File sysroot, File gccDir) {
        this.name = name;
        this.triple = triple;
        this.sysroot = sysroot;
        this.gccDir = gccDir;
    }

    /// The target `name` names, checked against the sysroot it needs.
    ///
    /// @param name musl-x86_64 or musl-arm64
    /// @param sysroot the sysroot, or null for ~/.codenameone/sysroot/<name>
    static CrossTarget resolve(String name, File sysroot) throws BuildFailureException {
        String triple;
        String arch;
        if ("musl-x86_64".equals(name)) {
            triple = "x86_64-alpine-linux-musl";
            arch = "x86_64";
        } else if ("musl-arm64".equals(name)) {
            triple = "aarch64-alpine-linux-musl";
            arch = "arm64";
        } else {
            throw new BuildFailureException("cn1.backend.target " + name + " is not one this "
                    + "goal builds: use musl-x86_64 or musl-arm64. A static musl binary runs on "
                    + "any Linux distribution, glibc ones included");
        }
        File root = sysroot != null ? sysroot : new File(System.getProperty("user.home"),
                ".codenameone/sysroot/" + name);
        String howTo = " Build it once with vm/backend/tools/musl-sysroot.sh " + arch + " "
                + root.getAbsolutePath() + " (the Codename One repository), or point "
                + "cn1.backend.sysroot at one";
        if (!new File(root, "opt/curlstatic/lib/libcurl.a").isFile()) {
            throw new BuildFailureException("No " + name + " sysroot at "
                    + root.getAbsolutePath() + "." + howTo);
        }
        File[] gcc = new File(root, "usr/lib/gcc/" + triple).listFiles();
        if (gcc == null || gcc.length == 0) {
            throw new BuildFailureException("The sysroot at " + root.getAbsolutePath()
                    + " has no gcc runtime for " + triple + "." + howTo);
        }
        Arrays.sort(gcc);
        return new CrossTarget(name, triple, root, gcc[gcc.length - 1]);
    }

    /// The clang that compiles and links. Apple's clang has no lld, so a
    /// Homebrew LLVM is preferred where one is installed; CC overrides both.
    String compiler() {
        String cc = System.getenv("CC");
        if (cc != null && cc.trim().length() > 0) {
            return cc.trim();
        }
        String[] llvm = {"/opt/homebrew/opt/llvm/bin/clang", "/usr/local/opt/llvm/bin/clang"};
        for (String candidate : llvm) {
            if (new File(candidate).canExecute()) {
                return candidate;
            }
        }
        return "clang";
    }

    /// Flags for every compile.
    List<String> compileFlags() {
        return new ArrayList<String>(Arrays.asList(
                "--target=" + triple,
                "--sysroot=" + sysroot.getAbsolutePath(),
                "-I" + new File(sysroot, "opt/curlstatic/include").getAbsolutePath()));
    }

    /// Flags for the link, after the objects.
    List<String> linkFlags() {
        String gcc = gccDir.getAbsolutePath();
        return new ArrayList<String>(Arrays.asList(
                "-static", "-fuse-ld=lld", "-B" + gcc, "-L" + gcc,
                "-L" + new File(sysroot, "opt/curlstatic/lib").getAbsolutePath(),
                "-L" + new File(sysroot, "usr/lib").getAbsolutePath(),
                "-lcurl", "-lnghttp2", "-lssl", "-lcrypto", "-lz", "-lm", "-lpthread",
                "-Wl,--gc-sections", "-Wl,--strip-all"));
    }
}
