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
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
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
/// under it), anything else is one class plus its `$` inner classes. A class entry may
/// instead name members, `java.util.ArrayList#<init>#add#size`: then only those names
/// (every overload) are bound, on that class and on the supertypes it inherits them from,
/// plus overrides of them below. The class keeps its `class` row either way, and its
/// other members stay unbound -- the member form is what keeps a macro library's
/// `java.util` surface from pinning every method of every collection.
public final class InterpHostScope {
    private static String[] entries;
    private static Set<String> closure;
    /// Member grants: class name (mangled) -> member names, for member-form entries,
    /// propagated to the supertypes that declare an inherited member.
    private static Map<String, Set<String>> grants;

    private InterpHostScope() {
    }

    /// Sets the scope from a comma separated list, or clears it for null or blank.
    ///
    /// #### Parameters
    ///
    /// - `list`: the entries, or null
    public static void setClasses(String list) {
        closure = null;
        grants = null;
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
        if (e.length() == 0 || e.indexOf('#') >= 0) {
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
        Map<String, Set<String>> g = new HashMap<String, Set<String>>();
        for (ByteCodeClass bc : classes) {
            String n = jvmName(bc);
            if (matches(n)) {
                addWithSupertypes(bc, c);
            }
            String dotted = n.replace('/', '.');
            for (String e : entries) {
                int hash = e.indexOf('#');
                if (hash > 0 && e.charAt(0) != '-' && dotted.equals(e.substring(0, hash))) {
                    grantMembers(bc, e.substring(hash + 1), g);
                }
            }
        }
        closure = c;
        grants = g;
    }

    private static void grantMembers(ByteCodeClass bc, String names, Map<String, Set<String>> g) {
        int start = 0;
        while (start <= names.length()) {
            int end = names.indexOf('#', start);
            if (end < 0) {
                end = names.length();
            }
            String name = names.substring(start, end);
            if (name.length() > 0) {
                String m = "<init>".equals(name) ? "__INIT__" : name;
                grant(bc, m, g, new HashSet<String>(), !"__INIT__".equals(m));
            }
            start = end + 1;
        }
    }

    /// Grants `name` on `bc`, and -- for an inherited member -- on every supertype that
    /// declares it, since the interpreter resolves a call by walking up from the class it
    /// names and lands on the declaring class's binding.
    private static void grant(ByteCodeClass bc, String name, Map<String, Set<String>> g, Set<String> seen,
            boolean upward) {
        if (!seen.add(bc.getClsName())) {
            return;
        }
        Set<String> s = g.get(bc.getClsName());
        if (s == null) {
            s = new HashSet<String>();
            g.put(bc.getClsName(), s);
        }
        s.add(name);
        if (upward) {
            for (ByteCodeClass p : parentsOf(bc)) {
                grant(p, name, g, seen, true);
            }
        }
    }

    private static boolean granted(ByteCodeClass bc, String name) {
        Map<String, Set<String>> g = grants;
        if (g == null) {
            return false;
        }
        Set<String> s = g.get(bc.getClsName());
        return s != null && s.contains(name);
    }

    private static boolean wholeInScope(ByteCodeClass bc) {
        Set<String> c = closure;
        return c != null && c.contains(bc.getClsName());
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
        if (wholeInScope(bc)) {
            return true;
        }
        Map<String, Set<String>> g = grants;
        return g != null && g.containsKey(bc.getClsName());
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
        if (wholeInScope(owner) || granted(owner, m.getMethodName())) {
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
            // thousands of thunks, each pinning a body the cull would remove. They are
            // not needed: Object's own thunk calls virtual_java_lang_Object_*, which
            // dispatches through the receiver's vtable, so an unscoped object a macro
            // holds as a bare Object still answers with its own override
            // (InterpHostScopeTest pins that the thunk is virtual).
            if ("java_lang_Object".equals(p.getClsName())) {
                continue;
            }
            if (wholeInScope(p) || granted(p, name)) {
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
