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
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/// The indexed form of a source tree: its files, the Java types and members declared
/// in them, the calls between members and, when a base revision was given, what the
/// branch changed and what those changes reach.
///
/// Built by `ModelBuilder` and `Resolver`, annotated by `GitChanges` and `Impact`, and
/// written by `toJson`, which is the visualizer's (and an LLM's) only view of it.
public final class CodeModel {
    /// Format version of the JSON, bumped on an incompatible change.
    static final int FORMAT = 1;

    final String root;
    String layout = "generic";
    final List<SourceFile> files = new ArrayList<SourceFile>();
    final List<Type> types = new ArrayList<Type>();
    final List<Method> methods = new ArrayList<Method>();
    final Map<String, Type> typesByName = new HashMap<String, Type>();
    final Map<String, SourceFile> filesByPath = new HashMap<String, SourceFile>();
    /// The base revision's text of each changed Java file that existed there, by model path.
    final Map<String, String> baseText = new HashMap<String, String>();
    /// Native functions (Objective-C, C, C++), with the Java native they implement.
    final List<NativeFunction> natives = new ArrayList<NativeFunction>();
    GitInfo git;
    /// Which commit wrote each line; null without a base.
    Commits commits;
    final List<Removed> removed = new ArrayList<Removed>();
    /// The reviewer's approvals; null without a base.
    Approvals approvals;

    CodeModel(String root) {
        this.root = root;
        this.git = null;
    }

    /// The root directory the paths are relative to.
    public String getRoot() {
        return root;
    }

    /// Number of indexed files.
    public int getFileCount() {
        return files.size();
    }

    /// Number of Java types.
    public int getTypeCount() {
        return types.size();
    }

    /// Number of Java methods and constructors.
    public int getMethodCount() {
        return methods.size();
    }

    SourceFile addFile(String path, String language) {
        SourceFile f = new SourceFile(files.size(), path, language);
        files.add(f);
        filesByPath.put(path, f);
        return f;
    }

    /// One file of the tree.
    static final class SourceFile {
        final int id;
        final String path;
        final String language;
        String module = "";
        boolean test;
        int lines;
        int codeLines;
        String pkg = "";
        final List<String> imports = new ArrayList<String>();
        final List<String> onDemandImports = new ArrayList<String>();
        final List<String> staticImports = new ArrayList<String>();
        final List<Type> types = new ArrayList<Type>();
        /// Set by `GitChanges`: `A`dded, `M`odified, `R`enamed; null when unchanged.
        String change;
        int added;
        int deleted;
        /// New-side line ranges the branch added or changed, as `[start, end]` pairs.
        final List<int[]> changedRanges = new ArrayList<int[]>();
        /// The `-U0` hunks in file order, as `[oldStart, oldCount, newStart, newCount]`.
        final List<int[]> hunks = new ArrayList<int[]>();

        SourceFile(int id, String path, String language) {
            this.id = id;
            this.path = path;
            this.language = language;
        }

        boolean touches(int start, int end) {
            for (int[] r : changedRanges) {
                if (r[0] <= end && r[1] >= start) {
                    return true;
                }
            }
            return false;
        }

        /// Where a base-revision line sits now, or 0 when the branch deleted or rewrote it.
        /// The hunks are `-U0`, so every line outside them survived, shifted.
        int newLineOf(int oldLine) {
            int delta = 0;
            for (int[] h : hunks) {
                if (h[1] == 0 ? oldLine <= h[0] : oldLine < h[0]) {
                    break;
                }
                if (h[1] > 0 && oldLine < h[0] + h[1]) {
                    return 0;
                }
                delta += h[3] - h[1];
            }
            return oldLine + delta;
        }
    }

