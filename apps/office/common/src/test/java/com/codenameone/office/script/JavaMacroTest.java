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

import com.codename1.ai.Tool;
import com.codename1.impl.interp.InterpPlatform;
import com.codename1.impl.javase.InterpJavaSELinker;
import com.codename1.testing.junit.CodenameOneTest;
import com.codenameone.office.edit.EditorTools;
import com.codenameone.office.edit.PartEditors;
import com.codenameone.office.model.PartKind;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

@CodenameOneTest
public class JavaMacroTest {
    private List<Tool> tools;

    @BeforeEach
    public void linker() {
        if (!InterpPlatform.isAvailable()) {
            InterpPlatform.register(new InterpJavaSELinker());
        }
    }

    private com.codenameone.office.edit.PartEditor editor;

    private OfficeScripting host(PartKind kind, String part) throws Exception {
        EditorTools.Current c = new EditorTools.Current();
        editor = PartEditors.open(kind, kind.empty());
        c.set(editor, part);
        tools = EditorTools.create(c);
        return new OfficeScripting(tools);
    }

    private String tool(String name, String json) throws Exception {
        for (Tool t : tools) {
            if (t.getName().equals(name)) {
                return t.invoke(json);
            }
        }
        throw new AssertionError(name);
    }

    @Test
    public void javaMacroReadsAndWritesCells() throws Exception {
        OfficeScripting h = host(PartKind.SHEET, "S");
        String out = h.run("fill.java",
                "List<Integer> xs = new ArrayList<Integer>();\n"
                + "for (int i = 1; i <= 3; i++) { xs.add(i * 10); office.setCell(\"A\" + i, xs.get(i - 1)); }\n"
                + "double total = 0;\n"
                + "for (int i = 1; i <= 3; i++) { total += ((Double) office.cell(\"A\" + i)).doubleValue(); }\n"
                + "Map<String, Integer> m = new HashMap<String, Integer>();\n"
                + "m.put(\"k\", (int) total);\n"
                + "StringBuilder sb = new StringBuilder().append(\"sum=\").append(m.get(\"k\"));\n"
                + "office.print(sb.toString() + \" max=\" + Math.max(3, 7) + \" \" + \"Abc\".toUpperCase());\n");
        assertEquals("sum=60 max=7 ABC\n", out);
        assertTrue(tool("sheet_read", "{\"range\":\"A3\"}").contains("30"));
    }

    @Test
    public void javaMacroWritesDocumentText() throws Exception {
        OfficeScripting h = host(PartKind.DOCUMENT, "D");
        assertEquals("", h.run("doc.java", "office.append(\"Hello from Java\");"));
        assertTrue(tool("document_read", "{}").contains("Hello from Java"));
    }

    @Test
    public void compileErrorHasExactRange() {
        List<JavaMacros.Problem> ps = JavaMacros.check("int a = 1;\nint b = undefinedName + a;\n");
        assertFalse(ps.isEmpty());
        JavaMacros.Problem p = ps.get(0);
        assertEquals(2, p.line, p.toString());
        assertEquals(9, p.column, p.toString());
        assertEquals(9 + "undefinedName".length(), p.endColumn, p.toString());
    }

    @Test
    public void editorMarksJavaErrors() {
        assertTrue(com.codenameone.office.model.OfficeFile.isMacroName("total.java"));
        List<com.codename1.ui.CodeDiagnostic> ds = MacroAssist.diagnose("m.java", "java.io.File f = null;\n");
        assertFalse(ds.isEmpty());
        assertTrue(MacroAssist.diagnose("m.java", "office.print(1);").isEmpty());
    }

    @Test
    public void iosInterpHostScopeIsRenderedFromTheMacroApi() throws Exception {
        // JavaMacros.API is the single source; the iOS build hint must be its rendering,
        // or the device binds a different surface than the desktop admits.
        java.util.Properties p = new java.util.Properties();
        try (java.io.InputStream in = java.nio.file.Files.newInputStream(
                java.nio.file.Paths.get("codenameone_settings.properties"))) {
            p.load(in);
        }
        assertEquals(JavaMacros.iosInterpHostClasses(), p.getProperty("codename1.arg.ios.interpHostClasses"),
                "regenerate codename1.arg.ios.interpHostClasses from JavaMacros.iosInterpHostClasses()");
    }

