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
package com.codenameone.office.script;

import com.codename1.impl.interp.InterpBundle;
import com.codename1.impl.interp.InterpBundleReader;
import com.codename1.impl.interp.InterpLinker;
import com.codename1.impl.interp.InterpPlatform;
import com.codename1.impl.interp.InterpRuntime;
import com.codename1.script.ScriptDebugger;
import com.codename1.io.Util;
import com.codename1.tools.javac.ClassLibrary;
import com.codename1.tools.javac.Diagnostic;
import com.codename1.tools.javac.JavaCompiler;
import com.codename1.tools.javac.ScriptSpec;
import com.codename1.tools.javac.StubLibrary;
import com.codename1.tools.translator.InterpBundleWriter;
import com.codename1.ui.Display;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/// Java as a macro language, beside JavaScript and Python. A `macros/*.java` file is a
/// script: statements and methods, with the facade as the variable `office`. It is
/// compiled on the device by Codename One's own javac (`com.codename1.tools.javac`)
/// and run by the core interpreter (`com.codename1.impl.interp`), the path the device
/// runtime uses -- no class loader, no reflection.
///
/// A macro sees a small library and nothing else: `java.lang`'s basics, `java.util`
/// and [office.Office]. The compiler's class library answers only for those classes,
/// so naming any other is a compile error, and the interpreter's linker refuses any
/// other owner at run time as well, for a bundle that did not come from this compiler.
public final class JavaMacros {
    /// The stub library built from the device's `java.*` and the facade.
    static final String STUBS = "/office-java-macros.cn1stubs";
    static final String FILE = "macro.java";
    static final String SCRIPT_CLASS = "OfficeMacro";
    static final String MAIN_CLASS = "OfficeMacroMain";
    static final String FACADE = "office.Office";

    private static final String[] LANG = {
        "Object", "String", "StringBuilder", "Math", "Number", "Integer", "Long", "Double",
        "Float", "Short", "Byte", "Character", "Boolean", "Void", "CharSequence", "Comparable",
        "Iterable", "Runnable", "Enum", "Cloneable", "AutoCloseable", "Override", "Deprecated",
        "SuppressWarnings", "FunctionalInterface", "SafeVarargs", "Throwable", "Exception",
        "RuntimeException", "Error", "ArithmeticException", "ArrayIndexOutOfBoundsException",
        "IndexOutOfBoundsException", "StringIndexOutOfBoundsException", "IllegalArgumentException",
        "IllegalStateException", "NullPointerException", "NumberFormatException",
        "UnsupportedOperationException", "NegativeArraySizeException", "ClassCastException",
        "ArrayStoreException", "CloneNotSupportedException",
    };

    /// `java.util` classes a macro still may not name: they start threads or load services.
    private static final String[] UTIL_REFUSED = {"Timer", "TimerTask", "ServiceLoader"};

    private static StubLibrary stubs;

    private JavaMacros() {
    }

    /// A compile error, with the range of source it covers.
    public static final class Problem {
        /// 1 based.
        public final int line;
        /// 1 based.
        public final int column;
        /// 1 based.
        public final int endLine;
        /// 1 based, exclusive.
        public final int endColumn;
        /// What is wrong.
        public final String message;

        Problem(int line, int column, int endLine, int endColumn, String message) {
            this.line = line;
            this.column = column;
            this.endLine = endLine;
            this.endColumn = endColumn;
            this.message = message;
        }

        @Override
        public String toString() {
            return line + ":" + column + "-" + endLine + ":" + endColumn + " " + message;
        }
    }

