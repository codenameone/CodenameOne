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
package com.codename1.python.transpiler.codegen;

import com.codename1.python.transpiler.ast.Node;
import com.codename1.python.transpiler.ast.Node.Alias;
import com.codename1.python.transpiler.ast.Node.Arg;
import com.codename1.python.transpiler.ast.Node.Attribute;
import com.codename1.python.transpiler.ast.Node.Await;
import com.codename1.python.transpiler.ast.Node.Call;
import com.codename1.python.transpiler.ast.Node.ClassDef;
import com.codename1.python.transpiler.ast.Node.Constant;
import com.codename1.python.transpiler.ast.Node.ExprStmt;
import com.codename1.python.transpiler.ast.Node.FunctionDef;
import com.codename1.python.transpiler.ast.Node.Global;
import com.codename1.python.transpiler.ast.Node.Import;
import com.codename1.python.transpiler.ast.Node.ImportFrom;
import com.codename1.python.transpiler.ast.Node.Lambda;
import com.codename1.python.transpiler.ast.Node.Name;
import com.codename1.python.transpiler.ast.Node.Pass;
import com.codename1.python.transpiler.ast.Node.Stmt;
import com.codename1.python.transpiler.ast.Node.Yield;
import com.codename1.python.transpiler.parser.Parser;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/// One copy of a class per place that constructs it, so that each copy's
/// fields hold what that place puts in them. A container class (AWFY's som
/// `Vector`, a red-black tree and its nodes) built in a dozen places with a
/// dozen element types reads every element as any object when all share one
/// layout; a copy per construction site reads each as its own type. A
/// tracing VM gets the same from specializing by the values it sees.
///
/// Each copy is a subclass of the original carrying the original's methods
/// verbatim, appended to the defining module; the original stays for
/// every use not rewritten. A class is
/// copied only when nothing can tell the copies from it: its name is only
/// ever called (never read as a value, a string, an attribute or a base),
/// its body is only methods, and the modules involved never ask a class for
/// its name or identity (`type`, `__class__`, `__name__`, ...). Classes the
/// copied one constructs in its own methods are copied along with it, so a
/// tree's nodes follow their tree.
public final class SiteCloneLowering {
    /// Copies of one class (statements constructing it), at most.
    static final int MAX_COPIES = 24;
    private static final Set<String> INTROSPECTION = new HashSet<String>(java.util.Arrays.asList(
            "type", "__class__", "__name__", "__qualname__", "__subclasses__", "__bases__", "__mro__",
            "mro", "__init_subclass__", "__base__", "__dict__", "vars", "globals", "locals", "eval", "exec",
            "pickle", "copy", "__reduce__", "__reduce_ex__"));

    private SiteCloneLowering() {
    }

    private static final Pattern COPY_NAME = Pattern.compile("\\w+?__cn1\\w+_[0-9]+");

    /// The name a class is shown by: a copy's is its original's, so an
    /// error message, a repr or `__qualname__` reads the same.
    public static String shownName(String name) {
        if (name == null || !name.contains("__cn1")) {
            return name;
        }
        if (name.startsWith(LambdaLowering.PREFIX)) {
            return "<lambda>";
        }
        // `C__cn1G_k`: class C copied for the k-th site of group G.
        if (COPY_NAME.matcher(name).matches()) {
            return name.substring(0, name.indexOf("__cn1"));
        }
        return name;
    }

    private static final class Module {
        String path;
        String name;
        String pkg;
        Node.Module tree;
        String[] lines;
        boolean introspects;
        /// The top-level function being scanned, null outside one.
        String curFn;
        /// The innermost statement being scanned.
        Stmt stmt;
        final Map<String, ClassDef> classes = new LinkedHashMap<String, ClassDef>();
        /// Top-level functions, by name.
        final Map<String, FunctionDef> functions = new LinkedHashMap<String, FunctionDef>();
        /// Names read anywhere but as the callee of a call.
        final Set<String> readNames = new HashSet<String>();
        /// Calls of a bare name: callee name to sites.
        final List<Site> calls = new ArrayList<Site>();
        /// `from m import n` statements: module, names.
        final List<ImportFrom> froms = new ArrayList<ImportFrom>();
    }

    private static final class Site {
        Module in;
        String callee;
        int line;
        int col;
        /// The class whose method holds the call, null outside a class.
        ClassDef owner;
        boolean inDef;
        /// The top-level function holding the call, null outside one.
        String fn;
        /// The innermost statement holding the call: the copies go one per
        /// statement.
        Object def;
    }

    /// Rewrites `sources` in place.
    public static void rewrite(Map<String, String> sources) {
        // A copy is inserted after its original, which moves every line
        // below it: the program is read again after each class copied.
        Set<String> done = new HashSet<String>();
        while (once(sources, done)) { //NOPMD EmptyControlStatement - once() does the work
            // Next class.
        }
    }

