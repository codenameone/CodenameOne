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

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIf;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import java.util.zip.GZIPInputStream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/// The scoped interp host (`cn1.interpHostClasses`, build hint `ios.interpHostClasses`):
/// only the listed classes and their supertypes get invoke thunks and `method` rows --
/// overrides below them are reached by the declaration's thunk through `virtual_`
/// dispatch, and kept alive by the cull because the declaration is a root -- while every retained class keeps its `class` row so the iOS
/// linker resolves the type and refuses an unlisted member with `NoSuchMethodError`
/// (InterpIOSLinker on a method id of -1) instead of calling a thunk that does not exist.
///
/// The invariant pinned per class: a thunk is registered for a method if and only if the
/// sidecar has a row for it, since a row without a thunk is the crash case.
@EnabledIf("com.codename1.tools.translator.InterpHostScopeTest#hasCompiler")
class InterpHostScopeTest {

    static boolean hasCompiler() {
        return !CompilerHelper.getAvailableCompilers("1.8").isEmpty();
    }

    private static final String APP =
            "public class Main {\n"
          + "    public static class Facade {\n"
          + "        public int cell(int r) { return r * 2; }\n"
          + "        public String name() { return \"facade\"; }\n"
          + "        public int uncalled(int x) { return x * 5; }\n"
          + "    }\n"
          + "    public static class FacadeImpl extends Facade {\n"
          + "        public String name() { return \"impl\"; }\n"
          + "        public int extra(int x) { return x + 7; }\n"
          + "    }\n"
          + "    public static class Hidden {\n"
          + "        public int secret(int x) { return x - 3; }\n"
          + "        public int deadCode(int x) { return x * 11; }\n"
          + "        public String toString() { return \"hidden\"; }\n"
          + "    }\n"
          + "    public interface Op {\n"
          + "        int apply(int x);\n"
          + "    }\n"
          + "    public static class RareOp implements Op {\n"
          + "        public int apply(int x) { return x * 11; }\n"
          + "    }\n"
          + "    public static abstract class BaseOp implements Op {\n"
          + "    }\n"
          + "    public static class DeepOp extends BaseOp {\n"
          + "        public int apply(int x) { return x * 11; }\n"
          + "    }\n"
          + "    public static abstract class Shape {\n"
          + "        public abstract int area(int x);\n"
          + "    }\n"
          + "    public static class Square extends Shape {\n"
          + "        public int area(int x) { return x * 11; }\n"
          + "    }\n"
          + "    public static class Listed {\n"
          + "        private int base;\n"
          + "        public Listed() { base = helper(1); }\n"
          + "        private int helper(int x) { return x * 11; }\n"
          + "        public int get(int y) { return base + y; }\n"
          + "    }\n"
          + "    public static final class Flags {\n"
          + "        private Flags() { }\n"
          + "        public static int value = seed(3);\n"
          + "        private static int seed(int x) { return x * 11; }\n"
          + "    }\n"
          + "    public static class Cell {\n"
          + "    }\n"
          + "    public static void main(String[] a) {\n"
          + "        Object grid = a.length > 8 ? new Cell[1][1] : null;\n"
          + "        System.out.println(grid == null);\n"
          + "        Object held = a.length > 7 ? (Object) new RareOp() : a.length > 9 ? (Object) new DeepOp() : (Object) new Square();\n"
          + "        System.out.println(held == null ? \"none\" : \"held\");\n"
          + "        Facade f = a.length > 5 ? new FacadeImpl() : new Facade();\n"
          + "        int e = a.length > 6 ? new FacadeImpl().extra(1) : 0;\n"
          + "        System.out.println(f.name() + f.cell(2) + new Hidden().secret(4) + e);\n"
          + "    }\n"
          + "}\n";

