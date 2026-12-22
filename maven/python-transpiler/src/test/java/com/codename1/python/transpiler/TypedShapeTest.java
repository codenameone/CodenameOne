/*
 * Copyright (c) 2026, Codename One and/or its affiliates. All rights reserved.
 * DO NOT ALTER OR REMOVE COPYRIGHT NOTICES OR THIS FILE HEADER.
 *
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
package com.codename1.python.transpiler;

import com.codename1.python.transpiler.api.PythonTranspiler;
import org.junit.jupiter.api.Test;

import java.io.File;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.regex.Pattern;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/// The shape of the typed code for patterns real programs were measured on.
/// Each of these is an optimization whose loss changes no output: the
/// program still runs, through the generic path, only slower. The
/// conformance programs check what the code answers; this checks that the
/// fast form is still the one emitted.
class TypedShapeTest {

    private static String main(String program) throws Exception {
        return main(program, null);
    }

    /// The main module's Java, with `base` (when not null) as module
    /// `base.py` beside it.
    private static String main(String program, String base) throws Exception {
        Map<String, String> sources = new TreeMap<String, String>();
        sources.put("main.py", program);
        if (base != null) {
            sources.put("base.py", base);
        }
        List<File> classPath = new ArrayList<File>();
        classPath.add(new File(location(com.codename1.io.Util.class)));
        classPath.add(new File(location(com.codename1.python.runtime.Py.class)));
        Map<String, String> out = PythonTranspiler.transpile(sources, "main", com.codename1.python.transpiler.jvm.JvmClassSource.of(classPath),
                new TreeMap<String, String>());
        for (Map.Entry<String, String> e : out.entrySet()) {
            if (e.getKey().endsWith("/py_main.java")) {
                return e.getValue();
            }
        }
        throw new AssertionError("no py_main.java among " + out.keySet());
    }

    /// The typed method whose name ends with `tail`, through the next
    /// method of the class.
    private static String typedBody(String j, String tail) {
        int at = j.indexOf("static ");
        while (at >= 0) {
            int eol = j.indexOf('\n', at);
            String head = j.substring(at, eol);
            if (head.contains(" TM_") && head.contains(tail)) {
                int end = j.indexOf("\n    static ", eol);
                return j.substring(at, end < 0 ? j.length() : end);
            }
            at = j.indexOf("static ", eol);
        }
        throw new AssertionError("no typed method ending " + tail);
    }

    private static String location(Class<?> c) throws Exception {
        return new File(c.getProtectionDomain().getCodeSource().getLocation().toURI()).getPath();
    }

    @Test
    void neverPatchedMethodHasNoPatchedTest() throws Exception {
        // Nothing in the program writes Ball.step: its typed calls are sealed.
        String j = main("class Ball:\n    def __init__(self, x):\n        self.x = x\n"
                + "    def step(self):\n        self.x = self.x + 1\n        return self.x > 3\n\n"
                + "def run(b):\n    n = 0\n    for i in range(5):\n        if b.step():\n            n = n + 1\n"
                + "    return n\n\nprint(run(Ball(0)))\n");
        assertTrue(j.contains(".sealed(new String[] {"), "the never-written method is registered sealed");
        assertFalse(j.contains(".cls.patched"), "no call of a sealed method tests the class");
    }

    @Test
    void classmethodFactoryKeepsClassSealed() throws Exception {
        // A class handed to a classmethod's `cls` does not escape: the
        // class and its subclass stay sealed and their calls untested.
        String j = main("class State:\n    def __init__(self):\n        self.n = 0\n"
                + "    def step(self):\n        self.n = self.n + 1\n        return self.n\n"
                + "    @classmethod\n    def with_fresh(cls):\n        return cls()\n\n"
                + "class Block(State):\n    def step(self):\n        return 7\n\n"
                + "def run(b):\n    return b.step() + b.step()\n\n"
                + "def main():\n    print(run(State.with_fresh()), run(Block.with_fresh()))\n\nmain()\n");
        assertTrue(j.contains(".sealed(new String[] {"), "the classmethod's class is registered sealed");
        assertFalse(j.contains(".cls.patched"), "no call of a sealed method tests the class");
    }

    @Test
    void abstractMethodDispatchesTyped() throws Exception {
        // No instance runs Shape.area's abstract body: the call is a typed
        // virtual method, not the attribute site.
        String j = main("from abc import abstractmethod\n\n"
                + "class Shape:\n    def __init__(self, n):\n        self.n = n\n"
                + "    @abstractmethod\n    def area(self):\n        pass\n\n"
                + "class Sq(Shape):\n    def area(self):\n        return self.n * self.n\n\n"
                + "class Tw(Shape):\n    def area(self):\n        return self.n + self.n\n\n"
                + "def run(s):\n    s.n = s.n + 1\n    return s.area()\n\n"
                + "def main():\n    print(run(Sq(2)) + run(Tw(3)))\n\nmain()\n");
        assertTrue(j.contains(".tv_area_0_"), "the abstract method's call is a typed virtual call");
    }

    @Test
    void constructedAbstractClassKeepsSiteCall() throws Exception {
        // An instance of Shape itself runs the abstract body (None): the
        // overrides alone are not every method the call may run.
        String j = main("from abc import abstractmethod\n\n"
                + "class Shape:\n    def __init__(self, n):\n        self.n = n\n"
                + "    @abstractmethod\n    def area(self):\n        pass\n\n"
                + "class Sq(Shape):\n    def area(self):\n        return self.n * self.n\n\n"
                + "class Tw(Shape):\n    def area(self):\n        return self.n + self.n\n\n"
                + "def run(s):\n    s.n = s.n + 1\n    return s.area()\n\n"
                + "def main():\n    print(run(Sq(2)), run(Tw(3)), run(Shape(1)))\n\nmain()\n");
        assertFalse(j.contains(".tv_area_0_"), "a constructed abstract class keeps the generic call");
    }

    @Test
    void runtimeBuiltClassKeepsPatchedTest() throws Exception {
        // type(name, bases, ns) may override a compiled method unseen.
        String j = main("class Ball:\n    def __init__(self, x):\n        self.x = x\n"
                + "    def step(self):\n        return self.x + 1\n\n"
                + "def run(b):\n    return b.step()\n\n"
                + "S = type('S', (Ball,), {'step': lambda self: 42})\n"
                + "print(run(Ball(0)), run(S(0)))\n");
        assertFalse(j.contains(".sealed("), "a program building classes at run time seals nothing");
    }

    @Test
    void constantBoolIsMarked() throws Exception {
        String j = main("class T:\n    def __bool__(self):\n        \"\"\"Always.\"\"\"\n        return True\n\n"
                + "print(bool(T()))\n");
        assertTrue(j.contains(".constant(Py.TRUE)"), "a __bool__ that only returns True is marked constant");
    }

    @Test
    void nextUnderStopIterationIsDirect() throws Exception {
        String j = main("def first(it):\n    try:\n        v = next(it)\n    except StopIteration:\n"
                + "        return None\n    return v\n\nprint(first(iter([1])))\n");
        assertTrue(j.contains("Builtins.nextOrStop("), "next() in try/except StopIteration calls the runtime");
        assertFalse(j.contains("\"__cn1_next_or_stop__\""), "the desugared helper is not looked up by name");
    }

    @Test
    void generatorPropertyLoopIsTyped() throws Exception {
        String j = main("class Node:\n    def __init__(self, name, kids):\n        self.name = name\n"
                + "        self.kids = kids\n\n    @property\n    def children(self):\n"
                + "        return (k for k in self.kids)\n\n"
                + "def names(n):\n    out = []\n    for c in n.children:\n        out.append(c.name)\n"
                + "    return out\n\nprint(names(Node('r', [Node('a', []), Node('b', [])])))\n");
        assertTrue(Pattern.compile("L\\d+_Node v_c = null;").matcher(j).find(),
                "the loop variable over a generator property is held typed");
    }

    @Test
    void unrelatedClassesKeepTheirOwnMethodTypes() throws Exception {
        // Two classes with a `plus` each, unrelated: one method's argument
        // being unknown must not make the other's result an object.
        String j = main("class V:\n    def __init__(self, x):\n        self.x = x\n"
                + "    def plus(self, o):\n        return V(self.x + o.x)\n\n"
                + "class W:\n    def __init__(self, x):\n        self.x = x\n"
                + "    def plus(self, o):\n        return W(self.x + o.x)\n\n"
                + "for q in [W(1.0), V(1.0)]:\n    print(q.plus(q).x)\n"
                + "print(V(1.0).plus(V(2.0)).x)\n");
        assertTrue(Pattern.compile("static py_main\\.L\\d+_V TM_L\\d+_V_plus\\(").matcher(j).find(),
                "V.plus returns a V, whatever W.plus is given");
    }

    @Test
    void sharedKeywordCallIsVirtual() throws Exception {
        String j = main("class F:\n    def match(self, e, _known=False):\n        return _known or e == 1\n\n"
                + "    def run(self, xs):\n        return [x for x in xs if self.match(x, _known=False)]\n\n"
                + "class G(F):\n    def match(self, e, _known=False):\n        return e == 2\n\n"
                + "print(F().run([1, 2]), G().run([1, 2]))\n");
        String run = typedBody(j, "_F_run(");
        assertTrue(Pattern.compile("\\.tv_match_2_\\d+\\(").matcher(run).find(), "a keyword call every override binds alike is a typed virtual call");
        assertFalse(run.contains("callKw"), "the typed body makes no keyword call at run time");
    }

    @Test
    void localNamedGlobalsKeepsModuleTyped() throws Exception {
        // bs4 keeps a frame's globals in a local named `globals`; only the
        // builtin itself hands the namespace out.
        String src = "class Node:\n    def __init__(self, name, kids):\n        self.name = name\n"
                + "        self.kids = kids\n\n    @property\n    def children(self):\n"
                + "        return (k for k in self.kids)\n\n"
                + "def names(n):\n    out = []\n    for c in n.children:\n        out.append(c.name)\n"
                + "    return out\n\n"
                + "def frame(d):\n    globals = d\n    return globals\n\n"
                + "print(names(Node('r', [Node('a', []), Node('b', [])])), frame({}))\n";
        Pattern typed = Pattern.compile("L\\d+_Node v_c = null;");
        assertTrue(typed.matcher(main(src)).find(), "a local named globals leaves the module's globals stable");
        assertFalse(typed.matcher(main(src.replace("globals = d\n    return globals", "return globals()"))).find(),
                "the builtin itself still does not");
    }

    /// AWFY's harness: a registry function returns one of several classes,
    /// a field holds it, and a method of the instance it makes is called
    /// with an int. The int must reach the typed bodies.
    @Test
    void registryOfClassesKeepsArgumentTypes() throws Exception {
        String j = main("class Base:\n    def loop(self, n):\n        return self.work(n)\n\n"
                + "class A(Base):\n    def work(self, n):\n        return A._calc(n)\n\n"
                + "    @staticmethod\n    def _calc(size):\n        s = 0.0\n        y = 0\n"
                + "        while y < size:\n            s += 2.0 * y / size\n            y += 1\n        return s\n\n"
                + "class B(Base):\n    def work(self, n):\n        return n * 2\n\n"
                + "def pick(name):\n    if name == 'A':\n        return A\n    if name == 'B':\n        return B\n"
                + "    raise ValueError(name)\n\n"
                + "class Runner:\n    def __init__(self, name):\n        self.suite = pick(name)\n        self.inner = 1\n\n"
                + "    def measure(self, bench):\n        return bench.loop(self.inner)\n\n"
                + "    def go(self):\n        return self.measure(self.suite())\n\n"
                + "import sys\nprint(Runner(sys.argv[0]).go())\n");
        assertTrue(Pattern.compile("TM_L\\d+_Runner_measure\\([^)]*L\\d+_Base v_bench\\)").matcher(j).find(),
                "an instance of a class a field holds is typed");
        assertTrue(Pattern.compile("TM_L\\d+_Base_loop\\([^)]*long v_n").matcher(j).find(),
                "a method called on a union of classes takes the argument typed");
        assertTrue(Pattern.compile("static double TM_L\\d+_A__calc\\(long v_size").matcher(j).find(),
                "a staticmethod's first parameter is an argument, not a receiver");
    }

    /// NBody: a zero-argument staticmethod builds the list, and
    /// `from math import sqrt` of a guessed float stays a float.
    @Test
    void staticFactoryAndFromMathAreTyped() throws Exception {
        String j = main("from math import sqrt\n\n"
                + "class Body:\n    def __init__(self, x):\n        self.x = x\n\n"
                + "class System:\n    def __init__(self):\n        self.bodies = self._make()\n\n"
                + "    @staticmethod\n    def _make():\n        return [Body(1.0), Body(4.0)]\n\n"
                + "    def norm(self):\n        t = 0.0\n        for b in self.bodies:\n"
                + "            d = b.x * b.x\n            r = sqrt(d)\n            t += r\n        return t\n\n"
                + "print(System().norm())\n");
        assertTrue(Pattern.compile("static PyList TM_L\\d+_System__make\\(\\)").matcher(j).find(),
                "a staticmethod with no parameters has a typed body");
        assertTrue(Pattern.compile("L\\d+_Body v_b = null;").matcher(j).find(),
                "the list a static factory returns is typed");
        assertTrue(j.contains("double v_r = 0.0;"), "sqrt of a float from `from math import` is a float");
    }

    /// A method only one class defines is called directly even when the
    /// class subclasses another module's: every AWFY benchmark extends
    /// `benchmark.Benchmark`, and its `self.m(..)` calls went through the
    /// inline cache with boxed arguments.
    @Test
    void methodUnderForeignBaseIsDirect() throws Exception {
        String j = main("from base import Base\n\n"
                + "class Q(Base):\n    def run(self):\n        t = 0\n        for i in range(8):\n"
                + "            t += self.cell(i, 3)\n        return t\n\n"
                + "    def cell(self, r, c):\n        return r * c\n\n"
                + "print(Q().run())\n", "class Base:\n    def go(self):\n        return self.run()\n");
        String run = typedBody(j, "_Q_run(");
        assertFalse(run.contains("c_cell_2("), "no dispatch helper for a method one class defines");
        assertTrue(run.contains("pt_"), "the typed method is called directly");
    }

    /// An index computed with an overflow check (a long and its object)
    /// reads and writes the list's array, never a boxed Long.
    @Test
    void pairIndexReadsTheArray() throws Exception {
        String j = main("class S:\n    def sieve(self, flags, size):\n        n = 0\n"
                + "        for i in range(2, size + 1):\n            if flags[i - 1]:\n                n += 1\n"
                + "                k = i + i\n                while k <= size:\n"
                + "                    flags[k - 1] = False\n                    k += i\n"
                + "        return n\n\nprint(S().sieve([True] * 50, 50))\n");
        String body = typedBody(j, "_sieve(");
        // Through locals, the condition ending in the guard ParparVM's
        // translator proves the access by (BytecodeMethod.bceGuardedAccesses):
        // without it the store is a call to the checked element setter.
        java.util.regex.Matcher m = Pattern.compile("final Object\\[\\] (\\w+) = v_flags\\.items;\\s*"
                + "final int (\\w+) = \\(int\\) \\w+;\\s*if \\([^\\n]* && \\2 >= 0 && \\2 < \\1\\.length\\) \\{\\s*"
                + "\\1\\[\\2\\] = (?:Py\\.FALSE|\\$pyF)").matcher(body);
        // Or, in a loop that cannot change the list, through the array and
        // size read before the loop (TypedEmit.hoistLists), still ending in
        // that guard.
        java.util.regex.Matcher h = Pattern.compile("final Object\\[\\] (\\w+) = v_flags\\.items;\\s*"
                + "final int (\\w+) = v_flags\\.ints == null && v_flags\\.floats == null && v_flags\\.bools == null"
                + " \\? v_flags\\.size : 0;"
                + "[\\s\\S]*?final int (\\w+) = \\(int\\) \\w+;\\s*if \\([^\\n]* < \\2 && \\3 >= 0 && \\3 < \\1\\.length\\) \\{\\s*"
                + "\\1\\[\\3\\] = (?:Py\\.FALSE|\\$pyF)").matcher(body);
        assertTrue(m.find() || h.find(), "the store writes the array under a provable guard");
        assertTrue(Pattern.compile("final Object\\[\\] (\\w+) = v_flags\\.items;\\s*"
                + "final int (\\w+) = \\(int\\) \\w+;\\s*if \\([^\\n]* && \\2 >= 0 && \\2 < \\1\\.length\\) \\{\\s*"
                + "\\w+ = \\1\\[\\2\\];").matcher(body).find(), "the read reads the array under a provable guard");
        // `[True] * n` is held as bytes (PyList.bools): the store and the
        // read go to the byte array, under the same provable guard.
        assertTrue(Pattern.compile("final byte\\[\\] (\\w+) = v_flags\\.bools;\\s*"
                + "int (\\w+) = \\1 != null \\? v_flags\\.size : 0;"
                + "[\\s\\S]*?final int (\\w+) = \\(int\\) \\w+;\\s*if \\([^\\n]* < \\2 && \\3 >= 0 && \\3 < \\1\\.length\\) \\{\\s*"
                + "\\1\\[\\3\\] = \\(byte\\) 0;").matcher(body).find(), "the store writes the bytes under a provable guard");
        assertTrue(Pattern.compile("final byte\\[\\] (\\w+) = v_flags\\.bools;\\s*"
                + "final int (\\w+) = \\(int\\) \\w+;\\s*if \\([^\\n]* && \\2 >= 0 && \\2 < \\1\\.length\\) \\{\\s*"
                + "\\w+ = \\1\\[\\2\\] != 0").matcher(body).find(), "the read reads the bytes under a provable guard");
    }
    @Test
    void staticmethodArgumentStoreIsNotAField() throws Exception {
        String j = main("class B:\n    @staticmethod\n    def chain(p, q):\n        p.link = q\n        return p\n\n"
                + "class P(B):\n    def __init__(self):\n        self.link = None\n\n"
                + "class T(B):\n    def __init__(self, nxt):\n        self.nxt = nxt\n\n"
                + "class S:\n    def __init__(self, t):\n        self.cur = t\n\n"
                + "print(B.chain(P(), P()).link is not None, S(T(None)).cur.nxt)\n");
        assertTrue(!Pattern.compile("class L\\w*_B extends[^{]*\\{\\s*[\\w.]+ t_link;").matcher(j).find(),
                "a staticmethod's parameter is not self: link is not a field of the base");
        assertTrue(Pattern.compile("L\\w*_T t_cur;").matcher(j).find(), "cur keeps its exact class");
    }
    @Test
    void methodCallOnGuessedFieldSplits() throws Exception {
        String j = main("class Base:\n    def ok(self):\n        return self.n > 1\n\n"
                + "class T(Base):\n    def __init__(self, n, link, fn):\n        self.n = n\n        self.link = link\n"
                + "        self.function = fn\n\n    def step(self):\n        return self.function(self.link, self.n)\n\n"
                + "def f1(link, n):\n    return link\n\n"
                + "def f2(link, n):\n    return link if n > 0 else None\n\n"
                + "class S:\n    def __init__(self, first):\n        self.cur = first\n\n"
                + "    def run(self):\n        c = 0\n        while self.cur is not None:\n"
                + "            if self.cur.ok():\n                c += 1\n            self.cur = self.cur.step()\n"
                + "        return c\n\nprint(S(T(3, T(1, T(5, None, f2), f1), f2)).run())\n");
        String body = typedBody(j, "_run(");
        assertTrue(Pattern.compile("b_cur == null \\? pt_TM_\\w*_ok\\(").matcher(body).find(),
                "the typed version calls the method directly");
    }
    @Test
    void neverReboundGlobalIsALiteral() throws Exception {
        String j = main("TRACING = False\nLIMIT = 7\n\nclass S:\n    def run(self, n):\n        c = 0\n"
                + "        while c < n:\n            if TRACING:\n                print(c)\n            c += LIMIT\n"
                + "        return c\n\nprint(S().run(50))\n");
        String body = typedBody(j, "_run(");
        assertTrue(!Pattern.compile("\\bg\\(").matcher(body).find(), "no read goes through the globals array");
    }

    @Test
    void closureStoreUsesTheTypedCopy() throws Exception {
        String j = main("class R:\n    def __init__(self):\n        self.count = 3\n\n"
                + "class Q:\n    def __init__(self):\n        self.count = 'x'\n\n"
                + "def make():\n    def fn(rec):\n        rec.count = rec.count - 1\n        return rec.count\n    return fn\n\n"
                + "f = make()\nr = R()\nprint(f(r), f(r))\n");
        assertTrue(Pattern.compile("\\w+ == \\w+ && !\\w+\\.extra\\) \\{\\s*if \\(\\w+ instanceof Long\\)").matcher(j).find(),
                "the store writes the typed slot through the copy the reads use");
    }

    @Test
    void divisionOverGuessedOperandsSplits() throws Exception {
        String j = main("class B:\n    def __init__(self, x):\n        self.x = x\n\n"
                + "class S:\n    def __init__(self):\n        self.bs = [B(1.0), B(3.0)]\n\n"
                + "    def step(self, dt):\n        a = self.bs[0]\n        b = self.bs[1]\n"
                + "        d = a.x - b.x\n        mag = dt / (d * d)\n        return mag\n\n"
                + "def poke(o, v):\n    o.x = v\n\n"
                + "for q in [B(2.0), 3]:\n    try:\n        poke(q, q)\n    except Exception:\n        pass\n"
                + "print(S().step(0.5))\n");
        // The quotient is a float whichever way ran (no class of the program
        // answers an operator), so the generic way's answer comes back into
        // the typed local instead of guessing it.
        assertTrue(Pattern.compile("v_mag = \\(x_d == null \\? h_div\\(v_dt, .*: Typed\\.asFloat\\(").matcher(j).find(),
                "a division over a guessed local runs typed while the guess holds");
    }
}
