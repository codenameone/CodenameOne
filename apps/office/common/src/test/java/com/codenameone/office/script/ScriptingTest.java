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
import com.codename1.testing.junit.CodenameOneTest;
import com.codenameone.office.edit.EditorTools;
import com.codenameone.office.edit.MacroRecorder;
import com.codenameone.office.edit.PartEditor;
import com.codenameone.office.edit.PartEditors;
import com.codenameone.office.model.OfficeFile;
import com.codenameone.office.model.PartKind;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

@CodenameOneTest
public class ScriptingTest {
    private PartEditor sheet;
    private List<Tool> tools;

    private OfficeScripting host() throws Exception {
        EditorTools.Current c = new EditorTools.Current();
        sheet = PartEditors.open(PartKind.SHEET, PartKind.SHEET.empty());
        c.set(sheet, "S");
        tools = EditorTools.create(c);
        return new OfficeScripting(tools);
    }

    private String read(String range) throws Exception {
        for (Tool t : tools) {
            if (t.getName().equals("sheet_read")) {
                return t.invoke("{\"range\":\"" + range + "\"}");
            }
        }
        throw new AssertionError();
    }

    @Test
    public void javascriptAndPythonDriveTheSheet() throws Exception {
        OfficeScripting h = host();
        assertEquals("", h.run("a.js", "for (var i = 1; i <= 3; i++) office.setCell('A' + i, i * 10);"));
        assertEquals("60\n", h.run("b.py", "total = sum([office.cell('A' + str(i)) for i in range(1, 4)])\nprint(int(total))"));
        assertTrue(read("A3").contains("30"), read("A3"));
    }

    @Test
    public void scriptsDefineSheetFunctions() throws Exception {
        OfficeScripting h = host();
        h.run("f.js", "office.defineFunction('double', x => x * 2);"
                + "office.defineFunction('width', r => r[0].length);");
        assertTrue(h.hasSheetFunctions());
        EditorTools.installFunctions(sheet, h.sheetFunctions());
        h.run("g.js", "office.setCell('A1', 21); office.setCell('B1', '=DOUBLE(A1)');"
                + "office.setCell('C1', '=WIDTH(A1:B1)');");
        String cells = read("B1:C1");
        assertTrue(cells.contains("=DOUBLE(A1)"), cells);
        assertEquals("42 2\n", h.run("v.js", "print(office.cell('B1') + ' ' + office.cell('C1'))"));
    }

    @Test
    public void errorsReportTheLineAndLoopsStop() throws Exception {
        OfficeScripting h = host();
        assertTrue(h.run("e.js", "var a = 1;\nnope();").startsWith("Error on line 2"), h.run("e.js", "var a = 1;\nnope();"));
        assertTrue(h.run("l.js", "while (true) {}").startsWith("Error"));
    }

    @Test
    public void recorderReplaysEdits() throws Exception {
        OfficeScripting h = host();
        MacroRecorder r = MacroRecorder.start(sheet);
        h.run("x.js", "office.setCell('B2', 7); office.setCell('C2', '=B2+1');");
        String macro = r.stop();
        assertTrue(macro.contains("office.setCell(\"B2\", \"7\");"), macro);
        assertTrue(macro.contains("office.setCell(\"C2\", \"=B2+1\");"), macro);
        OfficeScripting fresh = host();
        assertEquals("", fresh.run("recorded.js", macro));
        assertTrue(read("C2").contains("=B2+1"));
    }

    @Test
    public void macrosTravelInTheFile() throws Exception {
        OfficeFile f = new OfficeFile(PartKind.SHEET, "Book");
        f.putMacro("totals.py", "print(1)");
        OfficeFile back = OfficeFile.read(f.toBytes());
        assertEquals("print(1)", back.getMacros().get("totals.py"));
        assertEquals(false, OfficeFile.isMacroName("../x.js"));
    }

    @Test
    public void aFailingRunNamesItsLineAndASuccessfulOneClearsIt() throws Exception {
        OfficeScripting h = host();
        h.run("bad.js", "var a = 1;\nvar b = 2;\nnope();");
        assertEquals(3, h.getErrorLine());
        assertTrue(h.getErrorMessage() != null);
        h.run("good.js", "var a = 1;");
        assertEquals(0, h.getErrorLine());
        assertEquals(null, h.getErrorMessage());
    }

    @Test
    public void runReachesTheCommandsTool() throws Exception {
        OfficeScripting h = host();
        // no command set is attached here, so the tool answers that nothing is open
        assertTrue(h.run("r.js", "print(office.run('edit.undo'));").startsWith("No file is open"));
    }

    @Test
    public void theConsoleCompletesOfficeFunctionsAndPicksTheLanguage() {
        List<com.codename1.ui.CodeCompletion> c = ScriptConsole.complete("a.js", "office.set", 10);
        assertEquals(1, c.size());
        assertEquals("setCell(", c.get(0).getInsertText());
        assertEquals(OfficeScripting.API.length, ScriptConsole.complete("a.py", "x = office.", 11).size());
        assertEquals("office", ScriptConsole.complete("a.js", "offic", 5).get(0).getInsertText());
        assertEquals("python", ScriptConsole.language("a.py"));
        assertEquals("javascript", ScriptConsole.language("a.js"));
        assertTrue(ScriptConsole.starter("a.py").contains("print(office.cell"));
        com.codenameone.office.model.OfficeFile f = new com.codenameone.office.model.OfficeFile(PartKind.SHEET, "t");
        f.putMacro("macro.js", "1");
        assertEquals("macro2.js", ScriptConsole.freeName(f));
    }
}
