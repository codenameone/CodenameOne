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
package com.codename1.maven.processors;

import java.io.File;
import java.io.IOException;
import java.nio.charset.Charset;
import java.nio.file.Files;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.Deque;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import com.codename1.maven.annotations.AnnotatedClass;
import com.codename1.maven.annotations.AnnotationValues;
import com.codename1.maven.annotations.MethodInfo;
import com.codename1.maven.annotations.ProcessorContext;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassVisitor;
import org.objectweb.asm.Handle;
import org.objectweb.asm.MethodVisitor;
import org.objectweb.asm.Opcodes;

/// Fails the build when a `@Transactional(readOnly = true)` method can reach a
/// write.
///
/// PostgreSQL and MySQL run a read-only transaction inside `BEGIN READ ONLY`
/// and reject any write in it at run time; SQLite accepts the write. Without
/// this check such code works against the development database and breaks the
/// day the application moves to a server database.
///
/// From each read-only method the application's own call graph is walked over
/// the compiled classes: every invoke into an application class (a virtual or
/// interface call reaches every application override), and the target of
/// every `invokedynamic` handle, so lambda and method reference bodies count.
/// A violation is a reachable
///
/// - `@Transactional` method that is read-write and joins the caller's
///   transaction (REQUIRED, SUPPORTS, MANDATORY, NESTED),
/// - write method of a repository: the inherited `save`, `saveAll`, `insert`,
///   `delete*`, a `@Modifying` or `@Lock` method, a derived
///   `deleteBy`/`removeBy`,
/// - write call on a `Session` or `Dao` (a `find` with a lock mode included),
///   or `executeUpdate`. `flush` is not one: it writes only what's already dirty.
///
/// The walk stops at a method that starts its own transaction or none
/// (REQUIRES_NEW, NOT_SUPPORTED, NEVER), at another read-only method (checked
/// as a root of its own), and at `@Async` methods, whose body runs elsewhere.
///
/// The escape hatch is `@SuppressWarnings("cn1:readonly-write")` on the
/// read-only method, or on any method or class on the way. That annotation is
/// SOURCE retention, so it is read from the source file the class was compiled
/// from; no new API is needed for a case that should be rare. Only the method
/// name is read from the source, so a suppression on a method covers every
/// overload of that name in the class.
///
/// A suppression can only be honoured where the source is at hand: this
/// module's compile roots. A violation whose chain passes through a class
/// without source here -- a backend library merged into the module, or a class
/// from another module -- might be suppressed where that source lives, so it is
/// reported as a warning rather than failing the build. Roots are read-only
/// methods of classes the build weaves (`BackendBeans.concerns`): a stale class
/// left in the output from an earlier build has no transaction at run time.
final class ReadOnlyWriteCheck {
    static final String SUPPRESS_KEY = "cn1:readonly-write";

    private static final String REPOSITORY_BASE = "com/codename1/orm/repository/CrudRepository";
    private static final Set<String> REPOSITORY_WRITES = new HashSet<String>(Arrays.asList(
            "save", "saveAll", "insert", "delete", "deleteById", "deleteAll"));
    private static final Set<String> SESSION_WRITES = new HashSet<String>(Arrays.asList(
            "persist", "save", "merge", "remove", "lock", "insert", "update", "delete", "increment",
            "createTables"));
    // flush() is not on either list: it writes only what is already dirty, and the
    // check can't see a managed entity being changed, so flagging it would only
    // reject a read-only method that flushes nothing.
    private static final Set<String> DAO_WRITES = new HashSet<String>(Arrays.asList(
            "insert", "save", "update", "delete", "deleteById", "createTable", "dropTable"));
    private static final Set<String> SESSION_OWNERS = new HashSet<String>(Arrays.asList(
            "com/codename1/orm/session/Session"));
    private static final Set<String> DAO_OWNERS = new HashSet<String>(Arrays.asList(
            "com/codename1/orm/Dao", "com/codename1/backend/orm/Dao"));