    /// Copies one class not in `done`; false when none is left.
    private static boolean once(Map<String, String> sources, Set<String> done) {
        Map<String, Module> byName = new LinkedHashMap<String, Module>();
        Set<String> bases = new HashSet<String>();
        Set<String> spelled = new HashSet<String>();
        Set<String> attrs = new HashSet<String>();
        Set<String> otherDefs = new HashSet<String>();
        for (Map.Entry<String, String> e : sources.entrySet()) {
            String path = e.getKey().replace('\\', '/');
            if (!path.endsWith(".py") || path.startsWith(Directives.OVERRIDES + "/")) {
                if (path.startsWith(Directives.OVERRIDES + "/")) {
                    // An override body may name anything: keep every class it
                    // could construct whole.
                    collectWords(e.getValue(), spelled);
                }
                continue;
            }
            Module m = new Module();
            m.path = e.getKey();
            String n = path.substring(0, path.length() - 3);
            if (n.endsWith("/__init__")) {
                n = n.substring(0, n.length() - 9);
                m.pkg = n.replace('/', '.');
            } else {
                int slash = n.lastIndexOf('/');
                m.pkg = slash < 0 ? "" : n.substring(0, slash).replace('/', '.');
            }
            m.name = n.replace('/', '.');
            String src = e.getValue();
            try {
                m.tree = Parser.parse(src, path);
            } catch (RuntimeException ex) {
                return false;
            }
            m.lines = src.split("\n", -1);
            byName.put(m.name, m);
            for (Stmt s : m.tree.body) {
                if (s instanceof ClassDef) {
                    ClassDef c = (ClassDef) s;
                    if (m.classes.containsKey(c.name)) {
                        otherDefs.add(c.name);
                    }
                    m.classes.put(c.name, c);
                }
            }
            scan(m, m.tree, null, null, bases, spelled, attrs, otherDefs);
        }
        Map<String, Module> pathOf = byName;
        // Factories first: a copy of `vector_with` per caller gives the
        // class pass below one construction site per caller.
        for (Module m : pathOf.values()) {
            if (m.introspects) {
                continue;
            }
            for (FunctionDef f : m.functions.values()) {
                if (f.name.contains("__cn1") || spelled.contains(f.name) || attrs.contains(f.name)
                        || m.readNames.contains(f.name) || m.classes.containsKey(f.name)
                        || defCount(pathOf, f.name) != 1 || !done.add("def " + m.name + "." + f.name)) {
                    continue;
                }
                if (factory(m, f, spelled, attrs, otherDefs) && cloneFactory(m, f, pathOf, sources)) {
                    return true;
                }
            }
        }
        for (Module m : pathOf.values()) {
            List<String> eligible = new ArrayList<String>();
            for (ClassDef c : m.classes.values()) {
                // Its subclasses keep extending the original, which stays.
                if (shapeOk(m, c) && !spelled.contains(c.name) && !attrs.contains(c.name)
                        && !otherDefs.contains(c.name) && !m.readNames.contains(c.name) && !m.introspects) {
                    eligible.add(c.name);
                }
            }
            for (String cn : eligible) {
                if (cn.contains("__cn1") || !done.add(m.name + "." + cn)) {
                    continue;
                }
                if (cloneClass(m, cn, eligible, pathOf, sources, spelled, attrs)) {
                    return true;
                }
            }
        }
        return false;
    }

    /// How many times `n` is defined as a function, a parameter, an import
    /// alias or a class anywhere in the program.
    private static int defCount(Map<String, Module> modules, String n) {
        int[] c = {0};
        for (Module x : modules.values()) {
            countDefs(x.tree, n, c);
        }
        return c[0];
    }

    private static void countDefs(Object o, String n, int[] c) {
        if (o instanceof FunctionDef && n.equals(((FunctionDef) o).name)
                || o instanceof ClassDef && n.equals(((ClassDef) o).name)
                || o instanceof Arg && n.equals(((Arg) o).name)) {
            c[0]++;
        } else if (o instanceof Import || o instanceof ImportFrom) {
            for (Alias a : o instanceof Import ? ((Import) o).names : ((ImportFrom) o).names) {
                if (n.equals(a.asname) || "*".equals(a.name)) {
                    c[0] += 2;
                }
            }
        }
        Infer.children(o, x -> countDefs(x, n, c));
    }