    /// Whether a macro may use a class.
    ///
    /// #### Parameters
    ///
    /// - `internalName`: the class, slash separated
    ///
    /// #### Returns
    ///
    /// true for the allow-listed library
    public static boolean isAllowed(String internalName) {
        // An iOS build binds only what ios.interpHostClasses (codenameone_settings.properties)
        // names. Keep that list a superset of what this admits, or a macro passes here and
        // then fails on the device with NoSuchMethodError.
        if (internalName == null) {
            return false;
        }
        if (internalName.startsWith("office/")) {
            return internalName.indexOf('/', 7) < 0;
        }
        if (internalName.startsWith("java/lang/")) {
            String n = outer(internalName.substring(10));
            for (String s : LANG) {
                if (s.equals(n)) {
                    return true;
                }
            }
            return false;
        }
        if ("java/io/Serializable".equals(internalName)) {
            return true;
        }
        if (internalName.startsWith("java/util/function/")) {
            return internalName.indexOf('/', 19) < 0;
        }
        if (internalName.startsWith("java/util/")) {
            String n = internalName.substring(10);
            if (n.indexOf('/') >= 0) {
                return false;
            }
            n = outer(n);
            for (String s : UTIL_REFUSED) {
                if (s.equals(n)) {
                    return false;
                }
            }
            return true;
        }
        return false;
    }

    private static String outer(String n) {
        int d = n.indexOf('$');
        return d < 0 ? n : n.substring(0, d);
    }

    private static StubLibrary stubs() throws IOException {
        if (stubs == null) { //NOPMD NonThreadSafeSingleton - loaded on the EDT; a race only loads it twice
            InputStream in = Display.isInitialized()
                    ? Display.getInstance().getResourceAsStream(JavaMacros.class, STUBS) : null;
            if (in == null) {
                in = JavaMacros.class.getResourceAsStream(STUBS);
            }
            if (in == null) {
                throw new IOException("the Java macro library is missing from this build");
            }
            try {
                ByteArrayOutputStream bos = new ByteArrayOutputStream();
                Util.copy(in, bos);
                stubs = new StubLibrary(bos.toByteArray());
            } finally {
                Util.cleanup(in);
            }
        }
        return stubs;
    }

    /// The compiler's view of the world: the allow-listed stubs, plus extra classes.
    static ClassLibrary library(final Map<String, byte[]> extra) throws IOException {
        final StubLibrary all = stubs();
        return new ClassLibrary() {
            @Override
            public byte[] classBytes(String internalName) {
                byte[] b = extra == null ? null : extra.get(internalName);
                if (b != null) {
                    return b;
                }
                return isAllowed(internalName) ? all.classBytes(internalName) : null;
            }
        };
    }

    /// The result of compiling a macro.
    static final class Compiled {
        final Map<String, byte[]> classes = new LinkedHashMap<String, byte[]>();
        final List<Problem> problems = new ArrayList<Problem>();

        boolean isSuccess() {
            return problems.isEmpty();
        }
    }

    /// Compiles a macro, for the editor's diagnostics.
    ///
    /// #### Parameters
    ///
    /// - `source`: the macro
    ///
    /// #### Returns
    ///
    /// its errors, empty when it compiles
    public static List<Problem> check(String source) {
        return compile(source).problems;
    }

    static Compiled compile(String source) {
        Compiled out = new Compiled();
        try {
            JavaCompiler jc = new JavaCompiler(library(null));
            // names for the debugger's variables; the interpreter ignores them otherwise
            jc.setLocalVariableTable(true);
            jc.addDefaultImport("java.util.*");
            // test(), expect() and assertEqual() for *.test.java
            jc.addDefaultImport("static office.Tests.*");
            ScriptSpec spec = new ScriptSpec();
            spec.className = SCRIPT_CLASS;
            spec.interfaceName = null;
            spec.methodName = "run";
            spec.paramType = FACADE;
            spec.paramName = "office";
            jc.addScript(FILE, source, spec);
            JavaCompiler.Result r = jc.compile();
            if (!r.isSuccess()) {
                addProblems(out, r.getDiagnostics(), source);
                if (out.problems.isEmpty()) {
                    out.problems.add(new Problem(1, 1, 1, 2, "The macro does not compile"));
                }
                return out;
            }
            out.classes.putAll(r.getClasses());
            JavaCompiler lc = new JavaCompiler(library(out.classes));
            lc.addSource(MAIN_CLASS + ".java", launcher());
            JavaCompiler.Result lr = lc.compile();
            if (!lr.isSuccess()) {
                out.classes.clear();
                out.problems.add(new Problem(1, 1, 1, 2, "A Java macro is statements and methods: "
                        + first(lr.getDiagnostics())));
                return out;
            }
            out.classes.putAll(lr.getClasses());
        } catch (IOException ex) {
            out.problems.add(new Problem(1, 1, 1, 2, ex.getMessage()));
        }
        return out;
    }

