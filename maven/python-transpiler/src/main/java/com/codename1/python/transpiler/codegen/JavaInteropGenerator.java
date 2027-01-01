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

import com.codename1.python.transpiler.api.PythonSyntaxError;
import com.codename1.python.transpiler.ast.Node;
import com.codename1.python.transpiler.codegen.ClassPathReader.ClassInfo;
import com.codename1.python.transpiler.codegen.ClassPathReader.Member;
import com.codename1.python.transpiler.parser.Parser;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;

/// Writes `JavaInterop`, the program's [JavaBridge][jb]: every Java class a
/// program imports with `from java.<package> import <Class>`, reached by
/// generated `instanceof` tests and direct calls -- no reflection, which
/// ParparVM does not keep.
///
/// The bridge is as small as the program: it covers the imported classes,
/// the classes their used members hand back, and of those only the members
/// whose names the program spells as an attribute (`x.add`). Overloads are
/// tried most specific first, by the Python value's type; a Python callable
/// passed where a single-method interface is expected becomes an instance
/// of it.
///
/// [jb]: com.codename1.python.runtime.JavaBridge
public final class JavaInteropGenerator {
    private static final String RT = "com.codename1.python.runtime.";
    private static final String JB = RT + "JavaBridge";

    private final ClassPathReader cp;
    /// Imported classes, by internal name, numbered in order.
    /// Static fields per generated getter method.
    private static final int STATIC_CHUNK = 256;
    /// The class that declares each inherited static member, by identity. A
    /// static inherited from a superclass is called through the class that
    /// declares it: `SignatureAlgorithm.valueOf(Class, String)` is javac's
    /// spelling of `Enum.valueOf`, but ParparVM names the C function after the
    /// class in the call, and no `SignatureAlgorithm_valueOf` with that
    /// signature exists, so the native link failed.
    private final Map<Member, String> declaredIn = new java.util.IdentityHashMap<Member, String>();

    private final Map<String, Integer> imported = new LinkedHashMap<String, Integer>();
    /// Python module (`java.com.codename1.ui`) to its imported names.
    private final Map<String, Map<String, String>> modules = new TreeMap<String, Map<String, String>>();
    private final Set<String> names = new HashSet<String>();

    /// An attribute the program reads: `p.except_(f)` reaches Java's `Promise.except`
    /// (`PyJavaObject.keywordMember`).
    private void addName(String attr) {
        names.add(attr);
        String bare = keywordMember(attr);
        if (bare != null) {
            names.add(bare);
        }
    }

    /// The attributes a format string reads: `"{0.CENTER}".format(Component)`.
    private void formatFields(String text) {
        for (int open = text.indexOf('{'); open >= 0; open = text.indexOf('{', open + 1)) {
            int end = text.indexOf('}', open);
            formatPieces |= end < 0;
            for (int dot = text.indexOf('.', open); dot >= 0 && dot < end; dot = text.indexOf('.', dot + 1)) {
                int stop = dot + 1;
                while (stop < end && Character.isJavaIdentifierPart(text.charAt(stop))) {
                    stop++;
                }
                if (stop > dot + 1) {
                    addName(text.substring(dot + 1, stop));
                }
                // "{0.%s}" % name
                formatPieces |= stop < end && text.charAt(stop) == '%';
            }
        }
    }

    /// Functions that take an attribute's name as a value.
    private static final Set<String> LOOKUPS = new HashSet<String>(Arrays.asList("getattr", "hasattr",
            "attrgetter", "__getattribute__", "eval", "exec"));
    /// Whether the program may read an attribute whose name it does not
    /// spell: `getattr(FontImage, "MATERIAL_" + icon)`.
    private boolean looksUpNames;
    /// Whether a literal is a piece of a format string: `"{0." + name + "}"`.
    private boolean formatPieces;
    /// Every public class whose instances the bridge dispatches on.
    private final Set<String> universe = new LinkedHashSet<String>();
    private final Map<String, Integer> adapters = new LinkedHashMap<String, Integer>();
    /// Array types a Python list or tuple is converted to, by helper id.
    private final Map<String, Integer> arrays = new LinkedHashMap<String, Integer>();
    private final StringBuilder adapterCode = new StringBuilder(); // NOPMD AvoidStringBufferField - the generator's output
    /// Java classes a Python class extends, to the number of the peer class
    /// generated for each (see the runtime's PyPeer).
    private final Map<String, Integer> peers = new LinkedHashMap<String, Integer>();
    /// Every method name a Python class of the program defines: the methods
    /// a peer overrides are those of its base among these.
    private final Set<String> pyMethods = new HashSet<String>();
    /// The names the generated peers call on their Python objects: nothing
    /// in the Python program may call them, so dead-code removal keeps them.
    private final Set<String> calledFromJava = new HashSet<String>();
    private final Parts parts = new Parts();
    /// Set while the constructors of a peer are emitted: the argument that
    /// passes the Python object to each.
    private String peerSelf;

    private JavaInteropGenerator(ClassPathReader cp) {
        this.cp = cp;
    }

    /// Whether any of `trees` imports from a `java.` package.
    public static boolean usesJava(Collection<Node.Module> trees) {
        for (Node.Module t : trees) {
            for (Node n : all(t)) {
                if (n instanceof Node.ImportFrom && isJava(((Node.ImportFrom) n).module, ((Node.ImportFrom) n).level)) {
                    return true;
                }
                if (n instanceof Node.Import) {
                    for (Node.Alias a : ((Node.Import) n).names) {
                        if (isJava(a.name, 0)) {
                            return true;
                        }
                    }
                }
            }
        }
        return false;
    }

    private static boolean isJava(String module, int level) {
        return level == 0 && module != null && module.startsWith("java.");
    }

    /// Generates the bridge class source for `trees` (path to tree).
    public static String generate(Map<String, Node.Module> trees, ClassPathReader cp, String pkg) {
        return generate(trees, cp, pkg, new HashSet<String>());
    }

    /// As [#generate], adding to `answered` every attribute name a Java
    /// object of the program answers: a method or field of a class in the
    /// universe that the Python code names. Only those names can reach
    /// something other than the program's own methods. Java calls back into
    /// Python through a callable it was handed, or through the generated
    /// peer of a Python class extending a Java one, which looks the
    /// overriding method up on that class itself.
    public static String generate(Map<String, Node.Module> trees, ClassPathReader cp, String pkg,
            Set<String> answered) {
        return generate(trees, cp, pkg, answered, new HashSet<String>());
    }

    /// As [#generate(Map, ClassPathReader, String, Set)], adding to
    /// `calledFromJava` the method names the generated peers call on Python
    /// objects (the overrides of a Python class extending a Java one).
    public static String generate(Map<String, Node.Module> trees, ClassPathReader cp, String pkg,
            Set<String> answered, Set<String> calledFromJava) {
        JavaInteropGenerator g = new JavaInteropGenerator(cp);
        g.collect(trees);
        g.close();
        calledFromJava.addAll(g.calledFromJava);
        for (String c : g.universe) {
            for (Member m : g.visibleMethods(c)) {
                if (g.names.contains(m.name)) {
                    answered.add(m.name);
                }
            }
            for (Member f : g.visibleFields(c)) {
                if (g.names.contains(f.name)) {
                    answered.add(f.name);
                }
            }
        }
        return g.emit(pkg);
    }

    /// Python keywords that are legal Java identifiers; the same table as
    /// `PyJavaObject.keywordMember`, which resolves `name_` at run time (the
    /// transpiler runs on Java 8 and cannot depend on the runtime).
    private static final String[] KEYWORDS = {"and", "as", "async", "await", "def", "del", "elif",
        "except", "from", "global", "in", "is", "lambda", "nonlocal", "not", "or", "pass", "raise",
        "with", "yield"};

    /// The Java member a Python attribute `name_` stands for when `name` is a
    /// Python keyword, or null.
    static String keywordMember(String name) {
        int n = name.length();
        if (n < 3 || name.charAt(n - 1) != '_' || name.charAt(n - 2) == '_') {
            return null;
        }
        String bare = name.substring(0, n - 1);
        for (String k : KEYWORDS) {
            if (k.equals(bare)) {
                return bare;
            }
        }
        return null;
    }

    /// Cases per generated dispatch method. A `switch` over every imported
    /// member in one method passed the JVM's 64 KB limit on a method's code
    /// once a program used enough of the API (the developer guide's twins, all
    /// together); past this many cases the switch continues in a chained
    /// method, as `getStatic` does for a class's constants.
    static final int DISPATCH_CHUNK = 256;

    /// Writes `signature` as a switch on `key` over `cases` (label, body
    /// statements ending in a return), split every DISPATCH_CHUNK cases into
    /// static methods that fall through to the next one. `args` passes the
    /// signature's parameters on to a continuation.
    static void dispatch(StringBuilder out, String signature, String key, String args, List<String[]> cases,
            String fallback) {
        dispatch(out, null, signature, key, args, cases, fallback);
    }

    /// As [#dispatch(StringBuilder, String, String, String, List, String)],
    /// placing every continuation through `parts` (when not null), so a long
    /// chain spreads over the bridge's helper classes.
    static void dispatch(StringBuilder out, Parts parts, String signature, String key, String args, List<String[]> cases,
            String fallback) {
        String head = signature.substring(0, signature.indexOf('(')).trim();
        String name = head.substring(head.lastIndexOf(' ') + 1);
        String params = signature.substring(signature.indexOf('('));
        String ret = head.substring(0, head.lastIndexOf(' '));
        ret = ret.substring(ret.lastIndexOf(' ') + 1);
        int chunks = Math.max(1, (cases.size() + DISPATCH_CHUNK - 1) / DISPATCH_CHUNK);
        // Written last to first: each chunk's default names where the next
        // one was placed.
        String next = fallback;
        String[] text = new String[chunks];
        for (int k = chunks - 1; k >= 0; k--) {
            StringBuilder m = new StringBuilder();
            m.append("    ").append(k == 0 ? signature : "private static " + ret + " " + name + "$" + k + params)
                    .append(" {\n        switch (").append(key).append(") {\n");
            int end = Math.min(cases.size(), (k + 1) * DISPATCH_CHUNK);
            for (String[] c : cases.subList(k * DISPATCH_CHUNK, end)) {
                m.append("            case ").append(c[0]).append(":\n                ").append(c[1]).append("\n");
            }
            m.append("            default: return ").append(next).append(";\n        }\n    }\n\n");
            if (k > 0 && parts != null) {
                next = parts.place(m.toString()) + name + "$" + k + "(" + args + ")";
            } else {
                text[k] = m.toString();
                next = name + "$" + k + "(" + args + ")";
            }
        }
        for (String t : text) {
            if (t != null) {
                out.append(t);
            }
        }
    }