    @Test
    void scopedBuildBindsOnlyListedClassesAndTheirOverrides() throws Exception {
        Result r = translate("Main$Facade");
        assertTrue(r.rows.contains("Main_Facade.cell"), r.rows.toString());
        assertTrue(r.rows.contains("Main_Facade.name"), r.rows.toString());
        // supertype closure: Object's methods are callable through a listed class
        assertTrue(r.rows.contains("java_lang_Object.hashCode"), r.rows.toString());
        // an override in an unlisted subclass gets no binding of its own: the walk up
        // from the receiver lands on Facade.name, whose thunk dispatches virtually
        assertFalse(r.rows.contains("Main_FacadeImpl.name"), r.rows.toString());
        assertTrue(r.virtualThunks.contains("Main_Facade_name"), r.virtualThunks.toString());
        assertFalse(r.rows.contains("Main_FacadeImpl.extra"), r.rows.toString());
        // unlisted: the type still resolves, no member is bound
        assertTrue(r.classes.contains("Main_Hidden"), r.classes.toString());
        assertFalse(r.rows.contains("Main_Hidden.secret"), r.rows.toString());
        assertEquals(r.rowCountByClass, r.thunkCountByClass,
                "a thunk must exist for exactly the methods with a sidecar row");
        for (String cls : r.rowCountByClass.keySet()) {
            assertEquals(r.rowIds.get(cls), r.thunkIds.get(cls), "the same methods, each once: " + cls);
        }
    }

    @Test
    void abstractScopedMethodsDispatchToOverridesNothingElseCalls() throws Exception {
        // RareOp.apply and Square.area are never called by the application, only
        // allocated. A macro calling Op.apply or Shape.area on one reaches the
        // declaration's thunk; the override must be in the binary with its body, not
        // culled into a stub, and must not need a binding of its own.
        Result r = translate("Main$Op,Main$Shape");
        assertTrue(r.rows.contains("Main_Op.apply"), r.rows.toString());
        assertTrue(r.rows.contains("Main_Shape.area"), r.rows.toString());
        assertTrue(r.virtualThunks.contains("Main_Op_apply"), r.virtualThunks.toString());
        assertTrue(r.virtualThunks.contains("Main_Shape_area"), r.virtualThunks.toString());
        assertFalse(r.rows.contains("Main_RareOp.apply"), r.rows.toString());
        assertFalse(r.rows.contains("Main_Square.area"), r.rows.toString());
        assertTrue(r.emitted.contains("Main_RareOp_apply___int_R_int"), "override of a scoped interface method culled");
        assertTrue(r.emitted.contains("Main_Square_area___int_R_int"), "override of a scoped abstract method culled");
        // an implementation two levels down, under an abstract class that declares nothing
        assertTrue(r.emitted.contains("Main_DeepOp_apply___int_R_int"), "indirect implementation culled");
        // an abstract scoped method needs a thunk for its row; Shape's other row is its
        // constructor, which an abstract class never gets a thunk for (no __NEW_)
        assertEquals(r.rowCountByClass.get("Main_Op"), r.thunkCountByClass.get("Main_Op"));
        assertEquals(Integer.valueOf(2), r.rowCountByClass.get("Main_Shape"));
        assertEquals(Integer.valueOf(1), r.thunkCountByClass.get("Main_Shape"));
    }

    @Test
    void scopedBuildKeepsTheOptimizerAndRootsBoundMethods() throws Exception {
        Result r = translate("Main$Facade");
        // nothing calls uncalled(): the cull keeps it only because it is bound
        assertTrue(r.rows.contains("Main_Facade.uncalled"), r.rows.toString());
        assertTrue(r.emitted.contains("Main_Facade_uncalled___int_R_int"), "bound method culled");
        // the optimizer is on: an unbound method nothing calls is culled as usual
        assertFalse(r.emitted.contains("Main_Hidden_deadCode___int_R_int"),
                "scoped build must keep the method cull on");
        Result full = translate(null);
        assertTrue(full.emitted.contains("Main_Hidden_deadCode___int_R_int"),
                "a full interp host keeps every method");
    }

    @Test
    void memberFormBindsOnlyTheNamedMembersAndWhereTheyAreInherited() throws Exception {
        Result r = translate("Main$FacadeImpl#cell#name");
        // cell is inherited: bound where it is declared, so a walk up from FacadeImpl finds it
        assertTrue(r.rows.contains("Main_Facade.cell"), r.rows.toString());
        assertTrue(r.rows.contains("Main_FacadeImpl.name"), r.rows.toString());
        assertTrue(r.rows.contains("Main_Facade.name"), r.rows.toString());
        // members not named stay unbound, on the class and on its supertype
        assertFalse(r.rows.contains("Main_FacadeImpl.extra"), r.rows.toString());
        assertFalse(r.rows.contains("Main_Facade.uncalled"), r.rows.toString());
        assertFalse(r.emitted.contains("Main_Facade_uncalled___int_R_int"), "unnamed member pinned");
        assertFalse(r.rows.contains("java_lang_Object.hashCode"), r.rows.toString());
        assertEquals(r.rowCountByClass, r.thunkCountByClass);
    }

