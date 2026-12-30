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

import java.time.Duration;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTimeoutPreemptively;
import static org.junit.jupiter.api.Assertions.assertTrue;

/// Runtime cases from code review: builtins, JSON, operators and the run boundary.
class ScriptRuntimeReviewTest {
    private static String js(String src) {
        return String.valueOf(ScriptEngine.javascript().eval(src));
    }

    private static String py(String src) {
        Object v = ScriptEngine.python().eval(src);
        return v == null ? "None" : String.valueOf(v);
    }

    @Test
    void largeFloatDictKeysStayDistinct() {
        assertEquals("2", py("len({1e20: 'a', 2e20: 'b'})"));
        assertEquals("a", py("{1e20: 'a', 2e20: 'b'}[1e20]"));
        assertEquals("x", py("{3: 'x'}[3.0]"));
    }

    @Test
    void javascriptInTestsIndexes() {
        assertEquals("true", js("0 in [42]"));
        assertEquals("false", js("42 in [42]"));
        assertEquals("true", js("'length' in [1]"));
        assertEquals("true", js("'0' in [1]"));
        assertEquals("false", js("1 in [1]"));
        assertEquals("true", py("42 in [42]"));
        assertEquals("false", py("0 in [42]"));
    }

    @Test
    void rangeMembershipIsArithmetic() {
        final ScriptEngine e = ScriptEngine.python();
        e.setMaxSteps(1000);
        assertTimeoutPreemptively(Duration.ofSeconds(10),
                () -> assertEquals(Boolean.FALSE, e.eval("-1 in range(10**12)")));
        assertEquals(Boolean.TRUE, e.eval("10**12 - 1 in range(10**12)"));
        assertEquals(Boolean.TRUE, e.eval("3.0 in range(5)"));
        assertEquals(Boolean.FALSE, e.eval("2.5 in range(5)"));
        assertEquals(Boolean.TRUE, e.eval("True in range(3)"));
        assertEquals(Boolean.TRUE, e.eval("7 in range(10, 0, -3)"));
        assertEquals(Boolean.FALSE, e.eval("8 in range(10, 0, -3)"));
        assertEquals(Boolean.FALSE, e.eval("0 in range(10, 0, -3)"));
    }

    @Test
    void runtimeErrorCatchesItsSubclasses() {
        assertEquals("ok", py("r = ''\ntry:\n    raise RecursionError('x')\nexcept RuntimeError:\n"
                + "    r = 'ok'\nr"));
        assertEquals("ok", py("r = ''\ntry:\n    raise NotImplementedError('x')\n"
                + "except RuntimeError:\n    r = 'ok'\nr"));
    }

    @Test
    void invalidArrayLengthIsRangeError() {
        assertEquals("RangeError 1", js("var a=[1], r; try { a.length=-1 } catch(e) { r = e.name } "
                + "r + ' ' + a.length"));
        assertEquals("RangeError", js("var a=[1], r; try { a.length=1.5 } catch(e) { r = e.name } r"));
        assertEquals("3", js("var a=[1]; a.length=3; a.length + ''"));
        assertEquals("1", js("var a=[1,2,3]; a.length=1; a.length + ''"));
    }

    @Test
    void arrayGrowthIsCharged() {
        ScriptEngine e = ScriptEngine.javascript();
        e.setMaxSteps(1000);
        // large enough to cost far more than the budget, small enough not to exhaust the
        // test JVM's heap if the charge regresses
        assertThrows(ScriptException.class, () -> e.eval("var a=[]; a.length=5000000"));
    }

    @Test
    void toFixedBeyondLong() {
        assertEquals("100.00000000000000000000", js("(100).toFixed(20)"));
        assertEquals("0.10000000000000000555", js("(0.1).toFixed(20)"));
        assertEquals("1.4", js("(1.45).toFixed(1)"));
        assertEquals("3", js("(2.5).toFixed(0)"));
        assertEquals("-2", js("(-1.5).toFixed(0)"));
        assertEquals("123.46", js("(123.456).toFixed(2)"));
        assertEquals("0.000", js("(1e-10).toFixed(3)"));
        // from 1e21 up, toFixed answers what String(x) does
        assertEquals("true", js("(1e21).toFixed(2) === String(1e21)"));
        assertEquals("100.00000000000000000000", py("f'{100:.20f}'"));
        assertEquals("10000000000000000000000.00", py("f'{1e22:.2f}'"));
        assertEquals("2.67", py("'{:.2f}'.format(2.675)"));
    }

    @Test
    void javascriptSplitLimitCountsResults() {
        assertEquals("[\"a\"]", js("JSON.stringify('a,b,c'.split(',', 1))"));
        assertEquals("[]", js("JSON.stringify('a,b,c'.split(',', 0))"));
        assertEquals("[\"a\",\"b\"]", js("JSON.stringify('abc'.split('', 2))"));
        assertEquals("[\"a\",\"b\"]", js("JSON.stringify('a,b'.split(',', -1))"));
        assertEquals("[]", js("JSON.stringify('abc'.split(undefined, 0))"));
        assertEquals("['a', 'b,c']", py("str('a,b,c'.split(',', 1))"));
    }

