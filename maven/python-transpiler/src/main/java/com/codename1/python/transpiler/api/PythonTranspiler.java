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
package com.codename1.python.transpiler.api;

import com.codename1.python.transpiler.analyze.ScopeBuilder;
import com.codename1.python.transpiler.ast.Node;
import com.codename1.python.transpiler.ast.Scope;
import com.codename1.python.transpiler.codegen.WholeProgram;
import com.codename1.python.transpiler.codegen.Emitter;
import com.codename1.python.transpiler.parser.Parser;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/// Transpiles a set of Python modules to Java sources.
///
/// Input is keyed by the path of each `.py` file relative to its source root
/// (`pkg/mod.py`, `pkg/__init__.py`), which is what fixes its module name.
/// Output is keyed by the path of each generated `.java` file relative to the
/// generated-sources root: one class per module, and a `PythonModules`
/// registry whose `registerAll()` makes every module importable and whose
/// `runMain()` runs the entry module as `__main__`.
public final class PythonTranspiler {
    /// The package every generated class is placed in.
    public static final String PACKAGE = "com.codename1.generated.python";

    /// Where the standard library modules written in Python live, as
    /// resources of this jar. A program gets the ones it imports, and only
    /// those; a module of its own with the same name wins.
    private static final String STDLIB = "/com/codename1/python/stdlib/";

    /// Where the popular third-party packages live (`requests`, `pydantic`,
    /// `attrs`, `yaml`, `dateutil`, `numpy`...): the package's public API
    /// written for this runtime, found the same way as the standard library
    /// and after it. The real packages build methods with `exec` or call C,
    /// neither of which a translated program can do.
    private static final String SITE = "/com/codename1/python/site/";

    private PythonTranspiler() {
    }

    /// Whether the runtime provides the top-level module `name` itself -- a
    /// standard library module, or a package Codename One maps (`requests`,
    /// `numpy`, `flask`) -- so a requirement on it needs nothing downloaded.
    public static boolean provides(String name) {
        for (String root : new String[] {STDLIB, SITE}) {
            if (TranspilerResources.exists(root + name + ".py")
                    || TranspilerResources.exists(root + name + "/__init__.py")) {
                return true;
            }
        }
        return false;
    }

    /// The functions of the main module an application's entry class calls
    /// by name through the generated `callMain`, when the module defines them.
    static final String[] LIFECYCLE = {"start", "stop", "destroy"};

    /// Transpiles with no Java classes to resolve: a program that imports
    /// one (`from java.lang import StringBuilder`) is refused. This class is
    /// compiled for devices, where the JDK lookup does not exist; a desktop
    /// caller that wants it passes `JvmClassSource.of(...)` to the
    /// three-argument form.
    ///
    /// @param sources relative `.py` path to source text
    /// @param mainModule the module run as `__main__`, or null for a library
    public static Map<String, String> transpile(Map<String, String> sources, String mainModule) {
        return transpile(sources, mainModule, ClassSource.NONE);
    }

    /// @param sources relative `.py` path to source text
    /// @param mainModule the module run as `__main__`, or null for a library
    /// @param classPath the jars and class directories a program's
    ///        `from java.<package> import <Class>` resolves against. When it
    ///        carries a class library (an application's `java-runtime`),
    ///        `java.*` resolves there alone, so an API the device lacks is a
    ///        build error; otherwise `java.*` comes from the running JDK
    public static Map<String, String> transpile(Map<String, String> sources, String mainModule,
            ClassSource classPath) {
        return transpile(sources, mainModule, classPath, java.util.Collections.<String, String>emptyMap());
    }

    /// @param sources relative `.py` path to source text
    /// @param mainModule the module run as `__main__`, or null for a library
    /// @param classPath as for [#transpile(Map, String, ClassSource)]
    /// @param nativeModules modules written in Java in place of a C
    ///        extension, by dotted module name: the fully qualified class
    ///        whose static `install()` registers it (a
    ///        `com.codename1.python.runtime.NativeModule`). The registry
    ///        installs each before any module runs
    public static Map<String, String> transpile(Map<String, String> sources, String mainModule,
            ClassSource classPath, Map<String, String> nativeModules) {
        return transpile(sources, mainModule, classPath, nativeModules, DEFAULT_VIRTUAL_THREAD_STACK);
    }

    /// The C stack a served request's virtual thread gets unless the build asks
    /// for another: transpiled Python frames are large and `re` recurses, and
    /// the backend's own 64KB default overflowed on a FastAPI route match.
    public static final int DEFAULT_VIRTUAL_THREAD_STACK = 1024 * 1024;