    @Test
    void objectMembersDispatchThroughTheReceiversOwnClass() throws Exception {
        // Hidden is out of scope, so its toString has no binding of its own. A macro that
        // holds one as a bare Object reaches Object.toString's thunk, which must dispatch
        // virtually -- calling Object's body would answer "Main$Hidden@1234".
        Result r = translate("java.lang.Object#toString#equals#hashCode,Main$Facade");
        assertFalse(r.rows.contains("Main_Hidden.toString"), r.rows.toString());
        assertTrue(r.rows.contains("java_lang_Object.toString"), r.rows.toString());
        assertTrue(r.objectThunksVirtual.contains("toString"), r.objectThunksVirtual.toString());
        assertTrue(r.objectThunksVirtual.contains("equals"), r.objectThunksVirtual.toString());
        assertTrue(r.objectThunksVirtual.contains("hashCode"), r.objectThunksVirtual.toString());
        assertTrue(r.hiddenToStringInVtable, "Hidden.toString must stay in its vtable slot");
    }

    /// `String.class` and `new String[1]` in a macro name an id of the symbol table; with no
    /// class object behind it the array came out as an `Object[]`.
    @Test
    void everyClassTheTableNamesHasItsClassObject() throws Exception {
        Result r = translate("Main$Facade");
        assertTrue(r.registered.contains("Main_Facade"), r.registered.toString());
        assertTrue(r.registered.contains("Main_Hidden"), "an unlisted class");
        assertTrue(r.registered.contains("java_lang_String"), "and one of the library");
        assertTrue(r.registered.contains("1_java_lang_String"), "and its arrays");
        assertFalse(r.rows.contains("Main_Hidden.secret"), "its members stay unbound");
    }

    @Test
    void fullBuildStillBindsEverything() throws Exception {
        Result r = translate(null);
        assertTrue(r.rows.contains("Main_Hidden.secret"), r.rows.toString());
        assertTrue(r.rows.contains("Main_FacadeImpl.extra"), r.rows.toString());
        // A full build binds every override, so it emits no thunk for an abstract
        // declaration (or an abstract class's constructor); compare concrete classes.
        r.rowCountByClass.keySet().removeIf(k -> k.equals("Main_Op") || k.equals("Main_Shape") || k.equals("Main_BaseOp"));
        r.thunkCountByClass.keySet().removeIf(k -> k.equals("Main_Op") || k.equals("Main_Shape") || k.equals("Main_BaseOp"));
        // Flags has a static initializer: a debugger's stack names it, and nothing calls it.
        assertTrue(r.rowCountByClass.remove("Main_Flags") == r.thunkCountByClass.remove("Main_Flags") + 1);
        assertEquals(r.rowCountByClass, r.thunkCountByClass);
    }

    private static final class Result {
        final Set<String> classes = new HashSet<>();
        /// Classes and arrays whose class object is registered: `Main_Hidden`, `1_Main_Hidden`.
        final Set<String> registered = new HashSet<>();
        final Set<String> rows = new HashSet<>();
        final Map<String, Integer> rowCountByClass = new HashMap<>();
        final Map<String, Integer> thunkCountByClass = new HashMap<>();
        /// Function names defined with a body in the generated C.
        final Set<String> emitted = new HashSet<>();
        /// Object members whose invoke thunk calls the virtual_ (vtable) entry point.
        final Set<String> objectThunksVirtual = new HashSet<>();
        /// Main_ methods (Class_method, no signature) some invoke thunk calls through virtual_.
        final Set<String> virtualThunks = new HashSet<>();
        boolean hiddenToStringInVtable;
        /// Method ids by class, sorted, of the table's rows and of the registered thunks.
        final Map<String, List<Integer>> rowIds = new HashMap<>();
        final Map<String, List<Integer>> thunkIds = new HashMap<>();
    }