    @Test
    public void membersOutsideTheApiAreRefused() {
        assertTrue(JavaMacros.isMemberAllowed("java/util/ArrayList", "add"));
        assertTrue(JavaMacros.isMemberAllowed("java/util/ArrayList", "<init>"));
        assertTrue(JavaMacros.isMemberAllowed("office/Office", "anything"));
        assertTrue(JavaMacros.isMemberAllowed("java/util/function/Function", "apply"));
        assertTrue(JavaMacros.isMemberAllowed("java/util/BitSet", "toString") == JavaMacros.isAllowed("java/util/BitSet"));
        assertFalse(JavaMacros.isMemberAllowed("java/util/ArrayList", "trimToSize"));
        assertFalse(JavaMacros.isMemberAllowed("java/lang/String", "getBytes"));
        assertFalse(JavaMacros.isAllowed("java/util/Timer"));
        assertFalse(JavaMacros.isAllowed("java/util/concurrent/Executors"));
        assertThrows(IllegalStateException.class,
                () -> JavaMacros.MacroLinker.checkMember("java/util/ArrayList", "trimToSize"));
    }

    @Test
    public void disallowedClassesDoNotCompile() {
        assertFalse(JavaMacros.check("java.io.File f = new java.io.File(\"x\");").isEmpty());
        assertFalse(JavaMacros.check("com.codename1.ui.Display.getInstance();").isEmpty());
        assertFalse(JavaMacros.check("System.exit(0);").isEmpty());
        assertFalse(JavaMacros.check("Object c = \"a\".getClass().getName();").isEmpty());
        assertTrue(JavaMacros.check("office.print(Integer.parseInt(\"4\") + 1);").isEmpty());
    }

    @Test
    public void runtimeGuardRefusesOtherClasses() throws Throwable {
        JavaMacros.MacroLinker guard = new JavaMacros.MacroLinker(InterpPlatform.getLinker());
        assertThrows(IllegalStateException.class, () -> guard.findClass("java/io/File"));
        assertThrows(IllegalStateException.class,
                () -> guard.invokeStatic("com/codename1/ui/Display", "getInstance", "()Lcom/codename1/ui/Display;",
                        new Object[0]));
        assertThrows(IllegalStateException.class,
                () -> guard.invokeStatic("java/lang/System", "exit", "(I)V", new Object[] {Integer.valueOf(0)}));
        assertThrows(IllegalStateException.class, () -> guard.newArray("Ljava/io/File;", 1));
        assertNotNull(guard.findClass("java/util/ArrayList"));
    }

    @Test
    public void javaMacroErrorsCarryTheirLine() throws Exception {
        OfficeScripting h = host(PartKind.SHEET, "S");
        String out = h.run("bad.java", "int a = 1;\nint b = nope;\n");
        assertTrue(out.startsWith("Error on line 2"), out);
        assertEquals(2, h.getErrorLine());
    }

    @Test
    public void debuggerStopsAtJavaBreakpointsAndSteps() throws Exception {
        OfficeScripting h = host(PartKind.DOCUMENT, "D");
        final com.codename1.script.ScriptDebugger d = new com.codename1.script.ScriptDebugger();
        d.setBreakpoint(2);
        final List<String> seen = new java.util.ArrayList<String>();
        d.setListener((dbg, line) -> {
            seen.add(line + ":" + dbg.getFrameCount() + ":" + dbg.getVariables(0, false).values());
            return seen.size() < 3 ? com.codename1.script.ScriptDebugger.STEP_OVER
                    : com.codename1.script.ScriptDebugger.CONTINUE;
        });
        assertEquals("", h.run("dbg.java", "int a = 41;\nint b = a + 1;\nint c = b * 2;\noffice.append(\"x\" + c);\n", null, d));
        assertEquals(3, seen.size(), seen.toString());
        assertTrue(seen.get(0).startsWith("2:1:"), seen.toString());
        assertTrue(seen.get(0).contains("41"), seen.toString());
        assertTrue(seen.get(1).startsWith("3:"), seen.toString());
        assertTrue(seen.get(2).startsWith("4:"), seen.toString());
    }

