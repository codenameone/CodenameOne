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
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTimeoutPreemptively;
import static org.junit.jupiter.api.Assertions.assertTrue;

/// Evaluation order, scoping, limits and error reporting of both dialects.
class ScriptSemanticsTest {
    private static void js(String expected, String src) {
        assertEquals(expected, Ops.toStr(ScriptEngine.javascript().eval(src), false), src);
    }

    private static void py(String expected, String src) {
        assertEquals(expected, Ops.toStr(ScriptEngine.python().eval(src), true), src);
    }

    /// The type of the error `body` raises in Python.
    private static void raises(String type, String body) {
        py("ok", "r = 'none'\ntry:\n    " + body + "\nexcept " + type + ":\n    r = 'ok'\nr");
    }

    /// A script that must run into a small step limit, quickly and without filling the heap.
    private static void limited(final ScriptEngine e, final String src) {
        e.setMaxSteps(2000);
        ScriptException x = assertTimeoutPreemptively(Duration.ofSeconds(20),
                () -> assertThrows(ScriptException.class, () -> e.eval(src)), src);
        assertTrue(x.getMessage().contains("steps"), src + " -> " + x.getMessage());
    }

    @Test
    void workHiddenInOneOperationIsCharged() {
        String twins = "a=[0]\nb=[0]\nfor i in range(40):\n    a=[a,a]\n    b=[b,b]\n";
        limited(ScriptEngine.python(), twins + "a == b");
        limited(ScriptEngine.python(), twins + "a < b");
        limited(ScriptEngine.python(), twins + "{'k': a} == {'k': b}");
        limited(ScriptEngine.python(), twins + "d={}\nd[a]=1");
        limited(ScriptEngine.python(), "box = [[1]]\nfor i in range(40):\n    box[0] += box[0]\n");
        limited(ScriptEngine.python(), "a=[0]\nfor i in range(40):\n    a.extend(a)\n");
        limited(ScriptEngine.python(), "'{:2000000000}'.format('x')");
        limited(ScriptEngine.python(), "'{:99999999999999}'.format('x')");
        limited(ScriptEngine.python(), "'%2000000000d' % 5");
        limited(ScriptEngine.javascript(), "var a=[]; a[2000000000]=1");
        limited(ScriptEngine.javascript(), "var a=[0]; for(var i=0;i<40;i++){a=a.concat(a)}");
        limited(ScriptEngine.javascript(), "var a=[0]; for(var i=0;i<40;i++){a=[...a,...a]}");
        limited(ScriptEngine.javascript(), "var s='xx'; for(var i=0;i<40;i++){s=s.replaceAll('x','xx')}");
        limited(ScriptEngine.javascript(), "var s='x'; for(var i=0;i<40;i++){s=`${s}${s}`}");
        limited(ScriptEngine.javascript(), "var s='x'; for(var i=0;i<40;i++){s=s.concat(s)}");
    }

    @Test
    void repeatingNothingEndsAtOnce() {
        assertTimeoutPreemptively(Duration.ofSeconds(20), () -> {
            py("", "'' * 10**12");
            py("[]", "[] * 10**12");
            js("", "''.repeat(2000000000)");
        });
    }

    @Test
    void aScriptOnOneLineIsReadInLinearTime() {
        final StringBuilder sb = new StringBuilder();
        for (int i = 0; i < 600000; i++) {
            sb.append("0;");
        }
        assertTimeoutPreemptively(Duration.ofSeconds(20), () -> ScriptEngine.javascript().compile(sb.toString()));
    }

    @Test
    void nestedTemplatesAreBounded() {
        StringBuilder open = new StringBuilder();
        StringBuilder close = new StringBuilder();
        for (int i = 0; i < 20000; i++) {
            open.append("`${");
            close.append("}`");
        }
        assertThrows(ScriptException.class, () -> ScriptEngine.javascript().eval(open + "0" + close));
        js("a1b", "`a${`${1}b`}`");
    }

    @Test
    void errorsInTemplatesNameTheirPlaceInTheScript() {
        ScriptException e = assertThrows(ScriptException.class,
                () -> ScriptEngine.javascript().compile("1;\n2;\n`a ${1 + }`"));
        assertEquals(3, e.getLine());
        assertEquals(9, e.getColumn());
        assertEquals(14, e.getStartOffset());
        e = assertThrows(ScriptException.class,
                () -> ScriptEngine.python().compile("x = 1\ny = f'a\\tb{x} {1 +}'"));
        assertEquals(2, e.getLine());
        e = assertThrows(ScriptException.class,
                () -> ScriptEngine.python().eval("x = f'''a\n{ [1][5] }'''"));
        assertEquals(2, e.getLine());
        assertThrows(ScriptException.class, () -> ScriptEngine.javascript().compile("`${}`"));
        assertThrows(ScriptException.class, () -> ScriptEngine.python().compile("f\"{}\""));
    }