    private Result translate(String scope) throws Exception {
        CompilerHelper.CompilerConfig config = CompilerHelper.getAvailableCompilers("1.8").get(0);
        Path sourceDir = Files.createTempDirectory("interp-scope-src");
        Path classesDir = Files.createTempDirectory("interp-scope-classes");
        Path outputDir = Files.createTempDirectory("interp-scope-out");
        Files.write(sourceDir.resolve("Main.java"), APP.getBytes(StandardCharsets.UTF_8));
        Path javaApiDir = Files.createTempDirectory("interp-scope-api");
        CompilerHelper.compileJavaAPI(javaApiDir, config);
        List<String> args = new ArrayList<>(Arrays.asList(
                "-source", config.targetVersion, "-target", config.targetVersion));
        args.add(CompilerHelper.useClasspath(config) ? "-classpath" : "-bootclasspath");
        args.add(javaApiDir.toString());
        args.addAll(Arrays.asList("-d", classesDir.toString(),
                sourceDir.resolve("Main.java").toString()));
        if (CompilerHelper.compile(config.jdkHome, args) != 0) {
            throw new IllegalStateException("fixture did not compile: "
                    + CompilerHelper.getLastErrorLog());
        }
        CompilerHelper.copyDirectory(javaApiDir, classesDir);

        String[] keys = {"cn1.interpHost", "cn1.interpHostClasses", "cn1.onDeviceDebug"};
        String[] prev = new String[keys.length];
        for (int i = 0; i < keys.length; i++) {
            prev[i] = System.getProperty(keys[i]);
        }
        if (scope == null) {
            System.setProperty("cn1.interpHost", "true");
            System.clearProperty("cn1.interpHostClasses");
        } else {
            System.clearProperty("cn1.interpHost");
            System.setProperty("cn1.interpHostClasses", scope);
        }
        System.clearProperty("cn1.onDeviceDebug");
        try {
            CleanTargetIntegrationTest.runTranslator(classesDir, outputDir, "InterpScopeApp");
        } finally {
            for (int i = 0; i < keys.length; i++) {
                if (prev[i] == null) {
                    System.clearProperty(keys[i]);
                } else {
                    System.setProperty(keys[i], prev[i]);
                }
            }
        }

        Result r = new Result();
        Map<Integer, String> ids = new HashMap<>();
        String table = readSymbolTable(outputDir);
        for (String line : table.split("\n")) {
            String[] p = line.split("\t", -1);
            if ("class".equals(p[0]) && p.length >= 3) {
                ids.put(Integer.parseInt(p[1]), p[2]);
                r.classes.add(p[2]);
            }
        }
        for (String line : table.split("\n")) {
            String[] p = line.split("\t", -1);
            if ("method".equals(p[0]) && p.length >= 4) {
                String cls = ids.get(Integer.parseInt(p[2]));
                r.rows.add(cls + "." + p[3]);
                r.rowCountByClass.merge(cls, 1, Integer::sum);
                r.rowIds.computeIfAbsent(cls, k -> new ArrayList<>()).add(Integer.valueOf(p[1]));
            }
        }
        Pattern reg = Pattern.compile(
                "__cn1_dbg_register_invoke_thunks_(\\w+)\\(void\\) \\{([^}]*)\\}");
        List<Path> sources = Files.walk(outputDir)
                .filter(p -> p.toString().endsWith(".c") || p.toString().endsWith(".m"))
                .collect(Collectors.toList());
        for (Path c : sources) {
            String src = new String(Files.readAllBytes(c), StandardCharsets.UTF_8);
            Matcher def = Pattern.compile("\\b(Main_\\w+)\\(CODENAME_ONE_THREAD_STATE[^;{]*\\)\\s*\\{(.*?)\\n\\}", Pattern.DOTALL).matcher(src);
            while (def.find()) {
                // a culled method keeps a stub that returns 0; only a real body multiplies
                if (def.group(2).contains("11") || def.group(2).contains("5")) {
                    r.emitted.add(def.group(1));
                }
            }
            for (String om : new String[] {"toString", "equals", "hashCode"}) {
                int at = src.indexOf("virtual_java_lang_Object_" + om + "__");
                while (at >= 0) {
                    int semi = src.indexOf(';', at);
                    if (src.substring(at, semi < 0 ? src.length() : semi).contains("(threadStateData, thisObj")) {
                        r.objectThunksVirtual.add(om);
                        break;
                    }
                    at = src.indexOf("virtual_java_lang_Object_" + om + "__", at + 1);
                }
            }
            Matcher vt = Pattern.compile("virtual_(Main_[A-Za-z]+_[a-z]+)__\\w*\\(threadStateData, thisObj").matcher(src);
            while (vt.find()) {
                r.virtualThunks.add(vt.group(1));
            }
            if (src.contains("&Main_Hidden_toString___R_java_lang_String")) {
                r.hiddenToStringInVtable = true;
            }
            Matcher cr = Pattern.compile("cn1_debugger_register_class\\((?:cn1_class_id_|cn1_array_)(\\w+),").matcher(src);
            while (cr.find()) {
                r.registered.add(cr.group(1).replaceFirst("^(\\d)_id_", "$1_"));
            }
            Matcher m = reg.matcher(src);
            while (m.find()) {
                int n = m.group(2).split("cn1_debugger_register_invoke_thunk\\(", -1).length - 1;
                if (n > 0) {
                    r.thunkCountByClass.merge(m.group(1), n, Integer::sum);
                    Matcher id = Pattern.compile("cn1_debugger_register_invoke_thunk\\((\\d+),").matcher(m.group(2));
                    while (id.find()) {
                        r.thunkIds.computeIfAbsent(m.group(1), k -> new ArrayList<>()).add(Integer.valueOf(id.group(1)));
                    }
                }
            }
        }
        r.rowIds.values().forEach(java.util.Collections::sort);
        r.thunkIds.values().forEach(java.util.Collections::sort);
        // Compare the fixture's own classes: JavaAPI natives and abstracts follow other rules.
        r.rowCountByClass.keySet().removeIf(k -> !k.startsWith("Main_"));
        r.thunkCountByClass.keySet().removeIf(k -> !k.startsWith("Main_"));
        return r;
    }