    private final ProcessorContext ctx;
    private final Map<String, AnnotatedClass> index;
    /// internal name -> direct application subtypes
    private final Map<String, List<String>> subtypes = new HashMap<String, List<String>>();
    /// internal name -> "name+desc" -> calls (owner, name, desc)
    private final Map<String, Map<String, List<String[]>>> calls =
            new HashMap<String, Map<String, List<String[]>>>();
    /// source path -> method names (or "<class>") the suppression covers
    private final Map<String, Set<String>> suppressed = new HashMap<String, Set<String>>();
    /// source paths found under the compile roots (and so whose suppressions were read)
    private final Set<String> sourceRead = new HashSet<String>();
    /// method keys known to reach no write: walking one again finds nothing, so
    /// shared helpers are walked once across all roots
    private final Set<String> clean = new HashSet<String>();

    private ReadOnlyWriteCheck(ProcessorContext ctx) {
        this.ctx = ctx;
        this.index = ctx.getClassIndex();
        for (AnnotatedClass c : index.values()) {
            addSubtype(c.getSuperInternalName(), c.getInternalName());
            for (String i : c.getInterfaceInternalNames()) {
                addSubtype(i, c.getInternalName());
            }
        }
    }

    private void addSubtype(String parent, String child) {
        if (parent == null) {
            return;
        }
        List<String> l = subtypes.get(parent);
        if (l == null) {
            l = new ArrayList<String>();
            subtypes.put(parent, l);
        }
        l.add(child);
    }

    /// Reports every violation through `ctx.error` (or, when a suppression could
    /// not be read for some class on its chain, the log's warning); answers how
    /// many errors.
    static int run(ProcessorContext ctx) {
        return new ReadOnlyWriteCheck(ctx).check();
    }

    private int check() {
        int found = 0;
        for (AnnotatedClass cls : index.values()) {
            if (cls.isInterface() || generated(cls.getInternalName()) || !BackendBeans.concerns(ctx, cls)) {
                continue;
            }
            for (MethodInfo m : cls.getMethods()) {
                if (m.isSynthetic() || BackendWeaver.isBody(m.getName())) {
                    continue;
                }
                AnnotationValues tx = transactional(cls, m);
                if (tx == null || !tx.getBoolOrDefault("readOnly", false)
                        || isSuppressed(cls, m.getName())) {
                    continue;
                }
                for (String[] v : walk(cls, m)) {
                    if (v[1] == null) {
                        ctx.error(cls, v[0]);
                        found++;
                    } else {
                        ctx.getLog().warn("cn1: " + v[0] + " (Reported as a warning: the source of "
                                + v[1] + " is not in this module, so a suppression there cannot "
                                + "be read.)");
                    }
                }
            }
        }
        return found;
    }

    private static boolean generated(String internal) {
        return internal.endsWith("Cn1Aspects") || internal.endsWith("Cn1Repository");
    }

    /// The `@Transactional` the weaver applies to `m`, resolved as
    /// `BackendBeans.collectAspects` resolves it: the method's own annotation,
    /// else the declaring class's for a public instance method. Neither a
    /// superclass's nor an interface's annotation is inherited (the weaver
    /// refuses the interface case outright), so neither is read here.
    private static AnnotationValues transactional(AnnotatedClass cls, MethodInfo m) {
        if (cls.isSynthetic() || cls.getClassAnnotation(BackendBeans.GENERATED) != null
                || m.isConstructor() || m.isSynthetic() || "<clinit>".equals(m.getName())
                || m.getName().startsWith(BackendWeaver.BRIDGE_PREFIX)) {
            return null;
        }
        AnnotationValues tx = m.getAnnotation(BackendBeans.TRANSACTIONAL);
        if (tx == null && m.isPublic() && !m.isStatic()) {
            tx = cls.getClassAnnotation(BackendBeans.TRANSACTIONAL);
        }
        return tx;
    }

    private static boolean isAsync(AnnotatedClass cls, MethodInfo m) {
        return m.getAnnotation(BackendBeans.ASYNC) != null || (m.isPublic() && !m.isStatic()
                && cls.getClassAnnotation(BackendBeans.ASYNC) != null);
    }

