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

package com.codename1.tools.translator;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/// The scoped form of an interp-host build: the interpreter may call only the host
/// classes the `cn1.interpHostClasses` property names (the `ios.interpHostClasses` build
/// hint), instead of every method in the app.
///
/// A full interp-host build (`cn1.interpHost=true`) keeps every class and emits an invoke
/// thunk, a field table and symbol-table rows for every method, because a pushed program
/// may call anything. An application that embeds an interpreter for a narrow purpose --
/// macros that see a small facade -- pays for all of that and uses a sliver of it. In
/// scoped form:
///
/// - dead code elimination runs as usual, with the scoped classes as extra roots;
/// - thunks, field tables and `method`/`field`/`sfield`/`vtable` sidecar rows exist only
///   for a method of a scoped class, or an override of one (dispatch from interpreted
///   code walks up from the receiver's real class, so an override in an unscoped subclass
///   must stay callable or the walk would silently reach the parent's body);
/// - every retained class keeps its `class` row, so a type still resolves and a call to an
///   unscoped member fails in the linker with `NoSuchMethodError` instead of crashing.
///
/// The scope is closed over supertypes: a scoped class's inherited methods (and
/// `java.lang.Object`'s) are callable through it.
///
/// Entry syntax, comma separated, dotted names: `pkg.` is a package prefix (every class
/// under it), anything else is one class plus its `$` inner classes.
public final class InterpHostScope {
    private static String[] entries;
    private static Set<String> closure;

    private InterpHostScope() {
    }

    /// Sets the scope from a comma separated list, or clears it for null or blank.
    ///
    /// #### Parameters
    ///
    /// - `list`: the entries, or null
    public static void setClasses(String list) {
        closure = null;
        entries = null;
        if (list == null) {
            return;
        }
        List<String> out = new ArrayList<String>();
        int start = 0;
        while (start <= list.length()) {
            int comma = list.indexOf(',', start);
            if (comma < 0) {
                comma = list.length();
            }
            String e = list.substring(start, comma).trim().replace('/', '.');
            if (e.length() > 0) {
                out.add(e);
            }
            start = comma + 1;
        }
        if (!out.isEmpty()) {
            entries = out.toArray(new String[out.size()]);
        }
    }

    /// True when a class list restricts the interp-host surface.
    ///
    /// #### Returns
    ///
    /// whether the scoped form is active
    public static boolean isScoped() {
        return entries != null;
    }

    static boolean matches(String name) {
        if (entries == null || name == null) {
            return false;
        }
        String dotted = name.replace('/', '.');
        boolean in = false;
        for (String e : entries) {
            if (e.charAt(0) == '-') {
                if (matchesEntry(dotted, e.substring(1))) {
                    return false;
                }
            } else if (!in && matchesEntry(dotted, e)) {
                in = true;
            }
        }
        return in;
    }

    /// A trailing `.` names the classes directly in that package, never a subpackage:
    /// `java.util.` is not `java.util.concurrent.`. Anything else names one class and
    /// its nested classes.
    private static boolean matchesEntry(String dotted, String e) {
        if (e.length() == 0) {
            return false;
        }
        if (e.charAt(e.length() - 1) == '.') {
            return dotted.startsWith(e) && dotted.indexOf('.', e.length()) < 0;
        }
        return dotted.equals(e) || dotted.startsWith(e + "$");
    }

    /// Computes the closure (named classes plus all their supertypes) over the parsed
    /// classes. Called once the class list is final, before anything is marked.
    static void prepare(List<ByteCodeClass> classes) {
        if (entries == null) {
            closure = null;
            return;
        }
        Set<String> c = new HashSet<String>();
        for (ByteCodeClass bc : classes) {
            if (matches(jvmName(bc))) {
                addWithSupertypes(bc, c);
            }
        }
        closure = c;
    }

    private static void addWithSupertypes(ByteCodeClass bc, Set<String> c) {
        if (bc == null || !c.add(bc.getClsName())) {
            return;
        }
        for (ByteCodeClass p : parentsOf(bc)) {
            addWithSupertypes(p, c);
        }
    }

