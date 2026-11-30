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

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/// Resolves the names a `ModelBuilder` recorded as written: supertypes, field types,
/// and every call site to the methods it may reach.
///
/// The model is built from parse trees, not attributed ones, so this is name
/// resolution as a reader would do it: nested types, single and on-demand imports,
/// the same package, then locals, fields, and the return types of earlier calls in a
/// chain. Precision wins over recall: a name that does not resolve to a type in the
/// tree (a JDK class, a library) produces no edge rather than a guessed one, and an
/// overloaded name links every overload of the matching arity.
final class Resolver {
    private static final int MAX_SUPER_DEPTH = 32;

    private final CodeModel model;

    Resolver(CodeModel model) {
        this.model = model;
    }

    void resolve() {
        for (CodeModel.Type t : model.types) {
            t.superType = t.extendsName == null ? null : resolveType(t.extendsName, t);
            if (t.superType == t) {
                t.superType = null;
            }
            for (String i : t.implementsNames) {
                CodeModel.Type it = resolveType(i, t);
                if (it != null && it != t) {
                    // An interface's "extends" list arrives as implementsNames too.
                    t.interfaces.add(it);
                }
            }
            if ("interface".equals(t.kind) && t.superType != null) {
                t.interfaces.add(0, t.superType);
                t.superType = null;
            }
        }
        for (CodeModel.Type t : model.types) {
            addDependency(t, t.superType);
            for (CodeModel.Type i : t.interfaces) {
                addDependency(t, i);
            }
            for (CodeModel.Field f : t.fields) {
                f.resolved = f.typeName == null ? null : resolveType(f.typeName, t);
                addDependency(t, f.resolved);
            }
            for (CodeModel.Method m : t.methods) {
                if (m.returnType != null) {
                    addDependency(t, resolveType(m.returnType, t));
                }
                for (String p : m.paramTypes) {
                    if (p != null) {
                        addDependency(t, resolveType(p, t));
                    }
                }
            }
        }
        for (CodeModel.Method m : model.methods) {
            for (CodeModel.Method s : superMethods(m)) {
                m.overrides.add(s);
            }
        }
        for (CodeModel.Method m : model.methods) {
            for (CodeModel.Call c : m.rawCalls) {
                for (CodeModel.Method target : resolveCall(c, m.owner, m)) {
                    if (target != m || !c.creation) {
                        m.calls.add(target);
                        target.callers.add(m);
                        if (!m.callLines.containsKey(target)) {
                            m.callLines.put(target, c.line);
                        }
                    }
                    addDependency(m.owner, target.owner);
                }
                if (c.creation) {
                    addDependency(m.owner, resolveType(c.receiver, m.owner));
                }
            }
        }
        for (CodeModel.Type t : model.types) {
            for (CodeModel.Call c : t.initCalls) {
                for (CodeModel.Method target : resolveCall(c, t, null)) {
                    addDependency(t, target.owner);
                }
                if (c.creation) {
                    addDependency(t, resolveType(c.receiver, t));
                }
            }
        }
    }

    private static void addDependency(CodeModel.Type from, CodeModel.Type to) {
        if (to != null && to != from && !isEnclosing(to, from)) {
            from.dependencies.add(to);
        }
    }

    private static boolean isEnclosing(CodeModel.Type outer, CodeModel.Type inner) {
        for (CodeModel.Type t = inner.outer; t != null; t = t.outer) {
            if (t == outer) {
                return true;
            }
        }
        return false;
    }

    // ------------------------------------------------------------------ types

    /// The type `written` names when it appears inside `context`, or null when it is not
    /// a type of this tree.
    CodeModel.Type resolveType(String written, CodeModel.Type context) {
        if (written == null) {
            return null;
        }
        String n = written;
        while (n.endsWith("[]")) {
            n = n.substring(0, n.length() - 2);
        }
        if (n.length() == 0 || Character.isLowerCase(n.charAt(0)) && n.indexOf('.') < 0) {
            // A primitive or a type variable cannot be lower case and dotless and be ours,
            // except by an unusual naming convention we do not try to honour.
            return null;
        }
        int dot = n.indexOf('.');
        if (dot > 0) {
            CodeModel.Type direct = model.typesByName.get(n);
            if (direct != null) {
                return direct;
            }
            CodeModel.Type head = resolveSimple(n.substring(0, dot), context);
            if (head == null) {
                return null;
            }
            return model.typesByName.get(head.qualifiedName + n.substring(dot));
        }
        return resolveSimple(n, context);
    }

