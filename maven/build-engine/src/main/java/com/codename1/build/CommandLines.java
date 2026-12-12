/*
 * Copyright (c) 2012, Codename One and/or its affiliates. All rights reserved.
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
package com.codename1.build;

import java.util.ArrayList;
import java.util.List;

/// The `cn1.backend.args` and `cn1.backend.jvmArgs` command lines, split the
/// same way by the Maven and the Gradle plugin.
public final class CommandLines {
    private CommandLines() {
    }

    /// Splits a command line as a POSIX shell does: on whitespace, with
    /// single quotes taken literally, double quotes and backslashes escaping,
    /// and a backslash before a newline removing both. Unlike a shell, an
    /// unquoted backslash escapes only a quote, a backslash or whitespace and
    /// is otherwise kept, so a Windows path such as `C:\libs\native` passes
    /// through as written, as it did when these properties split on spaces. `cn1 run -- ...` quotes
    /// each argument this way, so one holding a space or a quote reaches the
    /// program whole.
    public static List<String> split(String s) {
        List<String> out = new ArrayList<String>();
        StringBuilder word = new StringBuilder();
        boolean inWord = false;
        char quote = 0;
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (quote == '\'') {
                if (c == '\'') {
                    quote = 0;
                } else {
                    word.append(c);
                }
            } else if (c == '\\' && quote != '"' && i + 1 < s.length() && s.charAt(i + 1) == '\n') {
                i++;
            } else if (c == '\\' && i + 1 < s.length() && (quote == 0 ? "'\"\\ \t".indexOf(s.charAt(i + 1)) >= 0
                    : "\"\\$`".indexOf(s.charAt(i + 1)) >= 0)) {
                word.append(s.charAt(++i));
                inWord = true;
            } else if (quote == '"') {
                if (c == '"') {
                    quote = 0;
                } else {
                    word.append(c);
                }
            } else if (c == '\'' || c == '"') {
                quote = c;
                inWord = true;
            } else if (Character.isWhitespace(c)) {
                if (inWord) {
                    out.add(word.toString());
                    word.setLength(0);
                    inWord = false;
                }
            } else {
                word.append(c);
                inWord = true;
            }
        }
        if (inWord) {
            out.add(word.toString());
        }
        return out;
    }
}
