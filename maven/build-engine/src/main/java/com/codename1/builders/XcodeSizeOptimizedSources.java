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
package com.codename1.builders;

import java.util.ArrayList;
import java.util.List;

/// Compiles chosen translated classes for size (`-Oz`) while the rest of the
/// application keeps the project's speed optimization.
///
/// The `ios.sizeOptimizedClasses` build hint names class-name prefixes. Each
/// translated class is one source file whose name is the class name with `.`
/// replaced by `_`, and its `PBXBuildFile` entry in the generated project gets
/// `-Oz` in its per-file `COMPILER_FLAGS`. Per-file flags come after the
/// target's own on the compile line, so the later `-Oz` wins over the
/// configuration's `-O3`.
///
/// The device runtime is what this is for: its generated interpreter shims are
/// two thirds of its executable and only forward calls into an interpreter, so
/// faster code buys nothing there while the size pushes the app toward the App
/// Store's executable limit. Measured on that app, `-Oz` halves the shims'
/// machine code.
///
/// Editing the project, rather than asking the translator, means it works with
/// whichever ParparVM produced the project.
final class XcodeSizeOptimizedSources {
    static final String FLAG = "-Oz";

    private XcodeSizeOptimizedSources() {
    }

    /// The source file name prefixes the hint value names, or none for an empty
    /// or absent value.
    static List<String> filePrefixes(String hint) {
        List<String> out = new ArrayList<String>();
        if (hint == null) {
            return out;
        }
        for (String p : hint.split(",")) {
            String t = p.trim();
            if (t.length() > 0) {
                out.add(t.replace('.', '_'));
            }
        }
        return out;
    }

    /// Returns the project text with `-Oz` added to the build file entry of
    /// every C or Objective-C source whose name starts with one of the
    /// prefixes. Anything else, and an entry that already carries the flag, is
    /// left as it was, so applying it twice changes nothing.
    static String apply(String pbx, List<String> prefixes) {
        if (prefixes.isEmpty()) {
            return pbx;
        }
        StringBuilder out = new StringBuilder(pbx.length() + 4096);
        int start = 0;
        while (start < pbx.length()) {
            int end = pbx.indexOf('\n', start);
            end = end < 0 ? pbx.length() : end + 1;
            out.append(rewrite(pbx.substring(start, end), prefixes));
            start = end;
        }
        return out.toString();
    }

    private static String rewrite(String line, List<String> prefixes) {
        if (line.indexOf("isa = PBXBuildFile;") < 0) {
            return line;
        }
        int open = line.indexOf("/* ");
        int close = open < 0 ? -1 : line.indexOf(" */", open + 3);
        if (close < 0) {
            return line;
        }
        String file = line.substring(open + 3, close);
        if (!isCompiledSource(file) || !matches(file, prefixes)) {
            return line;
        }
        String flagsKey = "COMPILER_FLAGS = \"";
        int flags = line.indexOf(flagsKey);
        if (flags >= 0) {
            int valueStart = flags + flagsKey.length();
            int valueEnd = line.indexOf('"', valueStart);
            if (valueEnd < 0) {
                return line;
            }
            String value = line.substring(valueStart, valueEnd);
            if ((" " + value + " ").indexOf(" " + FLAG + " ") >= 0) {
                return line;
            }
            String joined = value.trim().length() == 0 ? FLAG : value + " " + FLAG;
            return line.substring(0, valueStart) + joined + line.substring(valueEnd);
        }
        int settings = line.indexOf("settings = {");
        if (settings >= 0) {
            int at = settings + "settings = {".length();
            return line.substring(0, at) + "COMPILER_FLAGS = \"" + FLAG + "\"; " + line.substring(at);
        }
        // An entry with no settings dictionary at all: give it one, just before
        // the entry's closing brace.
        int last = line.lastIndexOf("};");
        if (last < 0) {
            return line;
        }
        return line.substring(0, last) + "settings = {COMPILER_FLAGS = \"" + FLAG + "\"; }; "
                + line.substring(last);
    }

    private static boolean isCompiledSource(String file) {
        return file.endsWith(".m") || file.endsWith(".c") || file.endsWith(".mm")
                || file.endsWith(".cpp");
    }

    private static boolean matches(String file, List<String> prefixes) {
        for (String p : prefixes) {
            if (file.startsWith(p)) {
                return true;
            }
        }
        return false;
    }
}
