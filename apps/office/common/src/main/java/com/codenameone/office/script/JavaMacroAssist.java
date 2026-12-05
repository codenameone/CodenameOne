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
package com.codenameone.office.script;

import com.codename1.ui.CodeCompletion;

import java.io.IOException;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/// Completion for Java macros, read from the same allow-listed stub classes the
/// macro compiler compiles against: what it offers is exactly what compiles.
///
/// A member list comes from the class file of the receiver's type, walking up
/// the superclasses and interfaces. The receiver's type is `office`'s facade,
/// a local's declared type, or for `var` the type of its initializer (`new T(`,
/// a string literal, or a call on a typed receiver whose descriptor names the
/// return type).
final class JavaMacroAssist {
    static final String[] KEYWORDS = {"boolean", "break", "case", "catch", "char", "class", "continue",
        "default", "do", "double", "else", "false", "final", "finally", "float", "for", "if", "instanceof",
        "int", "long", "new", "null", "return", "static", "switch", "this", "throw", "true", "try", "var",
        "void", "while"};

    /// Simple names a macro can use without an import: `java.lang` and the default `java.util.*`.
    private static final String[] PACKAGES = {"java/lang/", "java/util/", "java/util/function/"};

    private JavaMacroAssist() {
    }

    static List<CodeCompletion> complete(String code, int cursor) {
        int end = Math.max(0, Math.min(cursor, code.length()));
        int start = end;
        while (start > 0 && Character.isJavaIdentifierPart(code.charAt(start - 1))) {
            start--;
        }
        String prefix = code.substring(start, end);
        List<CodeCompletion> out = new ArrayList<CodeCompletion>();
        if (start > 0 && code.charAt(start - 1) == '.') {
            String type = receiverType(code, start - 1, 0);
            if (type != null) {
                Set<String> seen = new LinkedHashSet<String>();
                addMembers(type, prefix, out, seen, 0);
            }
            return out;
        }
        if (prefix.length() == 0) {
            return out;
        }
        for (String k : KEYWORDS) {
            if (k.startsWith(prefix) && !k.equals(prefix)) {
                out.add(new CodeCompletion(k).setType("keyword"));
            }
        }
        if ("office".startsWith(prefix) && !"office".equals(prefix)) {
            out.add(new CodeCompletion("office").setType("variable").setDetail("Office"));
        }
        return out;
    }

    /// The internal name of the expression ending just before `dot`, or null.
    static String receiverType(String code, int dot, int depth) {
        if (depth > 8 || dot <= 0) {
            return null;
        }
        int e = dot;
        if (code.charAt(e - 1) == ')') {
            // a call: find its name, then its receiver, then the method's return type
            int open = matchOpen(code, e - 1);
            if (open <= 0) {
                return null;
            }
            int ne = open;
            int ns = ne;
            while (ns > 0 && Character.isJavaIdentifierPart(code.charAt(ns - 1))) {
                ns--;
            }
            if (ns == ne || ns == 0 || code.charAt(ns - 1) != '.') {
                return null;
            }
            String owner = receiverType(code, ns - 1, depth + 1);
            return owner == null ? null : returnType(owner, code.substring(ns, ne), 0);
        }
        if (code.charAt(e - 1) == '"') {
            return "java/lang/String";
        }
        int s = e;
        while (s > 0 && Character.isJavaIdentifierPart(code.charAt(s - 1))) {
            s--;
        }
        if (s == e) {
            return null;
        }
        String word = code.substring(s, e);
        if ("office".equals(word)) {
            return "office/Office";
        }
        String declared = declaredType(code, word, s, depth);
        if (declared != null) {
            return declared;
        }
        // a class name used statically: Math.max, Integer.parseInt
        return resolve(word);
    }

    /// The type a local was declared with, searching backwards from `before`.
    private static String declaredType(String code, String var, int before, int depth) {
        int at = before;
        while (at > 0) {
            int i = code.lastIndexOf(var, at - 1);
            if (i < 0) {
                return null;
            }
            at = i;
            int after = i + var.length();
            if (i > 0 && Character.isJavaIdentifierPart(code.charAt(i - 1))
                    || after < code.length() && Character.isJavaIdentifierPart(code.charAt(after))) {
                continue;
            }
            // the word before it, skipping generics and array brackets
            int t = i;
            while (t > 0 && code.charAt(t - 1) == ' ') {
                t--;
            }
            int te = t;
            if (te > 0 && code.charAt(te - 1) == '>') {
                int lvl = 0;
                while (te > 0) {
                    char c = code.charAt(te - 1);
                    te--;
                    if (c == '>') {
                        lvl++;
                    } else if (c == '<') {
                        lvl--;
                        if (lvl == 0) {
                            break;
                        }
                    }
                }
            }
            int ts = te;
            while (ts > 0 && Character.isJavaIdentifierPart(code.charAt(ts - 1))) {
                ts--;
            }
            if (ts == te) {
                continue;
            }
            String type = code.substring(ts, te);
            if ("var".equals(type)) {
                int eq = after;
                while (eq < code.length() && code.charAt(eq) == ' ') {
                    eq++;
                }
                if (eq >= code.length() || code.charAt(eq) != '=') {
                    return null;
                }
                int semi = code.indexOf(';', eq);
                if (semi < 0) {
                    return null;
                }
                String init = code.substring(eq + 1, semi).trim();
                if (init.startsWith("new ")) {
                    int k = 4;
                    while (k < init.length() && Character.isJavaIdentifierPart(init.charAt(k))) {
                        k++;
                    }
                    return resolve(init.substring(4, k));
                }
                int last = semi;
                while (last > eq + 1 && code.charAt(last - 1) == ' ') {
                    last--;
                }
                return receiverType(code, last, depth + 1);
            }
            String r = resolve(type);
            if (r != null) {
                return r;
            }
        }
        return null;
    }