    /// Where the bridge's static helper methods go. The constant pool of one
    /// class holds at most 65535 entries, and a program importing enough of
    /// the API (the developer guide's twins, all together) passed it with
    /// every helper in `JavaInterop`. Helpers fill `JavaInterop` up to
    /// MAIN_BUDGET characters of source, then nested classes `Part1`,
    /// `Part2`, ... of PART_BUDGET each; a small program's bridge stays one
    /// class. Source size stands in for constant pool use: the guide's twins
    /// measured 37 to 150 characters per entry, so a part stays under 30000.
    static final class Parts {
        static final int MAIN_BUDGET = 400_000;
        static final int PART_BUDGET = 1_000_000;
        private final StringBuilder main = new StringBuilder(); // NOPMD AvoidStringBufferField - the generator's output
        private final List<StringBuilder> extra = new ArrayList<StringBuilder>();

        /// Adds `method` (complete static method source) and answers the
        /// qualifier a call to it needs from anywhere in the bridge.
        String place(String method) {
            if (extra.isEmpty() && main.length() + method.length() <= MAIN_BUDGET) {
                main.append(method);
                return "";
            }
            if (extra.isEmpty() || extra.get(extra.size() - 1).length() + method.length() > PART_BUDGET) {
                extra.add(new StringBuilder());
            }
            // Called from JavaInterop, so not private (no accessor needed).
            extra.get(extra.size() - 1).append(method.replace("\n    private static ", "\n    static ")
                    .replaceFirst("^    private static ", "    static "));
            return "Part" + extra.size() + ".";
        }

        void appendTo(StringBuilder sb) {
            sb.append(main);
            for (int i = 0; i < extra.size(); i++) {
                sb.append("    static final class Part").append(i + 1).append(" {\n\n").append(extra.get(i))
                        .append("    }\n\n");
            }
        }
    }

    private void collect(Map<String, Node.Module> trees) {
        for (Map.Entry<String, Node.Module> e : trees.entrySet()) {
            for (Node n : all(e.getValue())) {
                if (n instanceof Node.Attribute) {
                    String attr = ((Node.Attribute) n).attr;
                    addName(attr);
                    looksUpNames |= LOOKUPS.contains(attr);
                } else if (n instanceof Node.Constant && ((Node.Constant) n).kind == Node.Constant.Kind.STR) {
                    formatFields(((Node.Constant) n).text);
                    // builtins.__dict__["getattr"]
                    looksUpNames |= LOOKUPS.contains(((Node.Constant) n).text);
                } else if (n instanceof Node.Name) {
                    looksUpNames |= LOOKUPS.contains(((Node.Name) n).id);
                } else if (n instanceof Node.Import) {
                    for (Node.Alias a : ((Node.Import) n).names) {
                        if (isJava(a.name, 0)) {
                            throw new PythonSyntaxError(e.getKey(), n.line, 0, "import the Java classes by name: "
                                    + "from " + a.name + " import <Class>");
                        }
                    }
                } else if (n instanceof Node.ImportFrom) {
                    Node.ImportFrom f = (Node.ImportFrom) n;
                    if (!isJava(f.module, f.level)) {
                        for (Node.Alias a : f.names) {
                            looksUpNames |= LOOKUPS.contains(a.name);
                        }
                        continue;
                    }
                    String pkg = f.module.substring(5).replace('.', '/');
                    for (Node.Alias a : f.names) {
                        if ("*".equals(a.name)) {
                            throw new PythonSyntaxError(e.getKey(), n.line, 0,
                                    "Java classes must be imported by name, not with *");
                        }
                        String internal = pkg + "/" + a.name.replace('.', '$');
                        ClassInfo c = cp.find(internal);
                        if (c == null) {
                            throw new PythonSyntaxError(e.getKey(), n.line, 0, "no Java class "
                                    + internal.replace('/', '.') + " on the class path");
                        }
                        if (!c.is(ClassPathReader.PUBLIC)) {
                            throw new PythonSyntaxError(e.getKey(), n.line, 0, "Java class "
                                    + internal.replace('/', '.') + " is not public");
                        }
                        if (!imported.containsKey(internal)) {
                            imported.put(internal, imported.size());
                        }
                        modules.computeIfAbsent(f.module, k -> new TreeMap<String, String>()).put(a.name, internal);
                    }
                }
            }
        }
        looksUpNames |= formatPieces && (names.contains("format") || names.contains("format_map"));
        // A class nested in an imported one, named through it
        // (Toolbar.BackCommandPolicy.AS_ARROW): imported too, and answered by
        // the outer class's attribute of that name (nestedClass).
        for (Map.Entry<String, Node.Module> e : trees.entrySet()) {
            Map<String, String> local = new HashMap<String, String>();
            for (Map<String, String> m : modules.values()) {
                local.putAll(m);
            }
            for (Node n : all(e.getValue())) {
                if (!(n instanceof Node.Attribute)) {
                    continue;
                }
                // Any depth: XYSeriesRenderer.FillOutsideLine.Type names a
                // class nested in a nested class, and each level is imported.
                String inner = nestedName((Node.Attribute) n, local, cp);
                if (inner != null && !imported.containsKey(inner)) {
                    imported.put(inner, imported.size());
                }
            }
        }
        for (Map.Entry<String, Node.Module> e : trees.entrySet()) {
            for (Node n : all(e.getValue())) {
                if (n instanceof Node.ClassDef) {
                    for (Node.Stmt st : ((Node.ClassDef) n).body) {
                        if (st instanceof Node.FunctionDef) {
                            pyMethods.add(((Node.FunctionDef) st).name);
                        }
                    }
                }
            }
        }
        for (Map.Entry<String, Node.Module> e : trees.entrySet()) {
            Set<String> bases = new LinkedHashSet<String>();
            for (Node n : all(e.getValue())) {
                if (n instanceof Node.ClassDef) {
                    List<Node.Expr> bs = ((Node.ClassDef) n).bases;
                    List<Integer> at = new ArrayList<Integer>();
                    List<String> found = new ArrayList<String>();
                    for (int i = 0; i < bs.size(); i++) {
                        Node.Expr b = bs.get(i);
                        String internal = javaBase(b);
                        if (internal != null) {
                            String why = unextendable(internal);
                            if (why != null) {
                                throw new PythonSyntaxError(e.getKey(), n.line, 0, "a Python class cannot extend the "
                                        + "Java class " + internal.substring(internal.lastIndexOf('/') + 1)
                                        .replace('$', '.') + ": " + why);
                            }
                            if (!imported.containsKey(internal)) {
                                imported.put(internal, imported.size());
                            }
                            at.add(i);
                            found.add(internal);
                        }
                    }
                    if (found.isEmpty()) {
                        continue;
                    }
                    // Several Java bases (a Painter that is also an Animation)
                    // make ONE peer that is all of them: the object Java is
                    // handed must be every type the Python class claims.
                    String key = peerKey(found, e.getKey(), n.line);
                    Integer id = peers.get(key);
                    if (id == null) {
                        id = peers.size();
                        peers.put(key, id);
                    }
                    Node.Name stub = new Node.Name(PEER + id);
                    stub.line = bs.get(at.get(0)).line;
                    bs.set(at.get(0), stub);
                    for (int k = at.size() - 1; k > 0; k--) {
                        bs.remove((int) at.get(k));
                    }
                    bases.add(key);
                }
            }
            if (!bases.isEmpty()) {
                addPeerStubs(e.getKey(), e.getValue(), bases);
            }
        }
        if (!peers.isEmpty()) {
            // _cn1peer reaches the runtime through the bridge like any import.
            String jb = "com/codename1/python/runtime/JavaBridge";
            if (cp.find(jb) == null) {
                throw new IllegalStateException("a Python class extends a Java class, which needs the Python "
                        + "runtime (codenameone-python-runtime) on the transpiler's class path");
            }
            if (!imported.containsKey(jb)) {
                imported.put(jb, imported.size());
            }
            modules.computeIfAbsent("java.com.codename1.python.runtime", k -> new TreeMap<String, String>())
                    .put("JavaBridge", jb);
            names.add("newPeer");
            names.add("peerAttr");
            names.add("superAttr");
        }
    }

    /// The prefix of the Python class standing between a Python class and the
    /// Java class it extends.
    private static final String PEER = "_cn1_peer";

    /// The key of the peer of a class with Java bases `found`: the Java class
    /// first (there may be one), then the interfaces in declaration order,
    /// joined by `+`, which no internal name contains.
    private String peerKey(List<String> found, String path, int line) {
        String cls = null;
        List<String> ifaces = new ArrayList<String>();
        for (String f : found) {
            if (cp.find(f).is(ClassPathReader.INTERFACE)) {
                if (!ifaces.contains(f)) {
                    ifaces.add(f);
                }
            } else if (cls == null) {
                cls = f;
            } else {
                throw new PythonSyntaxError(path, line, 0, "a Python class cannot extend two Java classes ("
                        + simple(cls) + ", " + simple(f) + ")");
            }
        }
        StringBuilder k = new StringBuilder(cls == null ? "" : cls);
        for (String i : ifaces) {
            k.append(k.length() == 0 ? "" : "+").append(i);
        }
        return k.toString();
    }

    /// The Java types a peer key names, its class (if any) first.
    private static List<String> peerParts(String key) {
        return Arrays.asList(key.split("\\+"));
    }

    /// The type whose `super` reaches non-abstract method `m` from a peer of
    /// `key`: null for the Java class's (plain `super.`), else the
    /// interface among the parts whose hierarchy has it as a default method.
    private String superOwner(String key, Member m) {
        List<String> parts = peerParts(key);
        String first = parts.get(0);
        boolean iface = cp.find(first).is(ClassPathReader.INTERFACE);
        if (!iface && hasConcrete(first, m, new HashSet<String>())) {
            return null;
        }
        for (String p : parts) {
            if (cp.find(p).is(ClassPathReader.INTERFACE) && hasConcrete(p, m, new HashSet<String>())) {
                return p;
            }
        }
        return iface ? first : null;
    }

    /// Whether `c` or a type above it (Object aside) implements `m`.
    private boolean hasConcrete(String c, Member m, Set<String> seen) {
        ClassInfo i = cp.find(c);
        if (i == null || "java/lang/Object".equals(c) || !seen.add(c)) {
            return false;
        }
        for (Member x : i.methods) {
            if (x.name.equals(m.name) && x.desc.equals(m.desc) && !x.is(ClassPathReader.ABSTRACT)
                    && !x.is(ClassPathReader.STATIC)) {
                return true;
            }
        }
        for (String s : supertypes(c)) {
            if (hasConcrete(s, m, seen)) {
                return true;
            }
        }
        return false;
    }

    /// Why Java class `internal` cannot be a Python class's base, or null.
    private String unextendable(String internal) {
        ClassInfo c = cp.find(internal);
        if (c == null) {
            return "it is not on the class path";
        }
        if ((c.access & 0x10) != 0) {
            return "it is final";
        }
        if (!c.is(ClassPathReader.INTERFACE) && ctorsOf(internal).isEmpty()) {
            return "it has no public or protected constructor";
        }
        return null;
    }

