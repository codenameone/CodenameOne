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

import com.codename1.python.transpiler.api.PythonSyntaxError;
import com.codename1.python.transpiler.api.PythonTranspiler;
import org.junit.jupiter.api.DynamicTest;
import org.junit.jupiter.api.TestFactory;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/// What a translated program cannot do fails the build at the line that
/// does it, never silently or at run time on a device.
class UnsupportedTest {
    /// Each case: the program, the line the error must name, and a fragment
    /// of the reason.
    private static final String[][] CASES = {
        {"x = 1\nprint(eval('x + 1'))\n", "2", "eval()"},
        {"exec('print(1)')\n", "1", "exec()"},
        {"def f():\n    return compile('1', 'f', 'eval')\n", "2", "compile()"},
        {"m = __import__('os')\n", "1", "__import__()"},
        {"run = eval\n", "1", "eval()"},
        {"import sys\n\ndef t(*a):\n    pass\n\nsys.settrace(t)\n", "6", "sys.settrace"},
        {"def f():\n    x = 1\n    return locals()\n", "3", "locals()"},
        {"x = 1\nfrom java.java.util import NoSuchList\n", "2", "no Java class java.util.NoSuchList"},
        {"import java.java.util\n", "1", "import the Java classes by name"},
        {"from java.java.util import *\n", "1", "imported by name"},
        {"from java.java.lang import StringBuilder\n\nclass L(StringBuilder):\n    pass\n", "3",
            "cannot extend the Java class StringBuilder: it is final"},
        // ImmutableSlots: a store outside the generated constructor.
        {"class Immutable:\n    __slots__ = ('_hash',)\n    def __init__(self, **kwargs):\n        temp = []\n"
            + "        for k, v in kwargs.items():\n            temp.append(type(v))\n            temp.append(v)\n"
            + "            super().__setattr__(k, v)\n        super().__setattr__('_hash', hash(tuple(temp)))\n"
            + "    def __setattr__(self, n, v):\n        raise AttributeError(n)\n    def __eq__(self, o):\n        return True\n"
            + "    def __repr__(self):\n        return ''\n\nclass T(Immutable):\n    __slots__ = ('tag', '_hash')\n"
            + "    def __init__(self, tag):\n        super().__init__(tag=tag)\n"
            + "    def retag(self, t):\n        self.tag = t\n", "22", "on an immutable instance"},
        {"class Immutable:\n    __slots__ = ('_hash',)\n    def __init__(self, **kwargs):\n        temp = []\n"
            + "        for k, v in kwargs.items():\n            temp.append(type(v))\n            temp.append(v)\n"
            + "            super().__setattr__(k, v)\n        super().__setattr__('_hash', hash(tuple(temp)))\n"
            + "    def __setattr__(self, n, v):\n        raise AttributeError(n)\n    def __eq__(self, o):\n        return True\n"
            + "    def __repr__(self):\n        return ''\n\nclass T(Immutable):\n    __slots__ = ('tag', '_hash')\n"
            + "    def __init__(self, tag):\n        super().__init__(tag=tag)\n"
            + "\nt = T(1)\nt.tag = 2\n", "23", "a field of an immutable class"},
    };

    @TestFactory
    List<DynamicTest> rejected() {
        List<DynamicTest> tests = new ArrayList<DynamicTest>();
        for (final String[] c : CASES) {
            tests.add(DynamicTest.dynamicTest(c[2] + " at line " + c[1], () -> {
                Map<String, String> sources = new TreeMap<String, String>();
                sources.put("main.py", c[0]);
                PythonSyntaxError e = assertThrows(PythonSyntaxError.class,
                        () -> PythonTranspiler.transpile(sources, "main", com.codename1.python.transpiler.jvm.JvmClassSource.of(java.util.Collections.<java.io.File>emptyList())));
                assertEquals("main.py", e.file);
                assertEquals(Integer.parseInt(c[1]), e.line);
                assertTrue(e.reason.contains(c[2]), e.getMessage());
            }));
        }
        return tests;
    }

    /// A name the program binds itself is the program's own, not the builtin.
    @TestFactory
    List<DynamicTest> shadowed() {
        List<DynamicTest> tests = new ArrayList<DynamicTest>();
        String[] programs = {
            "def eval(s):\n    return s\nprint(eval('x'))\n",
            "import re\np = re.compile('a+')\n",
        };
        for (final String p : programs) {
            tests.add(DynamicTest.dynamicTest(p.substring(0, p.indexOf('\n')), () -> {
                Map<String, String> sources = new TreeMap<String, String>();
                sources.put("main.py", p);
                assertTrue(!PythonTranspiler.transpile(sources, "main", com.codename1.python.transpiler.jvm.JvmClassSource.of(java.util.Collections.<java.io.File>emptyList())).isEmpty());
            }));
        }
        return tests;
    }
}