    /// A Java class, interface, enum, record or annotation type.
    static final class Type {
        int id;
        final String name;
        final String qualifiedName;
        final String kind;
        final int modifiers;
        final SourceFile file;
        final int line;
        final int endLine;
        final Type outer;
        final String extendsName;
        final List<String> implementsNames;
        final List<Field> fields = new ArrayList<Field>();
        final List<Method> methods = new ArrayList<Method>();
        final List<Type> nested = new ArrayList<Type>();
        /// Calls made by field initializers and initializer blocks.
        final List<Call> initCalls = new ArrayList<Call>();
        Type superType;
        final List<Type> interfaces = new ArrayList<Type>();
        /// Types this one depends on: supertypes, field, parameter and return types,
        /// and the owners of what it calls or creates.
        final Set<Type> dependencies = new LinkedHashSet<Type>();
        String change;
        int impact = -1;

        Type(String name, String qualifiedName, String kind, int modifiers, SourceFile file, int line,
             int endLine, Type outer, String extendsName, List<String> implementsNames) {
            this.name = name;
            this.qualifiedName = qualifiedName;
            this.kind = kind;
            this.modifiers = modifiers;
            this.file = file;
            this.line = line;
            this.endLine = endLine;
            this.outer = outer;
            this.extendsName = extendsName;
            this.implementsNames = implementsNames;
        }

        String pkg() {
            return file.pkg;
        }
    }

    /// A field or record component.
    static final class Field {
        final String name;
        final String typeName;
        final int modifiers;
        final int line;
        Type resolved;

        Field(String name, String typeName, int modifiers, int line) {
            this.name = name;
            this.typeName = typeName;
            this.modifiers = modifiers;
            this.line = line;
        }
    }

    /// A method or constructor (`<init>`).
    static final class Method {
        int id;
        final Type owner;
        final String name;
        final String returnType;
        final List<String> paramTypes;
        final List<String> paramNames;
        final int modifiers;
        final int line;
        final int endLine;
        int complexity = 1;
        final Map<String, String> locals = new LinkedHashMap<String, String>();
        final List<Call> rawCalls = new ArrayList<Call>();
        final Set<Method> calls = new LinkedHashSet<Method>();
        final Set<Method> callers = new LinkedHashSet<Method>();
        /// The line of the first call this method makes to each callee.
        final Map<Method, Integer> callLines = new HashMap<Method, Integer>();
        /// Supertype methods this one overrides (same name and arity).
        final Set<Method> overrides = new LinkedHashSet<Method>();
        String change;
        int impact = -1;
        /// For a changed method, its declaration line at the base revision; 0 otherwise.
        int oldLine;
        /// The base-revision method `oldLine` names, as `Type#signature`; null otherwise. It
        /// differs from this method's own key when the old body moved here (`GitChanges`).
        String oldKey;
        /// Set on a method whose old body moved into another one, which now carries it.
        Method bodyMovedTo;
        /// For a changed method, its complexity at the base revision; 0 otherwise.
        int oldComplexity;
        /// For a changed method, the names it called at the base revision; null otherwise.
        Set<String> oldCalls;
        /// While a commit is focused, the calls that commit wrote; null otherwise.
        Set<Method> focusNewCalls;

        /// Whether the call to `callee` is one the branch introduced: every call of a new
        /// method, and a call of a changed one whose name the base version never called.
        boolean isNewCall(Method callee) {
            if (focusNewCalls != null) {
                return focusNewCalls.contains(callee);
            }
            return "A".equals(change) || oldCalls != null && !oldCalls.contains(callee.name);
        }

        /// The names the base version called that this one no longer calls.
        List<String> droppedCalls() {
            List<String> out = new ArrayList<String>();
            // Removal cannot be placed on one commit (see Commits), so it shows unfocused only.
            if (oldCalls == null || focusNewCalls != null) {
                return out;
            }
            Set<String> now = new HashSet<String>();
            for (Call c : rawCalls) {
                now.add(c.name);
            }
            for (String n : oldCalls) {
                if (!now.contains(n)) {
                    out.add(n);
                }
            }
            return out;
        }