    private static String launcher() {
        return "public class " + MAIN_CLASS + " {\n"
                + "    public static void main(String[] args) throws Throwable {\n"
                + "        new " + SCRIPT_CLASS + "().run(" + FACADE + ".current());\n"
                + "    }\n}\n";
    }

    private static String first(List<Diagnostic> ds) {
        for (Diagnostic d : ds) {
            if (d.error) {
                return firstLine(d.message);
            }
        }
        return "";
    }

    private static void addProblems(Compiled out, List<Diagnostic> ds, String source) {
        for (Diagnostic d : ds) {
            if (!d.error) {
                continue;
            }
            int line = Math.max(1, d.line);
            int col = Math.max(1, d.column);
            out.problems.add(new Problem(line, col, line, endColumn(source, line, col), firstLine(d.message)));
        }
    }

    private static String firstLine(String m) {
        if (m == null) {
            return "";
        }
        int nl = m.indexOf('\n');
        return nl < 0 ? m : m.substring(0, nl);
    }

    /// The end of the token starting at a position: an identifier, or one character.
    static int endColumn(String source, int line, int col) {
        int p = 0;
        for (int l = 1; l < line && p >= 0; l++) {
            p = source.indexOf('\n', p);
            if (p >= 0) {
                p++;
            }
        }
        if (p < 0) {
            return col + 1;
        }
        int at = p + col - 1;
        int end = at;
        while (end < source.length() && Character.isJavaIdentifierPart(source.charAt(end))) {
            end++;
        }
        return end > at ? col + (end - at) : col + 1;
    }

    /// Packs compiled classes, with their source, into an interpreter bundle.
    static byte[] bundle(Compiled c, String source) throws IOException {
        InterpBundleWriter w = new InterpBundleWriter();
        w.setLocalNames(true);
        for (byte[] b : c.classes.values()) {
            w.addClass(b);
        }
        w.addSource(InterpBundleWriter.sourceKey("", FILE), source);
        w.addSource(InterpBundleWriter.sourceKey("", MAIN_CLASS + ".java"), launcher());
        w.setMainClass(MAIN_CLASS);
        ByteArrayOutputStream bos = new ByteArrayOutputStream();
        w.write(bos);
        return bos.toByteArray();
    }

    /// Whether this platform can run Java macros: it needs an interpreter linker,
    /// which the JavaScript port has none of and an iOS build only with `ios.interpHost`.
    ///
    /// #### Returns
    ///
    /// true when a Java macro can run here
    public static boolean isAvailable() {
        return InterpPlatform.getLinker() != null;
    }

    /// Compiles and runs a macro.
    ///
    /// #### Parameters
    ///
    /// - `source`: the macro
    /// - `facade`: what `office` is
    ///
    /// #### Returns
    ///
    /// null on success, else `{line, message}`
    static Object[] run(String source, office.Office facade) {
        return run(source, facade, null);
    }

    /// Compiles and runs a macro under a debugger.
    ///
    /// #### Parameters
    ///
    /// - `source`: the macro
    /// - `facade`: what `office` is
    /// - `debugger`: told before each line of the macro, or null to run at full speed
    ///
    /// #### Returns
    ///
    /// null on success, else `{line, message}`
    static Object[] run(String source, office.Office facade, ScriptDebugger debugger) {
        Compiled c = compile(source);
        if (!c.isSuccess()) {
            Problem p = c.problems.get(0);
            return new Object[] {Integer.valueOf(p.line), p.message};
        }
        return runCompiled(c, source, facade, debugger);
    }

