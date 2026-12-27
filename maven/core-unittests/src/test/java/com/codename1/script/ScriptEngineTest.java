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
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/// Conformance of the JavaScript and Python interpreters, and the host boundary.
class ScriptEngineTest {
    private static String js(String src) {
        return String.valueOf(ScriptEngine.javascript().eval(src));
    }

    private static String py(String src) {
        Object v = ScriptEngine.python().eval(src);
        return v == null ? "None" : String.valueOf(v);
    }

    @Test
    void javascriptLanguage() {
        assertEquals("7.0", js("let x = 1 + 2 * 3; x"));
        assertEquals("610.0", js("function fib(n){ return n < 2 ? n : fib(n-1)+fib(n-2) } fib(15)"));
        assertEquals("2-4-6", js("const a=[3,1,2]; a.sort((x,y)=>x-y); a.map(v=>v*2).join('-')"));
        assertEquals("{\"a\":1,\"b\":{\"c\":[1,2,3]}}",
                js("let o={a:1, b:{c:[1,2]}}; o.b.c.push(3); JSON.stringify(o)"));
        assertEquals("20.0", js("let s=0; for (let i=0;i<10;i++){ if(i%2) continue; s+=i } s"));
        assertEquals("1+2=3", js("const [p,q]=[1,2]; `${p}+${q}=${p+q}`"));
        assertEquals("boom", js("let m; try { throw new Error('boom') } catch(e) { m = e.message } m"));
        assertEquals("2.0", js("let n=0; for (const k in {x:1,y:2}) n++; n"));
        assertEquals("3.0", js("function mk(){ let c=0; return ()=>++c } const f=mk(); f(); f(); f()"));
        assertEquals("b", js("let r; switch(2){case 1: r='a'; break; case 2: r='b'; break; default: r='c'} r"));
        assertEquals("470.30", js("Math.max(1,5,3) + parseInt('42px') + (0.1+0.2).toFixed(2)"));
        assertEquals("undefined", js("typeof nothingHere"));
        assertEquals("true", js("null ?? true"));
        assertEquals("true", js("({a:null}).a?.b === undefined"));
        assertEquals("12", js("'1' + 2"));
        assertEquals("-1.0", js("'3' - 4"));
        assertEquals("false", js("1 === '1'"));
        assertEquals("true", js("1 == '1'"));
        assertEquals("abc", js("['c','a','b'].sort().join('')"));
        assertEquals("6.0", js("[1,2,3].reduce((a, b) => a + b, 0)"));
        assertEquals("x,y", js("Object.keys({x:1, y:2}).join(',')"));
        assertEquals("6.0", js("function sum(...n){ return n.reduce((a,b)=>a+b) } sum(...[1,2,3])"));
    }