    @Test
    void literals() {
        js("1", "`\\0`.length");
        js("1", "`\\x00`.length");
        js("ab", "`a\\\nb`");
        py("ab", "x = (\"a\"\n \"b\")\nx");
    }

    @Test
    void javascriptDeclarations() {
        assertThrows(ScriptException.class, () -> ScriptEngine.javascript().compile("const x=1; let x=2"));
        assertThrows(ScriptException.class, () -> ScriptEngine.javascript().compile("let x=1; var x=2"));
        assertThrows(ScriptException.class, () -> ScriptEngine.javascript().eval("const x=1; { var x=2 }"));
        js("1", "let f=1; { let f=2; } f");
        js("3", "function g(){} function g(){return 3} g()");
        ScriptEngine e = ScriptEngine.javascript();
        e.eval("const x = 1");
        // running a script again on its engine is not a redeclaration
        e.eval("const x = 2");
        assertEquals(Double.valueOf(2), e.get("x"));
    }

    @Test
    void aFunctionKeepsItsTurnOfALoop() {
        js("0,1,2", "let fs=[]; for(let i=0;i<3;i++){fs.push(()=>i)} fs.map(f=>f()).join(',')");
        js("1,3", "let fs=[]; for(let i=0;i<3;i++){fs.push(()=>i); i++} fs.map(f=>f()).join(',')");
        js("3,3,3", "var fs=[]; for(var i=0;i<3;i++){fs.push(()=>i)} fs.map(f=>f()).join(',')");
    }

    @Test
    void finallyCanReplaceAnError() {
        js("42", "function f(){try{throw 'x'}finally{return 42}} f()");
        py("42", "def f():\n    try:\n        raise ValueError('x')\n    finally:\n        return 42\nf()");
        js("x1", "var n=0,r; try { try{throw 'x'}finally{n++} } catch(e) { r=e+n } r");
    }

    @Test
    void theDebuggersStopCannotBeCaught() {
        ScriptEngine e = ScriptEngine.javascript();
        ScriptDebugger d = new ScriptDebugger();
        d.setBreakpoint(2);
        d.setListener((dbg, line) -> ScriptDebugger.STOP);
        e.setDebugger(d);
        assertThrows(ScriptException.class, () -> e.eval("var r='';\ntry {\nr='a'\n} catch (x) { r='caught' }"));
        d.clearBreakpoints();
        d.setBreakpoint(3);
        assertThrows(ScriptException.class, () -> e.eval("var r='';\ntry {\nr='a'\n} catch (x) { r='caught' }"));
        assertEquals("", e.get("r"));
    }

    @Test
    void aWatchDoesNotSpendTheScriptsSteps() {
        ScriptEngine e = ScriptEngine.python();
        e.setMaxSteps(300);
        ScriptDebugger d = new ScriptDebugger();
        d.setBreakpoint(2);
        final String[] seen = new String[1];
        d.setListener((dbg, line) -> {
            seen[0] = dbg.evaluate("sum([i for i in range(100)])", 0);
            return ScriptDebugger.CONTINUE;
        });
        e.setDebugger(d);
        e.eval("t = 0\nx = 1\nfor i in range(150):\n    t += 1\n");
        assertEquals("4950", seen[0]);
        assertEquals(Long.valueOf(150), e.get("t"));
    }

    @Test
    void globalAndNonlocalDiffer() {
        py("12", "x = 0\ndef o():\n    x = 1\n    def i():\n        global x\n        x = 2\n    i()\n"
                + "    return x\nr = o()\nstr(r) + str(x)");
        py("0", "x = 0\ndef o():\n    x = 1\n    def i():\n        global x\n        return x\n"
                + "    return i()\no()");
        py("2", "def o():\n    x = 1\n    def i():\n        nonlocal x\n        x = 2\n    i()\n    return x\no()");
    }

    @Test
    void operandsAndTargetsAreEvaluatedOnceInOrder() {
        py("True1", "l=[]\ndef m():\n    l.append(1)\n    return len(l)\nr = 0 < m() < 2\nstr(r)+str(len(l))");
        py("False", "1 < 0 < boom()");
        py("[1, 0]", "a = [0, 0]\ni = 0\na[i] = i = 1\na");
    }

    @Test
    void bracketCallsHaveAReceiver() {
        js("7", "let o={v:7,f:function(){return this.v}}; o['f']()");
        js("7", "let o={v:7,f:function(){return this.v}}; o['f']?.()");
        js("null", "let o={}; o['f']?.()");
        js("2", "let a=[1]; a['push'](5); a.length");
    }

    @Test
    void loopsAndCallbacksSeeTheLiveList() {
        py("1", "a = [1, 2]\nn = 0\nfor v in a:\n    n += 1\n    a.clear()\nn");
        js("1,9", "let a=[1,2],r=[]; for(const v of a){a[1]=9;r.push(v)} r.join()");
        js("1,9", "[1,2].map(function(v,i,a){if(i===0)a[1]=9;return v}).join()");
        js("3", "[1,2].reduce(function(s,v,i,a){a.push(5);return s+v},0)");
        js("2", "[1,2].map(function(v,i,a){a.pop();return v}).length");
    }