    private String javaInternal(String id) {
        for (Map<String, String> m : modules.values()) {
            String v = m.get(id);
            if (v != null) {
                return v;
            }
        }
        return null;
    }

    /// The constructors a subclass of `c` in another package can call.
    private List<Member> ctorsOf(String c) {
        List<Member> r = new ArrayList<Member>();
        ClassInfo i = cp.find(c);
        if (i != null) {
            for (Member m : i.methods) {
                if ("<init>".equals(m.name) && (m.access & 0x5) != 0 && !m.is(ClassPathReader.SYNTHETIC)) {
                    r.add(m);
                }
            }
        }
        return r;
    }

    /// The methods the peer of `base` overrides: every method a subclass in
    /// another package can override whose name a Python class defines, and
    /// every abstract method nothing in the hierarchy implements. Most
    /// derived first; one per name and parameter list.
    private List<Member> peerMethods(String base) {
        Map<String, Member> found = new LinkedHashMap<String, Member>();
        Set<String> concrete = new HashSet<String>();
        List<String> work = new ArrayList<String>();
        Set<String> done = new HashSet<String>();
        // Classes before interfaces: an interface's abstract method is
        // implemented by any class method of the same signature.
        List<String> ifaces = new ArrayList<String>();
        for (String root : peerParts(base)) {
            for (String cur = root; cur != null;) {
                ClassInfo i = cp.find(cur);
                if (i == null) {
                    break;
                }
                if (i.is(ClassPathReader.INTERFACE)) {
                    ifaces.add(cur);
                    break;
                }
                work.add(cur);
                ifaces.addAll(i.interfaces);
                cur = i.superName;
            }
        }
        if (!work.contains("java/lang/Object")) {
            // An interface's peer extends Object too, whose public methods
            // implement what an interface redeclares (Comparator.equals).
            work.add("java/lang/Object");
        }
        for (int k = 0; k < ifaces.size(); k++) { //NOPMD ForLoopCanBeForeach - the list grows while walked
            ClassInfo i = cp.find(ifaces.get(k));
            if (i != null && done.add(ifaces.get(k))) {
                work.add(ifaces.get(k));
                ifaces.addAll(i.interfaces);
            }
        }
        for (String cur : work) {
            ClassInfo i = cp.find(cur);
            boolean iface = i.is(ClassPathReader.INTERFACE);
            for (Member m : i.methods) {
                if (m.name.startsWith("<") || m.is(ClassPathReader.STATIC) || m.is(ClassPathReader.SYNTHETIC)
                        || m.is(ClassPathReader.BRIDGE) || (m.access & 0x2) != 0) {
                    continue;
                }
                String key = m.name + m.desc.substring(0, m.desc.indexOf(')') + 1);
                boolean abs = m.is(ClassPathReader.ABSTRACT);
                if (found.containsKey(key) || concrete.contains(key)) {
                    continue;
                }
                // Object's protected clone and finalize stay Java's.
                boolean visible = iface || (m.access & 0x1) != 0
                        || (m.access & 0x4) != 0 && !"java/lang/Object".equals(cur);
                boolean fin = (m.access & 0x10) != 0;
                if (abs && visible || !abs && visible && !fin && pyMethods.contains(m.name)) {
                    found.put(key, m);
                    calledFromJava.add(m.name);
                } else if (!abs) {
                    concrete.add(key);
                }
            }
        }
        return new ArrayList<Member>(found.values());
    }

    /// Puts before module `tree`'s first class the Python class standing for
    /// each Java base it extends: `class _cn1_peerN(JavaPeer)` with the base's
    /// number, and a method per overridden name that runs the Java
    /// superclass's, which is what `super().name(...)` in the Python class
    /// reaches.
    private void addPeerStubs(String path, Node.Module tree, Set<String> bases) {
        StringBuilder src = new StringBuilder("from _cn1peer import JavaPeer as _cn1_JavaPeer, java_super as _cn1_java_super\n");
        for (String b : bases) {
            int id = peers.get(b);
            src.append("class ").append(PEER).append(id).append("(_cn1_JavaPeer):\n");
            src.append("    _cn1_base = ").append(id).append('\n');
            Set<String> seen = new TreeSet<String>();
            for (Member m : peerMethods(b)) {
                if (!m.is(ClassPathReader.ABSTRACT) && seen.add(m.name) && !m.name.startsWith("__")) {
                    names.add(m.name);
                    String py = m.name;
                    src.append("    def ").append(py).append("(self, *args):\n");
                    src.append("        return _cn1_java_super(self, ").append(q(m.name)).append(")(*args)\n");
                }
            }
        }
        Node.Module stubs = Parser.parse(src.toString(), path);
        int at = 0;
        List<Node.Stmt> body = tree.body;
        while (at < body.size() && (body.get(at) instanceof Node.ImportFrom
                && "__future__".equals(((Node.ImportFrom) body.get(at)).module)
                || at == 0 && body.get(at) instanceof Node.ExprStmt
                && ((Node.ExprStmt) body.get(at)).value instanceof Node.Constant)) {
            at++;
        }
        for (Node.Stmt st : stubs.body) {
            st.line = body.isEmpty() ? 1 : body.get(Math.min(at, body.size() - 1)).line;
        }
        body.addAll(at, stubs.body);
    }

    /// The Java class a class statement's base `b` names -- an imported
    /// class (`Component`) or a class nested in one (`Feedback.Sink`) -- or
    /// null when it names a Python class.
    private String javaBase(Node.Expr b) {
        if (b instanceof Node.Name && javaName(((Node.Name) b).id)) {
            return javaInternal(((Node.Name) b).id);
        }
        if (b instanceof Node.Attribute) {
            String outer = javaBase(((Node.Attribute) b).value);
            if (outer != null) {
                String nested = outer + "$" + ((Node.Attribute) b).attr;
                if (cp.find(nested) != null) {
                    return nested;
                }
            }
        }
        return null;
    }

    private boolean javaName(String id) {
        for (Map<String, String> m : modules.values()) {
            if (m.containsKey(id)) {
                return true;
            }
        }
        return false;
    }

    /// Grows the universe to every class a used member can hand back.
    private void close() {
        List<String> work = new ArrayList<String>(imported.keySet());
        // What Java hands a Python override: PlatformArt.platform(MovingPlatform)
        // passes an object of a class the Python code never imports, and its
        // members must answer all the same (`p.getWidth()`).
        for (String base : peers.keySet()) {
            for (Member m : peerMethods(base)) {
                for (String p : params(m.desc)) {
                    addType(p, work);
                }
            }
        }
        while (!work.isEmpty()) {
            String c = work.remove(work.size() - 1);
            if (!universe.add(c)) {
                continue;
            }
            for (String s : supertypes(c)) {
                if (isPublic(s)) {
                    work.add(s);
                }
            }
            for (Member m : visibleMethods(c)) {
                if (!names.contains(m.name) && !(imported.containsKey(c) && "<init>".equals(m.name))) {
                    continue;
                }
                addType(returnType(m.desc), work);
                if (m.signature != null) {
                    // The type arguments erasure hides: a PlayerDto handed to
                    // a Callback<PlayerDto> reaches Python as an object whose
                    // members need dispatch code too.
                    java.util.regex.Matcher tm = java.util.regex.Pattern.compile("L([\\w/$]+)[;<]")
                            .matcher(m.signature);
                    while (tm.find()) {
                        // Not java.*: a signature names JDK types (Class<?>,
                        // TemporalField...) the device class library lacks, and
                        // the values Python gets this way are the app's DTOs.
                        if (!tm.group(1).startsWith("java/")) {
                            addType("L" + tm.group(1) + ";", work);
                        }
                    }
                }
                for (String p : params(m.desc)) {
                    String sam = samOf(p);
                    if (sam != null) {
                        Member sm = samMethod(p);
                        for (String q : params(sm.desc)) {
                            addType(q, work);
                        }
                    }
                }
            }
            for (Member f : visibleFields(c)) {
                if (names.contains(f.name)) {
                    addType(f.desc, work);
                }
            }
        }
    }

    private void addType(String desc, List<String> work) {
        if (desc.startsWith("L")) {
            String n = desc.substring(1, desc.length() - 1);
            if (!universe.contains(n) && isPublic(n)) {
                work.add(n);
            }
        }
    }

    private boolean isPublic(String internal) {
        ClassInfo c = cp.find(internal);
        if (c == null || !c.is(ClassPathReader.PUBLIC) || internal.contains("$$")) {
            return false;
        }
        // A nested class is nameable only through public enclosing classes; its
        // own flag says public for a member of a package-private outer class.
        int d = internal.lastIndexOf('$');
        return d < 0 || isPublic(internal.substring(0, d));
    }

    private List<String> supertypes(String c) {
        List<String> r = new ArrayList<String>();
        ClassInfo i = cp.find(c);
        if (i == null) {
            return r;
        }
        if (i.superName != null) {
            r.add(i.superName);
        }
        r.addAll(i.interfaces);
        return r;
    }

    /// Public methods a reference of type `c` can call that `c` declares
    /// itself, or inherits from a non-public superclass (whose methods Java
    /// lets a caller reach only through `c`).
    /// `Simd.allocaInt(n)` and its kin: a stack scratch array that must stay
    /// in the calling method (the compliance check refuses one passed on or
    /// returned), so the bridge can never hand one to Python.
    private static boolean simdAlloca(String owner, String name) {
        return "com/codename1/util/Simd".equals(owner) && name.startsWith("alloca")
                && name.length() > "alloca".length() && Character.isUpperCase(name.charAt("alloca".length()));
    }

    private List<Member> visibleMethods(String c) {
        List<Member> r = new ArrayList<Member>();
        Set<String> seen = new HashSet<String>();
        String cur = c;
        while (cur != null) {
            ClassInfo i = cp.find(cur);
            if (i == null) {
                break;
            }
            for (Member m : i.methods) {
                if (m.is(ClassPathReader.PUBLIC) && !m.is(ClassPathReader.BRIDGE) && !m.is(ClassPathReader.SYNTHETIC)
                        && !"<clinit>".equals(m.name) && (cur.equals(c) || !"<init>".equals(m.name))
                        && !simdAlloca(cur, m.name) && seen.add(m.name + m.desc)) {
                    r.add(m);
                }
            }
            if (i.superName == null || isPublic(i.superName)) {
                break;
            }
            cur = i.superName;
        }
        return r;
    }

    private List<Member> visibleFields(String c) {
        List<Member> r = new ArrayList<Member>();
        String cur = c;
        while (cur != null) {
            ClassInfo i = cp.find(cur);
            if (i == null) {
                break;
            }
            for (Member f : i.fields) {
                if (f.is(ClassPathReader.PUBLIC) && !f.is(ClassPathReader.SYNTHETIC)) {
                    r.add(f);
                }
            }
            if (i.superName == null || isPublic(i.superName)) {
                break;
            }
            cur = i.superName;
        }
        return r;
    }

    // ---- descriptors -----------------------------------------------------