        Method(Type owner, String name, String returnType, List<String> paramTypes, List<String> paramNames,
               int modifiers, int line, int endLine) {
            this.owner = owner;
            this.name = name;
            this.returnType = returnType;
            this.paramTypes = paramTypes;
            this.paramNames = paramNames;
            this.modifiers = modifiers;
            this.line = line;
            this.endLine = endLine;
        }

        /// `name(T1,T2)`, how the method is matched across revisions.
        String signature() {
            StringBuilder sb = new StringBuilder(name).append('(');
            for (int i = 0; i < paramTypes.size(); i++) {
                if (i > 0) {
                    sb.append(',');
                }
                sb.append(paramTypes.get(i));
            }
            return sb.append(')').toString();
        }

        boolean isStatic() {
            return (modifiers & 0x0008) != 0;
        }
    }

    /// A call or instance creation as written, before resolution.
    static final class Call {
        final String receiver;
        final String name;
        final int argCount;
        final int line;
        final boolean creation;

        Call(String receiver, String name, int argCount, int line, boolean creation) {
            this.receiver = receiver;
            this.name = name;
            this.argCount = argCount;
            this.line = line;
            this.creation = creation;
        }
    }

    /// A native function and, when its name is a ParparVM native name, the Java method
    /// it implements.
    static final class NativeFunction {
        final String name;
        final SourceFile file;
        final int line;
        final int endLine;
        Method javaMethod;
        String change;

        NativeFunction(String name, SourceFile file, int line, int endLine) {
            this.name = name;
            this.file = file;
            this.line = line;
            this.endLine = endLine;
        }
    }

    /// A type or member the base revision had and the branch removed.
    static final class Removed {
        final String kind;
        final String owner;
        final String signature;
        final String path;
        final int line;

        Removed(String kind, String owner, String signature, String path, int line) {
            this.kind = kind;
            this.owner = owner;
            this.signature = signature;
            this.path = path;
            this.line = line;
        }
    }

    /// The revisions a change set was computed between.
    static final class GitInfo {
        String base;
        String mergeBase;
        String head;
        String branch;
        final List<String> commits = new ArrayList<String>();
        /// The model root's path inside the repository, ending in "/", or "".
        String prefix = "";
        /// Renamed files: the base's path for each new one, both relative to the repository.
        final java.util.Map<String, String> renamedFrom = new java.util.HashMap<String, String>();
    }

    // ------------------------------------------------------------------ JSON