    private CodeModel.Type resolveSimple(String name, CodeModel.Type context) {
        // Member types of the context, its outers and their supertypes.
        for (CodeModel.Type t = context; t != null; t = t.outer) {
            if (t.name.equals(name)) {
                return t;
            }
            CodeModel.Type member = memberType(t, name, 0);
            if (member != null) {
                return member;
            }
        }
        CodeModel.SourceFile f = context.file;
        for (String imp : f.imports) {
            if (imp.equals(name) || imp.endsWith("." + name)) {
                return model.typesByName.get(imp);
            }
        }
        CodeModel.Type samePackage = model.typesByName.get(f.pkg.length() == 0 ? name : f.pkg + "." + name);
        if (samePackage != null) {
            return samePackage;
        }
        for (String pkg : f.onDemandImports) {
            CodeModel.Type t = model.typesByName.get(pkg + "." + name);
            if (t != null) {
                return t;
            }
        }
        return null;
    }

    private CodeModel.Type memberType(CodeModel.Type t, String name, int depth) {
        if (t == null || depth > MAX_SUPER_DEPTH) {
            return null;
        }
        for (CodeModel.Type n : t.nested) {
            if (n.name.equals(name)) {
                return n;
            }
        }
        CodeModel.Type fromSuper = memberType(t.superType, name, depth + 1);
        if (fromSuper != null) {
            return fromSuper;
        }
        for (CodeModel.Type i : t.interfaces) {
            CodeModel.Type fromInterface = memberType(i, name, depth + 1);
            if (fromInterface != null) {
                return fromInterface;
            }
        }
        return null;
    }

    // ------------------------------------------------------------------ members

    /// `t` and all its supertypes, nearest first, each once.
    private static List<CodeModel.Type> hierarchy(CodeModel.Type t) {
        List<CodeModel.Type> out = new ArrayList<CodeModel.Type>();
        Set<CodeModel.Type> seen = new HashSet<CodeModel.Type>();
        collect(t, out, seen);
        return out;
    }

    private static void collect(CodeModel.Type t, List<CodeModel.Type> out, Set<CodeModel.Type> seen) {
        if (t == null || !seen.add(t) || out.size() > 256) {
            return;
        }
        out.add(t);
        collect(t.superType, out, seen);
        for (CodeModel.Type i : t.interfaces) {
            collect(i, out, seen);
        }
    }

    private static List<CodeModel.Method> superMethods(CodeModel.Method m) {
        List<CodeModel.Method> out = new ArrayList<CodeModel.Method>();
        if ("<init>".equals(m.name) || m.isStatic()) {
            return out;
        }
        List<CodeModel.Type> h = hierarchy(m.owner);
        for (int i = 1; i < h.size(); i++) {
            for (CodeModel.Method s : h.get(i).methods) {
                if (s.name.equals(m.name) && s.paramTypes.size() == m.paramTypes.size() && !s.isStatic()) {
                    out.add(s);
                }
            }
        }
        return out;
    }

    /// Methods named `name` with `argc` arguments in `t` or its supertypes; when
    /// `argc` matches none, every method of that name (a variable-arity call).
    private static List<CodeModel.Method> findMethods(CodeModel.Type t, String name, int argc) {
        List<CodeModel.Method> exact = new ArrayList<CodeModel.Method>();
        List<CodeModel.Method> any = new ArrayList<CodeModel.Method>();
        for (CodeModel.Type h : hierarchy(t)) {
            for (CodeModel.Method m : h.methods) {
                if (m.name.equals(name)) {
                    any.add(m);
                    if (m.paramTypes.size() == argc) {
                        exact.add(m);
                    }
                }
            }
            if (!exact.isEmpty()) {
                // The nearest declaration wins; an override further up is reached through
                // the `overrides` edges, not by linking every level.
                return exact;
            }
        }
        return exact.isEmpty() ? any : exact;
    }

    private CodeModel.Field findField(CodeModel.Type t, String name) {
        for (CodeModel.Type h : hierarchy(t)) {
            for (CodeModel.Field f : h.fields) {
                if (f.name.equals(name)) {
                    return f;
                }
            }
        }
        return null;
    }

    private CodeModel.Type fieldType(CodeModel.Type t, String name) {
        CodeModel.Field f = findField(t, name);
        if (f == null || f.typeName == null) {
            return null;
        }
        if (f.resolved == null) {
            f.resolved = resolveType(f.typeName, ownerOf(t, f));
        }
        return f.resolved;
    }

    private static CodeModel.Type ownerOf(CodeModel.Type t, CodeModel.Field f) {
        for (CodeModel.Type h : hierarchy(t)) {
            if (h.fields.contains(f)) {
                return h;
            }
        }
        return t;
    }

    // ------------------------------------------------------------------ calls