    static List<String> params(String desc) {
        List<String> r = new ArrayList<String>();
        int i = 1;
        while (desc.charAt(i) != ')') {
            int s = i;
            while (desc.charAt(i) == '[') {
                i++;
            }
            if (desc.charAt(i) == 'L') {
                i = desc.indexOf(';', i);
            }
            i++;
            r.add(desc.substring(s, i));
        }
        return r;
    }

    static String returnType(String desc) {
        return desc.substring(desc.indexOf(')') + 1);
    }

    static String javaType(String d) {
        switch (d.charAt(0)) {
            case 'I': return "int";
            case 'J': return "long";
            case 'S': return "short";
            case 'B': return "byte";
            case 'C': return "char";
            case 'Z': return "boolean";
            case 'D': return "double";
            case 'F': return "float";
            case 'V': return "void";
            case '[': return javaType(d.substring(1)) + "[]";
            default: return d.substring(1, d.length() - 1).replace('/', '.').replace('$', '.');
        }
    }

    /// The single abstract method's interface if `desc` names a functional
    /// interface whose method it declares itself, else null.
    private String samOf(String desc) {
        if (!desc.startsWith("L")) {
            return null;
        }
        String n = desc.substring(1, desc.length() - 1);
        return samMethod(desc) != null && isPublic(n) ? n : null;
    }

    private Member samMethod(String desc) {
        if (!desc.startsWith("L")) {
            return null;
        }
        ClassInfo c = cp.find(desc.substring(1, desc.length() - 1));
        if (c == null || !c.is(ClassPathReader.INTERFACE)) {
            return null;
        }
        Member found = null;
        for (Member m : c.methods) {
            if (m.is(ClassPathReader.ABSTRACT) && !objectMethod(m)) {
                if (found != null) {
                    return null;
                }
                found = m;
            }
        }
        if (found == null) {
            return null;
        }
        for (String s : c.interfaces) {
            if (hasAbstract(s)) {
                return null;
            }
        }
        return found;
    }

    private boolean hasAbstract(String iface) {
        ClassInfo c = cp.find(iface);
        if (c == null) {
            return false;
        }
        for (Member m : c.methods) {
            if (m.is(ClassPathReader.ABSTRACT) && !objectMethod(m)) {
                return true;
            }
        }
        for (String s : c.interfaces) {
            // cn1-rule: VisitsAgain - interfaces nest a few deep, and a set for every question would cost more
            if (hasAbstract(s)) {
                return true;
            }
        }
        return false;
    }

    private static boolean objectMethod(Member m) {
        return ("equals".equals(m.name) && "(Ljava/lang/Object;)Z".equals(m.desc))
                || ("hashCode".equals(m.name) && "()I".equals(m.desc))
                || ("toString".equals(m.name) && "()Ljava/lang/String;".equals(m.desc));
    }

    // ---- argument checks and conversions --------------------------------

    /// How well a Python value fits a parameter: lower is more specific.
    private int rank(String d) {
        switch (d.charAt(0)) {
            case 'Z': case 'C':
                return 0;
            case 'I': return 1;
            case 'J': return 2;
            case 'S': case 'B': return 3;
            case 'F': return 5;
            case 'D': return 4;
            case '[': return 6;
            default:
                break;
        }
        if ("Ljava/lang/Object;".equals(d)) {
            return 20;
        }
        if ("Ljava/lang/String;".equals(d)) {
            return 4;
        }
        if (samOf(d) != null) {
            return 8;
        }
        ClassInfo c = cp.find(d.substring(1, d.length() - 1));
        return c != null && c.is(ClassPathReader.INTERFACE) ? 12 : 10 - Math.min(depth(d.substring(1, d.length() - 1)), 5);
    }

    private int depth(String c) {
        int n = 0;
        ClassInfo i = cp.find(c);
        while (i != null && i.superName != null) {
            n++;
            i = cp.find(i.superName);
        }
        return n;
    }

    private String check(String d, String e) {
        switch (d.charAt(0)) {
            case 'I': case 'J': case 'S': case 'B':
                return JB + ".isInt(" + e + ")";
            case 'D': case 'F':
                return JB + ".isReal(" + e + ")";
            case 'Z':
                return "(" + e + " instanceof " + RT + "PyBool)";
            case 'C':
                return JB + ".isChar(" + e + ")";
            default:
                break;
        }
        if (d.startsWith("[")) {
            return "arrOk" + arrayHelper(d) + "(" + e + ")";
        }
        String t = javaType(d);
        switch (d) {
            case "Ljava/lang/Object;":
                return "true";
            case "Ljava/lang/String;":
            case "Ljava/lang/CharSequence;":
                return "(" + JB + ".isNone(" + e + ") || " + e + " instanceof String)";
            case "Ljava/lang/Integer;": case "Ljava/lang/Long;": case "Ljava/lang/Short;": case "Ljava/lang/Byte;":
                return "(" + JB + ".isNone(" + e + ") || " + JB + ".isInt(" + e + "))";
            case "Ljava/lang/Double;": case "Ljava/lang/Float;":
                return "(" + JB + ".isNone(" + e + ") || " + JB + ".isReal(" + e + "))";
            case "Ljava/lang/Boolean;":
                return "(" + JB + ".isNone(" + e + ") || " + e + " instanceof " + RT + "PyBool)";
            case "Ljava/lang/Character;":
                return "(" + JB + ".isNone(" + e + ") || " + JB + ".isChar(" + e + "))";
            case "Ljava/lang/Class;":
                // An imported class, or one the program defines: see convert.
                return "(" + JB + ".isNone(" + e + ") || " + JB + ".asClass(" + e + ") != null)";
            case "Ljava/util/List;": case "Ljava/util/Collection;": case "Ljava/lang/Iterable;":
                return "(" + JB + ".isSequence(" + e + ") || " + JB + ".toJava(" + e + ") instanceof " + t
                        + " || " + JB + ".isNone(" + e + "))";
            case "Ljava/util/Map;":
                return "(" + e + " instanceof " + RT + "PyDict || " + JB + ".toJava(" + e + ") instanceof " + t
                        + " || " + JB + ".isNone(" + e + "))";
            default:
                break;
        }
        String c = "(" + JB + ".isNone(" + e + ") || " + JB + ".toJava(" + e + ") instanceof " + t;
        if (samOf(d) != null) {
            c += " || " + JB + ".isFunction(" + e + ")";
        }
        return c + ")";
    }

    private String convert(String d, String e) {
        switch (d.charAt(0)) {
            case 'I': return "(int) " + JB + ".asLong(" + e + ")";
            case 'J': return JB + ".asLong(" + e + ")";
            case 'S': return "(short) " + JB + ".asLong(" + e + ")";
            case 'B': return "(byte) " + JB + ".asLong(" + e + ")";
            case 'D': return JB + ".asDouble(" + e + ")";
            case 'F': return "(float) " + JB + ".asDouble(" + e + ")";
            case 'Z': return JB + ".asBoolean(" + e + ")";
            case 'C': return JB + ".asChar(" + e + ")";
            default:
                break;
        }
        String t = javaType(d);
        String none = JB + ".isNone(" + e + ") ? null : ";
        switch (d) {
            case "Ljava/lang/Object;":
                return JB + ".toJava(" + e + ")";
            case "Ljava/lang/Integer;":
                return "(" + none + "Integer.valueOf((int) " + JB + ".asLong(" + e + ")))";
            case "Ljava/lang/Long;":
                return "(" + none + "Long.valueOf(" + JB + ".asLong(" + e + ")))";
            case "Ljava/lang/Short;":
                return "(" + none + "Short.valueOf((short) " + JB + ".asLong(" + e + ")))";
            case "Ljava/lang/Byte;":
                return "(" + none + "Byte.valueOf((byte) " + JB + ".asLong(" + e + ")))";
            case "Ljava/lang/Double;":
                return "(" + none + "Double.valueOf(" + JB + ".asDouble(" + e + ")))";
            case "Ljava/lang/Float;":
                return "(" + none + "Float.valueOf((float) " + JB + ".asDouble(" + e + ")))";
            case "Ljava/lang/Boolean;":
                return "(" + none + "Boolean.valueOf(" + JB + ".asBoolean(" + e + ")))";
            case "Ljava/lang/Character;":
                return "(" + none + "Character.valueOf(" + JB + ".asChar(" + e + ")))";
            case "Ljava/lang/Class;":
                // A class written in Python has a Class too, that of its
                // compiled instances, so it can be the key Java asks for
                // (Form.getLayeredPane(Class, boolean)).
                return "((" + t + ") " + JB + ".asClass(" + e + "))";
            case "Ljava/util/List;": case "Ljava/util/Collection;": case "Ljava/lang/Iterable;":
                return "((" + t + ") " + JB + ".toJavaList(" + e + "))";
            case "Ljava/util/Map;":
                return "((" + t + ") " + JB + ".toJavaMap(" + e + "))";
            default:
                break;
        }
        if (d.startsWith("[")) {
            return "arr" + arrayHelper(d) + "(" + e + ")";
        }
        if (samOf(d) != null) {
            return adapter(d) + "(" + e + ")";
        }
        return "((" + t + ") " + JB + ".toJava(" + e + "))";
    }

    /// The id of the helpers that accept and build array type `d` from a
    /// Python list or tuple, element by element and recursively for nested
    /// arrays (`Object[][]`), as well as from a Java array of that type.
    /// Every element is checked before it is converted: a cast that fails
    /// does not throw on ParparVM, it hands the wrong object on.
    private int arrayHelper(String d) {
        Integer id = arrays.get(d);
        if (id != null) {
            return id;
        }
        id = arrays.size();
        arrays.put(d, id);
        String t = javaType(d);
        String elem = d.substring(1);
        String et = javaType(elem);
        // new T[n] for T itself an array: the dimensions go after the length.
        String alloc = et.contains("[") ? et.substring(0, et.indexOf('[')) + "[n]" + et.substring(et.indexOf('['))
                : et.replaceAll("<.*>", "") + "[n]";
        String okElem = check(elem, "x");
        String conv = convert(elem, "x");
        StringBuilder sb = adapterCode;
        sb.append("    static boolean arrOk").append(id).append("(Object e) {\n");
        // None is not accepted here: the overload pass that lets None stand
        // for a null array runs last (see noneArrays), so a non-array
        // reference overload wins first -- String.valueOf(None) is "null",
        // not char[]'s NullPointerException. Accepting it here too made
        // every array overload match None in the ordinary passes.
        sb.append("        if (").append(JB).append(".toJava(e) instanceof ").append(t).append(") {\n");
        sb.append("            return true;\n        }\n");
        sb.append("        if (!").append(JB).append(".isSequence(e)) {\n            return false;\n        }\n");
        sb.append("        int n = ").append(JB).append(".seqLen(e);\n");
        sb.append("        for (int i = 0; i < n; i++) {\n");
        sb.append("            Object x = ").append(JB).append(".seqItem(e, i);\n");
        sb.append("            if (!").append(okElem).append(") {\n                return false;\n            }\n");
        sb.append("        }\n        return true;\n    }\n\n");
        sb.append("    @SuppressWarnings({\"rawtypes\", \"unchecked\"})\n");
        sb.append("    static ").append(t).append(" arr").append(id).append("(Object e) {\n");
        sb.append("        Object j = ").append(JB).append(".toJava(e);\n");
        sb.append("        if (j == null || j instanceof ").append(t).append(") {\n");
        sb.append("            return (").append(t).append(") j;\n        }\n");
        sb.append("        int n = ").append(JB).append(".seqLen(e);\n");
        sb.append("        ").append(t).append(" r = new ").append(alloc).append(";\n");
        sb.append("        for (int i = 0; i < n; i++) {\n");
        sb.append("            Object x = ").append(JB).append(".seqItem(e, i);\n");
        sb.append("            r[i] = ").append(conv).append(";\n");
        sb.append("        }\n        return r;\n    }\n\n");
        return id;
    }

