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
package com.codename1.script;

import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/// Syntax and evaluation order the interpreters got wrong. Every expected answer is what
/// Node or CPython gives for the same source.
class ScriptSyntaxReviewTest {
    private static String js(String src) {
        return String.valueOf(ScriptEngine.javascript().eval(src));
    }

    private static String py(String src) {
        Object v = ScriptEngine.python().eval(src);
        return v == null ? "None" : String.valueOf(v);
    }

    private static String jsError(String src) {
        return assertThrows(ScriptException.class, () -> ScriptEngine.javascript().eval(src)).getMessage();
    }

    private static String pyError(String src) {
        return assertThrows(ScriptException.class, () -> ScriptEngine.python().eval(src)).getMessage();
    }

    private static String repeat(String s, int n) {
        StringBuilder b = new StringBuilder();
        for (int i = 0; i < n; i++) {
            b.append(s);
        }
        return b.toString();
    }

    @Test
    void logicalAssignmentShortCircuits() {
        assertEquals("7.0", js("let x = 0; x ||= 7; x"));
        assertEquals("5.0", js("let y = 1; y &&= 5; y"));
        assertEquals("3.0", js("let z = null; z ??= 3; z"));
        assertEquals("0.0", js("let c = 0; let w = 1; w ||= (c = 1); c"), "the right side is not evaluated");
    }

    @Test
    void aCommentOrBlankLineInsideASuiteKeepsItsIndentation() {
        assertEquals("1", py("if True:\n    # note\n    x = 1\nx"));
        assertEquals("1", py("if True:\n\n    x = 1\nx"));
        assertEquals("2", py("def f():\n    # first\n    return 2\n# after\nf()"));
    }

    @Test
    void javascriptResolvesTheTargetBeforeTheValue() {
        assertEquals("1.0", js("let a = [0, 0], i = 0; a[i++] = i; a[0]"));
        assertEquals("11,20,1", js("let a = [10, 20], i = 0; a[i++]++; a[0] + ',' + a[1] + ',' + i"));
        assertEquals("1,1", js("let o = {n: 0}, k = 0; function key() { k++; return 'n'; } o[key()] += 1;"
                + " k + ',' + o.n"));
    }

    @Test
    void pythonAugmentedAssignmentToAnIndexExtendsTheListInPlace() {
        assertEquals("2", py("a = [1]\nbox = [a]\nbox[0] += [2]\nlen(a)"));
    }

    @Test
    void pythonDefaultsAreEvaluatedOnceWhenTheFunctionIsDefined() {
        assertEquals("1", py("x = 1\ndef f(a=x):\n    return a\nx = 2\nf()"));
        assertEquals("2", py("def f(l=[]):\n    l.append(1)\n    return len(l)\nf()\nf()"));
        assertEquals("5", py("g = lambda a=5: a\ng()"));
    }

    @Test
    void pythonRejectsKeywordsTheFunctionDoesNotTake() {
        assertTrue(pyError("def f(a):\n    return a\nf(1, b=2)").startsWith("TypeError"));
        assertTrue(pyError("def f(a):\n    return a\nf(1, a=2)").startsWith("TypeError"));
        assertEquals("2", py("def f(a, b=None):\n    return a\nf(a=2, b=None)"));
    }

    @Test
    void forOfKeepsTheDeclarationKind() {
        assertEquals("2.0", js("for (var x of [1, 2]) {} x"));
        assertTrue(jsError("for (const x of [1]) { x = 2; }").startsWith("Assignment to constant x"));
        assertEquals("3.0", js("let s = 0; for (const x of [1, 2]) { s += x; } s"));
        assertTrue(jsError("for (const [a, b] of [[1, 2]]) { a = 3; }").startsWith("Assignment to constant a"));
        assertTrue(jsError("const [p, q] = [1, 2]; q = 3;").startsWith("Assignment to constant q"));
        assertEquals("3.0", js("let t = 0; for (const [a, b] of [[1, 2]]) { t = a + b; } t"));
    }

    @Test
    void optionalChainingShortCircuitsCallsAndIndexes() {
        String nothing = js("null?.x");
        assertEquals(nothing, js("null?.()"));
        assertEquals(nothing, js("null?.[0]"));
        assertEquals(nothing, js("null?.x.y"));
        assertEquals("0.0", js("let n = 0; let o = null; o?.[n++]; n"), "the index is not evaluated");
        assertEquals("3.0", js("let o = {f: function() { return 3; }}; o.f?.()"));
    }

    @Test
    void malformedLiteralsAreSyntaxErrors() {
        assertTrue(jsError("1e2e3").startsWith("SyntaxError"));
        assertTrue(pyError("1e2e3").startsWith("SyntaxError"));
        assertTrue(jsError("'abc\\").startsWith("SyntaxError"));
        assertTrue(jsError("`abc\\").startsWith("SyntaxError"));
    }

    @Test
    void aBraceInsideAQuotedStringDoesNotEndATemplateInterpolation() {
        assertEquals("}", js("`${\"}\"}`"));
        assertEquals("a{b}c", js("`a${'{' + 'b' + '}'}c`"));
    }