    /// A top-level function of one-line header, no decorators, nothing
    /// nested and no `global`, `yield` or `super`, whose body constructs a
    /// flat container class of its module the class pass may copy: one
    /// shared factory (som's `vector_with`) would otherwise be that class's
    /// only construction site for every caller.
    private static boolean factory(Module m, FunctionDef f, Set<String> spelled, Set<String> attrs,
            Set<String> otherDefs) {
        if (!f.decorators.isEmpty() || f.isAsync || f.line < 1 || f.line > m.lines.length
                || !Pattern.compile("^def\\s+" + Pattern.quote(f.name) + "\\s*\\(.*\\)\\s*(->[^:]*)?:\\s*(#.*)?\\r?$")
                        .matcher(m.lines[f.line - 1]).matches()) {
            return false;
        }
        int end = end(m, f);
        Pattern bad = Pattern.compile("\\b(def|lambda|class|yield|global|nonlocal|super|await)\\b");
        for (int i = f.line; i < end && i < m.lines.length; i++) {
            if (bad.matcher(m.lines[i]).find()) {
                return false;
            }
        }
        for (Site s : m.calls) {
            ClassDef c = m.classes.get(s.callee);
            if (s.line > f.line && s.line <= end && c != null && shapeOk(m, c) && !spelled.contains(c.name)
                    && !attrs.contains(c.name) && !otherDefs.contains(c.name) && !m.readNames.contains(c.name)
                    && fillsOwnList(c)) {
                return true;
            }
        }
        return false;
    }

    /// One copy of factory `f` per statement calling it, as the class pass
    /// makes of a class.
    private static boolean cloneFactory(Module m, FunctionDef f, Map<String, Module> modules,
            Map<String, String> sources) {
        String cn = f.name;
        int fend = end(m, f);
        List<Site> sites = new ArrayList<Site>();
        Map<Module, ImportFrom> importers = new IdentityHashMap<Module, ImportFrom>();
        for (Module x : modules.values()) {
            boolean imports = x == m; //NOPMD CompareObjectsWithEquals - identity is meant
            if (!imports) {
                for (ImportFrom fr : x.froms) {
                    if (m.name.equals(target(x, fr))) {
                        for (Alias a : fr.names) {
                            if (cn.equals(a.name) && a.asname == null && singleLine(x, fr)) {
                                importers.put(x, fr);
                                imports = true;
                            }
                        }
                    }
                }
                if (imports && (x.introspects || x.readNames.contains(cn))) {
                    return false;
                }
            }
            if (!imports) {
                continue;
            }
            for (Site s : x.calls) {
                if (!cn.equals(s.callee) || !s.inDef || x == m && s.line >= f.line && s.line <= fend) { //NOPMD CompareObjectsWithEquals - identity is meant
                    continue;
                }
                if (s.line < 1 || s.line > x.lines.length || !x.lines[s.line - 1].startsWith(cn, s.col)
                        || s.col + cn.length() < x.lines[s.line - 1].length()
                        && Character.isJavaIdentifierPart(x.lines[s.line - 1].charAt(s.col + cn.length()))) {
                    continue;
                }
                sites.add(s);
            }
        }
        Map<Object, Integer> perDef = new IdentityHashMap<Object, Integer>();
        List<Site> kept = new ArrayList<Site>();
        for (Site s : sites) {
            if (perDef.containsKey(s.def) || perDef.size() < MAX_COPIES) {
                if (!perDef.containsKey(s.def)) {
                    perDef.put(s.def, perDef.size() + 1);
                }
                kept.add(s);
            }
        }
        if (perDef.size() < 2) {
            return false;
        }
        kept.sort((a, b) -> a.line != b.line ? b.line - a.line : b.col - a.col);
        StringBuilder copies = new StringBuilder();
        Set<Integer> made = new HashSet<Integer>();
        Map<Module, List<String>> imported = new IdentityHashMap<Module, List<String>>();
        List<Integer> order = new ArrayList<Integer>();
        Map<Integer, String> texts = new HashMap<Integer, String>();
        for (Site s : kept) {
            int k = perDef.get(s.def);
            String suffix = "__cn1" + cn + "_" + k;
            if (made.add(k)) {
                StringBuilder t = new StringBuilder("\n\n");
                t.append(m.lines[f.line - 1].replaceFirst("^def\\s+" + Pattern.quote(cn),
                        Matcher.quoteReplacement("def " + cn + suffix))).append('\n');
                List<String> keep = new ArrayList<String>();
                for (int i = f.line; i < fend && i < m.lines.length; i++) {
                    keep.add(m.lines[i]);
                }
                while (!keep.isEmpty() && (keep.get(keep.size() - 1).trim().isEmpty()
                        || keep.get(keep.size() - 1).startsWith("#"))) {
                    keep.remove(keep.size() - 1);
                }
                for (String l : keep) {
                    t.append(l).append('\n');
                }
                texts.put(k, t.toString());
                order.add(k);
            }
            String line = s.in.lines[s.line - 1];
            s.in.lines[s.line - 1] = line.substring(0, s.col) + cn + suffix + line.substring(s.col + cn.length());
            if (s.in != m) { //NOPMD CompareObjectsWithEquals - identity is meant
                List<String> l = imported.computeIfAbsent(s.in, z -> new ArrayList<String>());
                if (!l.contains(cn + suffix)) {
                    l.add(cn + suffix);
                }
            }
        }
        order.sort(null);
        for (Integer k : order) {
            copies.append(texts.get(k));
        }
        addImports(imported, importers);
        List<String> lines = new ArrayList<String>(java.util.Arrays.asList(m.lines));
        lines.addAll(Math.min(fend, lines.size()), java.util.Arrays.asList(copies.toString().split("\n", -1)));
        m.lines = lines.toArray(new String[0]);
        for (Module x : modules.values()) {
            sources.put(x.path, String.join("\n", x.lines));
        }
        return true;
    }