    /// The Java value `e` of type `d` as Python sees it.
    private static String toPy(String d, String e) {
        switch (d.charAt(0)) {
            case 'I': case 'J': case 'S': case 'B':
                return RT + "PyInt.of((long) " + e + ")";
            case 'D': case 'F':
                return RT + "Py.ofFloat(" + e + ")";
            case 'Z':
                return RT + "Py.bool(" + e + ")";
            case 'C':
                return "String.valueOf(" + e + ")";
            default:
                return JB + ".toPy(" + e + ")";
        }
    }

    /// A Python callable's result returned from an adapter as type `d`.
    private String fromPy(String d, String e) {
        if (d.length() == 1 || "Ljava/lang/Object;".equals(d) || d.startsWith("[")) {
            // An array result may be a Python list: convert builds the array.
            return convert(d, e);
        }
        return "((" + javaType(d) + ") " + JB + ".toJava(" + e + "))";
    }

    /// The method that wraps a Python callable as functional interface `d`.
    private String adapter(String d) {
        Integer id = adapters.get(d);
        if (id != null) {
            return "adapt" + id;
        }
        id = adapters.size();
        adapters.put(d, id);
        String t = javaType(d);
        Member m = samMethod(d);
        List<String> ps = params(m.desc);
        String ret = returnType(m.desc);
        StringBuilder sb = adapterCode;
        sb.append("    @SuppressWarnings({\"rawtypes\", \"unchecked\"})\n");
        sb.append("    static ").append(t).append(" adapt").append(id).append("(final Object fn) {\n");
        sb.append("        Object j = ").append(JB).append(".toJava(fn);\n");
        sb.append("        if (j == null || j instanceof ").append(t).append(") {\n");
        sb.append("            return (").append(t).append(") j;\n        }\n");
        sb.append("        return new ").append(t).append("() {\n");
        sb.append("            @Override\n            public ").append(javaType(ret)).append(' ').append(m.name).append('(');
        StringBuilder args = new StringBuilder();
        for (int i = 0; i < ps.size(); i++) {
            if (i > 0) {
                sb.append(", ");
                args.append(", ");
            }
            sb.append(javaType(ps.get(i))).append(" p").append(i);
            args.append(toPy(ps.get(i), "p" + i));
        }
        sb.append(") {\n");
        String call = JB + ".callPy(fn, new Object[] {" + args + "})";
        if ("V".equals(ret)) {
            sb.append("                ").append(call).append(";\n");
        } else {
            sb.append("                Object r = ").append(call).append(";\n");
            sb.append("                return ").append(fromPy(ret, "r")).append(";\n");
        }
        sb.append("            }\n        };\n    }\n\n");
        return "adapt" + id;
    }

    // ---- emission ---------------------------------------------------------

    /// Appends the overload tests of `ms`, called on `recv` (a class name for
    /// static calls and `new` for constructors).
    private void overloads(StringBuilder sb, List<Member> ms, String recv, String name, String ind, boolean ctor) {
        List<Member> sorted = new ArrayList<Member>(ms);
        sorted.sort(Comparator.comparingInt((Member m) -> params(m.desc).size()).thenComparingInt(m -> {
            int s = 0;
            for (String p : params(m.desc)) {
                s += rank(p);
            }
            return s;
        }));
        for (Member m : sorted) {
            List<String> ps = params(m.desc);
            emitCall(sb, m, ps, recv, name, ind, ctor, false);
        }
        for (Member m : sorted) {
            if (m.is(ClassPathReader.VARARGS)) {
                emitCall(sb, m, params(m.desc), recv, name, ind, ctor, true);
            }
        }
        // None is a null array, as it is null for any other reference
        // parameter. It is tried last, so an overload taking a non-array
        // reference wins (String.valueOf(None) is "null", not the char[]
        // overload's NullPointerException), and a varargs parameter keeps
        // spreading None into one null element.
        for (Member m : sorted) {
            List<String> ps = params(m.desc);
            int last = m.is(ClassPathReader.VARARGS) ? ps.size() - 1 : ps.size();
            boolean array = false;
            for (int i = 0; i < last; i++) {
                array |= ps.get(i).startsWith("[");
            }
            if (array) {
                noneArrays = true;
                try {
                    emitCall(sb, m, ps, recv, name, ind, ctor, false);
                } finally {
                    noneArrays = false;
                }
            }
        }
    }

    /// True while emitting the overload pass that lets None stand for an array.
    private boolean noneArrays;

    private String owner(Member m, String named) {
        String d = declaredIn.get(m);
        return d == null ? named : javaType("L" + d + ";");
    }

    private void emitCall(StringBuilder sb, Member m, List<String> ps, String recv, String name, String ind,
            boolean ctor, boolean spread) {
        if (!ctor && m.is(ClassPathReader.STATIC)) {
            recv = owner(m, recv);
        }
        int n = ps.size();
        StringBuilder cond = new StringBuilder();
        StringBuilder call = new StringBuilder();
        int fixed = spread ? n - 1 : n;
        cond.append(spread ? "args.length >= " + fixed : "args.length == " + n);
        for (int i = 0; i < fixed; i++) {
            String c = check(ps.get(i), "args[" + i + "]");
            boolean trailingVarargs = i == n - 1 && m.is(ClassPathReader.VARARGS);
            if (noneArrays && ps.get(i).startsWith("[") && !trailingVarargs) {
                c = "(" + JB + ".isNone(args[" + i + "]) || " + c + ")";
            }
            if (!"true".equals(c)) {
                cond.append(" && ").append(c);
            }
            if (i > 0) {
                call.append(", ");
            }
            call.append(convert(ps.get(i), "args[" + i + "]"));
        }
        sb.append(ind).append("if (").append(cond).append(") {\n");
        String in = ind + "    ";
        if (spread) {
            String el = ps.get(n - 1).substring(1);
            sb.append(in).append("boolean ok = true;\n");
            sb.append(in).append("for (int i = ").append(fixed).append("; i < args.length; i++) {\n");
            sb.append(in).append("    if (!").append(check(el, "args[i]")).append(") {\n");
            sb.append(in).append("        ok = false;\n").append(in).append("        break;\n");
            sb.append(in).append("    }\n").append(in).append("}\n");
            sb.append(in).append("if (ok) {\n");
            String arr = javaType(el);
            String newArr = arr.contains("[") ? "new " + arr.substring(0, arr.indexOf('[')) + "[args.length - "
                    + fixed + "]" + arr.substring(arr.indexOf('[')) : "new " + arr + "[args.length - " + fixed + "]";
            sb.append(in).append("    ").append(javaType(ps.get(n - 1))).append(" va = ").append(newArr).append(";\n");
            sb.append(in).append("    for (int i = ").append(fixed).append("; i < args.length; i++) {\n");
            sb.append(in).append("        va[i - ").append(fixed).append("] = ").append(convert(el, "args[i]")).append(";\n");
            sb.append(in).append("    }\n");
            if (fixed > 0) {
                call.append(", ");
            }
            call.append("va");
            in = in + "    ";
        }
        String ret = ctor ? "L;" : returnType(m.desc);
        String invocation = ctor ? "new " + recv + "(" + call + ")" : recv + "." + name + "(" + call + ")";
        if (ctor && peerSelf != null) {
            String all = call.length() == 0 ? peerSelf : peerSelf + ", " + call;
            sb.append(in).append("return new ").append(RT).append("PyJavaObject(new ").append(recv).append('(')
                    .append(all).append("));\n");
        } else if (!ctor && (releaseAll || blocking(name, recv))) {
            // The arguments are converted while this thread still holds the
            // GIL; only the Java call itself runs without it.
            StringBuilder hoisted = new StringBuilder();
            StringBuilder plain = new StringBuilder();
            int k = 0;
            for (String piece : splitArgs(call.toString())) {
                sb.append(in).append("final Object b").append(k).append(" = ").append(piece).append(";\n");
                hoisted.append(k > 0 ? ", " : "").append("(").append(typeOfArg(ps, k, spread, fixed)).append(") b")
                        .append(k);
                k++;
            }
            plain.append(recv).append('.').append(name).append('(').append(hoisted).append(')');
            sb.append(in).append("int gil = ").append(RT).append("Gil.release();\n");
            if ("V".equals(ret)) {
                sb.append(in).append("try {\n").append(in).append("    ").append(plain).append(";\n");
                sb.append(in).append("} finally {\n").append(in).append("    ").append(RT).append("Gil.restore(gil);\n")
                        .append(in).append("}\n");
                sb.append(in).append("return ").append(RT).append("Py.NONE;\n");
            } else {
                sb.append(in).append(javaType(ret)).append(" r;\n");
                sb.append(in).append("try {\n").append(in).append("    r = ").append(plain).append(";\n");
                sb.append(in).append("} finally {\n").append(in).append("    ").append(RT).append("Gil.restore(gil);\n")
                        .append(in).append("}\n");
                sb.append(in).append("return ").append(toPy(ret, "r")).append(";\n");
            }
        } else if ("V".equals(ret)) {
            sb.append(in).append(invocation).append(";\n");
            sb.append(in).append("return ").append(RT).append("Py.NONE;\n");
        } else {
            sb.append(in).append("return ").append(toPy(ret, invocation)).append(";\n");
        }
        if (spread) {
            sb.append(ind).append("    }\n");
        }
        sb.append(ind).append("}\n");
    }