    @Test
    void pythonLanguage() {
        assertEquals("7", py("x = 1 + 2 * 3\nx"));
        assertEquals("610", py("def fib(n):\n    return n if n < 2 else fib(n-1) + fib(n-2)\nfib(15)"));
        assertEquals("[4, 6]", py("a = [3,1,2]\na.sort()\nstr([v*2 for v in a if v > 1])"));
        assertEquals("120", py("s = 0\nfor i in range(10):\n    if i % 2:\n        continue\n"
                + "    s += i\nelse:\n    s += 100\ns"));
        assertEquals("'x' 3.14 1,000,000", py("name='x'\nf'{name!r} {3.14159:.2f} {1000000:,}'"));
        assertEquals("division by zero",
                py("try:\n    1/0\nexcept ZeroDivisionError as e:\n    r = str(e)\nr"));
        assertEquals("1031.0", py("import math\nmath.sqrt(16) + 7 // 2 + 2 ** 10"));
        assertEquals("3", py("def mk():\n    c = 0\n    def inc():\n        nonlocal c\n"
                + "        c += 1\n        return c\n    return inc\nf = mk()\nf(); f()\nf()"));
        assertEquals("(2, 1)", py("a, b = 1, 2\na, b = b, a\nrepr((a, b))").replace('[', '(')
                .replace(']', ')'));
        assertEquals("x=5", py("'%s=%d' % ('x', 5)"));
        assertEquals("[2, 3, 4] [5, 4, 3, 2, 1] 5",
                py("x = [1,2,3,4,5]\nf'{x[1:4]} {x[::-1]} {x[-1]}'"));
        assertEquals("{'a': 0, 'b': 1, 'c': 4}",
                py("repr({k: v*v for k, v in zip('abc', range(3))})"));
        assertEquals("True", py("str(1 < 2 < 3 and not (3 < 2))"));
        assertEquals("[3, 4, 10, 7]",
                py("def f(a, b=2, *rest):\n    return a + b + sum(rest)\nstr([f(1), f(1, 3), f(1, 2, 3, 4), f(a=5)])"));
        assertEquals("big", py("x = 10\nif x > 5:\n    y = 'big'\nelif x > 2:\n    y = 'mid'\n"
                + "else:\n    y = 'small'\ny"));
        assertEquals("-4 1 2.5", py("f'{-7 // 2} {-7 % 4} {5 / 2}'"));
        assertEquals("[1, 2, 3]", py("str(sorted({3, 1, 2, 1}))"));
        assertEquals("a-b-c", py("'-'.join(['a', 'b', 'c'])"));
        assertEquals("2", py("round(2.5)"));
        assertEquals("None", py("def f():\n    pass\nf()"));
    }

    @Test
    void oneExpressionCannotDoWhatTheStepLimitForbidsALoop() {
        // the count is the script's: built before it was counted, this hung or ran out
        // of memory in a single step
        for (String src : new String[] {"'ab' * 10**12", "10**12 * 'ab'", "[1, 2] * 10**12"}) {
            ScriptException e = assertThrows(ScriptException.class, () -> ScriptEngine.python().eval(src), src);
            assertTrue(e.getMessage().contains("steps"), e.getMessage());
        }
        ScriptException js = assertThrows(ScriptException.class,
                () -> ScriptEngine.javascript().eval("'abcdefgh'.repeat(2000000000)"));
        assertTrue(js.getMessage().contains("steps"), js.getMessage());
        // and an ordinary repeat still works, inside a small budget
        ScriptEngine small = ScriptEngine.python();
        small.setMaxSteps(1000);
        assertEquals("ababab", String.valueOf(small.eval("'ab' * 3")));
        assertEquals("[1, 2, 1, 2]", py("[1, 2] * 2"));
        assertEquals("xxxx", js("'x'.repeat(4)"));
        assertThrows(ScriptException.class, () -> small.eval("'ab' * 5000"));
    }

    @Test
    void sourceNestedTooDeeplyIsASyntaxErrorAndNotAStackOverflow() {
        StringBuilder open = new StringBuilder();
        StringBuilder close = new StringBuilder();
        StringBuilder nots = new StringBuilder();
        StringBuilder blocks = new StringBuilder();
        for (int i = 0; i < 20000; i++) {
            open.append('(');
            close.append(')');
            nots.append('!');
            blocks.append('{');
        }
        String[] javascript = {open + "1" + close, nots + "1", blocks.toString(),
                open.toString().replace('(', '[') + close.toString().replace(')', ']')};
        for (String src : javascript) {
            ScriptException e = assertThrows(ScriptException.class, () -> ScriptEngine.javascript().eval(src));
            assertTrue(e.getMessage().startsWith("SyntaxError"), e.getMessage());
        }
        String[] python = {open + "1" + close, nots.toString().replace("!", "not ") + "1",
                nots.toString().replace('!', '-') + "1"};
        for (String src : python) {
            ScriptException e = assertThrows(ScriptException.class, () -> ScriptEngine.python().eval(src));
            assertTrue(e.getMessage().startsWith("SyntaxError"), e.getMessage());
        }
        // what people write is nowhere near the limit
        assertEquals("7.0", js("((((((((((((((((((((7))))))))))))))))))))"));
        assertEquals("3.0", js("var x = 0; if (x == 1) {x = 1} else if (x == 2) {x = 2} else if (x == 3) {x = 4}"
                + " else if (x == 5) {x = 5} else {x = 3} x"));
    }