    /// Breadth first, so each chain reported is a shortest one. Each result is
    /// {message, null} for an error, or {message, class} when `class` on the
    /// chain has no source here, which makes it a warning.
    private List<String[]> walk(AnnotatedClass rootCls, MethodInfo root) {
        List<String[]> out = new ArrayList<String[]>();
        Map<String, String> parent = new HashMap<String, String>();
        Map<String, String> shown = new HashMap<String, String>();
        Deque<String[]> queue = new ArrayDeque<String[]>();
        String rootKey = key(rootCls.getInternalName(), root.getName(), root.getDescriptor());
        parent.put(rootKey, null);
        shown.put(rootKey, show(rootCls.getInternalName(), root.getName()));
        queue.add(new String[] {rootCls.getInternalName(), root.getName(), root.getDescriptor()});
        Set<String> reported = new HashSet<String>();
        while (!queue.isEmpty()) {
            String[] at = queue.poll();
            String atKey = key(at[0], at[1], at[2]);
            for (String[] call : callsOf(at[0], at[1], at[2])) {
                String write = writeOf(call[0], call[1], call[2]);
                if (write != null) {
                    if (reported.add(write)) {
                        out.add(new String[] {message(rootCls, root, chain(atKey, parent, shown)
                                + " -> " + write), foreign(atKey, parent)});
                    }
                    continue;
                }
                for (String[] target : targets(call[0], call[1], call[2])) {
                    String k = key(target[0], target[1], target[2]);
                    if (parent.containsKey(k) || clean.contains(k)) {
                        continue;
                    }
                    AnnotatedClass tc = index.get(target[0]);
                    MethodInfo tm = method(tc, target[1], target[2]);
                    if (tm == null || isSuppressed(tc, tm.getName()) || isAsync(tc, tm)) {
                        continue;
                    }
                    parent.put(k, atKey);
                    shown.put(k, show(target[0], target[1]));
                    AnnotationValues tx = transactional(tc, tm);
                    if (tx != null) {
                        String propagation = BackendBeans.enumName(tx.get("propagation"), "REQUIRED");
                        if ("REQUIRES_NEW".equals(propagation) || "NOT_SUPPORTED".equals(propagation)
                                || "NEVER".equals(propagation)
                                || tx.getBoolOrDefault("readOnly", false)) {
                            continue;
                        }
                        String w = show(target[0], target[1]) + " (read-write @Transactional, "
                                + propagation + ")";
                        if (reported.add(w)) {
                            out.add(new String[] {message(rootCls, root, chain(atKey, parent, shown)
                                    + " -> " + w), foreign(k, parent)});
                        }
                        continue;
                    }
                    queue.add(target);
                }
            }
        }
        if (out.isEmpty()) {
            // Every stop above depends on the callee alone, never on the root,
            // so nothing visited from a clean root can reach a write later.
            clean.addAll(parent.keySet());
        }
        return out;
    }

    /// The first class on the chain ending at `atKey` whose source was not read
    /// here, or null.
    private String foreign(String atKey, Map<String, String> parent) {
        for (String k = atKey; k != null; k = parent.get(k)) {
            String owner = k.substring(0, k.indexOf('.'));
            AnnotatedClass c = index.get(owner);
            suppressions(c);
            if (c == null || !sourceRead.contains(sourcePath(c))) {
                return owner.replace('/', '.');
            }
        }
        return null;
    }

    private static String message(AnnotatedClass cls, MethodInfo m, String chain) {
        return "@Transactional(readOnly = true) " + cls.getSourceName() + "." + m.getName()
                + " reaches a write, which PostgreSQL and MySQL reject in a read-only "
                + "transaction: " + chain + ". Mark the method read-write, or call the write "
                + "through a REQUIRES_NEW method.";
    }

    private static String chain(String atKey, Map<String, String> parent, Map<String, String> shown) {
        List<String> parts = new ArrayList<String>();
        for (String k = atKey; k != null; k = parent.get(k)) {
            parts.add(0, shown.get(k));
        }
        StringBuilder sb = new StringBuilder();
        for (String p : parts) {
            if (sb.length() > 0) {
                sb.append(" -> ");
            }
            sb.append(p);
        }
        return sb.toString();
    }

    private static String key(String owner, String name, String desc) {
        return owner + '.' + name + desc;
    }

    private static String show(String owner, String name) {
        int slash = owner.lastIndexOf('/');
        return owner.substring(slash + 1).replace('$', '.') + "." + name;
    }