    /// Appends each copied name to the one-line `from` import that brought
    /// its original into the module.
    private static void addImports(Map<Module, List<String>> imported, Map<Module, ImportFrom> importers) {
        for (Map.Entry<Module, List<String>> e : imported.entrySet()) {
            ImportFrom f = importers.get(e.getKey());
            String[] ls = e.getKey().lines;
            String line = ls[f.line - 1];
            int hash = line.indexOf('#');
            String code = hash < 0 ? line : line.substring(0, hash);
            String rest = hash < 0 ? "" : " " + line.substring(hash);
            boolean cr = code.endsWith("\r");
            code = cr ? code.substring(0, code.length() - 1) : code;
            StringBuilder b = new StringBuilder(code.replaceAll("\\s+$", ""));
            for (String n : e.getValue()) {
                b.append(", ").append(n);
            }
            ls[f.line - 1] = b + rest + (cr && hash < 0 ? "\r" : "");
        }
    }

    private static void collectWords(String s, Set<String> out) {
        Matcher w = Pattern.compile("[A-Za-z_][A-Za-z_0-9]*").matcher(s);
        while (w.find()) {
            out.add(w.group());
        }
    }

    /// A class with no bases but object, no decorators or keywords, a
    /// one-line header, and only methods (and a docstring) in its body.
    private static boolean shapeOk(Module m, ClassDef c) {
        if (!c.decorators.isEmpty() || !c.keywords.isEmpty() || c.bases.size() > 1
                || c.bases.size() == 1 && !(c.bases.get(0) instanceof Name && "object".equals(((Name) c.bases.get(0)).id))) {
            return false;
        }
        if (c.line < 1 || c.line > m.lines.length || !Pattern.compile("^class\\s+" + Pattern.quote(c.name)
                + "\\s*(\\(\\s*(object)?\\s*\\))?\\s*:\\s*(#.*)?\\r?$").matcher(m.lines[c.line - 1]).matches()) {
            return false;
        }
        for (int i = c.line; i < m.lines.length && i < end(m, c); i++) {
            // A copy's super() is the original, not object.
            if (Pattern.compile("\\bsuper\\b").matcher(m.lines[i]).find()) {
                return false;
            }
        }
        for (int i = 0; i < c.body.size(); i++) {
            Stmt s = c.body.get(i);
            boolean doc = i == 0 && s instanceof ExprStmt && ((ExprStmt) s).value instanceof Constant;
            if (!(s instanceof FunctionDef) && !(s instanceof Pass) && !doc) {
                return false;
            }
        }
        return true;
    }

    private static void scan(Module m, Object o, ClassDef owner, Object inDef, Set<String> bases, Set<String> spelled,
            Set<String> attrs, Set<String> otherDefs) {
        if (!(o instanceof Stmt)) {
            scan0(m, o, owner, inDef, bases, spelled, attrs, otherDefs);
            return;
        }
        Stmt was = m.stmt;
        m.stmt = (Stmt) o;
        try {
            scan0(m, o, owner, inDef, bases, spelled, attrs, otherDefs);
        } finally {
            m.stmt = was;
        }
    }