    @Test
    void arraysKeepTheirLengthAndIndexesAreWhole() {
        js("2", "let a=[1,2]; delete a[0]; a.length");
        js("true", "let a=[1,2]; delete a[0]; a[0] === undefined");
        js("null", "[10,20][0.5]");
        js("a", "'abc'['0']");
        js("null", "'abc'['01']");
        raises("TypeError", "[10,20][0.5]");
        raises("TypeError", "range(5)[0.5]");
    }

    @Test
    void sortingSurvivesAnInconsistentComparator() {
        // enough elements for a merge sort that checks its comparator to notice
        js("true", "let s=7,ok=true; for(let r=0;r<20;r++){let a=[]; for(let i=0;i<200;i++) a.push(i);"
                + " a.sort(()=>{s=(s*1103+12345)%65536; return s%3-1}); ok=ok&&a.length===200} ok");
        js("1,2,3", "[3,1,2].sort((a,b)=>a-b).join()");
    }

    @Test
    void pythonContainers() {
        py("True", "[None,1] < [None,2]");
        py("True", "n = float('nan')\nl=[n]\nl == [n]");
        py("True", "bool(float('nan'))");
        js("false", "!!NaN");
        raises("TypeError", "{{}: 1}");
        py("3", "{(1,2): 3}[(1,2)]");
        // the key is a copy, so changing the list later does not lose the entry
        py("5", "k=[1]\nd={}\nd[k]=5\nk.append(2)\nd[[1]]");
        py("[1, True, 2, [1, 2]]".replace("True, ", ""), "set([1, 1.0, True, 2, (1,2), (1,2)])");
        raises("ValueError", "dict([[]])");
        raises("ValueError", "dict([[1,2,3]])");
        raises("RecursionError", "a=[]; a.append(a); b=[]; b.append(b); a == b");
    }

    @Test
    void rangesAsWideAsALong() {
        py("1", "len(range(0, 2, 9223372036854775807))");
        py("0", "len(range(2, 0))");
        py("4", "len(range(10, 0, -3))");
        py("2", "len(range(9223372036854775807, -9223372036854775807, -9223372036854775807))");
        py("True", "-9223372036854775807 in range(-9223372036854775807, 9223372036854775807, 4)");
        py("False", "9223372036854775806 in range(-9223372036854775807, 9223372036854775807, 4)");
        raises("OverflowError", "range(-9223372036854775807, 9223372036854775807)");
    }

    @Test
    void rounding() {
        py("True", "round(1e20, 2) == 1e20");
        py("2.67", "round(2.675, 2)");
        py("0", "round(0.5)");
        py("1200", "round(1234, -2)");
        py("5", "round(5, 2)");
        py("9007199254740993", "round(9007199254740993)");
    }

    @Test
    void formatFields() {
        py("Ada 1", "'{name} {0}'.format(1, name='Ada')");
        py("'a'", "'{!r}'.format('a')");
        raises("KeyError", "'{name}'.format(1)");
        raises("IndexError", "'{1}'.format(1)");
    }

    @Test
    void json() {
        js("[null]", "JSON.stringify([function f(){}])");
        js("true", "JSON.stringify(function f(){}) === undefined");
        raises("TypeError", "import json; json.dumps(lambda: 1)");
        py("nan", "import json\njson.loads(json.dumps(float('nan')))");
        py("-inf", "import json\njson.loads('-Infinity')");
        for (String bad : new String[] {"'\"\\\\q\"'", "'\"a\\nb\"'", "'\"\\\\u+123\"'", "'NaN'", "'['.repeat(5000)"}) {
            js("SyntaxError", "var r=''; try { JSON.parse(" + bad + ") } catch(e) { r=e.name } r");
        }
    }

    @Test
    void javaGetsHostValues() {
        ScriptEngine e = ScriptEngine.python();
        e.eval("def f(n):\n    return range(n)\nr = range(3)");
        Object v = ((ScriptFunction) e.get("f")).call(new Object[] {Integer.valueOf(3)});
        assertTrue(v instanceof List, String.valueOf(v));
        assertEquals(3, ((List<?>) v).size());
        e.setMaxSteps(5);
        for (int i = 0; i < 10; i++) {
            assertEquals(3, ((List<?>) e.get("r")).size());
        }
        ScriptEngine j = ScriptEngine.javascript();
        j.set("o", new ScriptObject() {
            @Override
            public Object getMember(String name) {
                return Integer.valueOf(42);
            }

            @Override
            public boolean setMember(String name, Object value) {
                return false;
            }
        });
        assertEquals(Double.valueOf(43), j.eval("o['x'] + 1"));
    }
}
