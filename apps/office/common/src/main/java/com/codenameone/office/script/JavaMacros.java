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

    /// The whole library a macro may use, and the single source of truth for it: one class
    /// per entry (slash separated), then the members a macro may call or read on it, by
    /// name (`<init>` for constructors; every overload). `*` admits every member, and an
    /// entry ending in `/` is every class directly in that package. A class with no
    /// members is a type only: a macro may name, cast to and implement it.
    /// `toString`, `equals` and `hashCode` are admitted on every class here.
    ///
    /// The iOS build binds exactly this surface (`ios.interpHostClasses` in
    /// `codenameone_settings.properties`, rendered by [#iosInterpHostClasses]; a test holds
    /// the two equal), so a member missing here is refused on every platform alike rather
    /// than passing on the desktop and failing on the device.
    static final String[] API = {
        "java/lang/Object <init> toString equals hashCode",
        "java/lang/String <init> length charAt substring indexOf lastIndexOf startsWith endsWith contains equals equalsIgnoreCase compareTo compareToIgnoreCase isEmpty trim toUpperCase toLowerCase replace valueOf concat hashCode toString toCharArray join repeat",
        "java/lang/StringBuilder <init> append toString length charAt insert reverse setLength deleteCharAt delete indexOf setCharAt replace substring",
        "java/lang/Math max min abs sqrt pow floor ceil round random sin cos tan atan atan2 log log10 exp signum hypot toRadians toDegrees",
        "java/lang/Number intValue longValue doubleValue floatValue shortValue byteValue",
        "java/lang/Integer <init> valueOf toString compare compareTo intValue longValue doubleValue floatValue shortValue byteValue parseInt toHexString toBinaryString sum",
        "java/lang/Long <init> valueOf toString compare compareTo intValue longValue doubleValue floatValue shortValue byteValue parseLong toHexString sum",
        "java/lang/Double <init> valueOf toString compare compareTo intValue longValue doubleValue floatValue shortValue byteValue parseDouble isNaN isInfinite sum",
        "java/lang/Float <init> valueOf toString compare compareTo intValue longValue doubleValue floatValue shortValue byteValue parseFloat isNaN isInfinite",
        "java/lang/Short <init> valueOf toString compare compareTo intValue longValue doubleValue floatValue shortValue byteValue parseShort",
        "java/lang/Byte <init> valueOf toString compare compareTo intValue longValue doubleValue floatValue shortValue byteValue parseByte",
        "java/lang/Character <init> valueOf charValue toString compare compareTo isDigit isLetter isLetterOrDigit isWhitespace isUpperCase isLowerCase toUpperCase toLowerCase",
        "java/lang/Boolean <init> valueOf booleanValue toString parseBoolean compare compareTo",
        "java/lang/Void",
        "java/lang/CharSequence length charAt toString",
        "java/lang/Comparable compareTo",
        "java/lang/Iterable iterator forEach",
        "java/lang/Runnable run",
        "java/lang/Enum <init> name ordinal toString compareTo equals hashCode valueOf",
        "java/lang/Cloneable",
        "java/lang/AutoCloseable close",
        "java/lang/Override",
        "java/lang/Deprecated",
        "java/lang/SuppressWarnings",
        "java/lang/FunctionalInterface",
        "java/lang/SafeVarargs",
        "java/lang/Throwable <init> getMessage getLocalizedMessage getCause toString",
        "java/lang/Exception <init>",
        "java/lang/RuntimeException <init>",
        "java/lang/Error <init>",
        "java/lang/ArithmeticException <init>",
        "java/lang/ArrayIndexOutOfBoundsException <init>",
        "java/lang/IndexOutOfBoundsException <init>",
        "java/lang/StringIndexOutOfBoundsException <init>",
        "java/lang/IllegalArgumentException <init>",
        "java/lang/IllegalStateException <init>",
        "java/lang/NullPointerException <init>",
        "java/lang/NumberFormatException <init>",
        "java/lang/UnsupportedOperationException <init>",
        "java/lang/NegativeArraySizeException <init>",
        "java/lang/ClassCastException <init>",
        "java/lang/ArrayStoreException <init>",
        "java/lang/CloneNotSupportedException <init>",
        "java/io/Serializable",
        "java/util/function/ *",
        "java/util/Iterator hasNext next remove",
        "java/util/ListIterator hasNext next remove hasPrevious previous set add nextIndex previousIndex",
        "java/util/Collection add addAll remove removeAll retainAll contains containsAll size isEmpty clear iterator toArray forEach removeIf",
        "java/util/List add addAll remove removeAll retainAll contains containsAll size isEmpty clear iterator toArray forEach removeIf get set indexOf lastIndexOf subList sort listIterator of",
        "java/util/Set add addAll remove removeAll retainAll contains containsAll size isEmpty clear iterator toArray forEach removeIf of",
        "java/util/Map put putAll get getOrDefault containsKey containsValue remove size isEmpty clear keySet values entrySet putIfAbsent forEach merge computeIfAbsent computeIfPresent compute replace replaceAll of",
        "java/util/Map$Entry getKey getValue setValue",
        "java/util/Queue add addAll remove removeAll retainAll contains containsAll size isEmpty clear iterator toArray forEach removeIf offer poll peek element",
        "java/util/Deque add addAll remove removeAll retainAll contains containsAll size isEmpty clear iterator toArray forEach removeIf offer poll peek push pop element addFirst addLast offerFirst offerLast pollFirst pollLast peekFirst peekLast removeFirst removeLast getFirst getLast descendingIterator",
        "java/util/SortedSet add addAll remove removeAll retainAll contains containsAll size isEmpty clear iterator toArray forEach removeIf first last headSet tailSet subSet",
        "java/util/NavigableSet add addAll remove removeAll retainAll contains containsAll size isEmpty clear iterator toArray forEach removeIf first last floor ceiling higher lower headSet tailSet subSet pollFirst pollLast descendingSet descendingIterator",
        "java/util/SortedMap put putAll get getOrDefault containsKey containsValue remove size isEmpty clear keySet values entrySet putIfAbsent forEach merge computeIfAbsent computeIfPresent compute replace replaceAll firstKey lastKey headMap tailMap subMap",
        "java/util/NavigableMap put putAll get getOrDefault containsKey containsValue remove size isEmpty clear keySet values entrySet putIfAbsent forEach merge computeIfAbsent computeIfPresent compute replace replaceAll firstKey lastKey floorKey ceilingKey higherKey lowerKey firstEntry lastEntry headMap tailMap subMap pollFirstEntry pollLastEntry descendingMap navigableKeySet descendingKeySet",
        "java/util/ArrayList <init> add addAll remove removeAll retainAll contains containsAll size isEmpty clear iterator toArray forEach removeIf get set indexOf lastIndexOf subList sort listIterator ensureCapacity",
        "java/util/LinkedList <init> add addAll remove removeAll retainAll contains containsAll size isEmpty clear iterator toArray forEach removeIf get set indexOf lastIndexOf subList sort listIterator offer poll peek push pop element addFirst addLast offerFirst offerLast pollFirst pollLast peekFirst peekLast removeFirst removeLast getFirst getLast descendingIterator",
        "java/util/ArrayDeque <init> add addAll remove removeAll retainAll contains containsAll size isEmpty clear iterator toArray forEach removeIf offer poll peek push pop element addFirst addLast offerFirst offerLast pollFirst pollLast peekFirst peekLast removeFirst removeLast getFirst getLast descendingIterator",
        "java/util/HashMap <init> put putAll get getOrDefault containsKey containsValue remove size isEmpty clear keySet values entrySet putIfAbsent forEach merge computeIfAbsent computeIfPresent compute replace replaceAll",
        "java/util/LinkedHashMap <init> put putAll get getOrDefault containsKey containsValue remove size isEmpty clear keySet values entrySet putIfAbsent forEach merge computeIfAbsent computeIfPresent compute replace replaceAll",
        "java/util/TreeMap <init> put putAll get getOrDefault containsKey containsValue remove size isEmpty clear keySet values entrySet putIfAbsent forEach merge computeIfAbsent computeIfPresent compute replace replaceAll firstKey lastKey floorKey ceilingKey higherKey lowerKey firstEntry lastEntry headMap tailMap subMap pollFirstEntry pollLastEntry descendingMap navigableKeySet descendingKeySet",
        "java/util/HashSet <init> add addAll remove removeAll retainAll contains containsAll size isEmpty clear iterator toArray forEach removeIf",
        "java/util/LinkedHashSet <init> add addAll remove removeAll retainAll contains containsAll size isEmpty clear iterator toArray forEach removeIf",
        "java/util/TreeSet <init> add addAll remove removeAll retainAll contains containsAll size isEmpty clear iterator toArray forEach removeIf first last floor ceiling higher lower headSet tailSet subSet pollFirst pollLast descendingSet descendingIterator",
        "java/util/Collections sort reverse shuffle max min unmodifiableList unmodifiableMap unmodifiableSet emptyList emptyMap emptySet singletonList singleton frequency swap fill nCopies reverseOrder addAll",
        "java/util/Arrays asList sort toString fill copyOf copyOfRange binarySearch equals hashCode",
        "java/util/Objects equals hash hashCode toString requireNonNull isNull nonNull",
        "java/util/Comparator compare reversed thenComparing comparing comparingInt comparingDouble comparingLong naturalOrder reverseOrder",
        "java/util/Random <init> nextInt nextDouble nextBoolean nextLong nextFloat",
        "java/util/Optional of ofNullable empty isPresent get orElse ifPresent",
        "java/util/StringJoiner <init> add toString length",
        "java/util/NoSuchElementException <init>",
        "java/util/ConcurrentModificationException <init>",
        "office/ *",
    };

    private static Map<String, String[]> members;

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
        return entryFor(internalName) != REFUSED;
    }

    /// Whether a macro may call or read a member of an allowed class.
    ///
    /// #### Parameters
    ///
    /// - `internalName`: the class, slash separated, as the call site names it
    /// - `name`: the member, `<init>` for a constructor
    ///
    /// #### Returns
    ///
    /// true when [#API] admits it
    public static boolean isMemberAllowed(String internalName, String name) {
        String[] m = entryFor(internalName);
        if (m == REFUSED || name == null) {
            return false;
        }
        if ("toString".equals(name) || "equals".equals(name) || "hashCode".equals(name)) {
            return true;
        }
        for (String n : m) {
            if ("*".equals(n) || n.equals(name)) {
                return true;
            }
        }
        return false;
    }

    /// What [#entryFor] answers for a class no entry admits; compared by identity, since a
    /// type-only entry is an empty array too.
    private static final String[] REFUSED = {};

    /// The members of the entry admitting a class, or [#REFUSED] when none does.
    private static String[] entryFor(String internalName) {
        if (internalName == null) {
            return REFUSED;
        }
        Map<String, String[]> idx = index();
        String[] m = idx.get(internalName);
        if (m != null) {
            return m;
        }
        int slash = internalName.lastIndexOf('/');
        String[] pkg = slash < 0 ? null : idx.get(internalName.substring(0, slash + 1));
        return pkg == null ? REFUSED : pkg;
    }

    private static Map<String, String[]> index() {
        Map<String, String[]> idx = members;
        if (idx == null) { //NOPMD NonThreadSafeSingleton - built from constants; a race only builds it twice
            idx = new LinkedHashMap<String, String[]>();
            for (String e : API) {
                List<String> words = words(e);
                idx.put(words.get(0), words.subList(1, words.size()).toArray(new String[words.size() - 1]));
            }
            members = idx;
        }
        return idx;
    }

    private static List<String> words(String e) {
        List<String> out = new ArrayList<String>();
        int start = 0;
        while (start < e.length()) {
            int sp = e.indexOf(' ', start);
            if (sp < 0) {
                sp = e.length();
            }
            if (sp > start) {
                out.add(e.substring(start, sp));
            }
            start = sp + 1;
        }
        return out;
    }

    /// [#API] as the value of the `ios.interpHostClasses` build hint: dotted names, a
    /// package as `pkg.`, a whole class as itself, and otherwise `Class#member#member`.
    /// Type-only entries are left out, since every class the build keeps has its `class`
    /// row anyway, as are the `toString`/`equals`/`hashCode` admitted everywhere:
    /// `java.lang.Object` binds them, and its thunks dispatch through the receiver.
    ///
    /// #### Returns
    ///
    /// the hint value
    public static String iosInterpHostClasses() {
        StringBuilder sb = new StringBuilder();
        for (String e : API) {
            List<String> w = words(e);
            String cls = w.get(0).replace('/', '.');
            StringBuilder ms = new StringBuilder();
            boolean whole = false;
            for (int i = 1; i < w.size(); i++) {
                String n = w.get(i);
                if ("*".equals(n)) {
                    whole = true;
                } else if ("java.lang.Object".equals(cls) || !("toString".equals(n) || "equals".equals(n)
                        || "hashCode".equals(n))) {
                    ms.append('#').append(n);
                }
            }
            if (!whole && ms.length() == 0) {
                continue;
            }
            if (sb.length() > 0) {
                sb.append(',');
            }
            sb.append(cls);
            if (!whole) {
                sb.append(ms);
            }
        }
        return sb.toString();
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

        static void checkMember(String owner, String name) {
            check(owner);
            if (owner != null && owner.length() > 0 && owner.charAt(0) != '[' && !isMemberAllowed(owner, name)) {
                throw new IllegalStateException("Java macros cannot use " + owner.replace('/', '.') + "." + name);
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
            checkMember(owner, name);
            return host.invokeVirtual(target, owner, name, descriptor, args);
        }

        @Override
        public Object invokeSpecial(Object target, String owner, String name, String descriptor,
                                    Object[] args) throws Throwable {
            checkMember(owner, name);
            return host.invokeSpecial(target, owner, name, descriptor, args);
        }

        @Override
        public boolean hasMethod(String owner, String name, String descriptor) {
            return isAllowed(owner) && host.hasMethod(owner, name, descriptor);
        }

        @Override
        public Object invokeStatic(String owner, String name, String descriptor, Object[] args)
                throws Throwable {
            checkMember(owner, name);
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