    @Test
    void everyRecursiveExpressionCountsTowardsTheNestingLimit() {
        String[] javascript = {repeat("a=", 20000) + "0", repeat("2**", 20000) + "2",
            repeat("1?", 20000) + "1" + repeat(":1", 20000), repeat("x=>", 20000) + "0"};
        for (String src : javascript) {
            String m = jsError(src);
            assertTrue(m.startsWith("SyntaxError"), m);
        }
        String m = pyError(repeat("2**", 20000) + "2");
        assertTrue(m.startsWith("SyntaxError"), m);
    }

    @Test
    void caseConversionDoesNotFollowTheDeviceLocale() {
        java.util.Locale was = java.util.Locale.getDefault();
        java.util.Locale.setDefault(new java.util.Locale("tr", "TR"));
        try {
            assertEquals("ITEM", js("'item'.toUpperCase()"));
            assertEquals("item", js("'ITEM'.toLowerCase()"));
            assertEquals("ITEM", py("'item'.upper()"));
            assertEquals("item", py("'ITEM'.lower()"));
            assertEquals("FF", py("'{:X}'.format(255)"));
        } finally {
            java.util.Locale.setDefault(was);
        }
    }

    @Test
    void aBreakpointInASwitchCaseOrUnbracedBodyStops() {
        final List<Integer> stops = new ArrayList<Integer>();
        ScriptDebugger d = new ScriptDebugger();
        d.setBreakpoint(3);
        d.setBreakpoint(6);
        d.setListener(new ScriptDebugger.Listener() {
            public int paused(ScriptDebugger debugger, int line) {
                stops.add(Integer.valueOf(line));
                return ScriptDebugger.CONTINUE;
            }
        });
        ScriptEngine e = ScriptEngine.javascript();
        e.setDebugger(d);
        e.eval("var x = 1;\nswitch (x) {\n  case 1: x = 2;\n}\nif (x == 2)\n  x = 3;\nx;\n");
        assertEquals("[3, 6]", stops.toString());
    }

    @Test
    void aRejectedDeepCallLeavesTheDebuggerFramesBalanced() {
        final List<String> frames = new ArrayList<String>();
        ScriptDebugger d = new ScriptDebugger();
        d.setBreakpoint(3);
        d.setListener(new ScriptDebugger.Listener() {
            public int paused(ScriptDebugger debugger, int line) {
                frames.add(debugger.getFrameCount() + ":" + debugger.getFrameName(0));
                return ScriptDebugger.CONTINUE;
            }
        });
        ScriptEngine e = ScriptEngine.javascript();
        e.setMaxDepth(5);
        e.setDebugger(d);
        e.eval("function r(n) { return r(n + 1); }\nfunction g() { try { r(0); } catch (err) {}\n  return 1; }\ng();\n");
        assertEquals("[2:g]", frames.toString());
    }
    @Test
    void parametersAfterRestAreKeywordOnly() {
        String f = "def f(a, *r, key=1):\n    return str(key) + ',' + str(len(r))\n";
        assertEquals("3,1", py(f + "f(1, 2, key=3)"));
        assertEquals("1,1", py(f + "f(1, 2)"));
        assertEquals("1,2", py(f + "f(1, 2, 3)"));
        String g = "def g(a, *, k=0):\n    return k\n";
        assertEquals("5", py(g + "g(1, k=5)"));
        assertTrue(pyError(g + "g(1, 2)").contains("TypeError"));
    }

    @Test
    void caseConversionSpecialCases() {
        assertEquals("STRASSE", py("'stra\u00dfe'.upper()"));
        assertEquals("SS", js("'\u00df'.toUpperCase()"));
        assertEquals("\u03bf\u03b4\u03bf\u03c2", py("'\u039f\u0394\u039f\u03a3'.lower()"));
        assertEquals("\u03c3", py("'\u03a3'.lower()"));
        assertEquals("\u03c3\u03b1", js("'\u03a3\u0391'.toLowerCase()"));
        assertEquals("a\u03c2 b", js("'A\u03a3 B'.toLowerCase()"));
    }

    @Test
    void templateInterpolationSkipsRegexAndCountsLines() {
        assertEquals("1", js("var t = `${[1, 2].filter(function (x) { return x < 2; }).length}`;\nt"));
        ScriptException ex = assertThrows(ScriptException.class,
                () -> ScriptEngine.javascript().eval("var x = `${1 /* a\nb */}`;\nthrow new Error('x');"));
        assertEquals(3, ex.getLine());
        ex = assertThrows(ScriptException.class,
                () -> ScriptEngine.javascript().eval("var x = `${'a\\\nb'}`;\nthrow new Error('x');"));
        assertEquals(3, ex.getLine());
        // regular expression literals are not supported, so this still fails, but inside the
        // interpolation: the quote in the regex no longer runs the template to the end
        String m = jsError("var s = \"it's\";\n`a${/'/.test(s)}b`");
        assertTrue(!m.contains("unterminated template literal"), m);
    }
}