    private static void scan0(Module m, Object o, ClassDef owner, Object inDef, Set<String> bases, Set<String> spelled,
            Set<String> attrs, Set<String> otherDefs) {
        if (o instanceof Call && ((Call) o).func instanceof Name) {
            Call c = (Call) o;
            Site s = new Site();
            s.in = m;
            s.callee = ((Name) c.func).id;
            s.line = c.func.line;
            // The parser's columns count from 1 (tabs expanded; a line with
            // a tab before the name fails the check where it is used).
            s.col = c.func.col - 1;
            s.owner = owner;
            s.inDef = inDef != null;
            s.fn = m.curFn;
            s.def = m.stmt;
            m.calls.add(s);
            if (INTROSPECTION.contains(s.callee)) {
                m.introspects = true;
            }
            for (Object a : c.args) {
                scan(m, a, owner, inDef, bases, spelled, attrs, otherDefs);
            }
            for (Object k : c.keywords) {
                scan(m, k, owner, inDef, bases, spelled, attrs, otherDefs);
            }
            return;
        }
        if (o instanceof Name) {
            String id = ((Name) o).id;
            m.readNames.add(id);
            if (INTROSPECTION.contains(id)) {
                m.introspects = true;
            }
        } else if (o instanceof Attribute) {
            String a = ((Attribute) o).attr;
            attrs.add(a);
            if (INTROSPECTION.contains(a)) {
                m.introspects = true;
            }
        } else if (o instanceof Constant && ((Constant) o).kind == Constant.Kind.STR && ((Constant) o).text != null) {
            collectWords(((Constant) o).text, spelled);
        } else if (o instanceof ClassDef) {
            ClassDef c = (ClassDef) o;
            for (Object b : c.bases) {
                if (b instanceof Name) {
                    bases.add(((Name) b).id);
                } else if (b instanceof Attribute) {
                    bases.add(((Attribute) b).attr);
                }
            }
            if (owner != null || inDef != null) {
                otherDefs.add(c.name);
            }
            ClassDef top = owner == null && inDef == null ? c : owner;
            for (Object x : c.bases) {
                // A base names the class without reading it as a value.
                if (!(x instanceof Name)) {
                    scan(m, x, owner, inDef, bases, spelled, attrs, otherDefs);
                }
            }
            for (Object x : c.keywords) {
                scan(m, x, owner, inDef, bases, spelled, attrs, otherDefs);
            }
            for (Object x : c.decorators) {
                scan(m, x, owner, inDef, bases, spelled, attrs, otherDefs);
            }
            for (Object x : c.body) {
                scan(m, x, top, inDef, bases, spelled, attrs, otherDefs);
            }
            return;
        } else if (o instanceof FunctionDef) {
            otherDefs.add(((FunctionDef) o).name);
            String was = m.curFn;
            if (owner == null && inDef == null) {
                m.functions.put(((FunctionDef) o).name, (FunctionDef) o);
                m.curFn = ((FunctionDef) o).name;
            }
            final ClassDef ow = owner;
            Infer.children(o, x -> scan(m, x, ow, o, bases, spelled, attrs, otherDefs));
            m.curFn = was;
            return;
        } else if (o instanceof Lambda) {
            final ClassDef ow = owner;
            Infer.children(o, x -> scan(m, x, ow, o, bases, spelled, attrs, otherDefs));
            return;
        } else if (o instanceof Arg) {
            otherDefs.add(((Arg) o).name);
        } else if (o instanceof Import) {
            for (Alias a : ((Import) o).names) {
                otherDefs.add(a.asname != null ? a.asname : a.name);
            }
        } else if (o instanceof ImportFrom) {
            ImportFrom f = (ImportFrom) o;
            if (owner == null && inDef == null) {
                m.froms.add(f);
            }
            for (Alias a : f.names) {
                if (a.asname != null) {
                    otherDefs.add(a.asname);
                    otherDefs.add(a.name);
                } else if ("*".equals(a.name) || owner != null || inDef != null) {
                    // A star import, or one inside a function: not followed.
                    otherDefs.add(a.name);
                }
            }
        }
        final ClassDef ow = owner;
        final Object d = inDef;
        Infer.children(o, x -> scan(m, x, ow, d, bases, spelled, attrs, otherDefs));
    }

    /// The module `f` imports from, resolved against `m`'s package.
    private static String target(Module m, ImportFrom f) {
        if (f.level == 0) {
            return f.module;
        }
        String base = m.pkg;
        for (int i = 1; i < f.level; i++) {
            int dot = base.lastIndexOf('.');
            base = dot < 0 ? "" : base.substring(0, dot);
        }
        if (f.module == null) {
            return null;
        }
        return base.isEmpty() ? f.module : base + "." + f.module;
    }

