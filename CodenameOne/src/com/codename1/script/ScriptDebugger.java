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

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;

/// A debugger for the JavaScript and Python interpreters: breakpoints, stepping,
/// pausing, the call stack, the variables of each frame and watch expressions.
///
/// Debugging is cooperative. The interpreter calls in before every statement; when
/// the debugger decides to stop there it calls `Listener.paused` on the same thread
/// and resumes with the action the listener returns. There are no threads and no
/// locks, so on the EDT a UI stays responsive while paused by running a modal loop
/// (a `Dialog`, or `Display.invokeAndBlock`) inside `paused`.
///
/// ```java
/// String source = "var a = 1;\nvar b = a + 1;\nb;";
/// ScriptEngine e = ScriptEngine.javascript();
/// ScriptDebugger d = new ScriptDebugger();
/// d.setBreakpoint(3);
/// d.setListener(new ScriptDebugger.Listener() {
///     public int paused(ScriptDebugger dbg, int line) {
///         System.out.println(dbg.getVariables(0, false));
///         return ScriptDebugger.STEP_OVER;
///     }
/// });
/// e.setDebugger(d);
/// e.eval(source);
/// ```
///
/// The inspection methods (`getFrameCount`, `getVariables`, `evaluate` and so on)
/// are valid only while paused, inside `paused`.
public final class ScriptDebugger {
    /// Runs on to the next breakpoint.
    public static final int CONTINUE = 0;
    /// Stops at the next statement, entering a function the statement calls.
    public static final int STEP_INTO = 1;
    /// Stops at the next statement of this function or a caller.
    public static final int STEP_OVER = 2;
    /// Stops at the next statement of the caller.
    public static final int STEP_OUT = 3;
    /// Ends the run with a `ScriptException`.
    public static final int STOP = 4;

    /// Told when the script stops.
    public interface Listener {
        /// The script stopped before the statement on `line`.
        ///
        /// #### Parameters
        ///
        /// - `debugger`: the debugger, whose inspection methods are valid until this returns
        ///
        /// - `line`: the 1 based line of the statement about to run
        ///
        /// #### Returns
        ///
        /// what to do next: `CONTINUE`, `STEP_INTO`, `STEP_OVER`, `STEP_OUT` or `STOP`
        int paused(ScriptDebugger debugger, int line);
    }

    /// The call stack of an interpreter outside this package -- the bytecode
    /// interpreter that runs Java -- as `step` sees it while paused.
    public interface Frames {
        /// The number of frames.
        int count();

        /// The name of a frame, 0 being the innermost.
        String name(int frame);

        /// The line a frame is on.
        int line(int frame);

        /// The variables of a frame, by name, shown as text.
        Map<String, String> variables(int frame);
    }

    private Frames foreign;

    /// Called by an interpreter outside this package before each source line,
    /// with breakpoints, stepping and pausing decided as for a script.
    ///
    /// #### Parameters
    ///
    /// - `frames`: the interpreter's stack, read by the inspection methods while paused
    /// - `line`: the line about to run
    ///
    /// #### Returns
    ///
    /// false when the listener chose `STOP` and the program should end
    public boolean step(Frames frames, int line) {
        if (paused) {
            return true;
        }
        int depth = frames.count();
        // every call is a line reached anew, the only line of a loop included
        boolean bp = breakpoints.contains(Integer.valueOf(line));
        boolean stop = pauseRequested || bp
                || mode == STEP_INTO
                || mode == STEP_OVER && depth <= stepDepth
                || mode == STEP_OUT && depth < stepDepth;
        if (!stop || listener == null) {
            return true;
        }
        pauseRequested = false;
        paused = true;
        foreign = frames;
        int action;
        try {
            action = listener.paused(this, line);
        } finally {
            paused = false;
            foreign = null;
        }
        if (action == STOP) {
            mode = CONTINUE;
            return false;
        }
        mode = action;
        stepDepth = depth;
        return true;
    }

    private final Set<Integer> breakpoints = new HashSet<Integer>();
    private final List<String> names = new ArrayList<String>();
    private final List<Integer> lines = new ArrayList<Integer>();
    private final List<Scope> scopes = new ArrayList<Scope>();
    private Listener listener;
    private Ctx ctx;
    private int mode = CONTINUE;
    private int stepDepth;
    private boolean pauseRequested;
    private boolean paused;
    private int prevLine = -1;
    private int prevDepth = -1;
    private Node prevNode;

    /// Sets who is told when the script stops.
    ///
    /// #### Parameters
    ///
    /// - `listener`: the listener; with none the debugger never stops
    public void setListener(Listener listener) {
        this.listener = listener;
    }

