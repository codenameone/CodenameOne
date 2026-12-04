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
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;

/// Breakpoints, stepping, frames, variables and watches of the cooperative debugger.
class ScriptDebuggerTest {
    private static final String JS = "function add(a, b) {\n"
            + "  var s = a + b;\n"
            + "  return s;\n"
            + "}\n"
            + "var x = 1;\n"
            + "var y = add(x, 2);\n"
            + "var z = y * 10;\n"
            + "z;\n";

    /// Records each stop as "line:frame" and replays a list of actions.
    private static class Script implements ScriptDebugger.Listener {
        final List<String> stops = new ArrayList<String>();
        final List<String> notes = new ArrayList<String>();
        final int[] actions;
        int next;

        Script(int... actions) {
            this.actions = actions;
        }

        @Override
        public int paused(ScriptDebugger d, int line) {
            stops.add(line + ":" + d.getFrameName(0));
            inspect(d);
            return next < actions.length ? actions[next++] : ScriptDebugger.CONTINUE;
        }

        void inspect(ScriptDebugger d) {
        }
    }

    private static List<String> run(String src, Script s, int... bps) {
        ScriptEngine e = ScriptEngine.javascript();
        ScriptDebugger d = new ScriptDebugger();
        for (int b : bps) {
            d.setBreakpoint(b);
        }
        d.setListener(s);
        e.setDebugger(d);
        e.eval(src);
        return s.stops;
    }

    @Test
    void breakpointsAndContinue() {
        assertEquals("[6:<script>, 3:add]", run(JS, new Script(), 6, 3).toString());
    }

    @Test
    void stepOverIntoAndOut() {
        assertEquals("[6:<script>, 7:<script>, 8:<script>]",
                run(JS, new Script(ScriptDebugger.STEP_OVER, ScriptDebugger.STEP_OVER), 6).toString());
        assertEquals("[6:<script>, 2:add, 3:add, 7:<script>]",
                run(JS, new Script(ScriptDebugger.STEP_INTO, ScriptDebugger.STEP_OVER, ScriptDebugger.STEP_OVER), 6)
                        .toString());
        assertEquals("[2:add, 7:<script>]", run(JS, new Script(ScriptDebugger.STEP_OUT), 2).toString());
    }

    @Test
    void framesVariablesAndWatches() {
        Script s = new Script() {
            @Override
            void inspect(ScriptDebugger d) {
                notes.add(d.getFrameCount() + " " + d.getFrameName(1) + "@" + d.getFrameLine(1));
                notes.add(d.getVariables(0, false).toString());
                notes.add(d.getVariables(1, true).get("x"));
                notes.add(d.evaluate("a * 100 + b", 0));
                notes.add(d.evaluate("nope + 1", 0).startsWith("<") ? "err" : "?");
            }
        };
        run(JS, s, 3);
        assertEquals("2 <script>@6", s.notes.get(0));
        assertEquals("{a=1, b=2, s=3}", s.notes.get(1));
        assertEquals("1", s.notes.get(2));
        assertEquals("102", s.notes.get(3));
        assertEquals("err", s.notes.get(4));
    }

    @Test
    void loopBodyStopsEveryIteration() {
        String src = "var t = 0;\nfor (var i = 0; i < 3; i++) {\n  t += i;\n}\nt;\n";
        assertEquals(3, run(src, new Script(), 3).size());
    }

    @Test
    void pauseThenStop() {
        ScriptEngine e = ScriptEngine.javascript();
        ScriptDebugger d = new ScriptDebugger();
        Script s = new Script(ScriptDebugger.STOP);
        d.setListener(s);
        d.pause();
        e.setDebugger(d);
        assertThrows(ScriptException.class, () -> e.eval(JS));
        assertEquals("[5:<script>]", s.stops.toString());
        assertFalse(d.isPaused());
    }

    @Test
    void pythonStepping() {
        String src = "def sq(n):\n    r = n * n\n    return r\nv = sq(4)\nw = v + 1\n";
        ScriptEngine e = ScriptEngine.python();
        ScriptDebugger d = new ScriptDebugger();
        d.setBreakpoint(4);
        final List<String> seen = new ArrayList<String>();
        d.setListener(new ScriptDebugger.Listener() {
            @Override
            public int paused(ScriptDebugger dbg, int line) {
                seen.add(line + ":" + dbg.getFrameName(0) + dbg.getVariables(0, false));
                return ScriptDebugger.STEP_INTO;
            }
        });
        e.setDebugger(d);
        e.eval(src);
        assertEquals("[4:<script>{}, 2:sq{n=4}, 3:sq{n=4, r=16}, 5:<script>{}]", seen.toString());
    }
}