    private static boolean cloneClass(Module m, String cn, List<String> eligible, Map<String, Module> modules,
            Map<String, String> sources, Set<String> spelled, Set<String> attrs) {
        // The classes copied along with it: eligible classes of the module
        // its methods (and theirs) construct. And the module's functions
        // they call (a tree's `_tree_minimum`), copied too: one function
        // walking the nodes of every copy would hand each copy back the
        // union of them all, and every field read through it generically.
        List<String> group = new ArrayList<String>();
        List<String> fns = new ArrayList<String>();
        group.add(cn);
        for (boolean grew = true; grew;) {
            grew = false;
            for (Site s : m.calls) {
                boolean inGroup = s.owner != null && group.contains(s.owner.name) && m.classes.get(s.owner.name) == s.owner //NOPMD CompareObjectsWithEquals - identity is meant
                        || s.owner == null && s.fn != null && fns.contains(s.fn);
                if (!inGroup || group.contains(s.callee) || fns.contains(s.callee)) {
                    continue;
                }
                if (eligible.contains(s.callee)) {
                    group.add(s.callee);
                    grew = true;
                } else if (m.functions.containsKey(s.callee) && !s.callee.contains("__cn1")
                        && !spelled.contains(s.callee) && !attrs.contains(s.callee)
                        && !m.readNames.contains(s.callee) && !m.classes.containsKey(s.callee)
                        && defCount(modules, s.callee) == 1 && copyableFn(m, m.functions.get(s.callee))) {
                    fns.add(s.callee);
                    grew = true;
                }
            }
        }
        // Only a flat container: a class whose methods fill a list it holds.
        // A value class (an aircraft, an edge) holds what its constructor is
        // given already typed; its copies would only meet again in some
        // shared container as a union of classes. A linked structure (a tree
        // that builds its own nodes) is left alone too: copying the tree and
        // its nodes per site kept CD's voxel trees apart, which raised its
        // GC survival and with it the heap the collector paces to -- 2.6x the
        // peak RSS for no time a list copy did not already win.
        // ...unless it is a container of what its callers hand it: the
        // root stores its own method's parameters into the nodes it builds
        // (`_Node(key, value)`), so each copy's nodes hold one site's keys
        // and values, typed, where the shared tree held a join of all.
        if (group.size() == 1 ? !fillsOwnList(m.classes.get(cn)) : !storesParams(m.classes.get(cn), group)) {
            return false;
        }
        // Where it is constructed: in its module inside a function (not in
        // the methods of a class being copied anyway), or in a module
        // importing it by name on one line of its own.
        List<Site> sites = new ArrayList<Site>();
        Map<Module, ImportFrom> importers = new IdentityHashMap<Module, ImportFrom>();
        for (Module x : modules.values()) {
            boolean imports = false;
            if (x == m) { //NOPMD CompareObjectsWithEquals - identity is meant
                imports = true;
            } else {
                for (ImportFrom f : x.froms) {
                    if (m.name.equals(target(x, f))) {
                        for (Alias a : f.names) {
                            if (cn.equals(a.name) && a.asname == null && singleLine(x, f)) {
                                importers.put(x, f);
                                imports = true;
                            }
                        }
                    }
                }
                if (imports && (x.introspects || x.readNames.contains(cn))) {
                    return false;
                }
            }
            if (!imports) {
                continue;
            }
            for (Site s : x.calls) {
                // Not at the top of its own module (run while the module is
                // still loading), nor in the methods of the classes copied
                // with it, whose copies construct their own.
                if (!cn.equals(s.callee) || x == m && (!s.inDef || s.owner != null && group.contains(s.owner.name) //NOPMD CompareObjectsWithEquals - the same FunctionDef node is meant
                        || s.owner == null && s.fn != null && fns.contains(s.fn))) {
                    continue;
                }
                if (s.line < 1 || s.line > x.lines.length || !x.lines[s.line - 1].startsWith(cn, s.col)
                        || s.col + cn.length() < x.lines[s.line - 1].length()
                        && Character.isJavaIdentifierPart(x.lines[s.line - 1].charAt(s.col + cn.length()))) {
                    continue;
                }
                sites.add(s);
            }
        }
        // Statements constructing it, in source order, its own module's
        // first (a factory there, copied per caller, stands for many); past
        // the cap the original serves.
        List<Site> own = new ArrayList<Site>();
        for (Site s : sites) {
            if (s.in == m) { //NOPMD CompareObjectsWithEquals - identity is meant
                own.add(s);
            }
        }
        for (Site s : sites) {
            if (s.in != m) { //NOPMD CompareObjectsWithEquals - identity is meant
                own.add(s);
            }
        }
        sites = own;
        Map<Object, Boolean> defs = new IdentityHashMap<Object, Boolean>();
        List<Site> kept = new ArrayList<Site>();
        for (Site s : sites) {
            if (defs.containsKey(s.def) || defs.size() < MAX_COPIES) {
                defs.put(s.def, Boolean.TRUE);
                kept.add(s);
            }
        }
        if (defs.size() < 2) {
            return false;
        }
        sites = kept;
        Map<String, StringBuilder> copies = new HashMap<String, StringBuilder>();
        for (String g : group) {
            copies.put(g, new StringBuilder());
        }
        Map<Module, List<String>> imported = new IdentityHashMap<Module, List<String>>();
        // Edited last to first, so the columns of the sites still to come
        // on a line stay where they were.
        sites = new ArrayList<Site>(sites);
        sites.sort((a, b) -> a.line != b.line ? b.line - a.line : b.col - a.col);
        // One copy per statement: what one statement builds usually meets
        // in one place (`[Body(1.0), Body(4.0)]`), which a copy per call
        // would split into a list of two unrelated classes; a function
        // building two containers (CD's `motions` and `collisions`) builds
        // them in two.
        Map<Object, Integer> perDef = new IdentityHashMap<Object, Integer>();
        Set<Integer> made = new HashSet<Integer>();
        for (Site s : sites) {
            Integer k = perDef.get(s.def);
            if (k == null) {
                k = perDef.size() + 1;
                perDef.put(s.def, k);
            }
            String suffix = "__cn1" + cn + "_" + k;
            if (made.add(k)) {
                for (String g : group) {
                    copies.get(g).append("\n\n").append(copyText(m, m.classes.get(g), suffix, group, fns));
                }
                for (String g : fns) {
                    copies.computeIfAbsent(g, z -> new StringBuilder()).append("\n\n")
                            .append(copyText(m, m.functions.get(g), suffix, group, fns));
                }
            }
            String line = s.in.lines[s.line - 1];
            s.in.lines[s.line - 1] = line.substring(0, s.col) + cn + suffix + line.substring(s.col + cn.length());
            if (s.in != m) { //NOPMD CompareObjectsWithEquals - identity is meant
                List<String> l = imported.get(s.in);
                if (l == null) {
                    l = new ArrayList<String>();
                    imported.put(s.in, l);
                }
                if (!l.contains(cn + suffix)) {
                    l.add(cn + suffix);
                }
            }
        }
        addImports(imported, importers);
        // Each copy right after its original, so it exists from the same
        // moment on: module code below the class may already construct it.
        // Bottom first, so the lines above stay where the tree says.
        List<String> order = new ArrayList<String>(group);
        order.addAll(fns);
        java.util.function.Function<String, Stmt> def = g -> m.classes.containsKey(g) && group.contains(g)
                ? m.classes.get(g) : m.functions.get(g);
        order.sort((a, b) -> end(m, def.apply(b)) - end(m, def.apply(a)));
        List<String> lines = new ArrayList<String>(java.util.Arrays.asList(m.lines));
        for (String g : order) {
            int at = Math.min(end(m, def.apply(g)), lines.size());
            lines.addAll(at, java.util.Arrays.asList(copies.get(g).toString().split("\n", -1)));
        }
        m.lines = lines.toArray(new String[0]);
        for (Module x : modules.values()) {
            sources.put(x.path, String.join("\n", x.lines));
        }
        return true;
    }

