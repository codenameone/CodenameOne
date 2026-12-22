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

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.Locale;

/// Writes the table of Unicode character names the parser resolves `\N{...}`
/// escapes from, at build time, from the building JDK's `Character.getName`.
///
/// The parser runs on a device too (Codename One Instant), whose class library
/// has no `Character.getName`, so it reads this table as a resource instead of
/// asking the JDK. One line per character, `<hex code point> <name>`, first
/// code point first. Names the JDK makes up by algorithm (`CJK UNIFIED
/// IDEOGRAPHS 4E00`: block name and code point) are left out: Python spells
/// those differently (`CJK UNIFIED IDEOGRAPH-4E00`) and the parser computes
/// them itself, so the JDK's spelling was never a name Python accepts.
public final class UnicodeNameTable {
    private UnicodeNameTable() {
    }

    /// `args[0]` is the file to write.
    public static void main(String[] args) throws IOException {
        StringBuilder b = new StringBuilder();
        for (int cp = 0; cp <= Character.MAX_CODE_POINT; cp++) {
            String n = Character.getName(cp);
            if (n == null || n.endsWith(" " + Integer.toHexString(cp).toUpperCase(Locale.ROOT))) {
                continue;
            }
            b.append(Integer.toHexString(cp)).append(' ').append(n).append('\n');
        }
        File out = new File(args[0]);
        File dir = out.getParentFile();
        if (dir != null && !dir.isDirectory() && !dir.mkdirs()) {
            throw new IOException("cannot create " + dir);
        }
        Files.write(out.toPath(), b.toString().getBytes(StandardCharsets.US_ASCII));
    }
}