    /// One Java subclass per Java class a Python class extends, and
    /// `createPeer`, which makes one for a Python object.
    private void emitPeers(StringBuilder body) {
        if (peers.isEmpty()) {
            return;
        }
        List<String[]> cases = new ArrayList<String[]>();
        for (Map.Entry<String, Integer> e : peers.entrySet()) {
            String key = e.getKey();
            List<String> parts = peerParts(key);
            String base = parts.get(0);
            int id = e.getValue();
            String cls = "Peer" + id;
            boolean iface = cp.find(base).is(ClassPathReader.INTERFACE);
            String bt = javaType("L" + base + ";");
            body.append("    static final class ").append(cls).append(iface ? " implements " : " extends ").append(bt)
                    .append(iface ? ", " : " implements ");
            for (int k = 1; k < parts.size(); k++) {
                body.append(javaType("L" + parts.get(k) + ";")).append(", ");
            }
            body.append(RT).append("PyPeer {\n");
            body.append("        private final Object py;\n        private String sup;\n        private Thread supThread;\n\n");
            List<Member> ctors = iface ? new ArrayList<Member>() : ctorsOf(base);
            if (iface) {
                body.append("        ").append(cls).append("(Object py) {\n            this.py = py;\n        }\n\n");
            }
            for (Member c : ctors) {
                List<String> ps = params(c.desc);
                body.append("        ").append(cls).append("(Object py");
                StringBuilder args = new StringBuilder();
                for (int i = 0; i < ps.size(); i++) {
                    body.append(", ").append(javaType(ps.get(i))).append(" a").append(i);
                    args.append(i > 0 ? ", " : "").append('a').append(i);
                }
                body.append(") {\n            super(").append(args).append(");\n            this.py = py;\n        }\n\n");
            }
            body.append("        @Override\n        public Object cn1Python() {\n            return py;\n        }\n\n");
            body.append("        @Override\n        public void cn1Super(String name) {\n            sup = name;\n            supThread = Thread.currentThread();\n        }\n\n");
            for (Member m : peerMethods(key)) {
                emitOverride(body, m, superOwner(key, m));
            }
            emitProtectedCalls(body, base, iface);
            body.append("    }\n\n");
            body.append("    private static Object peer").append(id).append("(Object self, Object[] args) {\n");
            if (iface) {
                body.append("        if (args.length == 0) {\n            return new ").append(RT).append("PyJavaObject(new ")
                        .append(cls).append("(self));\n        }\n");
            } else {
                peerSelf = "self";
                tryOpen(body);
                overloads(body, ctors, cls, null, "            ", true);
                tryClose(body);
                peerSelf = null;
            }
            body.append("        throw ").append(JB).append(".noOverload(").append(q(simple(base)))
                    .append(", \"__init__\", args, ").append(q(signatures(ctors, simple(base)))).append(");\n    }\n\n");
            cases.add(new String[] {String.valueOf(id), "return peer" + id + "(self, args);"});
        }
        dispatch(body, parts, "@Override\n    public Object createPeer(int base, Object self, Object[] args)", "base",
                "base, self, args", cases, "null");
        // isinstance/issubclass of a Python subclass against an imported Java
        // class: answered from the class hierarchy at build time, since the
        // device has no Class.isAssignableFrom.
        List<String[]> extendsCases = new ArrayList<String[]>();
        for (Map.Entry<String, Integer> e : peers.entrySet()) {
            Set<String> seen = new LinkedHashSet<String>();
            List<String> todo = new ArrayList<String>();
            todo.add(e.getKey());
            while (!todo.isEmpty()) {
                String c = todo.remove(todo.size() - 1);
                if (seen.add(c)) {
                    todo.addAll(supertypes(c));
                }
            }
            StringBuilder test = new StringBuilder();
            for (String c : seen) {
                Integer id = imported.get(c);
                if (id != null) {
                    test.append(test.length() == 0 ? "" : " || ").append("cls == ").append(id);
                }
            }
            extendsCases.add(new String[] {String.valueOf(e.getValue()),
                    "return " + (test.length() == 0 ? "false" : test) + ";"});
        }
        dispatch(body, parts, "@Override\n    public boolean peerExtends(int base, int cls)", "base", "base, cls",
                extendsCases, "false");
    }

    /// `cn1Has` and `cn1Call` of a peer: the protected instance methods of
    /// `base` and its superclasses that the Python code names. The member
    /// dispatch is written outside the base's package and cannot call them;
    /// the peer is a subclass, and can. A method the peer overrides is called
    /// through the override, so `super().calcPreferredSize()` (which marks
    /// the next override entered) still reaches the Java one.
    private void emitProtectedCalls(StringBuilder body, String base, boolean iface) {
        Map<String, List<Member>> byName = new TreeMap<String, List<Member>>();
        Set<String> seen = new HashSet<String>();
        for (String cur = iface ? null : base; cur != null && !"java/lang/Object".equals(cur); ) {
            ClassInfo i = cp.find(cur);
            if (i == null) {
                break;
            }
            for (Member m : i.methods) {
                if ((m.access & 0x4) == 0 || m.name.startsWith("<") || m.is(ClassPathReader.STATIC)
                        || m.is(ClassPathReader.SYNTHETIC) || m.is(ClassPathReader.BRIDGE)
                        || !names.contains(m.name) || !seen.add(m.name + m.desc)) {
                    continue;
                }
                byName.computeIfAbsent(m.name, k -> new ArrayList<Member>()).add(m);
            }
            cur = i.superName;
        }
        body.append("        @Override\n        public boolean cn1Has(String name) {\n");
        if (byName.isEmpty()) {
            body.append("            return false;\n");
        } else {
            body.append("            switch (name) {\n");
            for (String n : byName.keySet()) {
                body.append("                case ").append(q(n)).append(":\n");
            }
            body.append("                    return true;\n                default:\n                    return false;\n"
                    + "            }\n");
        }
        body.append("        }\n\n");
        body.append("        @Override\n        public Object cn1Call(String name, Object[] args) {\n");
        if (!byName.isEmpty()) {
            tryOpen(body);
            body.append("            switch (name) {\n");
            for (Map.Entry<String, List<Member>> e : byName.entrySet()) {
                body.append("                case ").append(q(e.getKey())).append(": {\n");
                releaseAll = true;
                overloads(body, e.getValue(), "this", e.getKey(), "                    ", false);
                releaseAll = false;
                body.append("                    break;\n                }\n");
            }
            body.append("                default:\n                    break;\n            }\n");
            tryClose(body);
        }
        body.append("            throw ").append(JB).append(".noOverload(").append(q(simple(base)))
                .append(", name, args, name);\n        }\n\n");
    }

    /// The override of `m` in a peer: the Python method of the same name when
    /// the Python class defines one, else the Java superclass's.
    private void emitOverride(StringBuilder body, Member m, String owner) {
        boolean iface = owner != null;
        List<String> ps = params(m.desc);
        String ret = returnType(m.desc);
        boolean abs = m.is(ClassPathReader.ABSTRACT);
        String mod = iface || (m.access & 0x1) != 0 ? "public" : "protected";
        body.append("        @Override\n        ").append(mod).append(' ').append(javaType(ret)).append(' ')
                .append(m.name).append('(');
        StringBuilder args = new StringBuilder();
        StringBuilder pyArgs = new StringBuilder();
        for (int i = 0; i < ps.size(); i++) {
            body.append(i > 0 ? ", " : "").append(javaType(ps.get(i))).append(" p").append(i);
            args.append(i > 0 ? ", " : "").append('p').append(i);
            pyArgs.append(i > 0 ? ", " : "").append(toPy(ps.get(i), "p" + i));
        }
        body.append(") {\n");
        // The whole override holds the GIL: the method lookup can run Python (a
        // property, a descriptor), and so can converting the arguments and the
        // result. A call on a peer gives the lock up (emitCall's releaseAll), so
        // this may be entered by any thread while another one runs Python.
        // Only the Java super call runs without it, as any Java call might wait
        // for a thread that needs the lock.
        String gil = RT + "Gil";
        body.append("            ").append(gil).append(".enter();\n");
        body.append("            try {\n");
        // The super-call marker is the setting thread's own: another thread
        // entering this override meanwhile must still reach the Python method.
        body.append("            boolean s = ").append(q(m.name))
                .append(".equals(sup) && supThread == Thread.currentThread();\n");
        body.append("            if (s) {\n                sup = null;\n                supThread = null;\n            }\n");
        body.append("            Object f = s || py == null ? null : ").append(JB).append(".peerMethod(py, ")
                .append(q(m.name)).append(");\n");
        body.append("            if (f == null) {\n");
        boolean callSuper = !abs && !(iface && m.is(ClassPathReader.ABSTRACT));
        if (!callSuper) {
            body.append("                throw ").append(RT).append("Py.error(").append(RT).append("Py.NOT_IMPLEMENTED_ERROR, ")
                    .append(q(m.name + " is abstract and the Python class does not define it")).append(");\n");
        } else {
            String sup = (iface ? javaType("L" + owner + ";") + ".super." : "super.") + m.name + "(" + args + ")";
            body.append("                int g = ").append(gil).append(".release();\n");
            body.append("                try {\n");
            body.append("                    ").append("V".equals(ret) ? sup + ";\n                    return;\n" : "return " + sup + ";\n");
            body.append("                } catch (RuntimeException e) {\n                    throw e;\n");
            body.append("                } catch (Exception e) {\n                    throw ").append(JB)
                    .append(".javaError(e);\n                } finally {\n                    ").append(gil)
                    .append(".restore(g);\n                }\n");
        }
        body.append("            }\n");
        String call = RT + "Py.obj(f).call(new Object[] {" + pyArgs + "}, " + RT + "Py.NO_KW)";
        if ("V".equals(ret)) {
            body.append("            ").append(call).append(";\n");
        } else {
            body.append("            Object r = ").append(call).append(";\n");
            body.append("            return ").append(fromPy(ret, "r")).append(";\n");
        }
        body.append("            } finally {\n                ").append(gil).append(".exit();\n            }\n");
        body.append("        }\n\n");
    }

    /// Java methods that wait for another thread, which may need to run
    /// Python meanwhile: `Thread.join`, `Display.invokeAndBlock` (its body
    /// runs on a thread of its own), `NetworkManager.addToQueueAndWait`
    /// (a response listener runs on the network thread), the
    /// `java.util.concurrent` waits. The bridge releases the GIL for the call,
    /// as `time.sleep` and Python's locks do; holding it, the waiting thread
    /// and the one it waits for deadlock. Names alone decide it, so a
    /// method of one of these names elsewhere merely gives the lock up for
    /// the call -- correct, and cheap next to a wait.
    private static final Set<String> BLOCKING = new HashSet<String>(Arrays.asList(
            "join", "sleep", "wait", "await", "invokeAndBlock", "callSeriallyAndWait", "addToQueueAndWait",
            "take", "acquire", "lockInterruptibly", "invokeAll", "invokeAny", "awaitTermination"));

    /// Codename One calls that can run a modal loop (see [#blocking]).
    private static final Set<String> MODAL = new HashSet<String>(Arrays.asList(
            "show", "showMessage", "showPacked", "showStretched", "showDialog"));

    /// Set while emitting calls that give up the lock whatever their name:
    /// those on a peer (the member dispatch's peer branch and `cn1Call`).
    private boolean releaseAll;

    /// The Java bases of Python classes and every class above them.
    private Set<String> peerAncestors() {
        Set<String> r = new HashSet<String>();
        List<String> todo = new ArrayList<String>();
        for (String k : peers.keySet()) {
            todo.addAll(peerParts(k));
        }
        while (!todo.isEmpty()) {
            String c = todo.remove(todo.size() - 1);
            if (r.add(c)) {
                todo.addAll(supertypes(c));
            }
        }
        return r;
    }