    private static MethodInfo method(AnnotatedClass c, String name, String desc) {
        if (c == null) {
            return null;
        }
        for (MethodInfo m : c.getMethods()) {
            if (m.getName().equals(name) && m.getDescriptor().equals(desc)) {
                return m;
            }
        }
        return null;
    }

    /// The write a call is, shown for the chain, or null.
    private String writeOf(String owner, String name, String desc) {
        if (SESSION_OWNERS.contains(owner) && (SESSION_WRITES.contains(name)
                || ("find".equals(name) && desc.indexOf("LockMode;") >= 0))) {
            // find with a lock mode is SELECT ... FOR UPDATE, which a read-only
            // transaction on PostgreSQL refuses like any write.
            return show(owner, name);
        }
        if (DAO_OWNERS.contains(owner) && DAO_WRITES.contains(name)) {
            return show(owner, name);
        }
        if ("executeUpdate".equals(name) && owner.startsWith("com/codename1/")) {
            return show(owner, name);
        }
        if (!isRepository(owner)) {
            return null;
        }
        MethodInfo m = repositoryMethod(owner, name, desc, new HashSet<String>());
        if (m != null && !m.isAbstract()) {
            // A default method is application code: walked like any other.
            return null;
        }
        if (m == null && !REPOSITORY_WRITES.contains(name)) {
            return null;
        }
        if (REPOSITORY_WRITES.contains(name) || name.startsWith("deleteBy")
                || name.startsWith("removeBy")
                || (m != null && (m.getAnnotation(RepositoryGenerator.PREFIX + "Modifying;") != null
                        || m.getAnnotation(RepositoryGenerator.PREFIX + "Lock;") != null))) {
            return show(owner, name) + " (repository write)";
        }
        return null;
    }

    /// The declaration a repository call names, looked up through the interfaces
    /// the owner extends: `XRepo extends Base<X>` inherits Base's `@Modifying`
    /// methods, and the call site names XRepo.
    private MethodInfo repositoryMethod(String owner, String name, String desc, Set<String> seen) {
        AnnotatedClass c = index.get(owner);
        if (c == null || !seen.add(owner)) {
            return null;
        }
        MethodInfo m = method(c, name, desc);
        if (m != null) {
            return m;
        }
        for (String up : c.getInterfaceInternalNames()) {
            m = repositoryMethod(up, name, desc, seen);
            if (m != null) {
                return m;
            }
        }
        return null;
    }

    /// A repository interface: `CrudRepository` itself, or an interface that is
    /// `@Repository` or extends it, directly or through other interfaces
    /// (`UserRepo extends BaseRepo extends CrudRepository`).
    private boolean isRepository(String owner) {
        return isRepository(owner, new HashSet<String>());
    }

    private boolean isRepository(String owner, Set<String> seen) {
        if (REPOSITORY_BASE.equals(owner)) {
            return true;
        }
        AnnotatedClass c = index.get(owner);
        if (c == null || !c.isInterface() || !seen.add(owner)) {
            return false;
        }
        if (c.getClassAnnotation(RepositoryGenerator.REPOSITORY) != null) {
            return true;
        }
        for (String up : c.getInterfaceInternalNames()) {
            if (isRepository(up, seen)) {
                return true;
            }
        }
        return false;
    }

    /// Every application method a call can land in: the declaration found up the
    /// owner's hierarchy and every application override below it.
    private List<String[]> targets(String owner, String name, String desc) {
        List<String[]> out = new ArrayList<String[]>();
        if (generated(owner) || !index.containsKey(owner)) {
            return out;
        }
        Set<String> seen = new HashSet<String>();
        for (String c = owner; c != null && index.containsKey(c); c = index.get(c).getSuperInternalName()) {
            if (method(index.get(c), name, desc) != null) {
                out.add(new String[] {c, name, desc});
                seen.add(c);
                break;
            }
        }
        if (!"<init>".equals(name)) {
            Deque<String> todo = new ArrayDeque<String>();
            todo.add(owner);
            while (!todo.isEmpty()) {
                List<String> subs = subtypes.get(todo.poll());
                if (subs == null) {
                    continue;
                }
                for (String s : subs) {
                    if (seen.add(s)) {
                        todo.add(s);
                        MethodInfo m = method(index.get(s), name, desc);
                        if (m != null && !m.isAbstract()) {
                            out.add(new String[] {s, name, desc});
                        } else if (m == null) {
                            // Impl extends Base implements Iface: Base's method is
                            // the implementation, though Base is no subtype.
                            inherited(s, name, desc, out);
                        }
                    }
                }
            }
        }
        return out;
    }