    @Test
    void reverseSortIsStable() {
        assertEquals("[[1, 'a'], [1, 'b']]",
                py("str(sorted([[1,'a'],[1,'b']], key=lambda x: x[0], reverse=True))"));
        assertEquals("[[2, 'c'], [1, 'a'], [1, 'b']]",
                py("l = [[1,'a'],[2,'c'],[1,'b']]\nl.sort(key=lambda x: x[0], reverse=True)\nstr(l)"));
    }

    @Test
    void intKeepsIntegers() {
        assertEquals("9007199254740993", py("int(9007199254740993)"));
        assertEquals("1", py("int(True)"));
        assertEquals("3", py("int(3.9)"));
    }

    @Test
    void sliceWithHugeStep() {
        assertEquals("[2]", py("str([1,2,3][1::2147483647])"));
        assertEquals("b", py("'abc'[1::2**62]"));
        assertEquals("[3]", py("str([1,2,3][::-2**63])"));
        assertEquals("[3, 1]", py("str([1,2,3][::-2])"));
    }

    @Test
    void jsonWriteIsCharged() {
        ScriptEngine e = ScriptEngine.javascript();
        e.setMaxSteps(100000);
        assertThrows(ScriptException.class,
                () -> e.eval("var a=[1]; for(var i=0;i<20;i++){a=[a,a]} JSON.stringify(a)"));
        assertEquals("[[1],[1]]", js("var b=[1]; JSON.stringify([b,b])"));
    }

    @Test
    void writingASharedGraphAsTextIsCharged() {
        ScriptEngine j = ScriptEngine.javascript();
        j.setMaxSteps(100000);
        assertThrows(ScriptException.class,
                () -> j.eval("var a=[1]; for(var i=0;i<20;i++){a=[a,a]} String(a)"));
        assertThrows(ScriptException.class,
                () -> j.eval("var a=[1]; for(var i=0;i<20;i++){a=[a,a]} '' + a"));
        ScriptEngine p = ScriptEngine.python();
        p.setMaxSteps(100000);
        assertThrows(ScriptException.class,
                () -> p.eval("a = [1]\nfor i in range(20):\n    a = [a, a]\nstr(a)"));
        assertThrows(ScriptException.class,
                () -> p.eval("a = {'k': 1}\nfor i in range(20):\n    a = {'x': a, 'y': a}\nrepr(a)"));
        assertEquals("[[1], [1]]", py("b = [1]\nstr([b, b])"));
        assertEquals("1,1", js("var b=[1]; String([b,b])"));
    }

    @Test
    void jsonNumberGrammar() {
        String[] bad = {"+1", "01", ".5", "1.", "1e", "-", "-01", "1e+", "--1", "1.2.3"};
        for (String t : bad) {
            assertEquals("SyntaxError", js("var r; try { JSON.parse('" + t + "') } catch(e) { r = e.name } r"),
                    t);
            assertEquals("ValueError", py("import json\nr = ''\ntry:\n    json.loads('" + t + "')\n"
                    + "except ValueError:\n    r = 'ValueError'\nr").replace("None", ""), t);
        }
        assertEquals("100.0", js("JSON.parse('1E+2')"));
        assertEquals("-0.5", js("JSON.parse('-0.5')"));
        assertEquals("0", py("import json\njson.loads('-0')"));
        assertEquals("12.5", py("import json\njson.loads('1.25e1')"));
    }

    @Test
    void primitiveArraysBecomeLists() {
        ScriptEngine e = ScriptEngine.javascript();
        e.set("values", new int[] {7, 8});
        assertEquals("15", String.valueOf(e.eval("(values[0] + values[1]) + ''")));
        ScriptEngine p = ScriptEngine.python();
        p.set("d", new double[] {1.5});
        p.set("b", new boolean[] {true});
        p.set("l", new long[] {9007199254740993L});
        assertEquals("[1.5] [True] [9007199254740993]", p.eval("str(d) + ' ' + str(b) + ' ' + str(l)"));
    }

