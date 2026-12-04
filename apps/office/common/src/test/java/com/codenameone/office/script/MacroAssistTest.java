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

import com.codename1.testing.junit.CodenameOneTest;
import com.codename1.ui.CodeCompletion;
import com.codename1.ui.CodeDiagnostic;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

@CodenameOneTest
public class MacroAssistTest {
    private static boolean offers(List<CodeCompletion> l, String insert) {
        for (CodeCompletion c : l) {
            if (c.getInsertText().equals(insert)) {
                return true;
            }
        }
        return false;
    }

    @Test
    public void completesTheOfficeApiKeywordsAndLocals() {
        List<CodeCompletion> api = MacroAssist.complete(false, "office.se", 9);
        assertEquals(1, api.size());
        assertEquals("setCell(", api.get(0).getInsertText());
        assertEquals("function", api.get(0).getType());
        assertTrue(api.get(0).getDetail().contains("formula"));
        String js = "var total = 1;\ntot";
        assertTrue(offers(MacroAssist.complete(false, js, js.length()), "total"), "a name the macro declared");
        assertTrue(offers(MacroAssist.complete(false, "ret", 3), "return"));
        assertTrue(offers(MacroAssist.complete(true, "el", 2), "elif"));
        assertFalse(offers(MacroAssist.complete(false, "el", 2), "elif"), "Python keywords only in Python");
    }

    @Test
    public void hoverAndSignatureHelpComeFromTheApiReference() {
        String js = "office.setCell(\"A1\", 1);";
        String doc = MacroAssist.hoverDoc(js, 9);
        assertTrue(doc != null && doc.startsWith("office.setCell(") && doc.contains("\n"), doc);
        assertTrue(MacroAssist.hoverDoc(js, 2).startsWith("office\n"));
        assertEquals(null, MacroAssist.hoverDoc("var setCell = 1;", 6), "only office's own calls");
        String sig = MacroAssist.signatureHelp(js, 16);
        assertTrue(sig != null && sig.startsWith("office.setCell("), sig);
        assertEquals(null, MacroAssist.signatureHelp(js, js.length()), "past the call");
        assertEquals(null, MacroAssist.signatureHelp("print(", 6));
        String brief = ScriptConsole.askSelectionBrief("a.js", js, "office.setCell");
        assertTrue(brief.startsWith("Focus on") && brief.contains(MacroGuidelines.TEXT), brief);
        assertEquals(ScriptConsole.askBrief("a.js", js), ScriptConsole.askSelectionBrief("a.js", js, ""));
    }

    @Test
    public void syntaxErrorsAreMarkedOnTheirLine() {
        assertTrue(MacroAssist.diagnose(false, "var a = 1;\nprint(a);\n").isEmpty());
        List<CodeDiagnostic> js = MacroAssist.diagnose(false, "var a = 1;\nvar b = (;\nprint(b);\n");
        assertEquals(1, js.size());
        assertEquals(2, js.get(0).getLine());
        assertEquals(CodeDiagnostic.ERROR, js.get(0).getSeverity());
        assertEquals(11, js.get(0).getEndColumn());
        assertEquals(10, js.get(0).getColumn(), "the parser names the column, not just the line");
        assertTrue(MacroAssist.diagnose(true, "x = 1\nif x:\n    print(x)\n").isEmpty());
        List<CodeDiagnostic> py = MacroAssist.diagnose(true, "x = 1\nif x\n    print(x)\n");
        assertEquals(1, py.size());
        assertEquals(2, py.get(0).getLine());
        assertEquals(5, py.get(0).getColumn(), "the missing ':' is marked where the line ends");
        assertEquals(2, py.get(0).getEndLine());
    }

    @Test
    public void enableAndDisableRoundTrip() {
        String src = "print(1)\n";
        String off = ScriptConsole.toggle("a.py", src);
        assertTrue(MacroGuidelines.isDisabled(off));
        assertTrue(off.startsWith("# "));
        assertEquals(CodeDiagnostic.INFO, MacroAssist.diagnose(true, off).get(0).getSeverity());
        String on = ScriptConsole.toggle("a.py", off);
        assertFalse(MacroGuidelines.isDisabled(on));
        assertEquals(src, on);
        assertEquals("x", MacroGuidelines.enable(MacroGuidelines.disable("x", false)));
        assertTrue(ScriptConsole.askBrief("a.js", "office.read()").contains(MacroGuidelines.TEXT));
    }
}