    // The binary operators are parsed by precedence climbing; every answer here is what
    // Node and CPython give for the same expression.
    @Test
    void binaryOperatorsKeepTheirPrecedenceAndAssociativity() {
        assertEquals("15.0", js("1 + 2 * 3 - 4 / 2 | 8 ^ 3 & 5 << 1"));
        assertEquals("3.0", js("10 - 4 - 3"));
        assertEquals("2.0", js("100 / 10 / 5"));
        assertEquals("12.0", js("1 + 2 << 3 >> 1"));
        assertEquals("512.0", js("2 ** 3 ** 2"));
        assertEquals("-2.0", js("7 - 2 * 3 + 1 - 8 % 3 * 2"));
        assertEquals("true", js("1 == 1 && 2 > 3 || 4 >= 4"));
        assertEquals("15", py("1 + 2 * 3 - 4 // 2 | 8 ^ 3 & 5 << 1"));
        assertEquals("3", py("10 - 4 - 3"));
        assertEquals("2", py("100 // 10 // 5"));
        assertEquals("3", py("5 & 3 | 4 ^ 6"));
        assertEquals("-10", py("~5 + 1 * -2 ** 2"));
        assertEquals("true", py("not 1 == 2 and 3 | 4 > 6"));
    }

    // A bracket cost a frame per precedence level, twenty in JavaScript: the brackets the
    // nesting limit allows overflowed a JDK 17 thread's stack before the limit was reached.
    // A thread with a stack of its own makes that independent of the JDK's default: the old
    // parser overflowed a megabyte under coverage, this one parses in a third of that.
    @Test
    void theBracketsTheLimitAllowsFitASmallStack() throws Exception {
        StringBuilder open = new StringBuilder();
        StringBuilder close = new StringBuilder();
        for (int i = 0; i < 20000; i++) {
            open.append('(');
            close.append(')');
        }
        final String src = open + "1" + close;
        final String[] outcome = new String[2];
        Thread t = new Thread(null, new Runnable() {
            public void run() {
                for (int i = 0; i < 2; i++) {
                    try {
                        (i == 0 ? ScriptEngine.javascript() : ScriptEngine.python()).eval(src);
                        outcome[i] = "evaluated";
                    } catch (ScriptException e) {
                        outcome[i] = e.getMessage();
                    } catch (StackOverflowError e) {
                        outcome[i] = "stack overflow";
                    }
                }
            }
        }, "small-stack", 1024 * 1024);
        t.start();
        t.join();
        assertTrue(outcome[0].startsWith("SyntaxError"), "JavaScript: " + outcome[0]);
        assertTrue(outcome[1].startsWith("SyntaxError"), "Python: " + outcome[1]);
    }

    @Test
    void errorsAndLimits() {
        ScriptException e = assertThrows(ScriptException.class,
                () -> ScriptEngine.python().eval("x = 1\nundefined_name"));
        assertEquals(2, e.getLine());
        assertTrue(e.getMessage().startsWith("NameError"));
        ScriptEngine loop = ScriptEngine.javascript();
        loop.setMaxSteps(1000);
        assertThrows(ScriptException.class, () -> loop.eval("while(true){}"));
        assertThrows(ScriptException.class,
                () -> ScriptEngine.python().eval("def r(n):\n    return r(n+1)\nr(0)"));
        assertThrows(ScriptException.class, () -> ScriptEngine.javascript().eval("let = ;"));
        assertThrows(ScriptException.class, () -> ScriptEngine.python().eval("if x\n  y"));
        for (String div : new String[] {"7 // 0", "7 % 0", "divmod(1, 0)", "7.0 // 0"}) {
            ScriptException z = assertThrows(ScriptException.class,
                    () -> ScriptEngine.python().eval(div));
            assertTrue(z.getMessage().startsWith("ZeroDivisionError"), div);
        }
        assertEquals("9223372036854775807 0 1024 1",
                py("m = -9223372036854775807\nf'{m // -1} {m % -1} {2 ** 10} {7 ** 0}'"));
        ScriptException thrown = assertThrows(ScriptException.class,
                () -> ScriptEngine.python().eval("raise ValueError('bad')"));
        assertTrue(thrown.getMessage().contains("bad"));
    }