    static Object[] runCompiled(Compiled c, String source, office.Office facade) {
        return runCompiled(c, source, facade, null);
    }

    /// Steps a macro may take on any thread before it is stopped; the event
    /// thread's wall clock does not reach a macro run on a worker thread.
    static long stepBudget = 200000000L;

    static Object[] runCompiled(Compiled c, String source, office.Office facade, ScriptDebugger debugger) {
        InterpLinker platform = InterpPlatform.getLinker();
        if (platform == null) {
            return new Object[] {Integer.valueOf(0), "Java macros are not available on this platform"};
        }
        InterpRuntime rt;
        try {
            InterpBundle b = InterpBundleReader.read(new ByteArrayInputStream(bundle(c, source)));
            MacroPeers peers = new MacroPeers();
            rt = new InterpRuntime(b, new MacroLinker(platform), peers);
            peers.attach(rt);
        } catch (IOException ex) {
            return new Object[] {Integer.valueOf(0), ex.getMessage()};
        }
        rt.setEdtBudgetMs(10000);
        rt.setStepBudget(stepBudget);
        if (stepBudget < 20000) {
            rt.setStepsPerCheck((int) Math.max(1, stepBudget / 4));
        }
        if (debugger != null) {
            // paused time is the user's, not the macro's
            rt.setEdtBudgetMs(0);
            rt.setLineHook(new DebugHook(debugger));
        }
        office.Office.install(facade);
        try {
            rt.runMain(new String[0]);
            return null;
        } catch (Throwable t) { //NOPMD AvoidCatchingThrowable - whatever the macro threw is its error, reported like a script's
            return new Object[] {Integer.valueOf(lineOf(rt, t)), describe(t)};
        } finally {
            office.Office.install(null);
        }
    }

    private static int lineOf(InterpRuntime rt, Throwable t) {
        String[] stack = rt.interpretedStackFor(t);
        if (stack == null) {
            return 0;
        }
        String key = FILE + ":";
        for (String s : stack) {
            int at = s == null ? -1 : s.indexOf(key);
            if (at >= 0) {
                int p = at + key.length();
                int v = 0;
                while (p < s.length() && s.charAt(p) >= '0' && s.charAt(p) <= '9') {
                    v = v * 10 + s.charAt(p) - '0';
                    p++;
                }
                return v;
            }
        }
        return 0;
    }

    private static String describe(Throwable t) {
        String m = t.getMessage();
        return m == null || m.length() == 0 ? t.getClass().getName() : m;
    }

    /// The runtime half of the allow-list: every class, member and array a macro
    /// reaches goes through here, and anything outside the library is refused before
    /// the platform linker sees it.
    static final class MacroLinker implements InterpLinker {
        private final InterpLinker host;

        MacroLinker(InterpLinker host) {
            this.host = host;
        }

        static void check(String owner) {
            if (owner != null && owner.length() > 0 && owner.charAt(0) == '[') {
                // an array class, as a call on args.clone() or an Object[] names it
                checkDescriptor(owner);
                return;
            }
            if (!isAllowed(owner)) {
                throw new IllegalStateException("Java macros cannot use " + owner.replace('/', '.'));
            }
        }

        private static void checkDescriptor(String d) {
            int i = 0;
            while (i < d.length() && d.charAt(i) == '[') {
                i++;
            }
            if (i < d.length() && d.charAt(i) == 'L') {
                int end = d.indexOf(';', i);
                check(d.substring(i + 1, end < 0 ? d.length() : end));
            }
        }

        @Override
        public Object findClass(String internalName) {
            check(internalName);
            return host.findClass(internalName);
        }

        @Override
        public void initializeClass(String internalName) throws Throwable {
            check(internalName);
            host.initializeClass(internalName);
        }