    /// Whether a method of `c` stores into, or appends to, a list held in
    /// one of its own fields: `self.items[i] = x`, `self.items.append(x)`,
    /// where the class itself sets that field to a list (a display, `[x] *
    /// n` or a list comprehension). A field holding some other object that
    /// has an `append` -- DeltaBlue's `_Variable.constraints`, a som Vector
    /// -- is no list of the class's own: copying `_Variable` per site made
    /// every constraint's `_v1` a join of five classes, read generically.
    private static boolean fillsOwnList(ClassDef c) {
        Set<String> lists = new HashSet<String>();
        Infer.children(c, x -> listFields(x, lists));
        if (lists.isEmpty()) {
            return false;
        }
        boolean[] found = {false};
        Infer.children(c, x -> fills(x, lists, found));
        return found[0];
    }

    private static void listFields(Object o, Set<String> lists) {
        if (o instanceof Node.Assign && isList(((Node.Assign) o).value)) {
            for (Object t : ((Node.Assign) o).targets) {
                if (selfField(t)) {
                    lists.add(((Attribute) t).attr);
                }
            }
        }
        Infer.children(o, x -> listFields(x, lists));
    }

    private static boolean isList(Object v) {
        if (v instanceof Node.ListExpr || v instanceof Node.Comp && ((Node.Comp) v).kind == Node.Comp.Kind.LIST) {
            return true;
        }
        return v instanceof Node.BinOp && "*".equals(((Node.BinOp) v).op)
                && (((Node.BinOp) v).left instanceof Node.ListExpr || ((Node.BinOp) v).right instanceof Node.ListExpr);
    }

    private static void fills(Object o, Set<String> lists, boolean[] found) {
        if (found[0]) {
            return;
        }
        if (o instanceof Node.Assign) {
            for (Object t : ((Node.Assign) o).targets) {
                found[0] |= listField(t instanceof Node.Subscript ? ((Node.Subscript) t).value : null, lists);
            }
        } else if (o instanceof Node.AugAssign) {
            Object t = ((Node.AugAssign) o).target;
            found[0] |= t instanceof Node.Subscript && listField(((Node.Subscript) t).value, lists);
        } else if (o instanceof Call && ((Call) o).func instanceof Attribute) {
            Attribute a = (Attribute) ((Call) o).func;
            found[0] |= ("append".equals(a.attr) || "insert".equals(a.attr) || "extend".equals(a.attr))
                    && listField(a.value, lists);
        }
        Infer.children(o, x -> fills(x, lists, found));
    }

    /// `self.name` for a field of `lists`.
    private static boolean listField(Object e, Set<String> lists) {
        return selfField(e) && lists.contains(((Attribute) e).attr);
    }

    /// `self.name`.
    private static boolean selfField(Object e) {
        return e instanceof Attribute && ((Attribute) e).value instanceof Name
                && "self".equals(((Name) ((Attribute) e).value).id);
    }