    private List<CodeModel.Method> resolveCall(CodeModel.Call c, CodeModel.Type context, CodeModel.Method in) {
        if (c.creation) {
            CodeModel.Type t = resolveType(c.receiver, context);
            if (t == null) {
                return new ArrayList<CodeModel.Method>();
            }
            List<CodeModel.Method> ctors = new ArrayList<CodeModel.Method>();
            for (CodeModel.Method m : t.methods) {
                if ("<init>".equals(m.name) && m.paramTypes.size() == c.argCount) {
                    ctors.add(m);
                }
            }
            return ctors;
        }
        if (c.receiver == null) {
            for (CodeModel.Type t = context; t != null; t = t.outer) {
                List<CodeModel.Method> found = findMethods(t, c.name, c.argCount);
                if (!found.isEmpty()) {
                    return found;
                }
            }
            CodeModel.Type staticOwner = staticImportOwner(c.name, context);
            return staticOwner == null ? new ArrayList<CodeModel.Method>()
                    : findMethods(staticOwner, c.name, c.argCount);
        }
        if ("super".equals(c.receiver)) {
            return context.superType == null ? new ArrayList<CodeModel.Method>()
                    : findMethods(context.superType, c.name, c.argCount);
        }
        CodeModel.Type target = typeOfChain(c.receiver, context, in);
        return target == null ? new ArrayList<CodeModel.Method>() : findMethods(target, c.name, c.argCount);
    }

    private CodeModel.Type staticImportOwner(String member, CodeModel.Type context) {
        for (String imp : context.file.staticImports) {
            int dot = imp.lastIndexOf('.');
            if (dot <= 0) {
                continue;
            }
            String last = imp.substring(dot + 1);
            if (last.equals(member) || "*".equals(last)) {
                CodeModel.Type owner = model.typesByName.get(imp.substring(0, dot));
                if (owner != null) {
                    return owner;
                }
            }
        }
        return null;
    }

    /// The type of a receiver chain such as `this`, `list`, `a.b`, `Display.getInstance()`,
    /// `new Foo` or `(Foo)`; null when any step leaves the tree.
    private CodeModel.Type typeOfChain(String chain, CodeModel.Type context, CodeModel.Method in) {
        if ("?".equals(chain)) {
            return null;
        }
        if (chain.startsWith("new ")) {
            return resolveType(chain.substring(4), context);
        }
        if (chain.startsWith("(") && chain.endsWith(")")) {
            return resolveType(chain.substring(1, chain.length() - 1), context);
        }
        List<String> steps = splitChain(chain);
        CodeModel.Type current = null;
        int i = 0;
        String first = steps.get(0);
        if ("this".equals(first)) {
            current = context;
            i = 1;
        } else if (first.endsWith("()")) {
            current = returnTypeOf(context, first.substring(0, first.length() - 2), true);
            i = 1;
        } else {
            String local = in == null ? null : in.locals.get(first);
            if (local != null) {
                current = resolveType(local, context);
                i = 1;
            } else {
                for (CodeModel.Type t = context; t != null && current == null; t = t.outer) {
                    current = fieldType(t, first);
                }
                if (current != null) {
                    i = 1;
                } else {
                    // A type name, possibly qualified: take the longest prefix that is one.
                    StringBuilder name = new StringBuilder();
                    for (int k = 0; k < steps.size() && !steps.get(k).endsWith("()"); k++) {
                        if (k > 0) {
                            name.append('.');
                        }
                        name.append(steps.get(k));
                        CodeModel.Type t = resolveType(name.toString(), context);
                        if (t != null) {
                            current = t;
                            i = k + 1;
                        }
                    }
                }
            }
            if (current == null) {
                return null;
            }
        }
        for (; i < steps.size() && current != null; i++) {
            String s = steps.get(i);
            if (s.endsWith("()")) {
                current = returnTypeOf(current, s.substring(0, s.length() - 2), false);
            } else {
                CodeModel.Type ft = fieldType(current, s);
                current = ft != null ? ft : memberType(current, s, 0);
            }
        }
        return current;
    }

    private CodeModel.Type returnTypeOf(CodeModel.Type t, String method, boolean searchOuters) {
        for (CodeModel.Type c = t; c != null; c = searchOuters ? c.outer : null) {
            for (CodeModel.Type h : hierarchy(c)) {
                for (CodeModel.Method m : h.methods) {
                    if (m.name.equals(method) && m.returnType != null) {
                        return resolveType(m.returnType, h);
                    }
                }
            }
        }
        return null;
    }

    /// Splits `a.b().c` into `a`, `b()`, `c`.
    private static List<String> splitChain(String chain) {
        List<String> out = new ArrayList<String>();
        int start = 0;
        for (int i = 0; i <= chain.length(); i++) {
            if (i == chain.length() || chain.charAt(i) == '.') {
                if (i > start) {
                    out.add(chain.substring(start, i));
                }
                start = i + 1;
            }
        }
        return out;
    }
}