    private static boolean blocking(String name, String recv) {
        // Codename One's modal and animated calls wait in invokeAndBlock
        // inside: a Dialog's show, ToastBar.showMessage (it slides the bar
        // in and waits), every `...AndWait`. Held across them, the GIL
        // deadlocks the EDT against a Python peer the repaint calls back
        // (a GameView's frame on the AWT thread).
        return BLOCKING.contains(name) || MODAL.contains(name) || name.endsWith("AndWait")
                || name.endsWith("AndBlock") || "get".equals(name) && recv.contains("java.util.concurrent.");
    }

    /// The top-level comma-separated pieces of an argument list.
    private static List<String> splitArgs(String call) {
        List<String> r = new ArrayList<String>();
        int depth = 0;
        boolean str = false;
        int start = 0;
        for (int i = 0; i < call.length(); i++) {
            char c = call.charAt(i);
            if (str) {
                if (c == '\\') {
                    i++;
                } else if (c == '"') {
                    str = false;
                }
            } else if (c == '"') {
                str = true;
            } else if (c == '(' || c == '[' || c == '{') {
                depth++;
            } else if (c == ')' || c == ']' || c == '}') {
                depth--;
            } else if (c == ',' && depth == 0) {
                r.add(call.substring(start, i).trim());
                start = i + 1;
            }
        }
        if (call.trim().length() > 0) {
            r.add(call.substring(start).trim());
        }
        return r;
    }

    private String typeOfArg(List<String> ps, int k, boolean spread, int fixed) {
        return javaType(ps.get(spread && k >= fixed ? ps.size() - 1 : k));
    }

    private static String signatures(List<Member> ms, String name) {
        Set<String> s = new TreeSet<String>();
        for (Member m : ms) {
            StringBuilder b = new StringBuilder(name).append('(');
            List<String> ps = params(m.desc);
            for (int i = 0; i < ps.size(); i++) {
                if (i > 0) {
                    b.append(", ");
                }
                String t = javaType(ps.get(i));
                b.append(t.substring(t.lastIndexOf('.') + 1));
            }
            s.add(b.append(')').toString());
        }
        return String.join(" or ", s);
    }

    private static String q(String s) {
        return "\"" + s + "\"";
    }

    private static void tryOpen(StringBuilder sb) {
        sb.append("        try {\n");
    }

    private static void tryClose(StringBuilder sb) {
        sb.append("        } catch (").append(RT).append("PyException e) {\n            throw e;\n");
        sb.append("        } catch (Exception e) {\n            throw ").append(JB).append(".javaError(e);\n        }\n");
    }