    private static String readSymbolTable(Path outputDir) throws Exception {
        Path symbols = Files.walk(outputDir)
                .filter(p -> p.getFileName().toString().equals("cn1_debug_symbols.c"))
                .findFirst()
                .orElseThrow(() -> new IllegalStateException("no cn1_debug_symbols.c"));
        String c = new String(Files.readAllBytes(symbols), StandardCharsets.UTF_8);
        int start = c.indexOf('{', c.indexOf("cn1_debug_symbols_gz[]"));
        int end = c.indexOf("};", start);
        ByteArrayOutputStream raw = new ByteArrayOutputStream();
        Matcher m = Pattern.compile("0x([0-9a-fA-F]{2})").matcher(c.substring(start, end));
        while (m.find()) {
            raw.write(Integer.parseInt(m.group(1), 16));
        }
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        try (InputStream gz = new GZIPInputStream(new ByteArrayInputStream(raw.toByteArray()))) {
            byte[] buf = new byte[8192];
            int n;
            while ((n = gz.read(buf)) > 0) {
                out.write(buf, 0, n);
            }
        }
        return new String(out.toByteArray(), StandardCharsets.UTF_8);
    }

    /// Nothing in the program names Listed: it is there for the interpreter alone, which
    /// creates one through its constructor's thunk.
    @Test
    void aClassOnlyTheListNamesIsKeptWithWhatItsConstructorCalls() throws Exception {
        Result r = translate("Main$Listed");
        assertTrue(r.rows.contains("Main_Listed.get"), r.classes.toString());
        assertTrue(r.emitted.contains("Main_Listed_helper___int_R_int"), "a private method the constructor calls");
        assertEquals(r.rowIds.get("Main_Listed"), r.thunkIds.get("Main_Listed"));
    }

    @Test
    void aListedMemberOfAClassWithNativesIsBound() throws Exception {
        Result r = translate("java.io.File#getPath");
        assertTrue(r.rows.contains("java_io_File.getPath"), r.rows.toString());
        assertEquals(r.rowIds.get("java_io_File"), r.thunkIds.get("java_io_File"));
    }

    /// Cell is used only as Cell[][], whose elements are Cell[].
    @Test
    void theElementClassOfADeeperArrayIsRegistered() throws Exception {
        Result r = translate("Main$Facade");
        assertTrue(r.registered.contains("2_Main_Cell"), r.registered.toString());
        assertTrue(r.registered.contains("1_Main_Cell"), r.registered.toString());
    }

    /// Nothing creates Flags, and only the interpreter reads its field: the initializer that
    /// sets it stays.
    @Test
    void theStaticsOfAListedClassAreInitialized() throws Exception {
        Result r = translate("Main$Flags");
        assertTrue(r.emitted.contains("Main_Flags_seed___int_R_int"), r.emitted.toString());
    }
}