    @Test
    void hostCallbackKeepsTheRunBudget() {
        final ScriptEngine e = ScriptEngine.javascript();
        e.set("poll", new ScriptFunction() {
            @Override
            public Object call(Object[] args) {
                e.call("noop");
                return null;
            }
        });
        e.setMaxSteps(1000);
        e.eval("function noop() {}");
        // a bounded loop, so a regression fails instead of hanging the build
        assertThrows(ScriptException.class, () -> e.eval("for (var i = 0; i < 5000; i++) { poll(); }"));
        final ScriptEngine e2 = ScriptEngine.javascript();
        e2.set("poll", new ScriptFunction() {
            @Override
            public Object call(Object[] args) {
                e2.eval("1");
                return null;
            }
        });
        e2.setMaxSteps(1000);
        assertThrows(ScriptException.class, () -> e2.eval("for (var i = 0; i < 5000; i++) { poll(); }"));
        // after a run fails, the next independent run starts with a fresh budget
        assertEquals("3", String.valueOf(e.eval("1 + 2 + ''")));
        assertEquals("5", String.valueOf(e.eval("var s = 0; poll(); s = 5; s + ''")));
    }

    @Test
    void exportedFunctionGetsItsOwnBudget() {
        ScriptEngine e = ScriptEngine.javascript();
        e.setMaxSteps(1);
        e.eval("function f(){ return 1; }");
        Object f = e.get("f");
        assertTrue(f instanceof ScriptFunction);
        ScriptFunction fn = (ScriptFunction) f;
        assertEquals("1.0", String.valueOf(fn.call(new Object[0])));
        assertEquals("1.0", String.valueOf(fn.call(new Object[0])));
        assertEquals("1.0", String.valueOf(e.call("f")));
        assertEquals("1.0", String.valueOf(e.call("f")));
    }
    @Test
    void pythonPlusEqualsOnAListStillStoresBack() {
        final Object[] stored = new Object[1];
        ScriptEngine p = ScriptEngine.python();
        p.set("obj", new ScriptObject() {
            @Override
            public Object getMember(String name) {
                return stored[0] != null ? stored[0] : new int[] {1, 2, 3};
            }

            @Override
            public boolean setMember(String name, Object value) {
                stored[0] = value;
                return true;
            }
        });
        p.eval("obj.arr += [4]");
        assertTrue(stored[0] != null, "the store after the in-place extend ran");
        assertEquals("[1, 2, 3, 4]", p.eval("str(obj.arr)"));
        // a list reached through a dict is still extended in place, so aliases see it
        assertEquals("[1, 2][1, 2]", py("d = {'k': [1]}\na = d['k']\nd['k'] += [2]\nstr(a) + str(d['k'])"));
    }

    @Test
    void joinIsCharged() {
        ScriptEngine p = ScriptEngine.python();
        p.setMaxSteps(20000);
        assertThrows(ScriptException.class,
                () -> p.eval("s = 'x'\nfor i in range(24):\n    s = ''.join([s, s])\nlen(s)"));
        ScriptEngine j = ScriptEngine.javascript();
        j.setMaxSteps(20000);
        assertThrows(ScriptException.class,
                () -> j.eval("var s = 'x'; for (var i = 0; i < 24; i++) { s = [s, s].join(''); } s.length"));
        assertEquals("a-b", py("'-'.join(['a', 'b'])"));
        assertEquals("a,b", js("['a', 'b'].join()"));
    }

    @Test
    void pythonReprOfAFunctionIsTerminal() {
        assertEquals("<function f>", py("def f():\n    pass\nstr(f)"));
        assertEquals("<function f>", py("def f():\n    pass\nrepr(f)"));
        assertEquals("<function <lambda>>", py("repr(lambda: 1)"));
        assertEquals("[<function f>]", py("def f():\n    pass\nstr([f])"));
        assertEquals("function f", js("function f() {}\nString(f)"));
    }

    @Test
    void chargedWritingKeepsTheScriptLine() {
        ScriptEngine p = ScriptEngine.python();
        p.setMaxSteps(100000);
        ScriptException ex = assertThrows(ScriptException.class,
                () -> p.eval("a = [1]\nfor i in range(20):\n    a = [a, a]\nstr(a)"));
        assertEquals(4, ex.getLine());
        ScriptEngine j = ScriptEngine.javascript();
        j.setMaxSteps(100000);
        ex = assertThrows(ScriptException.class,
                () -> j.eval("var a = [1];\nfor (var i = 0; i < 20; i++) { a = [a, a]; }\nJSON.stringify(a)"));
        assertEquals(3, ex.getLine());
    }

    @Test
    void fixedRoundsAsEachLanguageDoes() {
        assertEquals("0.12", py("f'{0.125:.2f}'"));
        assertEquals("2", py("'%.0f' % 2.5"));
        assertEquals("4", py("'%.0f' % 3.5"));
        assertEquals("0.13", js("(0.125).toFixed(2)"));
        assertEquals("3", js("(2.5).toFixed(0)"));
        assertEquals("1.00", py("f'{1.005:.2f}'"));
        assertEquals("-0.00", js("(-0.001).toFixed(2)"));
        assertEquals("-0.00", py("f'{-0.001:.2f}'"));
        assertEquals("0.00", js("(-0).toFixed(2)"));
        assertEquals("-0.00", py("f'{-0.0:.2f}'"));
    }
}
