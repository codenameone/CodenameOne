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

import com.codename1.script.ScriptDebugger;
import com.codename1.testing.junit.CodenameOneTest;
import com.codename1.ui.CodeCompletion;
import com.codenameone.office.model.PartKind;

import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/// The macro IDE: debugging a macro against the office API, type-inferred completion and
/// the test runner.
@CodenameOneTest
public class MacroIdeTest {
    private static List<String> labels(boolean py, String code) {
        List<String> out = new ArrayList<String>();
        for (CodeCompletion c : MacroAssist.complete(py, code, code.length())) {
            out.add(c.getDisplayText());
        }
        return out;
    }

    @Test
    public void completionInfersTypesOfLocals() {
        List<String> js = labels(false, "var s = office.read();\nvar t = s;\nt.to");
        assertTrue(js.contains("toUpperCase()"), js.toString());
        assertFalse(js.contains("push()"));
        List<String> list = labels(false, "let rows = [1, 2];\nrows.p");
        assertTrue(list.contains("push()") && list.contains("pop()"), list.toString());
        List<String> cell = labels(false, "const v = office.cell('A1');\nv.");
        assertTrue(cell.contains("toFixed()") && cell.contains("trim()"), cell.toString());
        List<String> py = labels(true, "d = {}\nd.it");
        assertEquals("[items()]", py.toString());
        List<String> pys = labels(true, "doc = office.read()\ndoc.up");
        assertEquals("[upper()]", pys.toString());
        assertTrue(labels(false, "unknown.").isEmpty());
    }

    @Test
    public void debuggerStepsAMacroAgainstTheOfficeApi() throws Exception {
        OfficeScripting host = MacroTests.scratchHost(PartKind.SHEET);
        String src = "office.setCell('A1', 4);\n"
                + "var v = office.cell('A1');\n"
                + "var w = v * 2;\n"
                + "print(w);\n";
        ScriptDebugger d = new ScriptDebugger();
        d.setBreakpoint(2);
        final List<String> seen = new ArrayList<String>();
        d.setListener((dbg, line) -> {
            seen.add(line + " " + dbg.getVariables(0, true) + " " + dbg.evaluate("v + 1", 0));
            return ScriptDebugger.STEP_OVER;
        });
        String out = host.run("m.js", src, null, d);
        assertEquals("8\n", out);
        assertEquals("3 {v=4} 5", seen.get(1));
        assertEquals("4 {v=4, w=8} 5", seen.get(2));
    }

    @Test
    public void testRunnerReportsEachCase() throws Exception {
        String src = "test('writes a cell', function () {\n"
                + "  office.setCell('B2', 21);\n"
                + "  assertEqual(office.cell('B2') * 2, 42);\n"
                + "});\n"
                + "test('fails clearly', function () {\n"
                + "  expect(office.cell('B2') == 21, 'cells are per case');\n"
                + "});\n"
                + "test('throws', function () { undefinedThing(); });\n";
        List<MacroTests.Result> r = MacroTests.run(PartKind.SHEET, "sheet.test.js", src);
        assertEquals(3, r.size(), r.toString());
        assertTrue(r.get(0).isPassed(), r.get(0).toString());
        assertFalse(r.get(1).isPassed());
        assertEquals("cells are per case", r.get(1).getMessage());
        assertFalse(r.get(2).isPassed());
        assertEquals(8, r.get(2).getLine());
        assertTrue(MacroTests.isTestName("x.test.py"));
        assertFalse(MacroTests.isTestName("x.js"));
        List<MacroTests.Result> py = MacroTests.run(PartKind.SHEET, "s.test.py",
                "def t():\n    assertEqual(1 + 1, 2)\ntest('adds', t)\n");
        assertEquals("[PASS adds]", py.toString());
    }
}