    @Test
    public void debuggerStopEndsTheJavaMacro() throws Exception {
        OfficeScripting h = host(PartKind.DOCUMENT, "D");
        com.codename1.script.ScriptDebugger d = new com.codename1.script.ScriptDebugger();
        d.setBreakpoint(2);
        d.setListener((dbg, line) -> com.codename1.script.ScriptDebugger.STOP);
        String out = h.run("stop.java", "office.append(\"a\");\noffice.append(\"b\");\n", null, d);
        assertTrue(out.contains("stopped by the debugger"), out);
    }

    @Test
    public void stepBudgetStopsARunawayMacroOffTheEventThread() throws Exception {
        long old = JavaMacros.stepBudget;
        JavaMacros.stepBudget = 5000;
        try {
            final OfficeScripting h = host(PartKind.DOCUMENT, "D");
            final String[] r = new String[1];
            Thread t = new Thread(() -> r[0] = h.run("loop.java", "long n = 0; while (true) { n++; }", null, null));
            t.start();
            t.join(20000);
            assertFalse(t.isAlive(), "runaway macro was not stopped");
            assertNotNull(r[0]);
            assertTrue(r[0].contains("steps"), r[0]);
        } finally {
            JavaMacros.stepBudget = old;
        }
    }

    @Test
    public void completionOffersStubMembers() {
        assertTrue(labels("office.").contains("append()"), labels("office.").toString());
        assertTrue(labels("String s = null;\ns.").contains("length()"));
        assertTrue(labels("var xs = new ArrayList<String>();\nxs.").contains("add()"));
        assertTrue(labels("List<String> xs = null;\nxs.").contains("size()"));
        assertTrue(labels("var s = \"a\";\ns.tri").contains("trim()"));
    }

    @Test
    public void lambdasSortAndCallFunctionalInterfaces() throws Exception {
        OfficeScripting h = host(PartKind.DOCUMENT, "D");
        String out = h.run("lam.java",
                "List<String> xs = new ArrayList<String>(Arrays.asList(\"pear\", \"fig\", \"banana\"));\n"
                + "xs.sort((a, b) -> a.length() - b.length());\n"
                + "java.util.function.Function<Integer, Integer> sq = x -> x * x;\n"
                + "Runnable r = () -> office.print(\"ran\");\n"
                + "r.run();\n"
                + "xs.removeIf(s -> s.startsWith(\"p\"));\n"
                + "office.print(xs + \" \" + sq.apply(7));\n");
        assertEquals("ran\n[fig, banana] 49\n", out);
    }

    @Test
    public void primitiveFunctionalInterfacesWork() throws Exception {
        OfficeScripting h = host(PartKind.DOCUMENT, "D");
        String out = h.run("prim.java",
                "List<String> xs = new ArrayList<String>(Arrays.asList(\"pear\", \"fig\", \"banana\"));\n"
                + "xs.sort(Comparator.comparingInt(s -> s.length()));\n"
                + "java.util.function.IntPredicate even = n -> n % 2 == 0;\n"
                + "java.util.function.IntUnaryOperator twice = n -> n * 2;\n"
                + "java.util.function.IntBinaryOperator add = (a, b) -> a + b;\n"
                + "java.util.function.IntFunction<String> star = n -> \"*\" + n;\n"
                + "java.util.function.ToDoubleFunction<String> half = s -> s.length() / 2.0;\n"
                + "office.print(xs + \" \" + even.test(4) + \" \" + twice.applyAsInt(5) + \" \"\n"
                + "    + add.applyAsInt(2, 3) + \" \" + star.apply(1) + \" \" + half.applyAsDouble(\"abc\"));\n");
        assertEquals("[fig, pear, banana] true 10 5 *1 1.5\n", out);
    }

    @Test
    public void javaMacroDefinesASheetFunction() throws Exception {
        OfficeScripting h = host(PartKind.SHEET, "S");
        assertEquals("", h.run("f.java",
                "office.defineFunction(\"TWICE\", args -> ((Number) args[0]).doubleValue() * 2);\n"));
        assertTrue(h.hasSheetFunctions());
        EditorTools.installFunctions(editor, h.sheetFunctions());
        h.run("g.js", "office.setCell('A1', 21); office.setCell('B1', '=TWICE(A1)');");
        assertEquals("42\n", h.run("v.js", "print(office.cell('B1'))"));
    }

