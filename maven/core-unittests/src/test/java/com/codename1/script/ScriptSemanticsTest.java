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

    /// `body` run with the default budget has to end by itself, whatever it keeps.
    private static void ends(final ScriptEngine e, final String text, final String src) {
        e.set("s", text);
        assertTimeoutPreemptively(Duration.ofSeconds(30),
                () -> assertThrows(ScriptException.class, () -> e.eval(src)), src);
    }

    private static String text(int length) {
        char[] c = new char[length];
        java.util.Arrays.fill(c, 'a');
        return new String(c);
    }

    @Test
    void memoryAndScansCountAsSteps() {
        String big = text(1000000);
        for (String src : new String[] {
            "let k=[]; for(let i=0;i<100;i++) k.push(s.split(''))",
            "while(true) s.indexOf('b')", "while(true) s.toUpperCase()",
            "let l=[]; l.length=150000; for(let i=0;i<2000;i++){l.shift();l.unshift(1)}"}) {
            ScriptEngine e = ScriptEngine.javascript();
            e.setMaxSteps(200000);
            ends(e, big, src);
        }
        for (String src : new String[] {
            "l=list(range(100000))\nk=[]\nwhile True:\n    k.append(l[:])",
            "l=[i*7919%90001 for i in range(9000)]\nwhile True:\n    l.sort()",
            "d=dict(enumerate(range(9000)))\nk=[]\nwhile True:\n    k.append(d.copy())"}) {
            ScriptEngine e = ScriptEngine.python();
            e.setMaxSteps(200000);
            ends(e, big, src);
        }
        ends(ScriptEngine.python(), text(9000000), "x=str([s]*400)");
        ends(ScriptEngine.python(), text(9000000), "x=''.join([s]*400)");
    }

    @Test
    void aLongSumOnOneLineNeedsNoStack() {
        StringBuilder sum = new StringBuilder("1");
        StringBuilder or = new StringBuilder("0");
        for (int i = 0; i < 60000; i++) {
            sum.append("+1");
            or.append("||0");
        }
        js("60001", sum.toString());
        py("60001", sum.toString());
        js("0", or.toString());
    }

    @Test
    void operatorsRejectWhatTheyCannotTake() {
        raises("TypeError", "~'a'");
        raises("TypeError", "~1.5");
        raises("ValueError", "'{:x}'.format('a')");
        raises("ValueError", "'{:d}'.format(1.5)");
        raises("ValueError", "1 << -1");
        py("[0, -1, -4]", "[5 >> 64, -5 >> 70, -8 >> 1]");
    }

    @Test
    void deletesSlices() {
        py("[3]", "x = [1, 2, 3]\ndel x[0:2]\nx");
        py("[1, 2, 4, 5]", "x = list(range(7))\ndel x[::3]\nx");
        py("[1, 2]", "x = [1, 2, 3]\ndel x[-1:]\nx");
        assertThrows(ScriptException.class, () -> ScriptEngine.python().eval("del 1 + 2"));
        raises("TypeError", "del 'abc'[0]");
    }

    @Test
    void builtInsTakeTheirKeywords() {
        py("[[1, 5], [2, 6]]", "list(enumerate([5, 6], start=1))");
        py("[255, 6, 2.57]", "[int('ff', base=16), sum([1, 2], start=3), round(2.567, ndigits=2)]");
        py("['a', 'b,c']", "'a,b,c'.split(',', maxsplit=1)");
        py("{'a': 1, 'b': 2}", "d = {}\nd.update(a=1)\nd.update([('b', 2)])\nd");
        py("{\n  \"a\": 2,\n  \"b\": 1\n}", "import json\njson.dumps({'b': 1, 'a': 2}, indent=2, sort_keys=True)");
        raises("TypeError", "'a'.split(foo=1)");
        raises("TypeError", "len([1], 2)");
        raises("TypeError", "enumerate([1], 2, start=3)");
    }

    @Test
    void searchesHonourTheirBounds() {
        py("[3, 3, -1, 2, 'baa', True, True]", "['banana'.find('a', 2), 'banana'.rfind('a', 0, 5), "
                + "'banana'.find('a', 2, 3), 'banana'.count('a', 2), 'aaa'.replace('a', 'b', 1), "
                + "'x.png'.endswith(('.jpg', '.png')), 'abc'.startswith('b', 1)]");
        js("[2,3,false,true,true]", "JSON.stringify([[1,2,1].indexOf(1,1), 'banana'.lastIndexOf('a',3), "
                + "[1,2].includes(1,1), 'abc'.startsWith('b',1), 'abc'.endsWith('b',2)])");
        js("a-X-b-X-c", "'aXbXc'.replaceAll('X', m => '-' + m + '-')");
        js("bc", "'abc'.substr(1, Infinity)");
    }

    @Test
    void numbersAreWrittenAsEachLanguageWritesThem() {
        js("12345678.9 1e+21 1e-7 0.000001 0.0001 123456789012345680000",
                "[12345678.9, 1e21, 1e-7, 0.000001, 0.0001, 123456789012345680000].join(' ')");
        py("[12345678.9, 1e+16, 1000000000000000.0, 0.0001, 1e-05]",
                "[12345678.9, 1e16, 1e15, 0.0001, 0.00001]");
        js("ff 0.1 -73 11.11", "[(255).toString(16), (0.5).toString(2), (-255).toString(36), "
                + "(3.75).toString(2)].join(' ')");
    }

    @Test
    void readsOnlyDecimalNotation() {
        js("NaN NaN 12 Infinity 31", "[Number('12f'), Number('12d'), Number(' 12 '), "
                + "Number('Infinity'), Number('0x1F')].join(' ')");
        js("100000000000000000000 12 NaN 31",
                "[parseInt('99999999999999999999'), parseInt('12', 0), parseInt('5', 1), "
                + "parseInt('0x1f', 16)].join(' ')");
        js("1.2 100000 -0.5", "[parseFloat('1.2.3'), parseFloat('1e5x'), parseFloat('-.5')].join(' ')");
        raises("ValueError", "float('1f')");
        raises("ValueError", "float('0x1p3')");
    }

    @Test
    void formatsAsPythonDoes() {
        py("     5|3.14|1.23e+03|1e+10", "w = 6\nf\"{5:{w}}|{3.14159:.3g}|{1234.5:.2e}|{1e10:g}\"");
        py("   ab|3|x is 7|1.234568e+04", "'%5s|%d|%(k)s' % ('ab', 3.7, 1) if False else "
                + "'%5s|%d|x is %s|%e' % ('ab', 3.7, 7, 12345.678)");
        py("a=1", "'%(k)s=%(v)d' % {'k': 'a', 'v': 1}");
        py("1e+03 100.0 -0042", "'{:.3} {:.4} {:05d}'.format(1000.0, 100.0, -42)");
        raises("TypeError", "'%d %d' % (1, 2, 3)");
        raises("ValueError", "'{:q}'.format(5)");
    }

    @Test
    void aBareRaiseMeansTheErrorBeingHandled() {
        py("ValueError A", "def f():\n    try:\n        raise ValueError('A')\n    except ValueError:\n"
                + "        try:\n            raise KeyError('B')\n        except KeyError:\n            pass\n"
                + "        raise\nr = ''\ntry:\n    f()\nexcept Exception as e:\n"
                + "    r = type(e).__name__ + ' ' + str(e)\nr");
        raises("RuntimeError", "raise");
    }

    @Test
    void typesCompareByName() {
        py("[True, False, 'str', \"<class 'int'>\", True]",
                "[type(1) == int, type(1) == str, type('').__name__, str(type(1)), isinstance((1, 2), tuple)]");
        py("2", "len('\\d')");
    }

    @Test
    void rangesReachJavaAsLists() {
        ScriptEngine e = ScriptEngine.python();
        final Object[] seen = new Object[1];
        e.set("take", new ScriptFunction() {
            @Override
            public Object call(Object[] args) {
                seen[0] = args[0];
                return null;
            }
        });
        e.eval("take(range(3))");
        assertTrue(seen[0] instanceof java.util.List, String.valueOf(seen[0]));
        e.eval("take([range(2)])");
        assertTrue(((java.util.List<?>) seen[0]).get(0) instanceof java.util.List);
        assertTrue(((java.util.Map<?, ?>) e.eval("{'a': range(2)}")).get("a") instanceof java.util.List);
        js("b,a,c", "['b', 'a', 'c'].sort((a, b) => a - b).join()");
    }

    @Test
    void numbersFollowTheirLanguagesAtTheEdges() {
        js("NaN 1 NaN", "[parseInt('\\u0661'), parseInt('1\\u0662'), parseInt('\\uff11')].join(' ')");
        js("NaN NaN 3 2", "[(-8)**0.5, Math.pow(-8, 1/3), Math.log10(1000), Math.log10(100)].join(' ')");
        js("1661992960 0 2313682944 -5", "[1e20|0, Infinity|0, 1e19>>>0, ~4].join(' ')");
        js("true true true false", "['0' == false, false == '', true == '1', null == false].join(' ')");
        raises("ValueError", "(-8) ** 0.5");
        raises("ZeroDivisionError", "0 ** -1");
        raises("ValueError", "round(float('nan'))");
        raises("OverflowError", "round(float('inf'))");
        raises("ValueError", "chr(-1)");
        py("[128512, 1, True]", "[ord(chr(128512)), len('a'), range(0, 3, 2) == range(0, 4, 2)]");
        py("[False, True, 1]", "[True & False, True ^ False, True & 1]");
        py("0.1000000000000000055511151|0xff|0b101|0x00ff",
                "'{:.25f}|{:#x}|{:#b}|{:#06x}'.format(0.1, 255, 5, 255)");
        py("0xff", "'%#x' % 255");
    }

    @Test
    void javaScriptDeclaresNamesAsItShould() {
        js("120", "var fact = function f(n) { return n < 2 ? 1 : n * f(n - 1) }; fact(5)");
        js("undefined 6", "var x = 5, r; function f() { r = typeof x; if (true) { var x = 6 } return r + ' ' + x }; f()");
        js("9", "function g(a) { var a; return a }; g(9)");
    }

    @Test
    void javaScriptBuiltInsUseEveryArgument() {
        js("[[0,1,2],[2,4],[null,null]]", "JSON.stringify([Array.from({length: 3}, (v, i) => i), "
                + "Array.from([1, 2], v => v * 2), Array.from({length: 2})])");
        js("a[X]b a$b a[aXb|b]b", "['aXb'.replace('X', '[$&]'), 'aXb'.replaceAll('X', '$$'), "
                + "'aXb'.replace('X', \"[aXb|$']\")].join(' ')");
        assertThrows(ScriptException.class, () -> ScriptEngine.javascript().eval("JSON.stringify({a: 1}, ['a'])"));
        assertThrows(ScriptException.class, () -> ScriptEngine.javascript().eval("JSON.parse('1', v => v)"));
        assertThrows(ScriptException.class, () -> ScriptEngine.javascript().eval("(1).toFixed(101)"));
    }

    @Test
    void pythonImportsAndUnpacksLists() {
        py("[1, [2, 3], 4]", "a, *b, c = [1, 2, 3, 4]\n[a, b, c]");
        py("[1, []]", "a, *b = [1]\n[a, b]");
        raises("ValueError", "a, *b, c = [1]");
        py("[2.0, '[1]']", "import math, json\n[math.sqrt(4), json.dumps([1])]");
    }

    @Test
    void errorsAndSmallObjectsCostWhatTheyTake() {
        // how often each loop turns within the default budget
        for (String src : new String[] {"try{a}catch(e){}", "x.push(()=>1)", "x.push({})"}) {
            ScriptEngine e = ScriptEngine.javascript();
            ends(e, "", "let x = []; let n = 0; while (1) { n++; " + src + " }");
            double turns = ((Number) e.eval("n")).doubleValue();
            assertTrue(turns < 1500000, src + " ran " + turns + " times");
        }
    }

    @Test
    void entriesOfAGrowingMapCountAsMemory() {
        ScriptEngine js = ScriptEngine.javascript();
        ends(js, "", "let a = {}; let i = 0; while (true) { a[i++] = i }");
        assertTrue(((Number) js.eval("i")).doubleValue() < 2500000);
        ScriptEngine py = ScriptEngine.python();
        ends(py, "", "a = {}\ni = 0\nwhile True:\n    a.setdefault(i, i)\n    i += 1");
        assertTrue(((Number) py.eval("i")).doubleValue() < 2500000);
    }

    @Test
    void namesOfBuiltInsAndFunctionsKeepTheirMeaning() {
        js("function", "var JSON = JSON || {}; typeof JSON.parse");
        js("function", "let q = function me() { me = 3; return typeof me }; q()");
        js("2", "Array.from({length: 2.7}).length");
    }

    @Test
    void pythonNumbersAtInfinity() {
        raises("OverflowError", "int(float('inf'))");
        raises("OverflowError", "'{:c}'.format(-5)");
        py("[1.0, 1.0]", "[1 ** float('inf'), (-1) ** float('inf')]");
        py("000,001,234,567|0,000,001,234,567|-00,001,234.50|+1|    1",
                "'{:015,}|{:016,}|{:014,.2f}|{:+}|{:5}'.format(1234567, 1234567, -1234.5, True, True)");
    }

    @Test
    void zerosAndTiesInPythonFormats() {
        py("0,050%|000,001,234%|01,234.5%", "'{:05,.0%}|{:012,.0%}|{:09,.1%}'.format(0.5, 12.34, 12.345)");
        py("05|00003.50|50|*5|0005|-0005", "'{:>02}|{:>08.2f}|{:<02}|{:*>02}|{:04}|{:05}'.format(5, 3.5, 5, 5, 5, -5)");
        py("1.2e+03 1.12e+03 2e+01 4e+01 1.4e+03 1.3e+03",
                "'%.2g %.3g %.0e %.0e %.2g %.2g' % (1250, 1125, 25, 35, 1350, 1251)");
        py("005|00ff|-005|   007|007   |+07|0x0f", "'%.3d|%.4x|%.3d|%6.3d|%-6.3d|%+.2d|%#.2x' % (5, 255, -5, 7, 7, 7, 15)");
    }

    @Test
    void pythonFormatsAreExactOrRefused() {
        py("+1.E+08|   1.|1.500|0,001e+16|ab000|0,000,001E+03",
                "'{:+#.0E}|{:#5.0f}|{:#.4g}|{:09,}|{:05}|{:013,.0E}'.format(123456789.125, 1.0, 1.5, 1e16, 'ab', 1125.0)");
        py("9.9999999999999995e-08 9.99999999999999916e+22", "'%.16e %.17e' % (1e-7, 1e23)");
        for (String bad : new String[] {"'{:*=#5}'.format('a')", "'{:.3d}'.format(1)", "'{:,x}'.format(255)",
            "'{:+}'.format('a')", "'{:#c}'.format(65)"}) {
            raises("ValueError", bad);
        }
        py("1.e+16|1.e+16|1.5", "'{:#}|{:#,}|{:#}'.format(1e16, 1e16, 1.5)");
        py("****1", "'{:*=#5}'.format(1)");
        for (String large : new String[] {"int(1e100)", "'%d' % 1e19", "round(-1e300)"}) {
            raises("OverflowError", large);
        }
    }

    @Test
    void pythonCallsNeedTheirArguments() {
        for (String s : new String[] {"[].append()", "len()", "[1].insert(0)", "round()", "'a'.join()",
            "int(None)", "float(None)", "round(ndigits=1)", "math.hypot('a')"}) {
            raises("TypeError", "import math\n    " + s);
        }
        py("0 0.0 False [] 1 2", "'%s %s %s %s %s %s' % (int(), float(), bool(), list(), {'a': 1}.get('a'), round(number=2.4))");
    }

    @Test
    void roundingKeepsEveryDigit() {
        py("100000000000000010 -20 20 40 0", "'%d %d %d %d %d' % (round(100000000000000006, -1),"
                + " round(-25, -1), round(15, -1), round(35, -1), round(5000000000000000000, -19))");
        py("0.0 -0.0 0.0", "'%s %s %s' % (round(1.0, -309), round(-1.0, -400), round(1.0, -308))");
        raises("OverflowError", "round(9223372036854775807, -1)");
        raises("OverflowError", "round(6000000000000000000, -19)");
    }

    @Test
    void mathRefusesWhatItCannotAnswer() {
        for (String s : new String[] {"log10(0)", "asin(2)", "acos(-1.5)", "log(8, 0)", "sin(float('inf'))"}) {
            raises("ValueError", "import math\n    math." + s);
        }
        js("13,0,5,4.9999999999999995e+200", "[Math.hypot(3, 4, 12), Math.hypot(), Math.hypot(-5), Math.hypot(3e200, 4e200)].join()");
    }

    @Test
    void pythonBitwiseNeedsIntegers() {
        for (String s : new String[] {"1.5 & 1", "1 | 2.0", "1 ^ 1.0", "1.0 << 2", "4 >> 1.0"}) {
            raises("TypeError", s);
        }
        py("1 True", "'%s %s' % (5 & True, True & True)");
    }

    @Test
    void aFunctionsVariablesAreItsOwnFromTheStart() {
        py("caught 1", "x = 1\ndef f():\n    y = x\n    x = 2\n    return y\n"
                + "try:\n    f()\n    r = 'wrong'\nexcept NameError:\n    r = 'caught'\nr + ' ' + str(x)");
        py("caught", "def f():\n    x = 1\n    del x\n    return x\n"
                + "try:\n    f()\n    r = 'wrong'\nexcept UnboundLocalError:\n    r = 'caught'\nr");
        // what is not assigned here, or is declared, is still found further out
        py("1 5 3", "x = 1\ny = 1\ndef f():\n    def g():\n        global y\n        y = y + 4\n    g()\n"
                + "    n = 2\n    def h():\n        nonlocal n\n        n += 1\n    h()\n    return '%d %d %d' % (x, y, n)\nf()");
        raises("NameError", "del nothing");
    }

    @Test
    void repeatingInPlaceKeepsTheList() {
        py("[1, 1, 1] [1, 1, 1] []", "a = [1]\nb = a\na *= 3\nbox = [[2]]\nc = box[0]\nbox[0] *= 0\n'%s %s %s' % (a, b, c)");
    }

    @Test
    void aFinallyHidesNoLimit() {
        final ScriptEngine e = ScriptEngine.javascript();
        e.setMaxSteps(10000);
        assertThrows(ScriptException.class, () -> e.eval(
                "function f(){try{while(true){}}finally{return 42}} f()"));
        js("42", "function f(){try{throw 'x'}finally{return 42}} f()");
    }

    @Test
    void deleteLeavesAVariable() {
        js("false,number,true", "let x = 1; let r = delete x; [r, typeof x, delete nothing].join()");
    }

    @Test
    void literalsReadAsWritten() {
        js("100,100", "[1.e2, 1.0e2].join()");
        py("100.0 0.5", "'%s %s' % (1.e2, 5.e-1)");
        js("caught", "let r = 'read'; try { JSON.parse('\\u000b1') } catch (e) { r = 'caught' } r");
        // adjacent literals are joined once, not copied for each
        final StringBuilder many = new StringBuilder();
        for (int i = 0; i < 300000; i++) {
            many.append("'x' ");
        }
        assertTimeoutPreemptively(java.time.Duration.ofSeconds(20), () -> {
            assertEquals(300000, String.valueOf(ScriptEngine.python().eval(many.toString())).length());
        });
    }

    @Test
    void syntaxErrorsNameAPlaceInTheSource() {
        for (String s : new String[] {"'\\u", "'\\x"}) {
            for (ScriptEngine e : new ScriptEngine[] {ScriptEngine.javascript(), ScriptEngine.python()}) {
                ScriptException x = assertThrows(ScriptException.class, () -> e.compile(s));
                assertTrue(x.getStartOffset() <= x.getEndOffset() && x.getEndOffset() <= s.length(), s);
            }
        }
        ScriptException x = assertThrows(ScriptException.class,
                () -> ScriptEngine.javascript().compile("let x=1; let x=2"));
        assertEquals("14 13 14", x.getColumn() + " " + x.getStartOffset() + " " + x.getEndOffset());
    }

    @Test
    void aValueNestedTooDeeplyForJavaIsRefused() {
        assertThrows(ScriptException.class, () -> ScriptEngine.python().eval(
                "x = range(1)\nfor i in range(1200):\n    x = [x]\nx"));
    }

    @Test
    void paddingCopiesNoMoreThanItAdds() {
        final ScriptEngine e = ScriptEngine.javascript();
        e.setMaxSteps(30000000);
        assertTimeoutPreemptively(java.time.Duration.ofSeconds(20), () -> {
            e.eval("var f = 'x'.repeat(1000000); for (var i = 0; i < 1000000; i++) { ''.padStart(1, f) }");
        });
    }

    @Test
    void anUnboundVariableIsNamedForWhoseItIs() {
        py("name", "def f():\n    def g():\n        return x\n    try:\n        return g()\n"
                + "    except UnboundLocalError:\n        return 'local'\n    except NameError:\n        return 'name'\n    x = 1\nf()");
        py("local", "def f():\n    x = 1\n    del x\n    try:\n        del x\n"
                + "    except UnboundLocalError:\n        return 'local'\nf()");
        py("10 1", "x = 10\ndef f():\n    g = lambda: [1 for i in [1] if (x := 1)]\n    return x\n"
                + "def h():\n    return [1 for i in [1] if (y := 1)][0]\n'%s %s' % (f(), h())");
        raises("TypeError", "import math\n    math.hypot(float('inf'), 'a')");
        py("inf", "import math\nstr(math.hypot(1, float('-inf')))");
    }

    @Test
    void theSmallestNumbersHaveAnEndInAnyBase() {
        js("1", "var s = (5e-324).toString(2); s.length == 1076 && s.charAt(1075) == '1' ? 1 : s.length");
        js("0.1", "(0.5).toString(2)");
        js("true", "(1e-310).toString(36).length < 300");
    }

    @Test
    void aHandlersNameForTheErrorEndsWithTheHandler() {
        py("gone", "def f():\n    try:\n        raise ValueError('x')\n    except ValueError as err:\n        pass\n"
                + "    try:\n        return err\n    except UnboundLocalError:\n        return 'gone'\nf()");
        py("gone x", "def g():\n    try:\n        raise ValueError('x')\n    except ValueError as err:\n        return str(err)\n"
                + "r = g()\nerr = 1\ntry:\n    raise ValueError('y')\nexcept ValueError as err:\n    pass\n"
                + "try:\n    err\n    r = 'kept'\nexcept NameError:\n    r = 'gone ' + r\nr");
        py("ok", "try:\n    raise ValueError('x')\nexcept ValueError as err:\n    del err\n'ok'");
    }

    @Test
    void whatAnFStringAssignsIsTheFunctions() {
        py("local", "x = 7\ndef f():\n    try:\n        r = x\n    except UnboundLocalError:\n        r = 'local'\n"
                + "    f'{(x := 1)}'\n    return r\nf()");
        py("1 1 7", "x = 7\ndef f():\n    s = f'{(x := 1)}'\n    return s + ' ' + str(x)\nf() + ' ' + str(x)");
    }
}