    private void inherited(String cls, String name, String desc, List<String[]> out) {
        AnnotatedClass c = index.get(cls);
        for (String up = c == null ? null : c.getSuperInternalName(); up != null && index.containsKey(up);
                up = index.get(up).getSuperInternalName()) {
            MethodInfo m = method(index.get(up), name, desc);
            if (m != null) {
                if (!m.isAbstract()) {
                    out.add(new String[] {up, name, desc});
                }
                return;
            }
        }
    }

    /// The calls a method makes. A class woven by an earlier build keeps the
    /// body in a renamed method; that one is read too.
    private Collection<String[]> callsOf(String owner, String name, String desc) {
        Map<String, List<String[]>> all = callsByMethod(owner);
        List<String[]> out = new ArrayList<String[]>();
        String body = BackendWeaver.bodyName(owner, name);
        String erased = BackendWeaver.erasedBodyName(owner, name);
        for (Map.Entry<String, List<String[]>> e : all.entrySet()) {
            String k = e.getKey();
            String n = k.substring(0, k.indexOf('('));
            if (k.equals(name + desc) || n.equals(body) || n.equals(erased)) {
                out.addAll(e.getValue());
            }
        }
        return out;
    }

    private Map<String, List<String[]>> callsByMethod(String owner) {
        Map<String, List<String[]>> cached = calls.get(owner);
        if (cached != null) {
            return cached;
        }
        Map<String, List<String[]>> found = new LinkedHashMap<String, List<String[]>>();
        calls.put(owner, found);
        AnnotatedClass c = index.get(owner);
        File f = c == null ? null : c.getClassFile();
        if (f == null || !f.isFile()) {
            return found;
        }
        try {
            scan(f, found);
        } catch (IOException e) {
            ctx.getLog().warn("cn1: could not read " + f + " for the read-only check: " + e);
        }
        return found;
    }

    private static void scan(File f, final Map<String, List<String[]>> found) throws IOException {
        new ClassReader(Files.readAllBytes(f.toPath())).accept(new ClassVisitor(Opcodes.ASM9) {
            @Override
            public MethodVisitor visitMethod(int access, String name, String desc,
                                             String signature, String[] exceptions) {
                final List<String[]> list = new ArrayList<String[]>();
                found.put(name + desc, list);
                return new MethodVisitor(Opcodes.ASM9) {
                    @Override
                    public void visitMethodInsn(int op, String o, String n, String d, boolean itf) {
                        list.add(new String[] {o, n, d});
                    }

                    @Override
                    public void visitInvokeDynamicInsn(String n, String d, Handle bsm, Object... args) {
                        for (Object a : args) {
                            if (a instanceof Handle) {
                                Handle h = (Handle) a;
                                list.add(new String[] {h.getOwner(), h.getName(), h.getDesc()});
                            }
                        }
                    }
                };
            }
        }, ClassReader.SKIP_DEBUG | ClassReader.SKIP_FRAMES);
    }

    // ---- suppression, read from source because @SuppressWarnings is SOURCE retention

    private boolean isSuppressed(AnnotatedClass cls, String method) {
        if (cls == null) {
            return false;
        }
        Set<String> names = suppressions(cls);
        return names.contains(method) || names.contains(outerSimple(cls));
    }

    private static String outerSimple(AnnotatedClass cls) {
        String n = cls.getInternalName();
        n = n.substring(n.lastIndexOf('/') + 1);
        int d = n.indexOf('$');
        return "<class>" + (d < 0 ? n : n.substring(0, d));
    }

    private static String sourcePath(AnnotatedClass cls) {
        String sourceFile = cls.getSourceFile();
        if (sourceFile == null) {
            return null;
        }
        String internal = cls.getInternalName();
        int slash = internal.lastIndexOf('/');
        return (slash < 0 ? "" : internal.substring(0, slash + 1)) + sourceFile;
    }