    /// Stops at the statements on a line.
    ///
    /// #### Parameters
    ///
    /// - `line`: the 1 based line
    public void setBreakpoint(int line) {
        breakpoints.add(Integer.valueOf(line));
    }

    /// Removes a breakpoint.
    ///
    /// #### Parameters
    ///
    /// - `line`: the 1 based line
    public void removeBreakpoint(int line) {
        breakpoints.remove(Integer.valueOf(line));
    }

    /// Adds the breakpoint when absent and removes it when present, as a gutter click does.
    ///
    /// #### Parameters
    ///
    /// - `line`: the 1 based line
    ///
    /// #### Returns
    ///
    /// true when the line now has a breakpoint
    public boolean toggleBreakpoint(int line) {
        Integer k = Integer.valueOf(line);
        if (breakpoints.remove(k)) {
            return false;
        }
        breakpoints.add(k);
        return true;
    }

    /// Whether a line has a breakpoint.
    ///
    /// #### Parameters
    ///
    /// - `line`: the 1 based line
    ///
    /// #### Returns
    ///
    /// true when it has one
    public boolean hasBreakpoint(int line) {
        return breakpoints.contains(Integer.valueOf(line));
    }

    /// Removes every breakpoint.
    public void clearBreakpoints() {
        breakpoints.clear();
    }

    /// Asks the script to stop at its next statement. A script runs on the thread that
    /// started it, so this is called before the run or from code the script reaches
    /// (a host function, the output callback).
    public void pause() {
        pauseRequested = true;
    }

    /// Whether the script is stopped now.
    ///
    /// #### Returns
    ///
    /// true inside `Listener.paused`
    public boolean isPaused() {
        return paused;
    }

    /// The number of frames on the call stack, the script itself included.
    ///
    /// #### Returns
    ///
    /// the count, 0 when nothing runs
    public int getFrameCount() {
        if (foreign != null) {
            return foreign.count();
        }
        return names.size();
    }

    /// The function a frame runs.
    ///
    /// #### Parameters
    ///
    /// - `frame`: 0 for the innermost frame
    ///
    /// #### Returns
    ///
    /// the function's name, `<anonymous>` for one without, `<script>` for the script
    public String getFrameName(int frame) {
        if (foreign != null) {
            return foreign.name(frame);
        }
        return names.get(names.size() - 1 - frame);
    }

    /// The line a frame is on.
    ///
    /// #### Parameters
    ///
    /// - `frame`: 0 for the innermost frame
    ///
    /// #### Returns
    ///
    /// the 1 based line of the statement the frame runs
    public int getFrameLine(int frame) {
        if (foreign != null) {
            return foreign.line(frame);
        }
        return lines.get(lines.size() - 1 - frame).intValue();
    }

    /// The variables a frame sees, each with its value written as the language writes it.
    ///
    /// #### Parameters
    ///
    /// - `frame`: 0 for the innermost frame
    ///
    /// - `globals`: true to include the script's globals; host objects are always left out
    ///
    /// #### Returns
    ///
    /// the names in order, each to its value; an inner variable hides an outer one
    public Map<String, String> getVariables(int frame, boolean globals) {
        if (foreign != null) {
            return frame < 0 || frame >= foreign.count() ? new TreeMap<String, String>()
                    : new TreeMap<String, String>(foreign.variables(frame));
        }
        Map<String, String> out = new TreeMap<String, String>();
        if (frame < 0 || frame >= scopes.size()) {
            return out;
        }
        Scope from = scopes.get(scopes.size() - 1 - frame);
        for (Scope s = from; s != null; s = s.parent) {
            if (s.parent == null && !globals) {
                break;
            }
            for (Map.Entry<String, Object> e : s.vars.entrySet()) {
                String k = e.getKey();
                Object v = e.getValue();
                // only what the frame itself would find by that name: another variable may hide
                // this one, be it a host object, a local without a value or a declared global
                if (from.find(k) != s || "this".equals(k) || v instanceof ScriptObject) { //NOPMD CompareObjectsWithEquals - the same scope
                    continue;
                }
                out.put(k, show(v));
            }
        }
        return out;
    }