    /// The whole model as JSON (see the visualizer's `ModelData` for the reading side).
    public String toJson() {
        StringBuilder sb = new StringBuilder(1 << 16);
        Json.Writer w = new Json.Writer(sb);
        w.beginObject();
        w.name("format").value(FORMAT);
        w.name("root").value(root);
        w.name("layout").value(layout);
        if (git != null) {
            w.name("git").beginObject();
            w.name("base").value(git.base);
            w.name("mergeBase").value(git.mergeBase);
            w.name("head").value(git.head);
            w.name("branch").value(git.branch);
            w.name("commits").beginArray();
            for (String c : git.commits) {
                w.value(c);
            }
            w.endArray();
            w.endObject();
        }
        w.name("files").beginArray();
        for (SourceFile f : files) {
            w.beginObject();
            w.name("p").value(f.path);
            w.name("lang").value(f.language);
            w.name("mod").value(f.module);
            if (f.test) {
                w.name("test").value(true);
            }
            w.name("loc").value(f.lines);
            w.name("sloc").value(f.codeLines);
            if (f.pkg.length() > 0) {
                w.name("pkg").value(f.pkg);
            }
            if (f.change != null) {
                w.name("ch").value(f.change);
                w.name("add").value(f.added);
                w.name("del").value(f.deleted);
                w.name("rg").beginArray();
                for (int[] r : f.changedRanges) {
                    w.beginArray().value(r[0]).value(r[1]).endArray();
                }
                w.endArray();
            }
            w.endObject();
        }
        w.endArray();
        w.name("types").beginArray();
        for (Type t : types) {
            w.beginObject();
            w.name("n").value(t.name);
            w.name("q").value(t.qualifiedName);
            w.name("k").value(t.kind);
            w.name("m").value(t.modifiers);
            w.name("f").value(t.file.id);
            w.name("l").value(t.line);
            w.name("e").value(t.endLine);
            if (t.outer != null) {
                w.name("o").value(t.outer.id);
            }
            if (t.extendsName != null) {
                w.name("ext").value(t.extendsName);
            }
            if (t.superType != null) {
                w.name("sup").value(t.superType.id);
            }
            if (!t.interfaces.isEmpty()) {
                w.name("ifs").beginArray();
                for (Type i : t.interfaces) {
                    w.value(i.id);
                }
                w.endArray();
            }
            if (!t.implementsNames.isEmpty()) {
                w.name("impl").beginArray();
                for (String i : t.implementsNames) {
                    w.value(i);
                }
                w.endArray();
            }
            w.name("deps").beginArray();
            for (Type d : t.dependencies) {
                w.value(d.id);
            }
            w.endArray();
            w.name("fl").beginArray();
            for (Field f : t.fields) {
                w.beginObject();
                w.name("n").value(f.name);
                w.name("t").value(f.typeName);
                if (f.resolved != null) {
                    w.name("ti").value(f.resolved.id);
                }
                w.name("m").value(f.modifiers);
                w.name("l").value(f.line);
                w.endObject();
            }
            w.endArray();
            w.name("ms").beginArray();
            for (Method m : t.methods) {
                w.value(m.id);
            }
            w.endArray();
            if (t.change != null) {
                w.name("ch").value(t.change);
            }
            if (t.impact >= 0) {
                w.name("imp").value(t.impact);
            }
            w.endObject();
        }
        w.endArray();
        w.name("methods").beginArray();
        for (Method m : methods) {
            w.beginObject();
            w.name("o").value(m.owner.id);
            w.name("n").value(m.name);
            if (m.returnType != null) {
                w.name("r").value(m.returnType);
            }
            w.name("p").beginArray();
            for (String p : m.paramTypes) {
                w.value(p);
            }
            w.endArray();
            w.name("pn").beginArray();
            for (String p : m.paramNames) {
                w.value(p);
            }
            w.endArray();
            w.name("m").value(m.modifiers);
            w.name("l").value(m.line);
            w.name("e").value(m.endLine);
            w.name("cx").value(m.complexity);
            w.name("c").beginArray();
            for (Method c : m.calls) {
                w.value(c.id);
            }
            w.endArray();
            if (!m.overrides.isEmpty()) {
                w.name("ov").beginArray();
                for (Method o : m.overrides) {
                    w.value(o.id);
                }
                w.endArray();
            }
            if (m.change != null) {
                w.name("ch").value(m.change);
            }
            if (m.impact >= 0) {
                w.name("imp").value(m.impact);
            }
            w.endObject();
        }
        w.endArray();
        w.name("natives").beginArray();
        for (NativeFunction n : natives) {
            w.beginObject();
            w.name("n").value(n.name);
            w.name("f").value(n.file.id);
            w.name("l").value(n.line);
            w.name("e").value(n.endLine);
            if (n.javaMethod != null) {
                w.name("jm").value(n.javaMethod.id);
            }
            if (n.change != null) {
                w.name("ch").value(n.change);
            }
            w.endObject();
        }
        w.endArray();
        w.name("removed").beginArray();
        for (Removed r : removed) {
            w.beginObject();
            w.name("k").value(r.kind);
            w.name("o").value(r.owner);
            w.name("s").value(r.signature);
            w.name("p").value(r.path);
            w.name("l").value(r.line);
            w.endObject();
        }
        w.endArray();
        w.endObject();
        return sb.toString();
    }
}