        @Override
        public void initializeDefaultBearingInterfaces(String internalName) throws Throwable {
            check(internalName);
            host.initializeDefaultBearingInterfaces(internalName);
        }

        @Override
        public Object construct(Object hostClass, String descriptor, Object[] args) throws Throwable {
            return host.construct(hostClass, descriptor, args);
        }

        @Override
        public Object invokeVirtual(Object target, String owner, String name, String descriptor,
                                    Object[] args) throws Throwable {
            check(owner);
            return host.invokeVirtual(target, owner, name, descriptor, args);
        }

        @Override
        public Object invokeSpecial(Object target, String owner, String name, String descriptor,
                                    Object[] args) throws Throwable {
            check(owner);
            return host.invokeSpecial(target, owner, name, descriptor, args);
        }

        @Override
        public boolean hasMethod(String owner, String name, String descriptor) {
            return isAllowed(owner) && host.hasMethod(owner, name, descriptor);
        }

        @Override
        public Object invokeStatic(String owner, String name, String descriptor, Object[] args)
                throws Throwable {
            check(owner);
            return host.invokeStatic(owner, name, descriptor, args);
        }

        @Override
        public Object getStatic(String owner, String name, String descriptor) throws Throwable {
            check(owner);
            return host.getStatic(owner, name, descriptor);
        }

        @Override
        public void setStatic(String owner, String name, String descriptor, Object value) throws Throwable {
            check(owner);
            host.setStatic(owner, name, descriptor, value);
        }

        @Override
        public Object getField(Object target, String owner, String name, String descriptor) throws Throwable {
            check(owner);
            return host.getField(target, owner, name, descriptor);
        }

        @Override
        public void setField(Object target, String owner, String name, String descriptor, Object value)
                throws Throwable {
            check(owner);
            host.setField(target, owner, name, descriptor, value);
        }

        @Override
        public boolean isInstance(Object hostClass, Object value) {
            return host.isInstance(hostClass, value);
        }

        @Override
        public Object newArray(String componentDescriptor, int length) throws Throwable {
            checkDescriptor(componentDescriptor);
            return host.newArray(componentDescriptor, length);
        }

        @Override
        public Object newMultiArray(String arrayDescriptor, int[] dimensions) throws Throwable {
            checkDescriptor(arrayDescriptor);
            return host.newMultiArray(arrayDescriptor, dimensions);
        }

        @Override
        public Object cloneArray(Object source) throws Throwable {
            return host.cloneArray(source);
        }

        @Override
        public Object classObject(Object hostClass) {
            throw new IllegalStateException("Java macros cannot use java.lang.Class");
        }
    }

    /// Feeds the interpreter's lines to the script debugger. Only frames of the
    /// macro's own source count: the generated launcher has no line the user wrote.
    static final class DebugHook implements InterpRuntime.LineHook, ScriptDebugger.Frames {
        private final ScriptDebugger debugger;
        private InterpRuntime rt;

        DebugHook(ScriptDebugger debugger) {
            this.debugger = debugger;
        }

        private boolean launcher(int frame) {
            return rt.getDebugFrameName(frame).startsWith(MAIN_CLASS + ".");
        }

        @Override
        public boolean line(InterpRuntime runtime, int line) {
            rt = runtime;
            return launcher(0) || debugger.step(this, line);
        }

        @Override
        public int count() {
            int n = rt.getDebugFrameCount();
            int user = 0;
            for (int i = 0; i < n; i++) {
                if (!launcher(i)) {
                    user++;
                }
            }
            return user;
        }

        @Override
        public String name(int frame) {
            return rt.getDebugFrameName(frame);
        }

        @Override
        public int line(int frame) {
            return rt.getDebugFrameLine(frame);
        }

        @Override
        @SuppressWarnings("unchecked")
        public Map<String, String> variables(int frame) {
            return rt.getDebugFrameLocals(frame);
        }
    }
}
