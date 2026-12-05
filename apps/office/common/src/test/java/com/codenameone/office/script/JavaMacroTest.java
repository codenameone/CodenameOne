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

    private OfficeScripting host(PartKind kind, String part) throws Exception {
        EditorTools.Current c = new EditorTools.Current();
        c.set(PartEditors.open(kind, kind.empty()), part);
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
}