    @Test
    public void otherLibraryInterfacesAreStillRefused() throws Exception {
        OfficeScripting h = host(PartKind.DOCUMENT, "D");
        String out = h.run("it.java",
                "Iterator<String> it = new Iterator<String>() {\n"
                + "  public boolean hasNext() { return false; }\n"
                + "  public String next() { return null; }\n"
                + "};\noffice.print(it.hasNext());\n");
        assertTrue(out.contains("cannot extend or implement"), out);
    }

    @Test
    public void debuggerShowsVariableNamesAndFloatingPointValues() throws Exception {
        OfficeScripting h = host(PartKind.DOCUMENT, "D");
        com.codename1.script.ScriptDebugger d = new com.codename1.script.ScriptDebugger();
        d.setBreakpoint(4);
        final List<String> seen = new java.util.ArrayList<String>();
        d.setListener((dbg, line) -> {
            seen.add(String.valueOf(dbg.getVariables(0, false)));
            return com.codename1.script.ScriptDebugger.CONTINUE;
        });
        assertEquals("", h.run("vars.java",
                "int count = 3;\ndouble ratio = 2.5;\nfloat f = 1.25f;\noffice.append(\"x\" + count);\n", null, d));
        assertEquals(1, seen.size(), seen.toString());
        String v = seen.get(0);
        assertTrue(v.contains("count=3"), v);
        assertTrue(v.contains("ratio=2.5"), v);
        assertTrue(v.contains("f=1.25"), v);
        assertFalse(v.contains("slot"), v);
    }

    @Test
    public void javaTestMacroReportsEachCase() throws Exception {
        assertTrue(MacroTests.isTestName("sheet.test.java"));
        String src = "test(\"writes\", () -> {\n"
                + "  office.setCell(\"A1\", 4);\n"
                + "  assertEqual(office.cell(\"A1\"), 4);\n"
                + "});\n"
                + "test(\"fresh document\", () -> expect(\"\".equals(office.cell(\"A1\")), \"A1 leaked\"));\n"
                + "test(\"fails\", () -> assertEqual(1 + 1, 3));\n";
        List<MacroTests.Result> r = MacroTests.run(PartKind.SHEET, "sheet.test.java", src);
        assertEquals(3, r.size(), r.toString());
        assertTrue(r.get(0).isPassed(), r.toString());
        assertTrue(r.get(1).isPassed(), r.toString());
        assertFalse(r.get(2).isPassed(), r.toString());
        assertTrue(r.get(2).getMessage().contains("expected 3 but got 2"), r.toString());
        List<MacroTests.Result> bad = MacroTests.run(PartKind.SHEET, "b.test.java", "int x = nope;\n");
        assertEquals(1, bad.size());
        assertFalse(bad.get(0).isPassed());
    }

    @Test
    public void signedOnlyPolicyCoversJavaMacros() throws Exception {
        String[] org = MacroSigning.generateKeyPair();
        com.codenameone.office.server.OrgPolicy.set(new com.codenameone.office.api.PolicyDto("Acme", "", "", "",
                "", "", "open", "", true, "signed", "local", "", false, 0, false, "", org[0]));
        try {
            OfficeScripting h = host(PartKind.DOCUMENT, "D");
            String src = "office.print(\"ran\");";
            assertTrue(h.run("m.java", src, null).contains("not signed"));
            assertEquals("ran\n", h.run("m.java", src, MacroSigning.sign(org[1], "m.java", src)));
            assertTrue(h.run("m.java", src + "\noffice.print(1);", MacroSigning.sign(org[1], "m.java", src))
                    .contains("not valid"));
        } finally {
            com.codenameone.office.server.OrgPolicy.set(null);
        }
    }

    private static List<String> labels(String code) {
        List<String> out = new java.util.ArrayList<String>();
        for (com.codename1.ui.CodeCompletion c : JavaMacroAssist.complete(code, code.length())) {
            out.add(c.getDisplayText());
        }
        return out;
    }
}