    /// Evaluates a watch expression in a frame. Functions it calls run without stopping.
    ///
    /// #### Parameters
    ///
    /// - `expression`: the expression, in the script's language
    ///
    /// - `frame`: 0 for the innermost frame
    ///
    /// #### Returns
    ///
    /// the value written as the language writes it, or the error in angle brackets
    public String evaluate(String expression, int frame) {
        if (ctx == null || frame < 0 || frame >= scopes.size() || scopes.get(scopes.size() - 1 - frame) == null) {
            return "<not paused>";
        }
        Scope s = scopes.get(scopes.size() - 1 - frame);
        int flow = ctx.flow;
        Object ret = ctx.ret;
        int depth = ctx.depth;
        // a watch gets a budget of its own: it is still bounded, and looking at a program
        // does not use up the steps the program has left
        long steps = ctx.steps;
        long made = ctx.made;
        int lastLine = ctx.lastLine;
        boolean was = paused;
        paused = true;
        ctx.steps = 0;
        ctx.made = 0;
        try {
            Parser p = ctx.py ? new PyParser(expression) : new JsParser(expression);
            Node n = p.expression();
            while (p.peek().type == Lexer.NEWLINE) {
                p.next();
            }
            if (p.peek().type != Lexer.EOF) {
                throw p.error("a watch is one expression");
            }
            return show(n.eval(ctx, s));
        } catch (ScriptException e) {
            return "<" + e.getMessage() + ">";
        } finally {
            ctx.flow = flow;
            ctx.ret = ret;
            ctx.depth = depth;
            ctx.steps = steps;
            ctx.made = made;
            ctx.lastLine = lastLine;
            paused = was;
        }
    }

    /// How much of a value is written out, in steps.
    private static final int SHOW_STEPS = 20000;

    /// A value as text, within a budget of its own: a small graph whose parts are shared can
    /// have more paths through it than memory holds, and looking at it is not the script's
    /// work to pay for.
    private String show(Object v) {
        if (v instanceof String) {
            // cn1-rule: UnpaidOverload - the person at the debugger asked, and the script that was stopped does
            // not pay for it
            return Ops.repr(v);
        }
        if (ctx == null) {
            // cn1-rule: UnpaidOverload - the person at the debugger asked, and the script that was stopped does
            // not pay for it
            return Ops.toStr(v, false);
        }
        long steps = ctx.steps;
        long max = ctx.maxSteps;
        long made = ctx.made;
        ctx.steps = 0;
        ctx.made = 0;
        ctx.maxSteps = SHOW_STEPS;
        try {
            return Ops.toStr(v, ctx.py, ctx);
        } catch (ScriptException e) {
            return "<too large to show>";
        } finally {
            ctx.steps = steps;
            ctx.maxSteps = max;
            ctx.made = made;
        }
    }

    /// A loop starts another turn: its first statement is a new stop, though it is on the
    /// line the last turn ended on.
    void turn() {
        if (!paused) {
            prevLine = -1;
        }
    }

    /// - `script`: whether a script runs, which is a frame; a function called from Java
    /// enters its own
    void begin(Ctx c, boolean script) {
        ctx = c;
        names.clear();
        lines.clear();
        scopes.clear();
        prevNode = null;
        prevLine = -1;
        prevDepth = -1;
        mode = CONTINUE;
        if (script) {
            enter("<script>", 1);
        }
    }

    void end() {
        names.clear();
        lines.clear();
        scopes.clear();
        prevNode = null;
        ctx = null;
    }

    void enter(String name, int line) {
        names.add(name == null ? "<anonymous>" : name);
        lines.add(Integer.valueOf(line));
        scopes.add(null);
    }

    void exit() {
        int n = names.size() - 1;
        if (n >= 0) {
            names.remove(n);
            lines.remove(n);
            scopes.remove(n);
        }
    }

    void statement(Ctx c, Node n, Scope s) {
        if (paused || names.isEmpty()) {
            return;
        }
        if (ctx == null) {
            ctx = c;
        }
        int depth = names.size();
        int top = depth - 1;
        int line = n.line;
        lines.set(top, Integer.valueOf(line));
        scopes.set(top, s);
        // a statement nested on its parent's line (if (x) { y(); }) is the same stop;
        // the same statement again (a loop's body) is a new one
        boolean bp = breakpoints.contains(Integer.valueOf(line))
                && !(line == prevLine && depth == prevDepth && n != prevNode); //NOPMD CompareObjectsWithEquals - node identity
        prevLine = line;
        prevDepth = depth;
        prevNode = n;
        boolean stop = pauseRequested || bp
                || mode == STEP_INTO
                || mode == STEP_OVER && depth <= stepDepth
                || mode == STEP_OUT && depth < stepDepth;
        if (!stop || listener == null) {
            return;
        }
        pauseRequested = false;
        paused = true;
        int action;
        try {
            action = listener.paused(this, line);
        } finally {
            paused = false;
        }
        if (action == STOP) {
            mode = CONTINUE;
            throw ScriptException.stopped(line);
        }
        mode = action;
        stepDepth = depth;
    }
}