    private String emit(String pkg) {
        List<String> ids = new ArrayList<String>(imported.keySet());
        // Subtypes before their supertypes, so an override is found first
        // and an `instanceof` of the wider type does not take it.
        List<String> order = new ArrayList<String>(universe);
        Map<String, Integer> depths = new LinkedHashMap<String, Integer>();
        for (String c : order) {
            depths.put(c, typeDepth(c, new HashSet<String>()));
        }
        order.sort(Comparator.comparingInt((String c) -> -depths.get(c)).thenComparing(c -> c));

        Map<String, Map<String, List<Member>>> instanceMethods = new TreeMap<String, Map<String, List<Member>>>();
        Map<String, Map<String, Member>> instanceFields = new TreeMap<String, Map<String, Member>>();
        for (String c : order) {
            for (Member m : visibleMethods(c)) {
                if (!m.is(ClassPathReader.STATIC) && !"<init>".equals(m.name) && names.contains(m.name)) {
                    instanceMethods.computeIfAbsent(m.name, k -> new LinkedHashMap<String, List<Member>>())
                            .computeIfAbsent(c, k -> new ArrayList<Member>()).add(m);
                }
            }
            for (Member f : visibleFields(c)) {
                if (!f.is(ClassPathReader.STATIC) && names.contains(f.name)) {
                    instanceFields.computeIfAbsent(f.name, k -> new LinkedHashMap<String, Member>()).putIfAbsent(c, f);
                }
            }
        }

        StringBuilder body = new StringBuilder();
        // construct
        Map<String, String> newAt = new HashMap<String, String>();
        for (String c : ids) {
            ClassInfo ci = cp.find(c);
            if (ci.is(ClassPathReader.ABSTRACT) || ci.is(ClassPathReader.INTERFACE)) {
                continue;
            }
            List<Member> ctors = new ArrayList<Member>();
            for (Member m : visibleMethods(c)) {
                if ("<init>".equals(m.name)) {
                    ctors.add(m);
                }
            }
            StringBuilder h = new StringBuilder();
            h.append("    @SuppressWarnings({\"rawtypes\", \"unchecked\"})\n");
            h.append("    private static Object new").append(imported.get(c)).append("(Object[] args) {\n");
            tryOpen(h);
            overloads(h, ctors, javaType("L" + c + ";"), null, "            ", true);
            tryClose(h);
            h.append("        throw ").append(JB).append(".noOverload(").append(q(simple(c))).append(", \"__init__\", args, ")
                    .append(q(signatures(ctors, simple(c)))).append(");\n    }\n\n");
            newAt.put(c, parts.place(h.toString()));
        }
        body.append("    @Override\n    public Object construct(int cls, Object[] args) {\n");
        body.append("        switch (cls) {\n");
        for (String c : ids) {
            String at = newAt.get(c);
            if (at != null) {
                body.append("            case ").append(imported.get(c)).append(": return ").append(at).append("new")
                        .append(imported.get(c)).append("(args);\n");
            }
        }
        body.append("            default: return null;\n        }\n    }\n\n");

        emitPeers(body);

        // statics
        Map<Integer, Map<String, List<Member>>> staticMethods = new TreeMap<Integer, Map<String, List<Member>>>();
        Map<Integer, Map<String, Member>> staticFields = new TreeMap<Integer, Map<String, Member>>();
        for (String c : ids) {
            int id = imported.get(c);
            String cur = c;
            while (cur != null && cp.find(cur) != null) {
                for (Member m : visibleMethods(cur)) {
                    if (m.is(ClassPathReader.STATIC) && names.contains(m.name)) {
                        if (!cur.equals(c)) {
                            declaredIn.put(m, cur);
                        }
                        staticMethods.computeIfAbsent(id, k -> new TreeMap<String, List<Member>>())
                                .computeIfAbsent(m.name, k -> new ArrayList<Member>()).add(m);
                    }
                }
                for (Member f : visibleFields(cur)) {
                    if (f.is(ClassPathReader.STATIC) && (looksUpNames || names.contains(f.name))) {
                        if (!cur.equals(c)) {
                            declaredIn.putIfAbsent(f, cur);
                        }
                        staticFields.computeIfAbsent(id, k -> new TreeMap<String, Member>()).putIfAbsent(f.name, f);
                    }
                }
                ClassInfo ci = cp.find(cur);
                cur = ci.superName;
                if (cur != null && !isPublic(cur)) {
                    break;
                }
            }
        }
        // One method per class, and per STATIC_CHUNK fields of it, each
        // falling through to the next: a class such as FontImage has
        // thousands of constants, which in one method pass the JVM's 64 KB
        // limit on a method's code.
        body.append("    @Override\n    public Object getStatic(int cls, String name) {\n");
        body.append("        switch (cls) {\n");
        for (Map.Entry<Integer, Map<String, Member>> e : staticFields.entrySet()) {
            String c = javaType("L" + ids.get(e.getKey()) + ";");
            String fn = "getStatic" + e.getKey() + "_";
            List<Member> fields = new ArrayList<Member>(e.getValue().values());
            StringBuilder fieldGetters = new StringBuilder();
            for (int chunk = 0; chunk * STATIC_CHUNK < fields.size(); chunk++) {
                fieldGetters.append("    private static Object ").append(fn).append(chunk).append("(String name) {\n");
                fieldGetters.append("        switch (name) {\n");
                int end = Math.min(fields.size(), (chunk + 1) * STATIC_CHUNK);
                for (Member f : fields.subList(chunk * STATIC_CHUNK, end)) {
                    fieldGetters.append("            case ").append(q(f.name)).append(": return ")
                            .append(toPy(f.desc, owner(f, c) + "." + f.name)).append(";\n");
                }
                fieldGetters.append("            default: return ")
                        .append(end < fields.size() ? fn + (chunk + 1) + "(name)" : "null").append(";\n");
                fieldGetters.append("        }\n    }\n\n");
            }
            // One class's chain is placed whole, so its links call each
            // other unqualified.
            body.append("            case ").append(e.getKey()).append(": return ")
                    .append(parts.place(fieldGetters.toString())).append(fn).append("0(name);\n");
        }
        body.append("            default: return null;\n        }\n    }\n\n");
        List<String[]> hasStaticCases = new ArrayList<String[]>();
        List<String[]> callStaticCases = new ArrayList<String[]>();
        int sid = 0;
        for (Map.Entry<Integer, Map<String, List<Member>>> e : staticMethods.entrySet()) {
            String c = javaType("L" + ids.get(e.getKey()) + ";");
            List<String[]> has = new ArrayList<String[]>();
            List<String[]> call = new ArrayList<String[]>();
            for (Map.Entry<String, List<Member>> me : e.getValue().entrySet()) {
                String fn = "static" + (sid++);
                StringBuilder statics = new StringBuilder();
                statics.append("    @SuppressWarnings({\"rawtypes\", \"unchecked\"})\n");
                statics.append("    private static Object ").append(fn).append("(Object[] args) {\n");
                tryOpen(statics);
                overloads(statics, me.getValue(), c, me.getKey(), "            ", false);
                tryClose(statics);
                statics.append("        throw ").append(JB).append(".noOverload(").append(q(simple(ids.get(e.getKey()))))
                        .append(", ").append(q(me.getKey())).append(", args, ")
                        .append(q(signatures(me.getValue(), me.getKey()))).append(");\n    }\n\n");
                has.add(new String[] {q(me.getKey()), "return true;"});
                call.add(new String[] {q(me.getKey()), "return " + parts.place(statics.toString()) + fn + "(args);"});
            }
            StringBuilder hasFn = new StringBuilder();
            dispatch(hasFn, parts, "private static boolean hasStatic" + e.getKey() + "_(String name)", "name", "name", has,
                    "false");
            StringBuilder callFn = new StringBuilder();
            dispatch(callFn, parts, "private static Object callStatic" + e.getKey() + "_(String name, Object[] args)",
                    "name", "name, args", call, "null");
            hasStaticCases.add(new String[] {String.valueOf(e.getKey()),
                    "return " + parts.place(hasFn.toString()) + "hasStatic" + e.getKey() + "_(name);"});
            callStaticCases.add(new String[] {String.valueOf(e.getKey()),
                    "return " + parts.place(callFn.toString()) + "callStatic" + e.getKey() + "_(name, args);"});
        }
        dispatch(body, parts, "@Override\n    public boolean hasStatic(int cls, String name)", "cls", "cls, name", hasStaticCases, "false");
        dispatch(body, parts, "@Override\n    public Object callStatic(int cls, String name, Object[] args)", "cls", "cls, name, args",
                callStaticCases, "null");

        // instance members
        List<String[]> fieldCases = new ArrayList<String[]>();
        for (Map.Entry<String, Map<String, Member>> e : instanceFields.entrySet()) {
            StringBuilder c = new StringBuilder();
            for (Map.Entry<String, Member> ce : e.getValue().entrySet()) {
                String t = javaType("L" + ce.getKey() + ";");
                c.append("if (target instanceof ").append(t).append(") {\n                    return ")
                        .append(toPy(ce.getValue().desc, "((" + t + ") target)." + e.getKey()))
                        .append(";\n                }\n                ");
            }
            c.append("return null;");
            fieldCases.add(new String[] {q(e.getKey()), c.toString()});
        }
        dispatch(body, parts, "@Override\n    public Object getField(Object target, String name)", "name", "target, name", fieldCases, "null");
        // `obj.name = value` on a public field that is not final (a plain
        // settings holder such as a solver's weights): false when the value
        // does not fit, so the runtime reports the attribute read-only.
        List<String[]> setCases = new ArrayList<String[]>();
        for (Map.Entry<String, Map<String, Member>> e : instanceFields.entrySet()) {
            StringBuilder c = new StringBuilder();
            for (Map.Entry<String, Member> ce : e.getValue().entrySet()) {
                Member f = ce.getValue();
                if (f.is(ClassPathReader.FINAL)) {
                    continue;
                }
                String t = javaType("L" + ce.getKey() + ";");
                c.append("if (target instanceof ").append(t).append(" && ").append(check(f.desc, "value"))
                        .append(") {\n                    ((").append(t).append(") target).").append(e.getKey())
                        .append(" = ").append(convert(f.desc, "value"))
                        .append(";\n                    return true;\n                }\n                ");
            }
            if (c.length() > 0) {
                c.append("return false;");
                setCases.add(new String[] {q(e.getKey()), c.toString()});
            }
        }
        if (!setCases.isEmpty()) {
            body.append("    @SuppressWarnings({\"rawtypes\", \"unchecked\"})\n");
            dispatch(body, parts, "@Override\n    public boolean setField(Object target, String name, Object value)", "name",
                    "target, name, value", setCases, "false");
        }
        List<String[]> hasMethodCases = new ArrayList<String[]>();
        List<String[]> invokeCases = new ArrayList<String[]>();
        int iid = 0;
        for (Map.Entry<String, Map<String, List<Member>>> e : instanceMethods.entrySet()) {
            StringBuilder h = new StringBuilder("return ");
            boolean first = true;
            for (String c : e.getValue().keySet()) {
                if (!first) {
                    h.append("\n                        || ");
                }
                first = false;
                h.append("target instanceof ").append(javaType("L" + c + ";"));
            }
            hasMethodCases.add(new String[] {q(e.getKey()), h.append(";").toString()});
            String fn = "invoke" + (iid++);
            StringBuilder invokers = new StringBuilder();
            invokers.append("    @SuppressWarnings({\"rawtypes\", \"unchecked\"})\n");
            invokers.append("    private static Object ").append(fn).append("(Object target, Object[] args) {\n");
            tryOpen(invokers);
            List<Member> all = new ArrayList<Member>();
            Set<String> peerAncestors = peerAncestors();
            for (Map.Entry<String, List<Member>> ce : e.getValue().entrySet()) {
                String t = javaType("L" + ce.getKey() + ";");
                if (peerAncestors.contains(ce.getKey())) {
                    // A Python class's Java peer: the lock is given up for the
                    // Java call itself (arguments converted first, under it).
                    // Container.paint from a Python paint override may wait on
                    // a lock a callback thread holds while that thread waits
                    // for this one to call the peer's Python code -- the
                    // simulator's GL surface paints a SpriteRenderer under the
                    // peer component's lock and calls frame() from there.
                    invokers.append("            if (target instanceof ").append(RT).append("PyPeer && target instanceof ")
                            .append(t).append(") {\n");
                    releaseAll = true;
                    overloads(invokers, ce.getValue(), "((" + t + ") target)", e.getKey(), "                ", false);
                    releaseAll = false;
                    invokers.append("            }\n");
                }
                invokers.append("            if (target instanceof ").append(t).append(") {\n");
                overloads(invokers, ce.getValue(), "((" + t + ") target)", e.getKey(), "                ", false);
                invokers.append("            }\n");
                all.addAll(ce.getValue());
            }
            tryClose(invokers);
            invokers.append("        throw ").append(JB).append(".noOverload(target.getClass().getName(), ")
                    .append(q(e.getKey())).append(", args, ").append(q(signatures(all, e.getKey()))).append(");\n    }\n\n");
            invokeCases.add(new String[] {q(e.getKey()), "return " + parts.place(invokers.toString()) + fn + "(target, args);"});
        }
        dispatch(body, parts, "@Override\n    public boolean hasMethod(Object target, String name)", "name", "target, name",
                hasMethodCases, "false");
        dispatch(body, parts, "@Override\n    public Object invoke(Object target, String name, Object[] args)", "name",
                "target, name, args", invokeCases, "null");

        List<String[]> instanceCases = new ArrayList<String[]>();
        for (String c : ids) {
            instanceCases.add(new String[] {String.valueOf(imported.get(c)),
                    "return value instanceof " + javaType("L" + c + ";") + ";"});
        }
        dispatch(body, parts, "@Override\n    public boolean isInstance(int cls, Object value)", "cls", "cls, value", instanceCases, "false");
        List<String[]> classCases = new ArrayList<String[]>();
        for (String c : ids) {
            classCases.add(new String[] {String.valueOf(imported.get(c)),
                    "return " + javaType("L" + c + ";") + ".class;"});
        }
        // An imported class passed where Java takes a Class
        // (RestClients.create(AccountApi, url)).
        dispatch(body, parts, "@Override\n    public Class<?> classObject(int cls)", "cls", "cls", classCases, "null");
        List<String[]> nestedCases = new ArrayList<String[]>();
        for (String c : ids) {
            int d = c.lastIndexOf('$');
            Integer outer = d < 0 ? null : imported.get(c.substring(0, d));
            if (outer != null) {
                nestedCases.add(new String[] {outer + ":" + c.substring(d + 1), String.valueOf(imported.get(c))});
            }
        }
        body.append("    @Override\n    public int nestedClass(int cls, String name) {\n");
        for (String[] nc : nestedCases) {
            String[] k = nc[0].split(":", 2);
            body.append("        if (cls == ").append(k[0]).append(" && ").append(q(k[1])).append(".equals(name)) {\n")
                    .append("            return ").append(nc[1]).append(";\n        }\n");
        }
        body.append("        return -1;\n    }\n\n");
        body.append("    @Override\n    public String className(int cls) {\n        return NAMES[cls];\n    }\n\n");

        StringBuilder sb = new StringBuilder();
        sb.append("// Generated by the Codename One Python transpiler.\n");
        sb.append("package ").append(pkg).append(";\n\n");
        sb.append("/// The Java classes this program imports, bridged without reflection.\n");
        sb.append("@SuppressWarnings({\"rawtypes\", \"unchecked\", \"deprecation\", \"removal\"})\n");
        sb.append("public final class JavaInterop extends ").append(JB).append(" {\n");
        sb.append("    private static final String[] NAMES = {");
        for (int i = 0; i < ids.size(); i++) {
            sb.append(i > 0 ? ", " : "").append(q(simple(ids.get(i))));
        }
        sb.append("};\n\n");
        sb.append("    /// Installs the bridge and makes each `java.<package>` importable.\n");
        sb.append("    public static void register() {\n");
        sb.append("        JavaInterop b = new JavaInterop();\n");
        sb.append("        ").append(JB).append(".install(b);\n");
        Set<String> pkgs = new TreeSet<String>();
        for (String m : modules.keySet()) {
            String p = m;
            while (p.contains(".")) {
                pkgs.add(p);
                p = p.substring(0, p.lastIndexOf('.'));
            }
            pkgs.add(p);
        }
        for (String p : pkgs) {
            sb.append("        {\n");
            sb.append("            ").append(RT).append("PyModule m = ").append(RT).append("PyModule.begin(")
                    .append(q(p)).append(", new String[0]);\n");
            Map<String, String> cls = modules.get(p);
            if (cls != null) {
                for (Map.Entry<String, String> e : cls.entrySet()) {
                    sb.append("            m.setAttr(").append(q(e.getKey())).append(", b.type(")
                            .append(imported.get(e.getValue())).append("));\n");
                }
            }
            sb.append("        }\n");
        }
        sb.append("    }\n\n");
        sb.append(body);
        parts.appendTo(sb);
        sb.append(adapterCode);
        sb.append("}\n");
        return sb.toString();
    }

    private int typeDepth(String c, Set<String> seen) {
        if (!seen.add(c)) {
            return 0;
        }
        int d = 0;
        for (String s : supertypes(c)) {
            if (cp.find(s) != null) {
                d = Math.max(d, 1 + typeDepth(s, seen));
            }
        }
        seen.remove(c);
        return d;
    }

    /// The internal name of the public class an attribute chain rooted at
    /// an imported class names (`Outer.Inner.Deeper`), or null.
    private static String nestedName(Node.Attribute a, Map<String, String> local, ClassPathReader cp) {
        String outer;
        if (a.value instanceof Node.Name) {
            outer = local.get(((Node.Name) a.value).id);
        } else if (a.value instanceof Node.Attribute) {
            outer = nestedName((Node.Attribute) a.value, local, cp);
        } else {
            return null;
        }
        if (outer == null) {
            return null;
        }
        String inner = outer + "$" + a.attr;
        ClassInfo c = cp.find(inner);
        return c != null && c.is(ClassPathReader.PUBLIC) ? inner : null;
    }

    private static String simple(String internal) {
        String s = internal.substring(internal.lastIndexOf('/') + 1);
        return s.substring(s.lastIndexOf('$') + 1);
    }

    // ---- tree walk --------------------------------------------------------

    static List<Node> all(Node root) {
        List<Node> out = new ArrayList<Node>();
        walk(root, out, java.util.Collections.newSetFromMap(new java.util.IdentityHashMap<Object, Boolean>()));
        return out;
    }

    private static void walk(Object o, List<Node> out, Set<Object> seen) {
        if (o instanceof Node) {
            if (!seen.add(o)) {
                return;
            }
            out.add((Node) o);
            for (Object x : Node.childrenOf(o)) {
                walk(x, out, seen);
            }
        } else if (o instanceof Collection) {
            for (Object x : (Collection<?>) o) {
                walk(x, out, seen);
            }
        }
    }
}
