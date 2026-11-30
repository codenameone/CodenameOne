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
package com.codename1.tools.codemodel;

import java.util.HashMap;
import java.util.Map;

/// Finds function definitions in C, C++ and Objective-C sources, and links each one
/// whose name is a ParparVM native name to the Java `native` method it implements.
///
/// ParparVM spells a native `pkg_Class_method__args_R_ret`
/// (`com_codename1_impl_ios_IOSNative_isBiometricsSupported___R_boolean`): the part
/// before the `__` that opens the argument list is the owner's qualified name and the
/// method name joined by `_`. That prefix is all the link needs; checking the rest is
/// `NativeSignatureVerifier`'s job.
///
/// This is a scanner, not a parser: a definition is a name and a parenthesised list
/// followed by a `{` at file level (or an Objective-C method line), with comments and
/// literals skipped. It finds what a reviewer navigates to and nothing more.
final class NativeIndexer {
    private static final int ACC_NATIVE = 0x0100;

    private NativeIndexer() {
    }

    static boolean handles(String language) {
        return "c".equals(language) || "cpp".equals(language) || "objc".equals(language);
    }

    static void add(CodeModel model, CodeModel.SourceFile file, String text) {
        int n = text.length();
        int depth = 0;
        int line = 1;
        // Start of the current top-level declaration, as a candidate header.
        StringBuilder header = new StringBuilder();
        int headerLine = 1;
        int openLine = 0;
        String openName = null;
        int i = 0;
        while (i < n) {
            char c = text.charAt(i);
            if (c == '\n') {
                line++;
                if (depth == 0) {
                    header.append(' ');
                }
                i++;
                continue;
            }
            if (c == '/' && i + 1 < n && text.charAt(i + 1) == '/') {
                while (i < n && text.charAt(i) != '\n') {
                    i++;
                }
                continue;
            }
            if (c == '/' && i + 1 < n && text.charAt(i + 1) == '*') {
                int close = text.indexOf("*/", i + 2);
                int stop = close < 0 ? n : close + 2;
                for (int k = i; k < stop; k++) {
                    if (text.charAt(k) == '\n') {
                        line++;
                    }
                }
                i = stop;
                continue;
            }
            if (c == '"' || c == '\'') {
                int k = i + 1;
                while (k < n && text.charAt(k) != c && text.charAt(k) != '\n') {
                    k += text.charAt(k) == '\\' ? 2 : 1;
                }
                i = Math.min(n, k + 1);
                continue;
            }
            if (depth == 0 && (c == '#' || c == '@' && header.toString().trim().length() == 0)) {
                // A preprocessor line, or an Objective-C directive line (@implementation,
                // @end), is never part of a definition's header.
                while (i < n && text.charAt(i) != '\n') {
                    i++;
                }
                header.setLength(0);
                continue;
            }
            if (c == '{') {
                if (depth == 0) {
                    openName = definitionName(header.toString());
                    openLine = headerLine;
                }
                depth++;
            } else if (c == '}') {
                depth = Math.max(0, depth - 1);
                if (depth == 0) {
                    if (openName != null) {
                        model.natives.add(new CodeModel.NativeFunction(openName, file, openLine, line));
                    }
                    openName = null;
                    header.setLength(0);
                }
            } else if (depth == 0) {
                if (c == ';') {
                    header.setLength(0);
                } else {
                    if (header.toString().trim().length() == 0 && !Character.isWhitespace(c)) {
                        headerLine = line;
                        header.setLength(0);
                    }
                    header.append(c);
                }
            }
            i++;
        }
    }

    /// The function or method a header such as `static int foo(int a)` or
    /// `- (void)viewDidLoad` defines, or null for a struct, enum, block or `@implementation`.
    static String definitionName(String header) {
        String h = header.trim();
        if (h.length() == 0) {
            return null;
        }
        if (h.startsWith("-") || h.startsWith("+")) {
            int close = h.indexOf(')');
            String rest = close < 0 ? h.substring(1) : h.substring(close + 1);
            StringBuilder sel = new StringBuilder();
            for (String part : rest.trim().split("\\s+")) {
                int colon = part.indexOf(':');
                if (colon >= 0) {
                    sel.append(part, 0, colon + 1);
                } else if (sel.length() == 0) {
                    sel.append(part);
                    break;
                }
            }
            return sel.length() == 0 ? null : h.charAt(0) + sel.toString();
        }
        int paren = h.indexOf('(');
        if (paren <= 0 || h.startsWith("@") || h.contains("=")) {
            return null;
        }
        int end = paren;
        while (end > 0 && Character.isWhitespace(h.charAt(end - 1))) {
            end--;
        }
        int start = end;
        while (start > 0 && (Character.isLetterOrDigit(h.charAt(start - 1)) || h.charAt(start - 1) == '_'
                || h.charAt(start - 1) == ':')) {
            start--;
        }
        if (start == end) {
            return null;
        }
        String name = h.substring(start, end);
        if ("if".equals(name) || "while".equals(name) || "for".equals(name) || "switch".equals(name)
                || "sizeof".equals(name)) {
            return null;
        }
        return name;
    }

    /// Links ParparVM-named natives to their Java methods.
    static void linkToJava(CodeModel model) {
        Map<String, CodeModel.Method> javaNatives = new HashMap<String, CodeModel.Method>();
        for (CodeModel.Method m : model.methods) {
            if ((m.modifiers & ACC_NATIVE) != 0) {
                javaNatives.put(m.owner.qualifiedName.replace('.', '_') + "_" + m.name, m);
            }
        }
        if (javaNatives.isEmpty()) {
            return;
        }
        for (CodeModel.NativeFunction f : model.natives) {
            int args = f.name.indexOf("__");
            if (args > 0) {
                f.javaMethod = javaNatives.get(f.name.substring(0, args));
            }
        }
    }
}