    private static int matchOpen(String code, int close) {
        int lvl = 0;
        for (int i = close; i >= 0; i--) {
            char c = code.charAt(i);
            if (c == ')') {
                lvl++;
            } else if (c == '(') {
                lvl--;
                if (lvl == 0) {
                    return i;
                }
            }
        }
        return -1;
    }

    /// The internal name of a simple class name the macro can see, or null.
    static String resolve(String simple) {
        if (simple.length() == 0 || !Character.isUpperCase(simple.charAt(0))) {
            return null;
        }
        if ("Office".equals(simple)) {
            return "office/Office";
        }
        for (String p : PACKAGES) {
            if (classFile(p + simple) != null) {
                return p + simple;
            }
        }
        return null;
    }

    private static Stub classFile(String internalName) {
        try {
            byte[] b = JavaMacros.library(null).classBytes(internalName);
            return b == null ? null : Stub.parse(b);
        } catch (IOException ex) {
            return null;
        }
    }

    private static String returnType(String owner, String method, int depth) {
        Stub s = classFile(owner);
        if (s == null || depth > 10) {
            return null;
        }
        for (String[] m : s.methods) {
            if (m[0].equals(method)) {
                String d = m[1];
                String ret = d.substring(d.indexOf(')') + 1);
                return ret.startsWith("L") ? ret.substring(1, ret.length() - 1) : null;
            }
        }
        for (String sup : s.supers) {
            String r = returnType(sup, method, depth + 1);
            if (r != null) {
                return r;
            }
        }
        return null;
    }

    private static void addMembers(String type, String prefix, List<CodeCompletion> out, Set<String> seen,
                                   int depth) {
        Stub s = classFile(type);
        if (s == null || depth > 10) {
            return;
        }
        String detail = type.substring(type.lastIndexOf('/') + 1);
        for (String[] m : s.methods) {
            if (m[0].startsWith(prefix) && m[0].charAt(0) != '<' && seen.add(m[0] + "()")) {
                out.add(new CodeCompletion(m[0] + "()", m[0] + "(").setType("function").setDetail(detail));
            }
        }
        for (String f : s.fields) {
            if (f.startsWith(prefix) && seen.add(f)) {
                out.add(new CodeCompletion(f).setType("property").setDetail(detail));
            }
        }
        for (String sup : s.supers) {
            addMembers(sup, prefix, out, seen, depth + 1);
        }
    }

    /// The public members of a class file: a minimal reader of the constant pool,
    /// fields and methods, which is all completion needs.
    static final class Stub {
        final List<String[]> methods = new ArrayList<String[]>();
        final List<String> fields = new ArrayList<String>();
        final List<String> supers = new ArrayList<String>();

        static Stub parse(byte[] b) {
            Stub out = new Stub();
            int[] pos = {8};
            int n = u2(b, pos);
            String[] utf = new String[n];
            int[] classRef = new int[n];
            for (int i = 1; i < n; i++) {
                int tag = b[pos[0]++] & 0xff;
                switch (tag) {
                    case 1: {
                        int len = u2(b, pos);
                        StringBuilder sb = new StringBuilder(len);
                        for (int k = 0; k < len; k++) {
                            sb.append((char) (b[pos[0] + k] & 0xff));
                        }
                        utf[i] = sb.toString();
                        pos[0] += len;
                        break;
                    }
                    case 7:
                        classRef[i] = u2(b, pos);
                        break;
                    case 8: case 16: case 19: case 20:
                        pos[0] += 2;
                        break;
                    case 15:
                        pos[0] += 3;
                        break;
                    case 5: case 6:
                        pos[0] += 8;
                        i++;
                        break;
                    default:
                        pos[0] += 4;
                        break;
                }
            }
            pos[0] += 4; // access, this
            int sup = u2(b, pos);
            if (sup != 0) {
                out.supers.add(utf[classRef[sup]]);
            }
            int ic = u2(b, pos);
            for (int i = 0; i < ic; i++) {
                out.supers.add(utf[classRef[u2(b, pos)]]);
            }
            int fc = u2(b, pos);
            for (int i = 0; i < fc; i++) {
                int acc = u2(b, pos);
                String name = utf[u2(b, pos)];
                pos[0] += 2;
                skipAttributes(b, pos);
                if ((acc & 1) != 0) {
                    out.fields.add(name);
                }
            }
            int mc = u2(b, pos);
            for (int i = 0; i < mc; i++) {
                int acc = u2(b, pos);
                String name = utf[u2(b, pos)];
                String desc = utf[u2(b, pos)];
                skipAttributes(b, pos);
                if ((acc & 1) != 0) {
                    out.methods.add(new String[] {name, desc});
                }
            }
            return out;
        }

        private static void skipAttributes(byte[] b, int[] pos) {
            int ac = u2(b, pos);
            for (int a = 0; a < ac; a++) {
                pos[0] += 2;
                int len = ((b[pos[0]] & 0xff) << 24) | ((b[pos[0] + 1] & 0xff) << 16)
                        | ((b[pos[0] + 2] & 0xff) << 8) | (b[pos[0] + 3] & 0xff);
                pos[0] += 4 + len;
            }
        }

        private static int u2(byte[] b, int[] pos) {
            int v = ((b[pos[0]] & 0xff) << 8) | (b[pos[0] + 1] & 0xff);
            pos[0] += 2;
            return v;
        }
    }
}