    private Set<String> suppressions(AnnotatedClass cls) {
        String rel = cls == null ? null : sourcePath(cls);
        if (rel == null) {
            return new HashSet<String>();
        }
        Set<String> cached = suppressed.get(rel);
        if (cached != null) {
            return cached;
        }
        Set<String> out = new HashSet<String>();
        suppressed.put(rel, out);
        List<String> roots = new ArrayList<String>();
        if (ctx.getCompileSourceRoots() != null) {
            roots.addAll(ctx.getCompileSourceRoots());
        }
        if (roots.isEmpty() && ctx.getProjectDir() != null) {
            // The packaging pass over the backend classes names no roots; the
            // module's conventional one is where its sources are.
            roots.add(new File(ctx.getProjectDir(), "src/main/java").getPath());
        }
        for (String root : roots) {
            File f = new File(root, rel);
            if (!f.isFile()) {
                continue;
            }
            // cn1-rule: ReservedThenFails - what is noted is that the source is there, and one that cannot be read
            // is warned about below
            sourceRead.add(rel);
            try {
                String enc = ctx.getSourceEncoding();
                String text = new String(Files.readAllBytes(f.toPath()),
                        Charset.forName(enc == null ? "UTF-8" : enc));
                parseSuppressions(text, out);
            } catch (IOException e) {
                ctx.getLog().warn("cn1: could not read " + f + " for the read-only check: " + e);
            }
            break;
        }
        return out;
    }

    /// For each `"cn1:readonly-write"` in the text, the name of the declaration
    /// that follows the annotation holding it: a method name, or `<class>Name`.
    static void parseSuppressions(String text, Set<String> out) {
        int from = 0;
        while (true) {
            int at = text.indexOf("\"" + SUPPRESS_KEY + "\"", from);
            if (at < 0) {
                return;
            }
            from = at + 1;
            int close = text.indexOf(')', at);
            if (close < 0) {
                return;
            }
            // Skip further annotations, modifiers and the type up to the first
            // identifier followed by '(' (a method) or after class/interface/enum.
            int i = close + 1;
            String previous = null;
            int n = text.length();
            while (i < n) {
                char ch = text.charAt(i);
                if (ch == '@') {
                    i = skipAnnotation(text, i + 1);
                    continue;
                }
                if (Character.isJavaIdentifierStart(ch)) {
                    int s = i;
                    while (i < n && Character.isJavaIdentifierPart(text.charAt(i))) {
                        i++;
                    }
                    String word = text.substring(s, i);
                    if ("class".equals(previous) || "interface".equals(previous)
                            || "enum".equals(previous) || "record".equals(previous)) {
                        out.add("<class>" + word);
                        break;
                    }
                    int j = i;
                    while (j < n && Character.isWhitespace(text.charAt(j))) {
                        j++;
                    }
                    if (j < n && text.charAt(j) == '(') {
                        out.add(word);
                        break;
                    }
                    previous = word;
                    continue;
                }
                if (ch == '{' || ch == ';' || ch == '=') {
                    break;
                }
                i++;
            }
        }
    }

    private static int skipAnnotation(String text, int i) {
        int n = text.length();
        while (i < n && (Character.isJavaIdentifierPart(text.charAt(i)) || text.charAt(i) == '.')) {
            i++;
        }
        int j = i;
        while (j < n && Character.isWhitespace(text.charAt(j))) {
            j++;
        }
        if (j < n && text.charAt(j) == '(') {
            int depth = 0;
            for (; j < n; j++) {
                char c = text.charAt(j);
                if (c == '"' || c == '\'') {
                    // a parenthesis in a text closes nothing
                    String end = text.startsWith("\"\"\"", j) ? "\"\"\"" : String.valueOf(c);
                    for (j += end.length(); j < n && !text.startsWith(end, j); j++) {
                        if (text.charAt(j) == '\\') {
                            j++;
                        }
                    }
                    j += end.length() - 1;
                } else if (c == '(') {
                    depth++;
                } else if (c == ')' && --depth == 0) {
                    return j + 1;
                }
            }
            return n;
        }
        return i;
    }
}
