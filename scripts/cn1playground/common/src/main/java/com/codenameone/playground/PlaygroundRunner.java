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
package com.codenameone.playground;

import com.codename1.system.NativeLookup;
import com.codename1.tools.javac.ClassLibrary;
import com.codename1.tools.javac.Diagnostic;
import com.codename1.tools.javac.JavaCompiler;
import com.codename1.tools.javac.ScriptSpec;
import com.codename1.tools.javac.StubLibrary;
import com.codename1.tools.translator.JavascriptIncremental;
import com.codename1.ui.Component;
import com.codename1.ui.Display;
import com.codename1.ui.Form;

import java.io.IOException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Runs Playground code: real Java, compiled in-process by the Codename One Java
 * compiler against the API the running VM contains ({@link PlaygroundApi}).
 *
 * <p>A script may mix type declarations, methods and statements at the top level
 * (the compiler's script mode wraps the methods and statements into
 * {@value #SCRIPT_CLASS}); it may also be a complete class with lifecycle methods
 * ({@code init}/{@code start}) or a {@code build(PlaygroundContext)} method, for
 * which a small launcher class is compiled in a second step. The compiled classes
 * are loaded into the running application -- translated to JavaScript and
 * evaluated in the VM worker on the web, defined by a class loader on the JavaSE
 * simulator -- and run on the EDT.
 *
 * <p>The component to preview is, in order: what a lifecycle {@code start()} or a
 * {@code build} returned, the script's trailing expression, a form the code
 * showed ({@code form.show()} is compiled to {@link PlaygroundContext#showForm}),
 * and finally the first form, then the first component, among the script's
 * top-level variables.
 */
final class PlaygroundRunner {
    static final String SCRIPT_CLASS = "PlaygroundScript";
    static final String LAUNCHER_CLASS = "PlaygroundLauncher";
    private static final String CONTEXT = "com.codenameone.playground.PlaygroundContext";
    private static final String CONTEXT_DESC = "Lcom/codenameone/playground/PlaygroundContext;";

    /** What every script sees without importing it (the user's own imports take precedence). */
    static final String[] DEFAULT_IMPORTS = {
        "java.util.*", "java.io.*",
        "com.codename1.ui.*", "com.codename1.ui.layouts.*", "com.codename1.components.*",
        "com.codename1.ui.geom.*", "com.codename1.ui.events.*",
        "com.codename1.ui.plaf.Style", "com.codename1.ui.plaf.UIManager", "com.codename1.ui.util.Resources",
        CONTEXT, "com.codenameone.playground.GameScripting", "com.codenameone.playground.GpuScripting",
        "static com.codenameone.playground.PlaygroundGlobals.*"
    };

    static final class Diagnostic {
        final int line;
        final int column;
        final int endLine;
        final int endColumn;
        final String message;
        final String severity;

        Diagnostic(int line, int column, int endLine, int endColumn, String message, String severity) {
            this.line = line;
            this.column = column;
            this.endLine = endLine;
            this.endColumn = endColumn;
            this.message = message;
            this.severity = severity;
        }
    }

    static final class InlineMessage {
        final int line;
        final String text;
        final String kind;

        InlineMessage(int line, String text, String kind) {
            this.line = line;
            this.text = text;
            this.kind = kind;
        }
    }

    static final class RunResult {
        private final Component component;
        private final List<Diagnostic> diagnostics;
        private final List<InlineMessage> messages;

        RunResult(Component component, List<Diagnostic> diagnostics, List<InlineMessage> messages) {
            this.component = component;
            this.diagnostics = diagnostics;
            this.messages = messages;
        }

        Component getComponent() {
            return component;
        }

        List<Diagnostic> getDiagnostics() {
            return diagnostics;
        }

        List<InlineMessage> getMessages() {
            return messages;
        }
    }

    /** Compiled classes ready to run: the class files and the entry class (dotted name). */
    static final class Compiled {
        final Map<String, byte[]> classes;
        final String mainClass;
        /** Generated classes, or class#method, that hardly run: translated without optimizing them. */
        final Set<String> cold;
        /** Classes the running VM still has from an earlier run, unchanged. */
        final Set<String> loaded;

        Compiled(Map<String, byte[]> classes, String mainClass) {
            this(classes, mainClass, Collections.<String>emptySet(), Collections.<String>emptySet());
        }

        Compiled(Map<String, byte[]> classes, String mainClass, Set<String> cold, Set<String> loaded) {
            this.classes = classes;
            this.mainClass = mainClass;
            this.cold = cold;
            this.loaded = loaded;
        }
    }

    /** Compile errors, as diagnostics. */
    static final class CompileFailure extends Exception {
        final List<Diagnostic> diagnostics;
        /** The source parsed; the errors are semantic. */
        final boolean wellFormed;

        CompileFailure(List<Diagnostic> diagnostics, boolean wellFormed) {
            super(diagnostics.isEmpty() ? "compile error" : diagnostics.get(0).message);
            this.diagnostics = diagnostics;
            this.wellFormed = wellFormed;
        }
    }

    private static boolean definerLookedUp;

    RunResult run(String script, PlaygroundContext context) {
        return run(script, PlaygroundLanguage.JAVA, context);
    }

    /** Python needs {@link PlaygroundPython#load} to have finished. */
    RunResult run(String script, PlaygroundLanguage language, PlaygroundContext context) {
        RunResult r = runImpl(script, language, context);
        // One console line per run (the browser console on the web): what happened and where the time went.
        StringBuilder line = new StringBuilder("[playground] ");
        if (r.getComponent() != null) {
            line.append("preview updated");
        } else {
            Diagnostic d = r.getDiagnostics().isEmpty() ? null : r.getDiagnostics().get(0);
            line.append("failed: ").append(d == null ? "?" : d.line + ":" + d.column + " " + d.message);
        }
        line.append(" (").append(language.id).append(", compile ").append(lastCompileMillis).append("ms, load ").append(lastLoadMillis)
                .append("ms, run ").append(lastRunMillis).append("ms)");
        System.out.println(line.toString());
        return r;
    }

    private long lastCompileMillis;
    private long lastLoadMillis;
    private long lastRunMillis;

    private RunResult runImpl(String script, PlaygroundLanguage language, PlaygroundContext context) {
        List<InlineMessage> messages = new ArrayList<InlineMessage>();
        lastCompileMillis = 0;
        lastLoadMillis = 0;
        lastRunMillis = 0;
        Compiled compiled;
        long t0 = System.currentTimeMillis();
        try {
            compiled = language == PlaygroundLanguage.PYTHON ? PlaygroundPython.compile(script) : compile(script);
        } catch (CompileFailure f) {
            lastCompileMillis = System.currentTimeMillis() - t0;
            for (Diagnostic d : f.diagnostics) {
                messages.add(new InlineMessage(d.line, d.message, "error"));
            }
            return new RunResult(null, f.diagnostics, messages);
        } catch (Throwable t) {
            return failure("Compiler error: " + describe(t), messages);
        }
        lastCompileMillis = System.currentTimeMillis() - t0;
        context.clearCreatedComponents();
        context.clearShownForm();
        PlaygroundContext.removeNetworkErrorListeners();
        PlaygroundContext.activate(context);
        PlaygroundGlobals.ctx = context;
        Object value;
        long t1 = System.currentTimeMillis();
        try {
            if (language == PlaygroundLanguage.PYTHON) {
                PlaygroundPython.beginRun(context);
            }
            PlaygroundEntry entry = (PlaygroundEntry) instantiate(compiled);
            lastLoadMillis = System.currentTimeMillis() - t1;
            long t2 = System.currentTimeMillis();
            try {
                if (language == PlaygroundLanguage.PYTHON) {
                    PlaygroundPython.started(compiled);
                }
                value = entry.run(context);
            } finally {
                lastRunMillis = System.currentTimeMillis() - t2;
                if (language == PlaygroundLanguage.PYTHON) {
                    PlaygroundPython.endRun();
                }
            }
        } catch (Throwable t) {
            context.markRunFinished();
            return failure(PlaygroundPythonLine.of(t), "Runtime error: " + describe(t), messages);
        }
        context.markRunFinished();
        Object result = value;
        List<Object> locals = new ArrayList<Object>();
        if (value instanceof Object[]) {
            Object[] arr = (Object[]) value;
            if (arr.length >= 2 && PlaygroundEntry.SCRIPT_VALUES.equals(arr[0])) {
                result = arr[1];
                for (int i = 2; i < arr.length; i++) {
                    locals.add(arr[i]);
                }
            }
        }
        Component component = resolveComponent(result, locals, context);
        if (component == null) {
            if (result != null && !(result instanceof Component)) {
                return failure("Script produced " + result.getClass().getName()
                        + " instead of a previewable Component.", messages);
            }
            if (language == PlaygroundLanguage.PYTHON) {
                return failure("Nothing to preview: show a Form, assign a component to a variable, or define start().",
                        messages);
            }
            return failure("Script must return a com.codename1.ui.Component, define build(ctx), or define lifecycle "
                    + "methods such as init(Object) and start().", messages);
        }
        messages.add(new InlineMessage(0, "Preview updated.", "success"));
        return new RunResult(component, new ArrayList<Diagnostic>(), messages);
    }

    private static Component resolveComponent(Object result, List<Object> locals, PlaygroundContext context) {
        // The script's top-level components, in declaration order, are its "created" ones.
        for (Object o : locals) {
            if (o instanceof Component) {
                context.recordCreatedComponent((Component) o);
            }
        }
        if (result instanceof Component) {
            return (Component) result;
        }
        if (context.getShownForm() != null) {
            return context.getShownForm();
        }
        if (context.getFirstCreatedForm() != null) {
            return context.getFirstCreatedForm();
        }
        return context.getFirstCreatedComponent();
    }

    private static RunResult failure(String message, List<InlineMessage> messages) {
        return failure(0, message, messages);
    }

    /** {@code line} is 0 when it is not known. */
    private static RunResult failure(int line, String message, List<InlineMessage> messages) {
        List<Diagnostic> diagnostics = new ArrayList<Diagnostic>();
        int at = Math.max(1, line);
        diagnostics.add(new Diagnostic(at, 1, at, 2, message, "error"));
        messages.add(new InlineMessage(line, message, "error"));
        return new RunResult(null, diagnostics, messages);
    }

    static String describe(Throwable t) {
        String python = PlaygroundPython.describe(t);
        if (python != null) {
            return python;
        }
        String m = t.getMessage();
        String name = t.getClass().getName();
        return m == null || m.length() == 0 ? name : name + ": " + m;
    }

    // ------------------------------------------------------------------ compiling

    /** Compiles a script (and, for a class-shaped entry, its launcher). */
    /// How many times a script is recompiled with imports added for the classes it
    /// names but does not import. Each round can only surface the names javac
    /// reached, so a snippet needing classes from several packages takes more than one.
    private static final int AUTO_IMPORT_ROUNDS = 4;

    static Compiled compile(String script) throws Exception {
        final StubLibrary api = PlaygroundApi.library();
        // Code copied from the documentation leaves its imports out: the guide and
        // the API reference show the lines that matter, and a reader who clicks
        // "Try it" should not have to look up where ConnectionRequest lives. A
        // name the script uses but cannot resolve is imported when exactly ONE
        // public class in the API has that simple name; an ambiguous one (List
        // in java.util and com.codename1.ui) is left to the user, so the error
        // they see is still javac's.
        JavaCompiler.Result r = compileWithImports(api, script);
        if (!r.isSuccess()) {
            throw new CompileFailure(toDiagnostics(r.getDiagnostics()), r.isWellFormed());
        }
        final Map<String, byte[]> classes = new LinkedHashMap<String, byte[]>(r.getClasses());
        // A script may declare a package (a whole source file pasted in): its classes,
        // and the launcher that must reach their package-private members, live there.
        String pkg = scriptPackage(r.getClassInfos());
        String prefix = pkg.length() == 0 ? "" : pkg.replace('/', '.') + ".";
        String launcher = launcherSource(r.getClassInfos());
        if (launcher == null) {
            return new Compiled(classes, prefix + SCRIPT_CLASS);
        }
        JavaCompiler lc = configure(new JavaCompiler(new ClassLibrary() {
            @Override
            public byte[] classBytes(String internalName) {
                byte[] b = classes.get(internalName);
                return b != null ? b : api.classBytes(internalName);
            }
        }));
        lc.addSource("PlaygroundLauncher.java", launcher);
        JavaCompiler.Result lr = lc.compile();
        if (!lr.isSuccess()) {
            throw new CompileFailure(toDiagnostics(lr.getDiagnostics()), lr.isWellFormed());
        }
        classes.putAll(lr.getClasses());
        return new Compiled(classes, prefix + LAUNCHER_CLASS);
    }

    private static JavaCompiler.Result compileWithImports(StubLibrary api, String script) {
        List<String> autoImports = new ArrayList<String>();
        JavaCompiler.Result r = null;
        for (int round = 0; round <= AUTO_IMPORT_ROUNDS; round++) {
            r = compileScript(api, script, autoImports);
            if (r.isSuccess() || !r.isWellFormed() || !addAutoImports(r.getDiagnostics(), autoImports)) {
                break;
            }
        }
        return r;
    }

    private static JavaCompiler.Result compileScript(StubLibrary api, String script, List<String> autoImports) {
        JavaCompiler jc = configure(new JavaCompiler(api));
        for (int i = 0; i < autoImports.size(); i++) {
            jc.addDefaultImport(autoImports.get(i));
        }
        ScriptSpec spec = new ScriptSpec();
        spec.className = SCRIPT_CLASS;
        spec.interfaceName = "com.codenameone.playground.PlaygroundEntry";
        spec.methodName = "run";
        spec.paramType = CONTEXT;
        spec.paramName = "ctx";
        spec.valuesMarker = PlaygroundEntry.SCRIPT_VALUES;
        jc.addScript("Playground.java", script, spec);
        return jc.compile();
    }

    /// Adds an import for every unresolved capitalised name that one API class
    /// answers to. False when there was nothing new to add, so the caller stops.
    private static boolean addAutoImports(List<com.codename1.tools.javac.Diagnostic> diagnostics, List<String> autoImports) {
        boolean added = false;
        for (int i = 0; i < diagnostics.size(); i++) {
            String name = missingSymbol(diagnostics.get(i).message);
            if (name == null) {
                continue;
            }
            String cls = PlaygroundApi.uniqueClassForSimpleName(name);
            if (cls != null && !autoImports.contains(cls)) {
                autoImports.add(cls);
                added = true;
            }
        }
        return added;
    }

    /// A project has none of the imports a script gets by itself, so the ones the
    /// source of {@code className} needs are written into it, after its package line.
    static String addMissingImports(String className, String source) throws IOException {
        StubLibrary api = PlaygroundApi.library();
        List<String> added = new ArrayList<String>();
        String out = source;
        for (int round = 0; round <= AUTO_IMPORT_ROUNDS; round++) {
            JavaCompiler jc = new JavaCompiler(api);
            jc.addSource(className + ".java", out);
            JavaCompiler.Result r = jc.compile();
            StringBuilder imports = new StringBuilder();
            for (com.codename1.tools.javac.Diagnostic d : r.getDiagnostics()) {
                String name = d.error ? missingSymbol(d.message) : null;
                String cls = name == null ? null : defaultImport(api, name);
                if (name != null && cls == null) {
                    cls = PlaygroundApi.uniqueClassForSimpleName(name);
                }
                if (cls != null && !added.contains(cls)) {
                    added.add(cls);
                    imports.append("import ").append(cls).append(";\n");
                }
            }
            if (imports.length() == 0) {
                break;
            }
            int at = out.indexOf('\n', out.indexOf("package ")) + 1;
            int first = out.indexOf("\nimport ");
            out = first >= at - 1 ? out.substring(0, first + 1) + imports + out.substring(first + 1)
                    : out.substring(0, at) + "\n" + imports + out.substring(at);
        }
        return out;
    }

    static boolean compiles(String className, String source) throws IOException {
        return new JavaCompiler(PlaygroundApi.library()).addSource(className + ".java", source)
                .addSource("PlaygroundContext.java", PlaygroundJavaProgram.CONTEXT_SOURCE).compile().isSuccess();
    }

    /// The class {@link #DEFAULT_IMPORTS} give a simple name, or null.
    private static String defaultImport(StubLibrary api, String name) {
        for (String d : DEFAULT_IMPORTS) {
            if (d.startsWith("static ")) {
                continue;
            }
            String cls = d.endsWith(".*") ? d.substring(0, d.length() - 1) + name : d;
            if (cls.endsWith("." + name) && !CONTEXT.equals(cls) && api.classBytes(cls.replace('.', '/')) != null) {
                return cls;
            }
        }
        return null;
    }

    /// The name in javac's "cannot find symbol ... symbol: class X" (or
    /// "variable X", for a static call on a class: ``Log.p(...)``), when it is
    /// capitalised like a class. Parsed by hand: this runs in the browser.
    static String missingSymbol(String message) {
        if (message == null) {
            return null;
        }
        int at = message.indexOf("symbol:");
        if (at < 0) {
            return missingOuterClass(message);
        }
        int p = skipSpaces(message, at + "symbol:".length());
        int kindEnd = p;
        while (kindEnd < message.length() && message.charAt(kindEnd) >= 'a' && message.charAt(kindEnd) <= 'z') {
            kindEnd++;
        }
        String kind = message.substring(p, kindEnd);
        if (!"class".equals(kind) && !"variable".equals(kind)) {
            return null;
        }
        p = skipSpaces(message, kindEnd);
        int end = p;
        while (end < message.length() && Character.isJavaIdentifierPart(message.charAt(end))) {
            end++;
        }
        if (end == p || !Character.isUpperCase(message.charAt(p))) {
            return null;
        }
        // ``Secp256k1.EcdsaSignature`` with Secp256k1 unimported reads to javac as a
        // package named Secp256k1: "symbol: class EcdsaSignature, location: package
        // Secp256k1". The class to import is the outer one, so answer that.
        // only this diagnostic's location: the message can carry later ones
        int stop = message.indexOf("symbol:", end);
        int nl = message.indexOf('\n', message.indexOf("location:", end) + 1);
        int loc = message.indexOf("location: package", end);
        if (loc >= 0 && (stop < 0 || loc < stop) && (nl < 0 || loc < nl)) {
            int q = skipSpaces(message, loc + "location: package".length());
            int qEnd = q;
            while (qEnd < message.length() && Character.isJavaIdentifierPart(message.charAt(qEnd))) {
                qEnd++;
            }
            if (qEnd > q && Character.isUpperCase(message.charAt(q))
                    && (qEnd == message.length() || message.charAt(qEnd) != '.')) {
                return message.substring(q, qEnd);
            }
        }
        return message.substring(p, end);
    }

    /// ``TaskDependency.Type.FINISH_TO_START`` with TaskDependency unimported
    /// carries no symbol at all: two names before the constant read to javac
    /// as a class in a package, and the message is "package TaskDependency
    /// does not exist". A package is never capitalised and never a single
    /// name here, so a capitalised one with no dot in it is the outer class.
    private static String missingOuterClass(String message) {
        String lead = "package ";
        String tail = " does not exist";
        int p = message.indexOf(lead);
        if (p < 0) {
            return null;
        }
        p += lead.length();
        int end = p;
        while (end < message.length() && Character.isJavaIdentifierPart(message.charAt(end))) {
            end++;
        }
        if (end == p || !Character.isUpperCase(message.charAt(p)) || !message.startsWith(tail, end)) {
            return null;
        }
        return message.substring(p, end);
    }

    private static int skipSpaces(String s, int p) {
        while (p < s.length() && (s.charAt(p) == ' ' || s.charAt(p) == '\n' || s.charAt(p) == '\t')) {
            p++;
        }
        return p;
    }

    private static JavaCompiler configure(JavaCompiler jc) {
        for (String d : DEFAULT_IMPORTS) {
            jc.addDefaultImport(d);
        }
        jc.replaceSuperclass("com/codename1/system/Lifecycle", "com/codenameone/playground/PlaygroundLifecycle");
        // What an application sets up once would be set up for the Playground, at every run.
        String context = "com/codenameone/playground/PlaygroundContext";
        String theme = ")Lcom/codename1/ui/util/Resources;";
        String listener = "(Lcom/codename1/ui/events/ActionListener;)V";
        jc.redirectCall("com/codename1/ui/plaf/UIManager", "initFirstTheme", "(Ljava/lang/String;" + theme, context, "initTheme");
        jc.redirectCall("com/codename1/ui/plaf/UIManager", "initNamedTheme", "(Ljava/lang/String;Ljava/lang/String;" + theme,
                context, "initTheme");
        jc.redirectCall("com/codename1/ui/CN", "addNetworkErrorListener", listener, context, "addNetworkErrorListener");
        jc.redirectCall("com/codename1/io/NetworkManager", "addErrorListener", listener, context, "addNetworkErrorListener");
        jc.redirectCall("com/codename1/io/Log", "bindCrashProtection", "(Z)V", context, "bindCrashProtection");
        return redirectShow(jc);
    }

    static JavaCompiler redirectShow(JavaCompiler jc) {
        // form.show() / showBack() become the preview rather than replacing the Playground.
        jc.redirectCall("com/codename1/ui/Form", "show", "()V", "com/codenameone/playground/PlaygroundContext", "showForm");
        jc.redirectCall("com/codename1/ui/Form", "showBack", "()V", "com/codenameone/playground/PlaygroundContext", "showForm");
        return jc;
    }

    private static List<Diagnostic> toDiagnostics(List<com.codename1.tools.javac.Diagnostic> in) {
        List<Diagnostic> out = new ArrayList<Diagnostic>();
        for (com.codename1.tools.javac.Diagnostic d : in) {
            if (!d.error) {
                continue;
            }
            int line = Math.max(1, d.line);
            int col = Math.max(1, d.column);
            out.add(new Diagnostic(line, col, line, col + 1, d.message, "error"));
        }
        return out;
    }

    /**
     * A launcher for a class-shaped entry, or null when the script's statements are
     * the entry. Looks, in order, for a top-level {@code build(PlaygroundContext)} (or
     * {@code build(Object)}) in the script, lifecycle methods in the script, then a
     * class declaring {@code start()} (with an optional {@code init}) or extending {@code Lifecycle}, then a class
     * declaring {@code build}.
     */
    /** The package (internal form, "" for none) the script's statements were compiled into. */
    static String scriptPackage(List<JavaCompiler.ClassInfo> infos) {
        for (JavaCompiler.ClassInfo ci : infos) {
            if (isScriptClass(ci)) {
                int slash = ci.getName().lastIndexOf('/');
                return slash < 0 ? "" : ci.getName().substring(0, slash);
            }
        }
        return "";
    }

    private static boolean isScriptClass(JavaCompiler.ClassInfo ci) {
        String n = ci.getName();
        return ci.isTopLevel() && (n.equals(SCRIPT_CLASS) || n.endsWith("/" + SCRIPT_CLASS));
    }

    private static boolean isLauncherClass(JavaCompiler.ClassInfo ci) {
        String n = ci.getName();
        return n.equals(LAUNCHER_CLASS) || n.endsWith("/" + LAUNCHER_CLASS);
    }

    static String launcherSource(List<JavaCompiler.ClassInfo> infos) {
        JavaCompiler.ClassInfo script = null;
        for (JavaCompiler.ClassInfo ci : infos) {
            if (isScriptClass(ci)) {
                script = ci;
            }
        }
        StringBuilder b = new StringBuilder();
        String pkg = scriptPackage(infos);
        if (pkg.length() > 0) {
            b.append("package ").append(pkg.replace('/', '.')).append(";\n");
        }
        b.append("public class ").append(LAUNCHER_CLASS).append(" implements com.codenameone.playground.PlaygroundEntry {\n");
        b.append("    public Object run(").append(CONTEXT).append(" ctx) throws Throwable {\n");
        b.append("        ").append(SCRIPT_CLASS).append(" script = new ").append(SCRIPT_CLASS).append("();\n");
        b.append("        Object values = script.run(ctx);\n");
        String call = entryCall(infos, script);
        if (call == null) {
            return null;
        }
        b.append(call);
        b.append("    }\n}\n");
        return b.toString();
    }

    /**
     * How a script that compiles enters its own build() or start(), as statements that
     * return its result, over a script object named {@code script} and a context named
     * {@code ctx}; null when it has neither, or does not compile.
     */
    static String entryCall(String script) throws IOException {
        JavaCompiler.Result r = compileWithImports(PlaygroundApi.library(), script);
        if (!r.isSuccess()) {
            return null;
        }
        JavaCompiler.ClassInfo own = null;
        for (JavaCompiler.ClassInfo ci : r.getClassInfos()) {
            if (isScriptClass(ci)) {
                own = ci;
            }
        }
        String call = entryCall(r.getClassInfos(), own);
        String pkg = scriptPackage(r.getClassInfos());
        return call == null || pkg.length() == 0 ? call
                : com.codename1.util.StringUtil.replaceAll(call, pkg.replace('/', '.') + ".", "");
    }

    private static String entryCall(List<JavaCompiler.ClassInfo> infos, JavaCompiler.ClassInfo script) {
        StringBuilder b = new StringBuilder();
        String call = null;
        if (script != null) {
            call = buildCall(script, "script", false);
            if (call == null && declaresStart(script)) {
                call = lifecycleCall(script, "script");
            }
        }
        if (call == null) {
            // A Lifecycle is the application, whatever the classes beside it have.
            JavaCompiler.ClassInfo app = null;
            boolean lifecycle = false;
            for (JavaCompiler.ClassInfo ci : infos) {
                if (!lifecycle && isCandidate(ci)) {
                    lifecycle = isLifecycle(ci, infos);
                    app = lifecycle || app == null && declaresStart(ci) ? ci : app;
                }
            }
            if (app != null) {
                String target = sourceName(app.getName());
                b.append("        ").append(target).append(" app = new ").append(target).append("();\n");
                if (!lifecycle) {
                    call = lifecycleCall(app, "app");
                } else {
                    String start = inherited(app, infos, "start");
                    b.append("        app.init((Object) ctx);\n        ");
                    call = start == null || "V".equals(start) ? "app.start();\n        return null;\n"
                            : "return app.start();\n";
                }
            }
        }
        if (call == null) {
            for (JavaCompiler.ClassInfo ci : infos) {
                if (isCandidate(ci)) {
                    String target = sourceName(ci.getName());
                    String c = buildCall(ci, target, true);
                    if (c == null) {
                        c = buildCall(ci, "app", false);
                        if (c != null) {
                            b.append("        ").append(target).append(" app = new ").append(target).append("();\n");
                        }
                    }
                    if (c != null) {
                        call = c;
                        break;
                    }
                }
            }
        }
        return call == null ? null : b.append(call).toString();
    }

    /** Whether it is an application written as a {@code Lifecycle}, directly or through a class beside it. */
    private static boolean isLifecycle(JavaCompiler.ClassInfo ci, List<JavaCompiler.ClassInfo> infos) {
        String parent = ci.getSuperclass();
        for (JavaCompiler.ClassInfo other : infos) {
            if (other.getName().equals(parent)) {
                return isLifecycle(other, infos);
            }
        }
        return "com/codename1/system/Lifecycle".equals(parent);
    }

    /** What a method without parameters returns, of a class or a parent of it in the script; null without one. */
    private static String inherited(JavaCompiler.ClassInfo ci, List<JavaCompiler.ClassInfo> infos, String method) {
        String ret = ci.returnDescriptor(method, "()", false);
        for (JavaCompiler.ClassInfo other : infos) {
            if (ret == null && other.getName().equals(ci.getSuperclass())) {
                return inherited(other, infos, method);
            }
        }
        return ret;
    }

    private static boolean isCandidate(JavaCompiler.ClassInfo ci) {
        return ci.isTopLevel() && !ci.isAbstract() && !isScriptClass(ci)
                && !isLauncherClass(ci) && ci.declares("<init>", "()V", false);
    }

    /**
     * A start() returning void, Object or any Component -- {@code Button start()} as much
     * as {@code Component start()}.
     */
    private static boolean declaresStart(JavaCompiler.ClassInfo ci) {
        return isEntryReturn(ci, "start", "()", false);
    }

    /**
     * Whether a build()/start() overload is an entry: it returns void, Object or a
     * Component subtype. Not any return type -- a helper class's {@code String build()}
     * (a fluent builder) is not the program.
     */
    private static boolean isEntryReturn(JavaCompiler.ClassInfo ci, String name, String params, boolean isStatic) {
        String ret = ci.returnDescriptor(name, params, isStatic);
        return ret != null && ("V".equals(ret) || "Ljava/lang/Object;".equals(ret)
                || ci.returnsSubtypeOf(name, params, isStatic, "com/codename1/ui/Component"));
    }

    private static String lifecycleCall(JavaCompiler.ClassInfo ci, String target) {
        StringBuilder b = new StringBuilder();
        if (ci.declares("init", "(" + CONTEXT_DESC + ")V", false)) {
            b.append("        ").append(target).append(".init(ctx);\n");
        } else if (ci.declares("init", "(Ljava/lang/Object;)V", false)) {
            b.append("        ").append(target).append(".init((Object) ctx);\n");
        } else if (ci.declares("init", "()V", false)) {
            b.append("        ").append(target).append(".init();\n");
        }
        if ("V".equals(ci.returnDescriptor("start", "()", false))) {
            b.append("        ").append(target).append(".start();\n");
            b.append("        return null;\n");
        } else {
            b.append("        return ").append(target).append(".start();\n");
        }
        return b.toString();
    }

    /**
     * {@code return target.build(ctx);} for whichever build overload the class declares
     * that is an entry ({@code Button build(PlaygroundContext)} included).
     */
    private static String buildCall(JavaCompiler.ClassInfo ci, String target, boolean isStatic) {
        String[][] forms = {{"(" + CONTEXT_DESC + ")", "ctx"}, {"(Ljava/lang/Object;)", "(Object) ctx"}, {"()", ""}};
        for (String[] form : forms) {
            String ret = ci.returnDescriptor("build", form[0], isStatic);
            if (ret != null && isEntryReturn(ci, "build", form[0], isStatic)) {
                return "V".equals(ret) ? "        " + target + ".build(" + form[1] + ");\n        return null;\n"
                        : "        return " + target + ".build(" + form[1] + ");\n";
            }
        }
        return null;
    }

    private static String sourceName(String internalName) {
        return internalName.replace('/', '.').replace('$', '.');
    }

    // ------------------------------------------------------------------ loading

    /** Loads the compiled classes into this VM and instantiates the entry class. */
    static Object instantiate(final Compiled compiled) throws Exception {
        if ("HTML5".equals(Display.getInstance().getPlatformName())) {
            Map<String, byte[]> fresh = new LinkedHashMap<String, byte[]>(compiled.classes);
            for (String name : compiled.loaded) {
                fresh.remove(name);
            }
            String js = JavascriptIncremental.translate(fresh, new JavascriptIncremental.ClassSource() {
                @Override
                public byte[] classBytes(String internalName) {
                    byte[] own = compiled.classes.get(internalName);
                    if (own != null) {
                        return own;
                    }
                    try {
                        return PlaygroundPython.classBytes(internalName);
                    } catch (IOException e) {
                        throw new IllegalStateException(e.toString());
                    }
                }
            }, compiled.cold);
            StringBuilder names = new StringBuilder();
            for (String internal : fresh.keySet()) {
                if (names.length() > 0) {
                    names.append(',');
                }
                names.append(JavascriptIncremental.jsClassName(internal));
            }
            PlaygroundJs.loadClasses(js, names.toString());
            return Class.forName(compiled.mainClass).newInstance();
        }
        PlaygroundClassDefiner definer = PlaygroundClassDefiner.Registry.get();
        if (definer == null && !definerLookedUp) {
            definerLookedUp = true;
            PlaygroundLoaderNative n = NativeLookup.create(PlaygroundLoaderNative.class);
            if (n != null && n.isSupported()) {
                n.registerDefiner();
            }
            definer = PlaygroundClassDefiner.Registry.get();
        }
        if (definer == null) {
            throw new IllegalStateException("Running compiled code is not supported on "
                    + Display.getInstance().getPlatformName());
        }
        return definer.defineAndInstantiate(StubLibrary.pack(compiled.classes), compiled.mainClass);
    }
}