    @Test
    void hostObjectsAndFunctions() {
        final Map<String, Object> cells = new HashMap<String, Object>();
        ScriptObject sheet = new ScriptObject() {
            @Override
            public Object getMember(String name) {
                if ("get".equals(name)) {
                    return new ScriptFunction() {
                        @Override
                        public Object call(Object[] args) {
                            return cells.get(String.valueOf(args[0]));
                        }
                    };
                }
                if ("set".equals(name)) {
                    return new ScriptFunction() {
                        @Override
                        public Object call(Object[] args) {
                            cells.put(String.valueOf(args[0]), args[1]);
                            return null;
                        }
                    };
                }
                return null;
            }

            @Override
            public boolean setMember(String name, Object value) {
                return false;
            }
        };
        cells.put("A1", Integer.valueOf(20));
        ScriptEngine py = ScriptEngine.python();
        py.set("sheet", sheet);
        py.eval("sheet.set('A2', sheet.get('A1') * 2 + 1)");
        assertEquals(Long.valueOf(41), cells.get("A2"));

        ScriptEngine js = ScriptEngine.javascript();
        js.set("sheet", sheet);
        js.eval("function double(v) { return v * 2 }\nsheet.set('B1', double(sheet.get('A1')))");
        assertEquals(Double.valueOf(40), cells.get("B1"));
        assertEquals(Double.valueOf(10), js.call("double", Integer.valueOf(5)));

        final List<String> printed = new ArrayList<String>();
        py.setOutput(new ScriptEngine.Output() {
            @Override
            public void print(String text, boolean partial) {
                printed.add(text);
            }
        });
        py.eval("print('a', 'b', sep='-')\nprint(len([1, 2]))");
        assertEquals("[a-b, 2]", printed.toString());
        py.eval("total = sum(range(5))");
        assertEquals(Long.valueOf(10), py.get("total"));
    }

    // Padding, concatenation and a range made whole allocated without paying in steps, so a
    // one-line script asked for gigabytes before the limit was ever checked; a list holding
    // itself recursed until the host stack ran out.
    @Test
    public void everyAllocationAndNestingIsBounded() {
        String[] js = {"''.padStart(2000000000)", "'x'.padEnd(2000000000, 'ab')",
                "var s = 'x'; for (var i = 0; i < 40; i++) { s = s + s; } s.length"};
        for (final String src : js) {
            final ScriptEngine e = ScriptEngine.javascript();
            e.setMaxSteps(100000);
            assertThrows(ScriptException.class, () -> e.eval(src), src);
        }
        String[] py = {"'7'.zfill(2000000000)", "'x'.rjust(2000000000)",
                "a = [1]\nfor i in range(40):\n    a = a + a", "[0 for i in range(10**10)]",
                "list(range(10**10))", "import json\njson.dumps(range(3))"};
        for (final String src : py) {
            final ScriptEngine e = ScriptEngine.python();
            e.setMaxSteps(100000);
            assertThrows(ScriptException.class, () -> e.eval(src), src);
        }
        assertEquals("[1, [...]]", py("a = [1]\na.append(a)\nstr(a)"));
        assertEquals("{'k': {...}}", py("d = {}\nd['k'] = d\nrepr(d)"));
        assertEquals("1,", js("var a = [1]; a.push(a); String(a)"));
        assertThrows(ScriptException.class,
                () -> ScriptEngine.javascript().eval("var a = []; a.push(a); JSON.stringify(a)"));
        assertThrows(ScriptException.class,
                () -> ScriptEngine.python().eval("a = []\nfor i in range(5000):\n    a = [a]\nstr(a)"));
        // ordinary work is unaffected
        assertEquals("007", py("'7'.zfill(3)"));
        assertEquals("  x", js("'x'.padStart(3)"));
    }
}