    private static List<ByteCodeClass> parentsOf(ByteCodeClass bc) {
        List<ByteCodeClass> parents = new ArrayList<ByteCodeClass>();
        if (bc.getBaseClass() != null) {
            ByteCodeClass p = Parser.getClassObject(mangle(bc.getBaseClass()));
            if (p != null) {
                parents.add(p);
            }
        }
        List<String> ifaces = bc.getBaseInterfaces();
        if (ifaces != null) {
            for (String i : ifaces) {
                ByteCodeClass p = Parser.getClassObject(mangle(i));
                if (p != null) {
                    parents.add(p);
                }
            }
        }
        return parents;
    }

    private static String mangle(String n) {
        return n.replace('/', '_').replace('$', '_').replace('-', '_');
    }

    static String jvmName(ByteCodeClass bc) {
        String n = bc.getOriginalClassName();
        return n == null || n.length() == 0 ? bc.getClsName().replace('_', '/') : n;
    }

    /// Whether the interpreter may reach this class's members. Always true outside the
    /// scoped form.
    ///
    /// #### Parameters
    ///
    /// - `bc`: the class
    ///
    /// #### Returns
    ///
    /// whether the class is in the closure
    public static boolean classInScope(ByteCodeClass bc) {
        if (entries == null) {
            return true;
        }
        Set<String> c = closure;
        return c != null && c.contains(bc.getClsName());
    }

    /// Whether this method gets an invoke thunk and a `method` row: it is declared by a
    /// scoped class, or it overrides a virtual method one declares.
    ///
    /// #### Parameters
    ///
    /// - `owner`: the declaring class
    /// - `m`: the method
    ///
    /// #### Returns
    ///
    /// whether interpreted code may call it
    public static boolean methodInScope(ByteCodeClass owner, BytecodeMethod m) {
        if (entries == null) {
            return true;
        }
        // Interpreted code lives in a package of its own, so it can reach a public
        // member, or a protected one of a class it extends -- never a private or
        // package-private one. Binding those only cost a thunk each.
        if (m.isPrivate() || m.isPackagePrivate()) {
            return false;
        }
        if (classInScope(owner)) {
            return true;
        }
        if (m.isStatic() || m.isConstructor()) {
            return false;
        }
        return declaredAbove(owner, m.getMethodName(), m.getSignature(), new HashSet<String>());
    }

    /// Whether the method cull must keep `m` alive in a scoped build: the interpreter
    /// calls it by name, through its thunk, where no call graph can see it. A full
    /// interp-host build runs without the cull, so this is false there.
    ///
    /// #### Parameters
    ///
    /// - `owner`: the declaring class
    /// - `m`: the method
    ///
    /// #### Returns
    ///
    /// true for a bound method with a body
    public static boolean isBoundRoot(ByteCodeClass owner, BytecodeMethod m) {
        if (entries == null || m.isAbstract()) {
            return false;
        }
        String n = m.getMethodName();
        if ("__CLINIT__".equals(n)) {
            return false;
        }
        if (m.isConstructor() && (owner.isIsInterface() || owner.isIsAbstract())) {
            return false;
        }
        return methodInScope(owner, m);
    }

    private static boolean declaredAbove(ByteCodeClass bc, String name, String sig, Set<String> seen) {
        for (ByteCodeClass p : parentsOf(bc)) {
            if (!seen.add(p.getClsName())) {
                continue;
            }
            // java.lang.Object is above every class, so counting it would bind the
            // toString/equals/hashCode override of every class in the application --
            // thousands of thunks, each pinning a body the cull would remove. A receiver
            // reaches interpreted code only through a scoped type, whose own overrides
            // are bound; one typed as a bare Object answers with Object's body.
            if ("java_lang_Object".equals(p.getClsName())) {
                continue;
            }
            if (classInScope(p)) {
                for (BytecodeMethod pm : p.getMethods()) {
                    if (!pm.isPrivate() && !pm.isPackagePrivate() && name.equals(pm.getMethodName()) && sig.equals(pm.getSignature())) {
                        return true;
                    }
                }
            }
            if (declaredAbove(p, name, sig, seen)) {
                return true;
            }
        }
        return false;
    }
}