    /// Parses a stack size: `1048576`, `1024KB` or `1MB` (suffix case ignored,
    /// blanks around the number allowed). -1 for anything else, for zero, or
    /// for a size that does not fit an int.
    ///
    /// @param raw the size as written
    /// @return the size in bytes, or -1
    public static int parseStackSize(String raw) {
        String s = raw == null ? "" : raw.trim();
        long unit = 1;
        if (s.length() > 2) {
            String suffix = s.substring(s.length() - 2);
            if ("KB".equalsIgnoreCase(suffix)) {
                unit = 1024;
            } else if ("MB".equalsIgnoreCase(suffix)) {
                unit = 1024 * 1024;
            }
            if (unit > 1) {
                s = s.substring(0, s.length() - 2).trim();
            }
        }
        if (s.length() == 0 || s.length() > 10) {
            return -1;
        }
        long n = 0;
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (c < '0' || c > '9') {
                return -1;
            }
            n = n * 10 + (c - '0');
        }
        long bytes = n * unit;
        return bytes <= 0 || bytes > Integer.MAX_VALUE ? -1 : (int) bytes;
    }

    /// @param sources relative `.py` path to source text
    /// @param mainModule the module run as `__main__`, or null for a library
    /// @param classPath as for [#transpile(Map, String, ClassSource)]
    /// @param nativeModules as for [#transpile(Map, String, ClassSource, Map)]
    /// @param virtualThreadStack the bytes of C stack the generated server
    ///        asks each request's virtual thread to have (the build hint
    ///        `python.virtualThreadStack`); the backend only ever raises its
    ///        size, so `CN1_HTTP_VT_STACK` can still ask for more at start-up
    public static Map<String, String> transpile(Map<String, String> sources, String mainModule,
            ClassSource classPath, Map<String, String> nativeModules, int virtualThreadStack) {
        return transpile(sources, mainModule, classPath, nativeModules, virtualThreadStack,
                java.util.Collections.<String>emptySet(), null);
    }

    /// @param libraries the source paths that came from PyPI rather than the
    ///        application. They are compiled as the application's own:
    ///        code that cannot be translated (`eval`, `exec`, `__import__`,
    ///        the `sys` frame hooks) fails the build wherever the program
    ///        reaches it, with the `cn1-python.properties` line that removes
    ///        or replaces the function it is in. The one difference is
    ///        `compile`, a build error in the application and, in a package,
    ///        an object that holds nothing to run
    /// @param deferred receives `module:line: what` for each place where
    ///        reached code stores an attribute under a computed name on an
    ///        object of no known class, which costs the typed fields of
    ///        every class such an object may be; may be null
    public static Map<String, String> transpile(Map<String, String> sources, String mainModule,
            ClassSource classPath, Map<String, String> nativeModules, int virtualThreadStack,
            Set<String> libraries, List<String> deferred) {
        return transpile(sources, mainModule, classPath, nativeModules, virtualThreadStack, libraries, deferred,
                null);
    }

    /// As [#transpile(Map, String, ClassSource, Map, int, Set, List)], with
    /// `javaNames`: the identifiers the project's own Java may look up by
    /// name -- the string literals of its sources, its tests among them,
    /// which are compiled only after the Python is transpiled and so are not
    /// on the class path. A function or method of that name is kept in the
    /// build as one the runtime looks up is, so that `Py.getattr(view,
    /// "setBeforeTick")` in a test finds it. May be null.
    public static Map<String, String> transpile(Map<String, String> sources, String mainModule,
            ClassSource classPath, Map<String, String> nativeModules, int virtualThreadStack,
            Set<String> libraries, List<String> deferred, Set<String> javaNames) {
        if (virtualThreadStack <= 0) {
            throw new IllegalArgumentException("virtual thread stack must be positive: " + virtualThreadStack);
        }
        Map<String, String> out = new LinkedHashMap<String, String>();
        // The application's own modules, taken before the bundled ones are
        // added (addStdlib): the roots of a library-mode build.
        Set<String> ownModules = new HashSet<String>();
        for (String p : sources.keySet()) {
            if (p.endsWith(".py") && (libraries == null || !libraries.contains(p))) {
                ownModules.add(moduleOf(p.replace('\\', '/')));
            }
        }
        Map<String, String> classes = new LinkedHashMap<String, String>();
        Map<String, Node.Module> trees = new LinkedHashMap<String, Node.Module>();
        Map<String, String> treeSources = new LinkedHashMap<String, String>();
        String distributions = sources.get("_cn1_distributions.py");
        if (distributions != null && !sources.containsKey(com.codename1.python.transpiler.codegen.EntryPointTable.PATH)) {
            // The entry points' targets as literal imports, for
            // EntryPoint.load (EntryPointTable).
            Set<String> modules = new HashSet<String>();
            for (String p : sources.keySet()) {
                if (p.endsWith(".py")) {
                    modules.add(moduleOf(p.replace('\\', '/')));
                }
            }
            sources.put(com.codename1.python.transpiler.codegen.EntryPointTable.PATH,
                    com.codename1.python.transpiler.codegen.EntryPointTable.source(
                            Parser.parse(distributions, "_cn1_distributions.py"), modules));
        }
        // A class built in several places gets a copy per place
        // (SiteCloneLowering), before anything reads the sources.
        com.codename1.python.transpiler.codegen.SiteCloneLowering.rewrite(sources);
        for (Map.Entry<String, String> e : sources.entrySet()) {
            String path = e.getKey().replace('\\', '/');
            if (path.endsWith(".py")
                    && !path.startsWith(com.codename1.python.transpiler.codegen.Directives.OVERRIDES + "/")) {
                // An override body is part of the function it overrides
                // (Directives), never a module of its own.
                Node.Module tree = Parser.parse(e.getValue(), path);
                com.codename1.python.transpiler.codegen.KnownHelpers.rewrite(tree, path);
                com.codename1.python.transpiler.codegen.ConstantDefaults.rewrite(tree);
                com.codename1.python.transpiler.codegen.ProtocolChecks.rewrite(tree, path);
                com.codename1.python.transpiler.codegen.ClassDecoratorLowering.rewrite(tree, path);
                com.codename1.python.transpiler.codegen.DataclassInit.rewrite(tree, path);
                com.codename1.python.transpiler.codegen.AttrsLowering.rewrite(tree, path);
                com.codename1.python.transpiler.codegen.CobbleLowering.rewrite(tree, path);
                com.codename1.python.transpiler.codegen.NamedTupleLowering.rewrite(tree, path);
                com.codename1.python.transpiler.codegen.PydanticLowering.rewrite(tree, path);
                com.codename1.python.transpiler.codegen.SqlAlchemyLowering.rewrite(tree, path);
                com.codename1.python.transpiler.codegen.ArgparseLowering.rewrite(tree, path);
                com.codename1.python.transpiler.codegen.PytestLowering.rewrite(tree, path);
                trees.put(path, tree);
                treeSources.put(path, e.getValue());
            }
        }
        // threading.local objects used by literal names only become a
        // per-thread slot class (ThreadLocalLowering).
        com.codename1.python.transpiler.codegen.ThreadLocalLowering.rewrite(trees);
        // flask's request/g/session/current_app proxies get one literal
        // forwarding property per name the program uses (FlaskProxyLowering).
        String flaskProxies = com.codename1.python.transpiler.codegen.FlaskProxyLowering.rewrite(trees);
        if (flaskProxies != null) {
            String fp = com.codename1.python.transpiler.codegen.FlaskProxyLowering.PATH;
            trees.put(fp, Parser.parse(flaskProxies, fp));
            treeSources.put(fp, flaskProxies);
            sources.put(fp, flaskProxies);
        }
        // jinja2 reads a template's attributes through one literal accessor
        // per site, generated from the program's literal templates
        // (Jinja2Lowering).
        String jinjaTables = com.codename1.python.transpiler.codegen.Jinja2Lowering.rewrite(trees, sources);
        if (jinjaTables != null) {
            String jp = com.codename1.python.transpiler.codegen.Jinja2Lowering.PATH;
            trees.put(jp, Parser.parse(jinjaTables, jp));
            treeSources.put(jp, jinjaTables);
            sources.put(jp, jinjaTables);
        }
        // Whole program: class bases Python computes at import time but the
        // closed program settles (BuildTimeBases).
        com.codename1.python.transpiler.codegen.BuildTimeBases.rewrite(trees,
                m -> resource(m.replace('.', '/') + ".py") != null
                        || resource(m.replace('.', '/') + "/__init__.py") != null);
        // Whole program: a model class's descriptors are resolved through
        // the imports of every module (DeclarativeMap).
        // openpyxl's custom document property finds its value element by
        // name; each element gets literal code (CustomPropertyLowering).
        com.codename1.python.transpiler.codegen.CustomPropertyLowering.rewrite(trees);
        com.codename1.python.transpiler.codegen.DeclarativeMap.rewrite(trees);
        com.codename1.python.transpiler.codegen.ColorValueLowering.rewrite(trees);
        com.codename1.python.transpiler.codegen.NamedStyleLowering.rewrite(trees);
        // Declarative XML element classes (python-pptx's xmlchemy) are made
        // here rather than by their metaclass (OxmlDeclarative).
        com.codename1.python.transpiler.codegen.OxmlDeclarative.rewrite(trees);
        // soupsieve-style immutable slot classes get per-class constructors
        // and slot readers instead of getattr over __slots__ (ImmutableSlots).
        com.codename1.python.transpiler.codegen.ImmutableSlots.rewrite(trees);
        // openpyxl's style descriptors become properties (StyleableLowering).
        com.codename1.python.transpiler.codegen.StyleableLowering.rewrite(trees);
        // The openpyxl aliases DeclarativeMap left become properties
        // (AliasLowering).
        com.codename1.python.transpiler.codegen.AliasLowering.rewrite(trees);
        // A lambda handed to a call in a function becomes a local def, which
        // the typed emitter compiles (LambdaLowering).
        com.codename1.python.transpiler.codegen.LambdaLowering.rewrite(trees);
        // setattr(obj, x.tagname, v) over a class-literal attribute becomes a
        // per-class store method (LiteralAttrStore).
        // The bundled modules are added later (addStdlib); resolve them on
        // copies now so their stores count against the rewrite too.
        Map<String, String> libSources = new LinkedHashMap<String, String>(sources);
        Map<String, Node.Module> libTrees = new LinkedHashMap<String, Node.Module>(trees);
        addStdlib(libSources, libTrees);
        libTrees.keySet().removeAll(trees.keySet());
        com.codename1.python.transpiler.codegen.LiteralAttrStore.rewrite(trees, libTrees.values());
        // setattr(obj, row[0], v) over a local table of literal tuples
        // stores one literal per branch (ClosedNameSetattr).
        com.codename1.python.transpiler.codegen.ClosedNameSetattr.rewrite(trees);
        // A constructor storing its **kw as attributes stores one literal
        // attribute per key the program passes (KwAttrInit).
        com.codename1.python.transpiler.codegen.KwAttrInit.rewrite(trees, libTrees);
        // A field every construction sets to one literal attribute name is
        // folded to it where it names an attribute (ClassArgSpecialize).
        com.codename1.python.transpiler.codegen.ClassArgSpecialize.rewrite(trees, libTrees.values());
        // A descriptor bound once in a class body takes the target's name
        // from __set_name__ at build time (SetNameDescriptor).
        com.codename1.python.transpiler.codegen.SetNameDescriptor.rewrite(trees);
        {
            List<Node.Module> everyModule = new ArrayList<Node.Module>(trees.values());
            everyModule.addAll(libTrees.values());
            com.codename1.python.transpiler.codegen.SetNameDescriptor.subclassBindings(everyModule);
        }
        // A method always called with literal attribute names is cloned
        // per name, so its getattr/setattr become plain attribute access
        // (ConstArgSpecialize).
        Map<Node.FunctionDef, com.codename1.python.transpiler.codegen.ConstArgSpecialize.Text> clones =
                com.codename1.python.transpiler.codegen.ConstArgSpecialize.rewrite(trees, treeSources);
        // A loop over attribute names the program spells out is unrolled
        // per name, so its getattr/setattr are literal (LoopUnroll).
        com.codename1.python.transpiler.codegen.LoopUnroll.rewrite(trees, treeSources, clones);
        // After the passes that compare a tree with its source text: a
        // function storing a mapping argument as attributes is cloned per
        // key sequence its callers spell out (DictItemsSetattr).
        com.codename1.python.transpiler.codegen.DictItemsSetattr.rewrite(trees, libTrees.values());
        if (trees.containsKey(com.codename1.python.transpiler.codegen.DeclarativeMap.META_PATH)) {
            sources.put(com.codename1.python.transpiler.codegen.DeclarativeMap.META_PATH,
                    com.codename1.python.transpiler.codegen.DeclarativeMap.metaSource());
        }
        if (trees.containsKey(com.codename1.python.transpiler.codegen.SerialisableMethods.MODULE_PATH)) {
            sources.put(com.codename1.python.transpiler.codegen.SerialisableMethods.MODULE_PATH,
                    com.codename1.python.transpiler.codegen.SerialisableMethods.moduleSource());
        }
        String interop = null;
        Set<String> javaAnswered = new HashSet<String>();
        Set<String> calledFromJava = new HashSet<String>();
        if (com.codename1.python.transpiler.codegen.JavaInteropGenerator.usesJava(trees.values())) {
            try (com.codename1.python.transpiler.codegen.ClassPathReader cp =
                    new com.codename1.python.transpiler.codegen.ClassPathReader(classPath)) {
                interop = com.codename1.python.transpiler.codegen.JavaInteropGenerator.generate(trees, cp, PACKAGE, javaAnswered,
                        calledFromJava);
            } catch (IOException e) {
                throw new IllegalStateException("cannot read the class path: " + e.getMessage(), e);
            }
        }
        addStdlib(sources, trees);
        // Enumeration members are defined by the compiler, not by a
        // metaclass reading the class body (EnumLowering).
        com.codename1.python.transpiler.codegen.EnumLowering.rewrite(trees);
        boolean server = false;
        boolean db = false;
        boolean image = false;
        boolean serverImage = false;
        for (String text : sources.values()) {
            server |= text.contains("_cn1server");
            db |= text.contains("_cn1db");
            image |= text.contains("_cn1image");
        }
        boolean backend;
        // Asked of every program, not only of servers: the file system
        // open() and os reach is FileSystemStorage in an application and
        // java.io in a backend build, whose class library lacks the former
        // (a command-line tool reads files and serves nothing).
        try (com.codename1.python.transpiler.codegen.ClassPathReader cp =
                new com.codename1.python.transpiler.codegen.ClassPathReader(classPath)) {
            backend = cp.find("com/codename1/backend/HttpServer") != null;
        } catch (IOException e) {
            throw new IllegalStateException("cannot read the class path: " + e.getMessage(), e);
        }
        if (server || db || image) {
            // A web framework is bundled: serve it over the backend's HTTP
            // server when the build has one (a backend build). Elsewhere
            // serving raises, and the frameworks' test clients still work.
            // The database bridge is wanted by any program reaching
            // _cn1db (SQLAlchemy's server dialects): a batch job or a
            // worker as much as a web application.
            server &= backend;
            db = backend && (db || server);
            // PIL's engine: on a server the generated BackendImage over
            // com.codename1.backend.image (Pillow's exact pixels); on a
            // client PyImageNative over the UI Image, which a backend
            // build does not have (and leaves out of its classes).
            // Chosen by the class path rather than by a build target on
            // purpose: the transpiler runs once, in the common module's
            // generate-sources, before any target is known, and the
            // classes it writes serve every target built from them. What
            // separates a backend from a client application is the
            // artifact it compiles against -- codenameone-backend is on
            // a backend's class path and on no client's -- so the probe
            // answers exactly the question "can these classes reach
            // com.codename1.backend.image", which is what the engine
            // needs; a target name could disagree with the classes.
            serverImage = image && backend;
            image &= !backend;
        }
        // After the standard library was added: its modules are part of
        // the program, typed like any other and counted like any other.
        // Before anything reads the trees: a function the build was told
        // to remove or replace has, from here on, the body that stands for
        // it, and is analysed and compiled as that.
        com.codename1.python.transpiler.codegen.Directives directives =
                com.codename1.python.transpiler.codegen.Directives.parse(
                        sources.get(com.codename1.python.transpiler.codegen.Directives.FILE), sources);
        // The entry class calls the main module's lifecycle functions by name
        // (PythonModules.callMain), which nothing in the program can show:
        // they are kept as if keep= named them.
        Set<String> keep = new HashSet<String>(directives.keep());
        if (mainModule != null) {
            for (String hook : LIFECYCLE) {
                keep.add(mainModule + "." + hook);
            }
        }
        Map<String, Node.Module> byName = new LinkedHashMap<String, Node.Module>();
        // Only a package's files lose their main blocks. A top-level file is a
        // script, and the generated exec(runName) can run any module as
        // __main__ (a harness that runs several scripts in one program does),
        // so its block stays; a file inside a package is library code, which
        // runs as __main__ only under python -m and never in a translation.
        Set<String> inPackage = new HashSet<String>();
        for (Map.Entry<String, Node.Module> e : trees.entrySet()) {
            byName.put(moduleOf(e.getKey()), e.getValue());
            if (e.getKey().indexOf('/') >= 0) {
                inPackage.add(moduleOf(e.getKey()));
            } else if (mainModule == null) {
                // A library build names no main module, yet any top-level
                // file can be run as __main__ through its exec(runName), and
                // callMain then reaches its lifecycle functions by name: each
                // such file's hooks are roots, as the main module's are.
                for (String hook : LIFECYCLE) {
                    keep.add(moduleOf(e.getKey()) + "." + hook);
                }
            }
        }
        directives.apply(byName);
        for (Map.Entry<String, Node.Module> e : byName.entrySet()) {
            dropOverloads(e.getValue().body);
            if (!e.getKey().equals(mainModule) && inPackage.contains(e.getKey())) {
                dropMainBlocks(e.getValue().body);
            }
        }
        // Before anything reads the trees: what the program never reaches
        // is taken out of them, a whole module or a top-level statement at
        // a time (see Liveness), and nothing downstream sees it.
        Set<String> dead = new HashSet<String>();
        Set<String> runtimeNames = runtimeNames(classPath, nativeModules);
        if (runtimeNames != null) {
            // A Python override of a Java method is called by the generated
            // peer, by name, like the runtime's own lookups.
            runtimeNames.addAll(calledFromJava);
            if (javaNames != null) {
                runtimeNames.addAll(javaNames);
            }
        }
        truncateDoomed(trees, nativeModules, runtimeNames);
        // Library mode (no main module): the application's own modules are
        // the roots, each kept whole, and what they import is pruned as it is
        // from a main -- otherwise every class of every bundled module would
        // be compiled, and judged in strict mode, whether used or not.
        List<String> roots = new ArrayList<String>();
        if (mainModule != null) {
            if (byName.containsKey(mainModule)) {
                roots.add(mainModule);
            }
        } else {
            for (String m : ownModules) {
                if (byName.containsKey(m)) {
                    roots.add(m);
                }
            }
        }
        if (!roots.isEmpty()) {
            Map<String, List<Node.Stmt>> bodies = new LinkedHashMap<String, List<Node.Stmt>>();
            Set<String> packages = new HashSet<String>();
            for (Map.Entry<String, Node.Module> e : trees.entrySet()) {
                String module = moduleOf(e.getKey());
                bodies.put(module, e.getValue().body);
                if (e.getKey().endsWith("__init__.py")) {
                    packages.add(module);
                }
            }
            dead = com.codename1.python.transpiler.codegen.Liveness.prune(bodies, packages, roots,
                    keep, runtimeNames);
            for (java.util.Iterator<String> it = trees.keySet().iterator(); it.hasNext();) {
                if (dead.contains(moduleOf(it.next()))) {
                    it.remove();
                }
            }
        }
        WholeProgram program = WholeProgram.of(moduleBodies(trees));
        program.javaAnswers(javaAnswered);
        // Every module is planned and entered into the program before any
        // is emitted: the types are inferred over all of them at once, so
        // a call from one module into another is as direct as one inside.
        Map<String, Emitter> emitters = new LinkedHashMap<String, Emitter>();
        for (Map.Entry<String, String> e : sources.entrySet()) {
            String path = e.getKey().replace('\\', '/');
            // An override body is spliced into its function, not a module.
            if (!path.endsWith(".py") || path.startsWith(com.codename1.python.transpiler.codegen.Directives.OVERRIDES + "/")) {
                continue;
            }
            String stem = path.substring(0, path.length() - 3);
            boolean isPackage = "__init__".equals(stem) || stem.endsWith("/__init__");
            if (isPackage) {
                stem = "__init__".equals(stem) ? "" : stem.substring(0, stem.length() - "/__init__".length());
            }
            if (stem.isEmpty()) {
                continue;
            }
            String module = stem.replace('/', '.');
            if (dead.contains(module)) {
                continue;
            }
            String cls = className(module);
            Node.Module tree = trees.get(path);
            Scope scope = ScopeBuilder.build(tree, path);
            Emitter emitter = new Emitter(path, module, isPackage, PACKAGE, cls, scope).facts(program.module(module));
            emitter.prepare(tree, program);
            emitters.put(path, emitter);
            classes.put(module, cls);
        }
        program.roots(runtimeNames == null ? null : new HashSet<String>(runtimeNames), keep);
        program.main(mainModule);
        if (mainModule == null) {
            // Library mode: the application's own modules are the roots.
            program.libraryRoots(ownModules);
        }
        program.infer();
        if (deferred != null) {
            deferred.addAll(program.notes());
        }
        // A module nothing live imports never runs: it is neither emitted
        // nor registered, so ParparVM never sees its classes.
        for (java.util.Iterator<Map.Entry<String, Emitter>> it = emitters.entrySet().iterator(); it.hasNext();) {
            String module = moduleOf(it.next().getKey());
            if (!program.isLive(module)) {
                it.remove();
                classes.remove(module);
            }
        }
        // One program: every module's typed fields are decided first, and
        // then every module may read the plain fields of every class.
        for (Emitter em : emitters.values()) {
            em.planTyped();
        }
        Emitter.shareLayouts(new ArrayList<Emitter>(emitters.values()));
        for (Emitter em : emitters.values()) {
            em.planBodies();
        }
        List<Emitter.DynamicUse> dynamic = new ArrayList<Emitter.DynamicUse>();
        for (Map.Entry<String, Emitter> e : emitters.entrySet()) {
            String path = e.getKey();
            String java = e.getValue().dynamicUses(dynamic).library(libraries.contains(path))
                    .emit(trees.get(path));
            java = withLineMap(java, path);
            out.put(PACKAGE.replace('.', '/') + "/" + classes.get(moduleOf(path)) + ".java", java);
        }
        PythonSyntaxError unsupported = Emitter.dynamicCodeError(dynamic);
        if (unsupported != null) {
            throw unsupported;
        }
        if (mainModule != null && !classes.containsKey(mainModule)) {
            throw new IllegalArgumentException("main module '" + mainModule + "' is not among the sources");
        }
        if (interop != null) {
            out.put(PACKAGE.replace('.', '/') + "/JavaInterop.java", interop);
        }
        if (server) {
            out.put(PACKAGE.replace('.', '/') + "/BackendServer.java", backendServer(virtualThreadStack));
        }
        if (db || backend && classes.containsKey("sqlite3")) {
            out.put(PACKAGE.replace('.', '/') + "/BackendDb.java", backendDb());
        }
        if (backend && classes.containsKey("_cn1_http")) {
            out.put(PACKAGE.replace('.', '/') + "/BackendHttp.java", template("BackendHttp.java.txt"));
        }
        if (serverImage) {
            out.put(PACKAGE.replace('.', '/') + "/BackendImage.java", backendImage());
        }
        // The classes of Java replacements are installed like the modules
        // written in Java, and their stubs go out with the generated
        // sources: whoever writes those keeps a class the project already
        // has (see Directives.shims).
        Map<String, String> installed = new java.util.TreeMap<String, String>(nativeModules);
        for (String cls : directives.shimClasses()) {
            installed.put("replace " + cls, cls);
        }
        out.putAll(directives.shims());
        // The console is the backend's (com.codename1.cli); an application
        // has no terminal, and _cn1term answers as much with none installed.
        // Every backend build installs it, not just one that imports
        // _cn1term: input() and sys.stdin.isatty() read it from builtins.
        boolean term = backend;
        if (term) {
            out.put(PACKAGE.replace('.', '/') + "/BackendTerminal.java", template("BackendTerminal.java.txt"));
        }
        if (backend) {
            out.put(PACKAGE.replace('.', '/') + "/BackendFileSystem.java", template("BackendFileSystem.java.txt"));
        }
        out.put(PACKAGE.replace('.', '/') + "/PythonModules.java", registry(classes, mainModule, interop != null, server, db,
                image, serverImage, backend, term, installed));
        return out;
    }

    // Outside runtimeNames' try-with-resources, whose catch-all would sit over
    // the cast erasure puts in this loop (cast semantics gate).
    private static void addNativeModuleNames(com.codename1.python.transpiler.codegen.ClassPathReader cp,
            java.util.Collection<String> classes, Set<String> names) throws IOException {
        for (String cls : classes) {
            Set<String> more = cp.names(cls.replace('.', '/'));
            if (more != null) {
                names.addAll(more);
            }
        }
    }

    /// What Java may look up by name, which keeps a function or a method
    /// in the build: the identifiers among the strings of the runtime's
    /// own classes and of the modules written in Java. Null when the
    /// runtime is not on the class path.
    private static Set<String> runtimeNames(ClassSource classPath, Map<String, String> nativeModules) {
        try (com.codename1.python.transpiler.codegen.ClassPathReader cp =
                new com.codename1.python.transpiler.codegen.ClassPathReader(classPath)) {
            Set<String> names = cp.find("com/codename1/python/runtime/Py") == null ? null
                    : cp.names("com/codename1/python/");
            if (names != null) {
                addNativeModuleNames(cp, nativeModules.values(), names);
            }
            return names;
        } catch (IOException e) {
            throw new IllegalStateException("cannot read the class path: " + e.getMessage(), e);
        }
    }

    /// The program's modules after a top-level import that cannot
    /// succeed are cut there (see Liveness#truncateDoomed).
    private static void truncateDoomed(Map<String, Node.Module> trees, Map<String, String> nativeModules,
            Set<String> runtimeNames) {
        if (runtimeNames == null) {
            return;
        }
        Set<String> tops = new HashSet<String>();
        for (String path : trees.keySet()) {
            tops.add(topOf(moduleOf(path)));
        }
        for (String m : nativeModules.keySet()) {
            tops.add(topOf(m));
        }
        List<List<Node.Stmt>> bodies = new ArrayList<List<Node.Stmt>>();
        for (Node.Module t : trees.values()) {
            bodies.add(t.body);
        }
        com.codename1.python.transpiler.codegen.Liveness.truncateDoomed(bodies, tops, runtimeNames);
    }

    private static String topOf(String m) {
        int dot = m.indexOf('.');
        return dot < 0 ? m : m.substring(0, dot);
    }

    /// Each module's dotted name to its body.
    private static Map<String, List<Node.Stmt>> moduleBodies(Map<String, Node.Module> trees) {
        Map<String, List<Node.Stmt>> out = new LinkedHashMap<String, List<Node.Stmt>>();
        for (Map.Entry<String, Node.Module> e : trees.entrySet()) {
            String stem = e.getKey().substring(0, e.getKey().length() - 3);
            if ("__init__".equals(stem) || stem.endsWith("/__init__")) {
                stem = "__init__".equals(stem) ? "" : stem.substring(0, stem.length() - "/__init__".length());
            }
            out.put(stem.replace('/', '.'), e.getValue().body);
        }
        return out;
    }

    /// Adds to `sources` (and `trees`) every standard library module the
    /// program imports, directly or through another such module, and
    /// returns their paths.
    private static Set<String> addStdlib(Map<String, String> sources, Map<String, Node.Module> trees) {
        Set<String> modules = new HashSet<String>();
        for (String path : sources.keySet()) {
            modules.add(moduleOf(path.replace('\\', '/')));
        }
        Set<String> added = new HashSet<String>();
        Deque<Node.Module> work = new ArrayDeque<Node.Module>(trees.values());
        Map<String, String> found = new LinkedHashMap<String, String>();
        Set<Node.Module> opens = new HashSet<Node.Module>();
        Set<Node.Module> reduces = new HashSet<Node.Module>();
        for (Map.Entry<String, String> e : sources.entrySet()) {
            Node.Module t = trees.get(e.getKey().replace('\\', '/'));
            if (t != null && mentionsOpen(e.getValue())) {
                opens.add(t);
            }
            if (t != null && mentionsReduction(e.getValue())) {
                reduces.add(t);
            }
        }
        while (!work.isEmpty()) {
            Node.Module tree = work.pop();
            List<String> imported = new ArrayList<String>();
            String own = "";
            for (Map.Entry<String, Node.Module> e : trees.entrySet()) {
                if (e.getValue() == tree) { // NOPMD CompareObjectsWithEquals - identity is meant
                    own = e.getKey();
                    break;
                }
            }
            imports(tree.body, imported, moduleOf(own), own.endsWith("__init__.py"));
            if (opens.contains(tree)) {
                // The builtin open() is io.open, written in Python.
                imported.add("io");
            }
            if (reduces.contains(tree)) {
                // object.__reduce_ex__, __reduce__ and __getstate__ are
                // copyreg's functions, written in Python.
                imported.add("copyreg");
            }
            for (String name : imported) {
                String prefix = null;
                for (String part : name.split("\\.")) {
                    prefix = prefix == null ? part : prefix + "." + part;
                    if (modules.contains(prefix)) {
                        continue;
                    }
                    String base = prefix.replace('.', '/');
                    String path = base + ".py";
                    String text = resource(path);
                    if (text == null) {
                        path = base + "/__init__.py";
                        text = resource(path);
                    }
                    if (text == null) {
                        // A module the runtime provides in Java, or none.
                        break;
                    }
                    modules.add(prefix);
                    added.add(path);
                    Node.Module t = Parser.parse(text, path);
                    com.codename1.python.transpiler.codegen.ConstantDefaults.rewrite(t);
                    com.codename1.python.transpiler.codegen.ProtocolChecks.rewrite(t, path);
                    com.codename1.python.transpiler.codegen.ClassDecoratorLowering.rewrite(t, path);
                    com.codename1.python.transpiler.codegen.DataclassInit.rewrite(t, path);
                    com.codename1.python.transpiler.codegen.AttrsLowering.rewrite(t, path);
                    com.codename1.python.transpiler.codegen.CobbleLowering.rewrite(t, path);
                    com.codename1.python.transpiler.codegen.NamedTupleLowering.rewrite(t, path);
                    com.codename1.python.transpiler.codegen.PydanticLowering.rewrite(t, path);
                    com.codename1.python.transpiler.codegen.SqlAlchemyLowering.rewrite(t, path);
                    com.codename1.python.transpiler.codegen.ArgparseLowering.rewrite(t, path);
                    com.codename1.python.transpiler.codegen.PytestLowering.rewrite(t, path);
                    if (mentionsOpen(text)) {
                        opens.add(t);
                    }
                    if (mentionsReduction(text)) {
                        // A bundled module (pickle, copy) reaching the
                        // reduction protocol needs copyreg as much as the
                        // program's own modules do.
                        reduces.add(t);
                    }
                    trees.put(path, t);
                    found.put(path, text);
                    work.push(t);
                }
            }
        }
        sources.putAll(found);
        return added;
    }

    /// The generated server's websocket connection class, on its own so
    /// a test can compile it against a fake server and drive its state
    /// machine.
    public static String webSocketSocketSource() {
        return ""
                + "    /**\n"
                + "     * One websocket connection driven by the Python endpoint, which runs on\n"
                + "     * Python's websocket event loop thread. The handshake waits for the\n"
                + "     * endpoint to accept or refuse, so a refusal is answered before the\n"
                + "     * upgrade and an accepted subprotocol is the one negotiated. Messages\n"
                + "     * the endpoint sends before the server has opened the session are kept\n"
                + "     * and sent from onOpen, in order.\n"
                + "     */\n"
                + "    static final class Socket implements WebSocket, PyServer.WebSocketSink {\n"
                + "        private static final long HANDSHAKE_MILLIS = 30000L;\n"
                + "        /** How long the handshake waits for the endpoint; a test shortens it. */\n"
                + "        long handshakeMillis = HANDSHAKE_MILLIS;\n"
                + "        private static final int DECIDING = 0;\n"
                + "        private static final int ACCEPTED = 1;\n"
                + "        private static final int REFUSED = 2;\n"
                + "        /** The handshake gave up; a late accept or message does nothing. */\n"
                + "        private static final int TIMED_OUT = 3;\n"
                + "        private static final Object[] NONE = new Object[0];\n"
                + "        /** Stands in the queue once the session is open and drained. */\n"
                + "        private static final Object[] OPEN = new Object[0];\n"
                + "        private final Object open;\n"
                + "        private final String target;\n"
                + "        private final String[] headers;\n"
                + "        // Atomics, never a monitor: this runs on backend virtual threads,\n"
                + "        // where Object.wait or a contended synchronized blocks the HOST\n"
                + "        // thread and wedges every task queued on it.\n"
                + "        private final java.util.concurrent.atomic.AtomicInteger state = new java.util.concurrent.atomic.AtomicInteger();\n"
                + "        /** Messages sent before onOpen, as an immutable array; OPEN after. */\n"
                + "        private final java.util.concurrent.atomic.AtomicReference queue = new java.util.concurrent.atomic.AtomicReference(NONE);\n"
                + "        /** Written before the queue becomes OPEN, which publishes it. */\n"
                + "        private WebSocketSession session;\n"
                + "        private Object connection;\n"
                + "        private String subprotocol;\n"
                + "        private String[] acceptHeaders;\n"
                + "        private WebSocket refusal;\n"
                + "\n"
                + "        Socket(Object open, String target, String[] headers) {\n"
                + "            this.open = open;\n"
                + "            this.target = target;\n"
                + "            this.headers = headers;\n"
                + "        }\n"
                + "\n"
                + "        /** Runs the endpoint up to its accept; answers this socket, or the refusal. */\n"
                + "        WebSocket handshake() {\n"
                + "            Object c = PyServer.openWebSocket(open, target, headers, this);\n"
                + "            connection = c;\n"
                + "            long end = System.currentTimeMillis() + handshakeMillis;\n"
                + "            int attempt = 0;\n"
                + "            while (state.get() == DECIDING) {\n"
                + "                if (System.currentTimeMillis() >= end) {\n"
                + "                    state.compareAndSet(DECIDING, TIMED_OUT);\n"
                + "                    break;\n"
                + "                }\n"
                + "                PyServer.pauseWaiter(attempt++);\n"
                + "            }\n"
                + "            if (state.get() != ACCEPTED) {\n"
                + "                PyServer.webSocketClosed(c, 1006, \"\");\n"
                + "                WebSocket r = refusal;\n"
                + "                return r != null ? r : HttpServer.refuseUpgrade(500, \"Internal Server Error\");\n"
                + "            }\n"
                + "            return this;\n"
                + "        }\n"
                + "\n"
                + "        public String[] getSubprotocols() {\n"
                + "            return subprotocol == null ? null : new String[] {subprotocol};\n"
                + "        }\n"
                + "\n"
                + "        public java.util.Map getHandshakeHeaders() {\n"
                + "            if (acceptHeaders == null || acceptHeaders.length == 0) {\n"
                + "                return null;\n"
                + "            }\n"
                + "            return pairs(acceptHeaders);\n"
                + "        }\n"
                + "\n"
                + "        static java.util.Map pairs(String[] h) {\n"
                + "            Map out = new LinkedHashMap();\n"
                + "            for (int i = 0; i + 1 < h.length; i += 2) {\n"
                + "                Object had = out.get(h[i]);\n"
                + "                if (had == null) {\n"
                + "                    out.put(h[i], h[i + 1]);\n"
                + "                } else {\n"
                + "                    java.util.List all = had instanceof java.util.List ? (java.util.List) had : new java.util.ArrayList();\n"
                + "                    if (all != had) {\n"
                + "                        all.add(had);\n"
                + "                    }\n"
                + "                    all.add(h[i + 1]);\n"
                + "                    out.put(h[i], all);\n"
                + "                }\n"
                + "            }\n"
                + "            return out;\n"
                + "        }\n"
                + "\n"
                + "        public void onOpen(WebSocketSession s) {\n"
                + "            session = s;\n"
                + "            // Drain until the queue is empty, then mark it OPEN in the same\n"
                + "            // compare-and-set: a message sent meanwhile is drained here, so\n"
                + "            // the order the endpoint sent them in is kept.\n"
                + "            while (true) {\n"
                + "                Object[] cur = (Object[]) queue.get();\n"
                + "                if (cur.length == 0) {\n"
                + "                    if (queue.compareAndSet(cur, OPEN)) {\n"
                + "                        return;\n"
                + "                    }\n"
                + "                } else if (queue.compareAndSet(cur, NONE)) {\n"
                + "                    for (int i = 0; i < cur.length; i++) {\n"
                + "                        deliver(cur[i]);\n"
                + "                    }\n"
                + "                }\n"
                + "            }\n"
                + "        }\n"
                + "\n"
                + "        public void onText(WebSocketSession s, String message) {\n"
                + "            PyServer.webSocketText(connection, message);\n"
                + "        }\n"
                + "\n"
                + "        public void onBinary(WebSocketSession s, byte[] message, int offset, int length) {\n"
                + "            byte[] copy = new byte[length];\n"
                + "            System.arraycopy(message, offset, copy, 0, length);\n"
                + "            PyServer.webSocketBinary(connection, copy);\n"
                + "        }\n"
                + "\n"
                + "        public void onClose(WebSocketSession s, int code, String reason) {\n"
                + "            PyServer.webSocketClosed(connection, code, reason);\n"
                + "        }\n"
                + "\n"
                + "        public void accept(String subprotocol, String[] headers) {\n"
                + "            int st = state.get();\n"
                + "            if (st == TIMED_OUT || st == REFUSED) {\n"
                + "                // The server already answered the upgrade and delivered a 1006\n"
                + "                // disconnect to the endpoint's receive; an accept now must not\n"
                + "                // look like it worked.\n"
                + "                throw PyServer.webSocketGone(st == TIMED_OUT\n"
                + "                        ? \"websocket handshake timed out before accept\" : \"websocket was refused\");\n"
                + "            }\n"
                + "            if (st != DECIDING) {\n"
                + "                return;\n"
                + "            }\n"
                + "            this.subprotocol = subprotocol;\n"
                + "            this.acceptHeaders = headers;\n"
                + "            state.compareAndSet(DECIDING, ACCEPTED);\n"
                + "        }\n"
                + "\n"
                + "        public void deny(int status, String[] headers, byte[] body) {\n"
                + "            // Racing the timeout is benign: refusal is written before the\n"
                + "            // compare-and-set, and handshake reads it only after seeing\n"
                + "            // REFUSED; if the timeout won, refusal is never read and the\n"
                + "            // client gets the 500 refusal instead.\n"
                + "            if (state.get() != DECIDING) {\n"
                + "                return;\n"
                + "            }\n"
                + "            String type = null;\n"
                + "            for (int i = 0; i + 1 < headers.length; i += 2) {\n"
                + "                if (\"content-type\".equalsIgnoreCase(headers[i])) {\n"
                + "                    type = headers[i + 1];\n"
                + "                }\n"
                + "            }\n"
                + "            Map extra = pairs(headers);\n"
                + "            extra.remove(\"content-type\");\n"
                + "            extra.remove(\"content-length\");\n"
                + "            refusal = HttpServer.refuseUpgrade(new HttpServer.Response(status,\n"
                + "                    type == null ? \"text/plain; charset=utf-8\" : type, body, extra));\n"
                + "            state.compareAndSet(DECIDING, REFUSED);\n"
                + "        }\n"
                + "\n"
                + "        public void text(String value) {\n"
                + "            outgoing(value);\n"
                + "        }\n"
                + "\n"
                + "        public void binary(byte[] value) {\n"
                + "            outgoing(value);\n"
                + "        }\n"
                + "\n"
                + "        public void close(int code, String reason) {\n"
                + "            if (state.compareAndSet(DECIDING, REFUSED)) {\n"
                + "                // Closed before accepting: the upgrade is refused.\n"
                + "                return;\n"
                + "            }\n"
                + "            outgoing(new Object[] {Integer.valueOf(code), reason});\n"
                + "        }\n"
                + "\n"
                + "        private void outgoing(Object message) {\n"
                + "            int st = state.get();\n"
                + "            if (st != ACCEPTED) {\n"
                + "                // Before accept, or refused or timed out: nobody will open a\n"
                + "                // session, so the message cannot go anywhere. Raised, as\n"
                + "                // Starlette raises a send outside an accepted connection.\n"
                + "                throw PyServer.webSocketGone(st == DECIDING ? \"websocket send before accept\"\n"
                + "                        : st == TIMED_OUT ? \"websocket handshake timed out\" : \"websocket was refused\");\n"
                + "            }\n"
                + "            while (true) {\n"
                + "                Object[] cur = (Object[]) queue.get();\n"
                + "                if (cur == OPEN) {\n"
                + "                    deliver(message);\n"
                + "                    return;\n"
                + "                }\n"
                + "                Object[] next = new Object[cur.length + 1];\n"
                + "                System.arraycopy(cur, 0, next, 0, cur.length);\n"
                + "                next[cur.length] = message;\n"
                + "                if (queue.compareAndSet(cur, next)) {\n"
                + "                    return;\n"
                + "                }\n"
                + "            }\n"
                + "        }\n"
                + "\n"
                + "        private void deliver(Object message) {\n"
                + "            try {\n"
                + "                if (message instanceof String) {\n"
                + "                    session.sendText((String) message);\n"
                + "                } else if (message instanceof byte[]) {\n"
                + "                    session.sendBinary((byte[]) message);\n"
                + "                } else if (message instanceof Object[]) {\n"
                + "                    Object[] c = (Object[]) message;\n"
                + "                    Object code = c[0];\n"
                + "                    session.close(code instanceof Integer ? ((Integer) code).intValue() : 1000, String.valueOf(c[1]));\n"
                + "                }\n"
                + "            } catch (java.io.IOException e) {\n"
                + "                session.abort();\n"
                + "            }\n"
                + "        }\n"
                + "    }\n";
    }

    /// Whether `text` may call the builtin `open` (a cheap textual test:
    /// bundling `io` for a false positive costs only its size).
    /// Whether `text` names a method of the reduction protocol that
    /// `object` implements in `copyreg`. A textual test over the whole
    /// source, string literals included, so `getattr(o, "__reduce_ex__")`
    /// counts as much as `o.__reduce_ex__`; a name assembled at run time
    /// from pieces is not seen, and a module doing that imports copyreg (or
    /// copy/pickle, which do) itself.
    private static boolean mentionsReduction(String text) {
        if (text == null) {
            return false;
        }
        // Defining one's own `__reduce__` (enum, time) needs nothing of
        // copyreg: only a use can reach object's defaults. Kept live without
        // need, copyreg's `type(obj)` on any object made every class of the
        // program constructible from code the type inference cannot see.
        String uses = text.replaceAll("def\\s+(__reduce_ex__|__reduce__|__getstate__)\\s*\\(", "def _(");
        return uses.contains("__reduce") || uses.contains("__getstate__");
    }

    private static boolean mentionsOpen(String text) {
        if (text == null) {
            return false;
        }
        int i = text.indexOf("open");
        while (i >= 0) {
            char before = i == 0 ? ' ' : text.charAt(i - 1);
            int after = i + 4;
            char next = after < text.length() ? text.charAt(after) : ' ';
            if (before != '.' && !Character.isJavaIdentifierPart(before) && !Character.isJavaIdentifierPart(next)) {
                return true;
            }
            i = text.indexOf("open", i + 4);
        }
        return false;
    }

    private static String moduleOf(String path) {
        String stem = path.endsWith(".py") ? path.substring(0, path.length() - 3) : path;
        if (stem.endsWith("/__init__")) {
            stem = stem.substring(0, stem.length() - "/__init__".length());
        }
        return stem.replace('/', '.');
    }

    /// Every module name `body` imports, at any depth, with relative imports
    /// resolved against `self` (a package when `pkg`).
    private static void imports(List<Node.Stmt> body, List<String> out, String self, boolean pkg) {
        for (Node.Stmt s : body) {
            if (s instanceof Node.Import) {
                for (Node.Alias a : ((Node.Import) s).names) {
                    out.add(a.name);
                }
            } else if (s instanceof Node.ImportFrom) {
                Node.ImportFrom f = (Node.ImportFrom) s;
                String from = f.level == 0 ? f.module : relative(self, pkg, f.level, f.module);
                if (from != null && !from.isEmpty()) {
                    out.add(from);
                    for (Node.Alias a : f.names) {
                        // `from pkg import sub` may name a submodule.
                        if (!"*".equals(a.name)) {
                            out.add(from + "." + a.name);
                        }
                    }
                }
            } else if (s instanceof Node.FunctionDef) {
                imports(((Node.FunctionDef) s).body, out, self, pkg);
            } else if (s instanceof Node.ClassDef) {
                imports(((Node.ClassDef) s).body, out, self, pkg);
            } else {
                for (List<Node.Stmt> b : bodiesOf(s)) {
                    imports(b, out, self, pkg);
                }
            }
        }
    }

    /// The absolute name of `from <dots><module> import`, or null when it
    /// climbs out of the top-level package (the emitter reports that).
    private static String relative(String self, boolean pkg, int level, String module) {
        String base = self;
        int up = pkg ? level - 1 : level;
        for (int i = 0; i < up; i++) {
            int dot = base.lastIndexOf('.');
            if (dot < 0) {
                return null;
            }
            base = base.substring(0, dot);
        }
        if (module == null) {
            return base;
        }
        return base.isEmpty() ? module : base + "." + module;
    }

    private static List<List<Node.Stmt>> bodiesOf(Node.Stmt s) {
        List<List<Node.Stmt>> r = new ArrayList<List<Node.Stmt>>();
        if (s instanceof Node.If) {
            r.add(((Node.If) s).body);
            r.add(((Node.If) s).orelse);
        } else if (s instanceof Node.While) {
            r.add(((Node.While) s).body);
            r.add(((Node.While) s).orelse);
        } else if (s instanceof Node.For) {
            r.add(((Node.For) s).body);
            r.add(((Node.For) s).orelse);
        } else if (s instanceof Node.With) {
            r.add(((Node.With) s).body);
        } else if (s instanceof Node.Try) {
            Node.Try t = (Node.Try) s;
            r.add(t.body);
            for (Node.ExceptHandler h : t.handlers) {
                r.add(h.body);
            }
            r.add(t.orelse);
            r.add(t.finalbody);
        } else if (s instanceof Node.Match) {
            for (Node.MatchCase c : ((Node.Match) s).cases) {
                r.add(c.body);
            }
        }
        return r;
    }

    private static String resource(String path) {
        String s = read(STDLIB + path);
        return s != null ? s : read(SITE + path);
    }

    private static String read(String resource) {
        InputStream found = TranspilerResources.open(resource); // NOPMD CloseResource - closed by the try below
        if (found == null) {
            return null;
        }
        try (InputStream in = found) {
            ByteArrayOutputStream b = new ByteArrayOutputStream();
            byte[] buf = new byte[8192];
            for (int n = in.read(buf); n > 0; n = in.read(buf)) {
                b.write(buf, 0, n);
            }
            return new String(b.toByteArray(), StandardCharsets.UTF_8);
        } catch (IOException e) {
            throw new IllegalStateException("cannot read the standard library module " + resource, e);
        }
    }

    /// The Java class of a module: `py_` and the module name, with every
    /// character a Java identifier cannot hold (including the dots) written
    /// as `$` and its hex code. Python names never contain `$`, so two
    /// modules never share a class.
    /// Replaces each top-level `if __name__ == "__main__":` of a package
    /// module that is not the program's entry by its `else` (usually
    /// nothing). Nothing runs library code as `__main__` in a translation,
    /// so the block never runs; analysed anyway, bs4's demo `print(soup.prettify())`
    /// reached BeautifulSoup's constructor with arguments of no type.
    static void dropMainBlocks(List<Node.Stmt> body) {
        for (int i = 0; i < body.size(); i++) {
            Node.Stmt s = body.get(i);
            if (s instanceof Node.If && isMainTest(((Node.If) s).test)) {
                body.remove(i);
                body.addAll(i, ((Node.If) s).orelse);
                i += ((Node.If) s).orelse.size() - 1;
            }
        }
    }

    /// Takes out the `@overload` stubs of a body (and of its classes'):
    /// `typing.overload` hands back a function that only raises, and the
    /// undecorated definition after them rebinds the name, so no call ever
    /// reaches one. Left in, each is a function of untyped parameters.
    static void dropOverloads(List<Node.Stmt> body) {
        for (int i = body.size() - 1; i >= 0; i--) {
            Node.Stmt s = body.get(i);
            if (s instanceof Node.ClassDef) {
                dropOverloads(((Node.ClassDef) s).body);
            } else if (s instanceof Node.FunctionDef && isOverload((Node.FunctionDef) s)
                    && definedLater(body, i, ((Node.FunctionDef) s).name)) {
                body.remove(i);
            }
        }
    }

    private static boolean isOverload(Node.FunctionDef f) {
        for (Node.Expr d : f.decorators) {
            if (d instanceof Node.Name && "overload".equals(((Node.Name) d).id)
                    || d instanceof Node.Attribute && "overload".equals(((Node.Attribute) d).attr)) {
                return true;
            }
        }
        return false;
    }

    private static boolean definedLater(List<Node.Stmt> body, int i, String name) {
        for (int j = i + 1; j < body.size(); j++) {
            Node.Stmt s = body.get(j);
            if (s instanceof Node.FunctionDef && name.equals(((Node.FunctionDef) s).name)
                    && !isOverload((Node.FunctionDef) s)) {
                return true;
            }
        }
        return false;
    }

    private static boolean isMainTest(Node.Expr t) {
        if (!(t instanceof Node.Compare) || ((Node.Compare) t).ops.size() != 1
                || !"==".equals(((Node.Compare) t).ops.get(0))) {
            return false;
        }
        Node.Expr l = ((Node.Compare) t).left;
        Node.Expr r = ((Node.Compare) t).comparators.get(0);
        return isName(l) && isMain(r) || isName(r) && isMain(l);
    }

    private static boolean isName(Node.Expr e) {
        return e instanceof Node.Name && "__name__".equals(((Node.Name) e).id);
    }

    private static boolean isMain(Node.Expr e) {
        return e instanceof Node.Constant && ((Node.Constant) e).kind == Node.Constant.Kind.STR
                && "__main__".equals(((Node.Constant) e).text);
    }

    public static String className(String module) {
        StringBuilder sb = new StringBuilder("py_");
        for (int i = 0; i < module.length(); i++) {
            char c = module.charAt(i);
            if (c < 128 && (Character.isLetterOrDigit(c) || c == '_')) {
                sb.append(c);
            } else {
                sb.append('$').append(Integer.toHexString(c));
            }
        }
        return sb.toString();
    }

    /// The driver behind `_cn1db`, over the backend's `Database`: what
    /// SQLAlchemy's PostgreSQL, MySQL and MariaDB dialects run on. `?`
    /// placeholders are bound by the backend for every engine. Row values are
    /// narrowed to what the runtime hands Python (long, double, string, bytes,
    /// boolean); anything else -- a timestamp, a decimal -- arrives as its text.
    private static String backendDb() {
        return "// Generated by the Codename One Python transpiler.\n"
                + "package " + PACKAGE + ";\n\n"
                + "import com.codename1.backend.Database;\n"
                + "import com.codename1.db.sql.QueryRows;\n"
                + "import com.codename1.python.runtime.PyDb;\n"
                + "import com.codename1.python.runtime.PySql;\n"
                + "import java.io.IOException;\n"
                + "import java.util.Iterator;\n"
                + "import java.util.List;\n"
                + "import java.util.Map;\n\n"
                + "final class BackendDb extends PyDb {\n"
                + "    static void install() {\n"
                // Python names its database at run time (create_engine), so the
                // build cannot tell which engine it will be: carry all four.
                + "        Database.useEngine(com.codename1.db.sql.Postgres.CONNECTOR);\n"
                + "        Database.useEngine(com.codename1.db.sql.MySql.CONNECTOR);\n"
                + "        Database.useEngine(com.codename1.db.sql.SqlServer.CONNECTOR);\n"
                + "        Database.useEngine(com.codename1.db.sql.Oracle.CONNECTOR);\n"
                + "        PyDb.install(new BackendDb());\n"
                + "    }\n\n"
                // sqlite3 in a backend build: the same connections, opened by
                // file name, in place of the application's Database.
                + "    static void installSql() {\n"
                + "        if (!PySql.installed()) {\n"
                + "            PySql.install(new PySql() {\n"
                + "                @Override\n"
                + "                public PySql.Connection open(String name) throws IOException {\n"
                // sqlite3.connect names a file, never a server: Database.open
                // would take a postgres:// or mysql:// name as one.
                + "                    if (name.indexOf(\"://\") >= 0) {\n"
                + "                        throw new IOException(\"unable to open database file\");\n"
                + "                    }\n"
                // io.py's rooted /C:/x is C:/x on Windows, as BackendFileSystem maps it.
                + "                    if (name.length() >= 3 && name.charAt(0) == '/' && name.charAt(2) == ':') {\n"
                + "                        name = name.substring(1);\n"
                + "                    }\n"
                + "                    return new Conn(Database.open(name.length() == 0 ? \":memory:\" : name), true);\n"
                + "                }\n"
                + "            });\n"
                + "        }\n"
                + "    }\n\n"
                + "    @Override\n"
                + "    public PyDb.Connection open(String url) throws IOException {\n"
                + "        return new Conn(Database.open(url), false);\n"
                + "    }\n\n"
                + "    static Object value(Object v) {\n"
                + "        if (v == null || v instanceof Long || v instanceof Double || v instanceof String\n"
                + "                || v instanceof byte[] || v instanceof Boolean) {\n"
                + "            return v;\n"
                + "        }\n"
                + "        if (v instanceof Integer || v instanceof Short || v instanceof Byte) {\n"
                + "            return Long.valueOf(((Number) v).longValue());\n"
                + "        }\n"
                + "        if (v instanceof Float) {\n"
                + "            return Double.valueOf(((Float) v).doubleValue());\n"
                + "        }\n"
                + "        return String.valueOf(v);\n"
                + "    }\n\n"
                + "    static final class Conn extends PyDb.Connection {\n"
                + "        private final Database db;\n"
                + "        private final PySql.Result shared = new PySql.Result();\n"
                + "        private int depth;\n"
                + "        private final long[] lastId = new long[1];\n"
                // A sqlite3 connection, which is always SQLite, and whose
                // transaction may be one a SAVEPOINT opened: SQLite's own, which
                // the Database never began, refuses to end and does not report.
                + "        private final boolean sqlite;\n\n"
                + "        Conn(Database db, boolean sqlite) {\n"
                + "            this.db = db;\n"
                + "            this.sqlite = sqlite;\n"
                + "        }\n\n"
                + "        @Override\n"
                + "        public String dialect() {\n"
                + "            return db.dialect().getName();\n"
                + "        }\n\n"
                + "        @Override\n"
                + "        public PySql.Result run(String sql, Object[] params, boolean query) throws IOException {\n"
                + "            // One result per connection, read by the caller before its next\n"
                + "            // statement, as the client arm's are. Emptied only once the engine\n"
                + "            // has answered: a SQL function that runs a statement of its own\n"
                + "            // mid-step fills and is done with it before this one is filled.\n"
                + "            // A statement run from inside another one's step (a SQL function's\n"
                + "            // body) gets a result of its own: the outer one is being filled.\n"
                + "            PySql.Result r = depth == 0 ? shared : new PySql.Result();\n"
                + "            depth++;\n"
                + "            try {\n"
                + "                return fill(r, sql, params, query);\n"
                + "            } finally {\n"
                + "                depth--;\n"
                + "            }\n"
                + "        }\n\n"
                + "        private PySql.Result fill(PySql.Result r, String sql, Object[] params, boolean query)\n"
                + "                throws IOException {\n"
                + "            if (!query) {\n"
                + "                // One hold of the connection for the statement and its row id.\n"
                + "                int changes = db.execute(sql, params, lastId);\n"
                + "                r.clear();\n"
                + "                r.changes = changes;\n"
                + "                r.lastRowId = lastId[0];\n"
                + "                return r;\n"
                + "            }\n"
                + "            // By position: a DB-API row is a tuple, and building a map per\n"
                + "            // row only to read it back in column order was most of what\n"
                + "            // a query allocated.\n"
                + "            r.clear();\n"
                + "            String[] direct = db.queryPositionalInto(sql, params, r.rows);\n"
                + "            if (direct != null) {\n"
                + "                // SQLite: the rows are in r.rows already, values as the\n"
                + "                // engine answers them (Long, Double, String, byte[] or null).\n"
                + "                r.columns = direct;\n"
                + "                return r;\n"
                + "            }\n"
                + "            List rows = db.queryPositional(sql, params);\n"
                + "            // From the result, not its first row: a query that matched\n"
                + "            // nothing still has columns, and cursor.description must\n"
                + "            // name them.\n"
                + "            // Read, never changed: the names themselves rather than a copy.\n"
                + "            String[] names = rows instanceof QueryRows ? ((QueryRows) rows).sharedColumnNames()\n"
                + "                    : Database.columnNames(rows);\n"
                + "            r.columns = names != null ? names : new String[0];\n"
                + "            for (int i = 0; i < rows.size(); i++) {\n"
                + "                Object row = rows.get(i);\n"
                + "                if (row instanceof Object[]) {\n"
                + "                    Object[] values = (Object[]) row;\n"
                + "                    for (int c = 0; c < values.length; c++) {\n"
                + "                        values[c] = value(values[c]);\n"
                + "                    }\n"
                + "                    r.rows.add(values);\n"
                + "                }\n"
                + "            }\n"
                + "            // DECIMAL, DATE and the like arrive as text; their kinds let\n"
                + "            // _cn1dbapi hand back decimal.Decimal and datetime values.\n"
                + "            r.types = Database.columnTypes(rows);\n"
                + "            return r;\n"
                + "        }\n\n"
                + "        @Override\n"
                + "        public boolean createFunction(String name, int nargs,\n"
                + "                java.util.function.Function<Object[], Object> body) throws IOException {\n"
                + "            return db.createFunction(name, nargs, body);\n"
                + "        }\n\n"
                + "        @Override\n"
                + "        public void begin() throws IOException {\n"
                + "            db.beginTransaction();\n"
                + "        }\n\n"
                + "        @Override\n"
                + "        public void commit() throws IOException {\n"
                + "            if (sqlite && !db.isInTransaction()) {\n"
                + "                db.execute(\"COMMIT\", null);\n"
                + "                return;\n"
                + "            }\n"
                + "            db.commitTransaction();\n"
                + "        }\n\n"
                + "        @Override\n"
                + "        public void rollback() throws IOException {\n"
                + "            if (sqlite && !db.isInTransaction()) {\n"
                + "                db.execute(\"ROLLBACK\", null);\n"
                + "                return;\n"
                + "            }\n"
                + "            db.rollbackTransaction();\n"
                + "        }\n\n"
                // The server's Database keeps a transaction whose commit failed,
                // as SQLite does, and says so; SQLite keeps a SAVEPOINT's too, and
                // refuses a BEGIN while it is open. A deferred one takes no lock,
                // and no statement comes between it and its ROLLBACK: sqlite3 runs
                // every statement with the GIL held, as the caller holds it here.
                // Asked only after something failed, when SQLite may also have ended
                // the transaction by itself: the Database is then told, or its owner
                // would keep every other thread waiting.
                + "        @Override\n"
                + "        public boolean inTransaction() throws IOException {\n"
                + "            if (!sqlite) {\n"
                + "                return db.isInTransaction();\n"
                + "            }\n"
                + "            try {\n"
                + "                db.execute(\"BEGIN DEFERRED\", null);\n"
                + "            } catch (IOException open) {\n"
                + "                return true;\n"
                + "            }\n"
                + "            db.execute(\"ROLLBACK\", null);\n"
                + "            if (db.isInTransaction()) {\n"
                + "                try {\n"
                + "                    db.rollbackTransaction();\n"
                + "                } catch (IOException ended) {\n"
                + "                    return db.isInTransaction();\n"
                + "                }\n"
                + "            }\n"
                + "            return false;\n"
                + "        }\n\n"
                + "        @Override\n"
                + "        public void close() {\n"
                + "            db.close();\n"
                + "        }\n"
                + "    }\n"
                + "}\n";
    }

    /// The bridge from `_cn1server.serve` to the backend's `HttpServer`.
    /// Requests run on a pool of worker threads; each holds the GIL only
    /// while Python runs (`PyServer.call`, `nextChunk`, `runAfter`), so one
    /// slow streamed response -- sleeping between chunks, or draining to a
    /// slow client -- leaves the other workers free. Background tasks run
    /// once the response has been handed back or its last chunk written.
    /// PIL's server engine (`BackendImage` and its FreeType layout), kept as
    /// a resource: it names `com.codename1.backend.image`, so it is compiled
    /// only into a backend build and the runtime never depends on the backend.
    private static String backendImage() {
        return template("BackendImage.java.txt");
    }

    /// A generated class kept as a resource beside this one, in [#PACKAGE].
    private static String template(String name) {
        try (InputStream in = TranspilerResources.open("/com/codename1/python/transpiler/api/" + name)) {
            if (in == null) {
                throw new IllegalStateException(name + " is missing from the transpiler");
            }
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            byte[] buf = new byte[8192];
            for (int n = in.read(buf); n > 0; n = in.read(buf)) {
                out.write(buf, 0, n);
            }
            return new String(out.toByteArray(), StandardCharsets.UTF_8).replace("@PACKAGE@", PACKAGE);
        } catch (IOException e) {
            throw new IllegalStateException("cannot read " + name + ": " + e.getMessage(), e);
        }
    }

    private static String backendServer(int virtualThreadStack) {
        return "// Generated by the Codename One Python transpiler.\n"
                + "package " + PACKAGE + ";\n\n"
                + "import com.codename1.backend.HttpServer;\n"
                + "import com.codename1.backend.WebSocket;\n"
                + "import com.codename1.backend.WebSocketSession;\n"
                + "import com.codename1.python.runtime.PyServer;\n"
                + "import java.util.Iterator;\n"
                + "import java.util.LinkedHashMap;\n"
                + "import java.util.Map;\n\n"
                + "final class BackendServer extends PyServer {\n"
                + "    /**\n"
                + "     * Requests served at once. Python still runs one thread at a time\n"
                + "     * under the GIL; the others wait on sockets, sleeps and streams.\n"
                + "     */\n"
                + "    private static final int WORKERS = 16;\n\n"
                + "    static void install() {\n"
                // Handlers may run on virtual threads: the GIL must step them
                // aside rather than block their host thread (see Gil.Scheduler).
                + "        com.codename1.python.runtime.Gil.setScheduler(new com.codename1.python.runtime.Gil.Scheduler() {\n"
                + "            public long current() {\n"
                // The handle even while pinned in a monitor: the GIL's owner
                // key must not change between enter and exit.
                + "                return com.codename1.backend.VirtualThread.current();\n"
                + "            }\n\n"
                + "            public boolean pause() {\n"
                + "                if (!com.codename1.backend.VirtualThread.isVirtual()) {\n"
                + "                    return false;\n"
                + "                }\n"
                + "                com.codename1.backend.VirtualThread.yieldNow();\n"
                + "                return true;\n"
                + "            }\n"
                + "        });\n"
                // Transpiled Python frames are large and re recurses: the
                // backend's 64KB virtual-thread stack overflowed on a route
                // match. Mapped lazily, so this is address space, not memory.
                + "        HttpServer.requireVirtualThreadStack(" + virtualThreadStack + ");\n"
                + "        PyServer.install(new BackendServer());\n"
                + "    }\n\n"
                + "    @Override\n"
                + "    public void serve(final Object dispatch, String host, int port) {\n"
                + "        serve(dispatch, host, port, null);\n"
                + "    }\n\n"
                + "    static String[] headers(HttpServer.Request r) {\n"
                + "        Map in = r.getHeaders();\n"
                + "        String[] headers = new String[in.size() * 2];\n"
                + "        int at = 0;\n"
                + "        for (Iterator it = in.entrySet().iterator(); it.hasNext();) {\n"
                + "            Map.Entry e = (Map.Entry) it.next();\n"
                + "            headers[at++] = String.valueOf(e.getKey());\n"
                + "            headers[at++] = String.valueOf(e.getValue());\n"
                + "        }\n"
                + "        return headers;\n"
                + "    }\n\n"
                + webSocketSocketSource()
                + "\n"
                + "    /**\n"
                + "     * A streamed body: each chunk the application yields is written and\n"
                + "     * flushed as it is produced (chunked on HTTP/1.1). A client that goes\n"
                + "     * away, or a response the server never writes (HEAD), closes the\n"
                + "     * generator so its finally blocks run. Background tasks run once the\n"
                + "     * last chunk is out, and not at all for a client that went away.\n"
                + "     */\n"
                + "    static final class Chunks implements HttpServer.BodyWriter, java.io.Closeable {\n"
                + "        private final PyServer.Response res;\n"
                + "\n"
                + "        Chunks(PyServer.Response res) {\n"
                + "            this.res = res;\n"
                + "        }\n"
                + "\n"
                + "        public void writeTo(java.io.OutputStream out) throws java.io.IOException {\n"
                + "            boolean done = false;\n"
                + "            try {\n"
                + "                byte[] chunk;\n"
                + "                while ((chunk = PyServer.nextChunk(res)).length > 0) {\n"
                + "                    out.write(chunk);\n"
                + "                    out.flush();\n"
                + "                }\n"
                + "                done = true;\n"
                + "            } finally {\n"
                + "                if (done) {\n"
                + "                    PyServer.runAfterLater(res);\n"
                + "                } else {\n"
                + "                    PyServer.cancelAfter(res);\n"
                + "                    PyServer.closeStream(res);\n"
                + "                }\n"
                + "            }\n"
                + "        }\n"
                + "\n"
                + "        public void close() {\n"
                + "            PyServer.closeStream(res);\n"
                + "            PyServer.runAfterLater(res);\n"
                + "        }\n"
                + "    }\n"
                + "\n"
                + "    @Override\n"
                + "    public void serve(final Object dispatch, String host, int port, final Object webSockets) {\n"
                + "        HttpServer.WebSocketRoutes routes = webSockets == null ? null : new HttpServer.WebSocketRoutes() {\n"
                + "            public void register(HttpServer.WebSocketRegistry registry) {\n"
                + "                registry.fallback(new HttpServer.WebSocketHandler() {\n"
                + "                    public WebSocket open(HttpServer.Request r) {\n"
                + "                        Socket socket = new Socket(webSockets, r.getTarget(), headers(r));\n"
                + "                        return socket.handshake();\n"
                + "                    }\n"
                + "                });\n"
                + "            }\n"
                + "        };\n"
                + "        HttpServer server;\n"
                + "        try {\n"
                + "            server = HttpServer.start(host, port, 512, WORKERS, new HttpServer.Handler() {\n"
                + "                public HttpServer.Response handle(HttpServer.Request r) {\n"
                + "                    PyServer.Response res = PyServer.call(dispatch,\n"
                + "                            PyServer.request(r.getMethod(), r.getTarget(), headers(r), r.getBodyBytes()));\n"
                + "                    Map extra = new LinkedHashMap();\n"
                + "                    String type = null;\n"
                + "                    for (int i = 0; i + 1 < res.headers.length; i += 2) {\n"
                + "                        if (\"content-type\".equalsIgnoreCase(res.headers[i])) {\n"
                + "                            type = res.headers[i + 1];\n"
                + "                        } else if (!\"content-length\".equalsIgnoreCase(res.headers[i])) {\n"
                + "                            extra.put(res.headers[i], res.headers[i + 1]);\n"
                + "                        }\n"
                + "                    }\n"
                + "                    if (res.isStreamed()) {\n"
                + "                        HttpServer.Response streamed = HttpServer.Response.stream(res.status, type, new Chunks(res));\n"
                + "                        for (Iterator it = extra.entrySet().iterator(); it.hasNext();) {\n"
                + "                            Map.Entry e = (Map.Entry) it.next();\n"
                + "                            streamed.header((String) e.getKey(), (String) e.getValue());\n"
                + "                        }\n"
                + "                        return streamed;\n"
                + "                    }\n"
                + "                    PyServer.runAfterLater(res);\n"
                + "                    return new HttpServer.Response(res.status, type, res.body, extra);\n"
                + "                }\n"
                + "            }, (com.codename1.backend.Tls) null, routes);\n"
                + "        } catch (Exception e) {\n"
                + "            throw new RuntimeException(\"cannot serve on port \" + port + \": \" + e.getMessage());\n"
                + "        }\n"
                + "        System.out.println(\"serving on port \" + server.getPort());\n"
                + "        server.awaitTermination();\n"
                + "    }\n"
                + "}\n";
    }

    /// The name of the constant that carries a module's line table: the
    /// Python file, a newline, then `javaLine:pythonLine` pairs at every
    /// line where the Python line changes. The build's class post-processing
    /// (`PythonLineMapper` in build-engine) rewrites the class's line
    /// numbers and source file from it and removes the constant.
    public static final String LINE_MAP_FIELD = "$cn1PyLines";

    /// Adds the line table, computed from the line comments the emitter
    /// wrote before each statement, to the class declaration's own line so
    /// that no line moves.
    static String withLineMap(String java, String pyFile) {
        StringBuilder pairs = new StringBuilder();
        int line = 0;
        int py = 0;
        int last = -1;
        int start = 0;
        while (start < java.length()) {
            int end = java.indexOf('\n', start);
            if (end < 0) {
                end = java.length();
            }
            line++;
            int i = start;
            while (i < end && java.charAt(i) == ' ') {
                i++;
            }
            if (java.startsWith(Emitter.LINE_MARK, i)) {
                int stop = java.indexOf(' ', i + Emitter.LINE_MARK.length());
                py = Integer.parseInt(java.substring(i + Emitter.LINE_MARK.length(), stop));
            } else if (py > 0 && py != last && i < end) {
                pairs.append(pairs.length() == 0 ? "" : ",").append(line).append(':').append(py);
                last = py;
            }
            start = end + 1;
        }
        String decl = "public final class ";
        int at = java.indexOf(decl);
        int brace = at < 0 ? -1 : java.indexOf("{\n", at);
        if (brace < 0 || pairs.length() == 0) {
            return java;
        }
        String value = pyFile + "\n" + pairs;
        // A class file holds a constant string of at most 65535 bytes of
        // modified UTF-8, and a concatenation of literals folds into one
        // constant. A long table is therefore split over several constants,
        // `$cn1PyLines`, `$cn1PyLines$1`, ..., which `PythonLineMapper`
        // joins in that order; each stays a compile-time constant, so the
        // mapper reads them from the class file and the table is kept.
        StringBuilder fields = new StringBuilder();
        StringBuilder lit = new StringBuilder();
        int bytes = 0;
        int part = 0;
        for (int k = 0; k < value.length(); k++) {
            char c = value.charAt(k);
            int size = c >= 1 && c < 0x80 ? 1 : c < 0x800 ? 2 : 3;
            if (bytes + size > LINE_MAP_PART_BYTES) {
                lineMapField(fields, part++, lit);
                lit.setLength(0);
                bytes = 0;
            }
            bytes += size;
            if (c == '\n') {
                lit.append("\\n");
            } else if (c == '"' || c == '\\') {
                lit.append('\\').append(c);
            } else if (c < 0x20 || c > 0x7e) {
                lit.append(String.format("\\u%04x", (int) c));
            } else {
                lit.append(c);
            }
        }
        lineMapField(fields, part, lit);
        return java.substring(0, brace + 1) + fields + java.substring(brace + 1);
    }

    /// The most modified UTF-8 bytes one line-table constant holds, under
    /// the class file's limit of 65535.
    static final int LINE_MAP_PART_BYTES = 60000;

    private static void lineMapField(StringBuilder fields, int part, CharSequence lit) {
        fields.append(" private static final String ").append(LINE_MAP_FIELD);
        if (part > 0) {
            fields.append('$').append(part);
        }
        fields.append(" = \"").append(lit).append("\";");
    }

    /// Modules to a registry method.
    private static final int REGISTRY_GROUP = 400;

    private static String registry(Map<String, String> classes, String mainModule, boolean interop, boolean server, boolean db,
            boolean image, boolean serverImage, boolean backend, boolean term, Map<String, String> nativeModules) {
        StringBuilder sb = new StringBuilder();
        sb.append("// Generated by the Codename One Python transpiler.\n");
        sb.append("package ").append(PACKAGE).append(";\n\n");
        sb.append("/// Every transpiled Python module of this build.\n");
        sb.append("public final class PythonModules {\n");
        sb.append("    private static boolean registered;\n\n");
        sb.append("    private PythonModules() {\n    }\n\n");
        sb.append("    /// Makes every module importable; idempotent.\n");
        sb.append("    public static void registerAll() {\n");
        sb.append("        if (registered) {\n            return;\n        }\n");
        sb.append("        registered = true;\n");
        if (interop) {
            sb.append("        JavaInterop.register();\n");
        }
        if (server) {
            sb.append("        BackendServer.install();\n");
        }
        if (db) {
            sb.append("        BackendDb.install();\n");
        }
        if (image) {
            sb.append("        com.codename1.python.runtime.PyImageNative.install();\n");
        }
        if (serverImage) {
            sb.append("        BackendImage.install();\n");
        }
        if (backend) {
            sb.append("        BackendFileSystem.install();\n");
        } else {
            sb.append("        com.codename1.python.runtime.Cn1FileSystem.installDefault();\n");
            // The port's resource lookup and AES; a backend has neither.
            sb.append("        com.codename1.python.runtime.Cn1Platform.install();\n");
        }
        // The network manager and Database are a client application's; a
        // backend's class library has neither, so it gets its own bridges.
        if (classes.containsKey("_cn1_http")) {
            sb.append(backend ? "        BackendHttp.install();\n"
                    : "        com.codename1.python.runtime.Cn1Http.installDefault();\n");
        }
        if (term) {
            sb.append("        BackendTerminal.install();\n");
        }
        if (classes.containsKey("sqlite3")) {
            sb.append(backend ? "        BackendDb.installSql();\n"
                    : "        com.codename1.python.runtime.Cn1Sql.installDefault();\n");
        }
        for (String cls : new java.util.TreeSet<String>(nativeModules.values())) {
            sb.append("        ").append(cls).append(".install();\n");
        }
        // By name and number, never by a call into the module's class: that
        // call would initialise the class, and a program imports a fraction
        // of the modules it is built with. In groups, because a method and a
        // string constant each have a size limit.
        List<String> names = new ArrayList<String>(classes.keySet());
        int groups = (names.size() + REGISTRY_GROUP - 1) / REGISTRY_GROUP;
        for (int g = 0; g < groups; g++) {
            StringBuilder joined = new StringBuilder();
            int end = Math.min(names.size(), (g + 1) * REGISTRY_GROUP);
            for (int i = g * REGISTRY_GROUP; i < end; i++) {
                if (joined.length() > 0) {
                    joined.append("\\n");
                }
                joined.append(names.get(i).replace("\\", "\\\\").replace("\"", "\\\""));
            }
            sb.append("        com.codename1.python.runtime.PyModule.register(\"").append(joined)
                    .append("\", PythonModules::load").append(g).append(");\n");
        }
        sb.append("    }\n\n");
        for (int g = 0; g < groups; g++) {
            sb.append("    private static void load").append(g).append("(int index) {\n");
            sb.append("        switch (index) {\n");
            int end = Math.min(names.size(), (g + 1) * REGISTRY_GROUP);
            for (int i = g * REGISTRY_GROUP; i < end; i++) {
                String name = names.get(i);
                sb.append("            case ").append(i - g * REGISTRY_GROUP).append(":\n                ")
                        .append(classes.get(name)).append(".exec(\"")
                        .append(name.replace("\\", "\\\\").replace("\"", "\\\"")).append("\");\n                return;\n");
            }
            sb.append("            default:\n                return;\n        }\n    }\n\n");
        }
        sb.append("    /// Runs the entry module as `__main__` and returns the status the\n");
        sb.append("    /// interpreter would exit with. An exception the program does not\n");
        sb.append("    /// catch is reported on stderr, never thrown: on a device the\n");
        sb.append("    /// application goes on, and only a command line exits with it.\n");
        sb.append("    public static int runMain() {\n");
        sb.append("        registerAll();\n");
        if (mainModule != null) {
            sb.append("        com.codename1.python.runtime.Gil.enter();\n");
            sb.append("        try {\n");
            sb.append("            ").append(classes.get(mainModule)).append(".exec(\"__main__\");\n");
            sb.append("            return 0;\n");
            sb.append("        } catch (com.codename1.python.runtime.PyException e) {\n");
            sb.append("            return com.codename1.python.runtime.StdModules.exitStatus(e);\n");
            sb.append("        } finally {\n");
            sb.append("            com.codename1.python.runtime.StdModules.runExitHandlers();\n");
            sb.append("            com.codename1.python.runtime.Gil.exit();\n");
            sb.append("        }\n");
        } else {
            sb.append("        return 0;\n");
        }
        sb.append("    }\n\n");
        sb.append("    /// Calls the function `name` of the main module with no arguments,\n");
        sb.append("    /// when the module ran and defines one: how an application's\n");
        sb.append("    /// lifecycle (`start`, `stop`, `destroy`) reaches its Python code.\n");
        sb.append("    /// An exception is reported on stderr, never thrown, as `runMain`\n");
        sb.append("    /// reports one. Answers whether the function was there.\n");
        sb.append("    public static boolean callMain(String name) {\n");
        sb.append("        if (!com.codename1.python.runtime.PyModule.available(\"__main__\")) {\n");
        sb.append("            return false;\n");
        sb.append("        }\n");
        sb.append("        com.codename1.python.runtime.Gil.enter();\n");
        sb.append("        try {\n");
        sb.append("            Object f = com.codename1.python.runtime.PyModule.load(\"__main__\").getGlobal(name);\n");
        sb.append("            if (f == null) {\n");
        sb.append("                return false;\n");
        sb.append("            }\n");
        sb.append("            com.codename1.python.runtime.Py.call(f);\n");
        sb.append("            return true;\n");
        sb.append("        } catch (com.codename1.python.runtime.PyException e) {\n");
        sb.append("            com.codename1.python.runtime.StdModules.exitStatus(e);\n");
        sb.append("            return true;\n");
        sb.append("        } finally {\n");
        sb.append("            com.codename1.python.runtime.Gil.exit();\n");
        sb.append("        }\n");
        sb.append("    }\n");
        sb.append("}\n");
        return sb.toString();
    }
}