    /// A `from m import a, b` on one line, holding the whole statement.
    /// A top-level function whose copy is its text renamed: a one-line
    /// header, no decorator, nothing in it that names it or binds names
    /// outside it.
    private static boolean copyableFn(Module m, FunctionDef f) {
        if (!f.decorators.isEmpty() || f.line < 1 || f.line > m.lines.length
                || !Pattern.compile("^def\\s+" + Pattern.quote(f.name) + "\\s*\\(.*\\)\\s*(->.*)?:\\s*(#.*)?\\r?$")
                        .matcher(m.lines[f.line - 1]).matches()) {
            return false;
        }
        boolean[] bad = {false};
        Infer.children(f, x -> badInFn(x, bad));
        return !bad[0];
    }

    private static void badInFn(Object o, boolean[] bad) {
        if (o instanceof FunctionDef || o instanceof ClassDef || o instanceof Lambda || o instanceof Global
                || o instanceof Yield || o instanceof Await) {
            bad[0] = true;
            return;
        }
        Infer.children(o, x -> badInFn(x, bad));
    }

    /// Whether a method of `root` hands one of its own parameters straight
    /// to the constructor of another `group` class.
    private static boolean storesParams(ClassDef root, List<String> group) {
        boolean[] found = {false};
        for (Stmt s : root.body) {
            if (s instanceof FunctionDef) {
                Set<String> params = new HashSet<String>();
                for (Arg a : ((FunctionDef) s).args.positional) {
                    params.add(a.name);
                }
                Infer.children(s, x -> passesParam(x, params, group, found));
            }
        }
        return found[0];
    }

    private static void passesParam(Object o, Set<String> params, List<String> group, boolean[] found) {
        if (o instanceof Call && ((Call) o).func instanceof Name && group.contains(((Name) ((Call) o).func).id)) {
            for (Object a : ((Call) o).args) {
                if (a instanceof Name && params.contains(((Name) a).id) && !"self".equals(((Name) a).id)) {
                    found[0] = true;
                }
            }
        }
        Infer.children(o, x -> passesParam(x, params, group, found));
    }

    private static boolean singleLine(Module x, ImportFrom f) {
        if (f.line < 1 || f.line > x.lines.length) {
            return false;
        }
        String line = x.lines[f.line - 1];
        int hash = line.indexOf('#');
        String code = (hash < 0 ? line : line.substring(0, hash)).trim();
        return Pattern.compile("^from\\s+\\.*[\\w.]*\\s+import\\s+[\\w ,]+$").matcher(code).matches()
                && !code.endsWith(",");
    }

    /// The line after the last one of top-level class `c` (1-based, exclusive).
    private static int end(Module m, Stmt c) {
        List<Stmt> body = m.tree.body;
        int at = body.indexOf(c);
        if (at < 0 || at + 1 >= body.size()) {
            return m.lines.length;
        }
        Stmt next = body.get(at + 1);
        int first = next.line;
        List<?> decos = next instanceof FunctionDef ? ((FunctionDef) next).decorators
                : next instanceof ClassDef ? ((ClassDef) next).decorators : java.util.Collections.emptyList();
        for (Object d : decos) {
            first = Math.min(first, ((Node) d).line);
        }
        return first - 1;
    }

    /// The source of class `c`, renamed to `c.name + suffix`, subclassing
    /// `c`, with every construction of a `group` class in it renamed alike.
    private static String copyText(Module m, Stmt c, String suffix, List<String> group, List<String> fns) {
        int end = end(m, c);
        StringBuilder b = new StringBuilder();
        if (c instanceof ClassDef) {
            // Not a subclass: a subclass shares the original's layout, and the
            // point is a layout of its own. Nothing can tell: the name is never
            // read as a value (no isinstance), the body holds only methods.
            b.append("class ").append(((ClassDef) c).name).append(suffix).append(":\n");
        } else {
            String name = ((FunctionDef) c).name;
            b.append(m.lines[c.line - 1].replaceFirst("^def\\s+" + Pattern.quote(name),
                    Matcher.quoteReplacement("def " + name + suffix))).append('\n');
        }
        Map<String, String> rename = new HashMap<String, String>();
        for (String g : group) {
            rename.put(g, g + suffix);
        }
        for (String g : fns) {
            rename.put(g, g + suffix);
        }
        Pattern call = Pattern.compile("(?<![\\w.])([A-Za-z_]\\w*)(?=\\s*\\()");
        List<String> keep = new ArrayList<String>();
        for (int i = c.line; i < end; i++) {
            keep.add(m.lines[i]);
        }
        while (!keep.isEmpty() && (keep.get(keep.size() - 1).trim().isEmpty()
                || keep.get(keep.size() - 1).startsWith("#"))) {
            keep.remove(keep.size() - 1);
        }
        for (String l : keep) {
            Matcher mt = call.matcher(l);
            StringBuffer out = new StringBuffer();
            while (mt.find()) {
                String to = rename.get(mt.group(1));
                mt.appendReplacement(out, Matcher.quoteReplacement(to == null ? mt.group(1) : to));
            }
            mt.appendTail(out);
            b.append(out).append('\n');
        }
        return b.toString();
    }
}



