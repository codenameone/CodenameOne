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
import java.util.List;
import java.util.Map;

/// Runs JavaScript or Python source inside the application, with no reflection and no
/// access to anything the host did not hand it.
///
/// A script sees only the globals the host `set`s and a small standard library:
/// strings, lists, maps, `Math`/`JSON` in JavaScript and `math`, `json` and `random` in
/// Python. Hand it objects by implementing `ScriptObject` and functions by implementing
/// `ScriptFunction`. Values cross the boundary as `String`, `Boolean`, `Double` (JavaScript
/// numbers and Python floats), `Long` (Python ints), `java.util.List`, `java.util.Map` and
/// null; other Java numbers and arrays are converted on the way in.
///
/// Every engine counts steps, so a runaway loop ends in a `ScriptException` instead of
/// hanging the application:
///
/// ```java
/// ScriptEngine py = ScriptEngine.python();
/// py.set("rate", Double.valueOf(0.17));
/// py.eval("total = 100 * (1 + rate)");
/// Object total = py.get("total");
/// ```
///
/// The engine runs on the thread that calls it; scripts are single threaded.
public final class ScriptEngine {
    /// Receives what a script prints.
    public interface Output {
        /// One line, or part of one when `partial` is true (Python's `end=` argument).
        ///
        /// #### Parameters
        ///
        /// - `text`: the text, without the line break
        ///
        /// - `partial`: true when the line continues with the next call
        void print(String text, boolean partial);
    }

    private final boolean py;
    private final Ctx ctx;
    private final Scope globals = new Scope(null, true);
    private Output output;
    /// True while a run is under way, so a call back into the engine joins it.
    private boolean running;

    private ScriptEngine(boolean py) {
        this.py = py;
        this.ctx = new Ctx(this, py, 10000000L, 200);
    }

    /// A JavaScript engine.
    ///
    /// #### Returns
    ///
    /// a new engine with empty globals
    public static ScriptEngine javascript() {
        return new ScriptEngine(false);
    }

    /// A Python engine.
    ///
    /// #### Returns
    ///
    /// a new engine with empty globals
    public static ScriptEngine python() {
        return new ScriptEngine(true);
    }

    /// Whether this engine runs Python.
    ///
    /// #### Returns
    ///
    /// true for Python, false for JavaScript
    public boolean isPython() {
        return py;
    }

    /// Limits how many steps one `eval` or `call` may take; the default is ten million.
    ///
    /// #### Parameters
    ///
    /// - `steps`: the limit
    public void setMaxSteps(long steps) {
        ctx.maxSteps = steps;
    }

    /// Limits how deeply script functions may recurse; the default is 200.
    ///
    /// #### Parameters
    ///
    /// - `depth`: the limit
    public void setMaxDepth(int depth) {
        ctx.maxDepth = depth;
    }

    /// Where `print` and `console.log` go; by default they go to standard out.
    ///
    /// #### Parameters
    ///
    /// - `output`: the receiver, or null for the default
    public void setOutput(Output output) {
        this.output = output;
    }

    /// Checks source for syntax errors without running it.
    ///
    /// #### Parameters
    ///
    /// - `source`: the script
    ///
    /// #### Throws
    ///
    /// - `ScriptException`: describing the first syntax error
    public void compile(String source) {
        parse(source);
    }

    private Node parse(String source) {
        return py ? new PyParser(source).program() : new JsParser(source).program();
    }

    /// Runs a script.
    ///
    /// #### Parameters
    ///
    /// - `source`: the script
    ///
    /// #### Returns
    ///
    /// the value of the last expression statement, or null
    ///
    /// #### Throws
    ///
    /// - `ScriptException`: on a syntax or runtime error, or a limit reached
    public Object eval(String source) {
        Node program = parse(source);
        return run(program, null, null, null);
    }

    /// The one entry from Java into a run: `eval`, `call` and a script function called
    /// from Java all come through here. A call made while no run is active starts one,
    /// with a fresh step budget, depth and flow. A call made while one is (Java calling
    /// back into the engine from a host function) joins it: the budget keeps counting,
    /// or a host callback would reset it on every turn of a loop and the limit would
    /// never be reached, and the caller's flow and depth come back when it returns.
    ///
    /// Exactly one of `program` and `fn` is non-null; `name` names `fn` in errors, or is
    /// null to invoke `fn` directly as a `Callable`. The result is already a host value: a
    /// range is made a list inside the run, on the run's own budget.
    Object run(Node program, Object fn, Object[] args, String name) {
        boolean outer = !running;
        int flow = ctx.flow;
        Object ret = ctx.ret;
        int depth = ctx.depth;
        ScriptDebugger dbg = outer ? ctx.debugger : null;
        try {
            if (outer) {
                running = true;
                ctx.begin();
            }
            ctx.flow = Ctx.NORMAL;
            if (dbg != null) {
                dbg.begin(ctx, program != null);
            }
            if (program != null) {
                return toHost(program.eval(ctx, globals));
            }
            if (name == null && fn instanceof Callable) {
                return toHost(((Callable) fn).invoke(ctx, null, args, null, null, 0));
            }
            return toHost(Node.Call.invoke(ctx, fn, null, args, null, null, 0, name));
        } catch (StackOverflowError e) {
            throw new ScriptException("RecursionError: the script recursed too deeply", 0, //NOPMD PreserveStackTrace - script error replaces it
                    new ScriptError("RecursionError", "maximum recursion depth exceeded"));
        } catch (OutOfMemoryError e) {
            throw new ScriptException("MemoryError: the script needs more memory than there is", 0, //NOPMD PreserveStackTrace - script error replaces it
                    new ScriptError("MemoryError", "out of memory"));
        } finally {
            if (outer) {
                running = false;
                ctx.flow = Ctx.NORMAL;
            } else {
                ctx.flow = flow;
                ctx.ret = ret;
                ctx.depth = depth;
            }
            if (dbg != null) {
                dbg.end();
            }
        }
    }

    /// Attaches a debugger to the scripts this engine runs, or detaches it.
    ///
    /// The debugger pauses on the thread running the script: its listener is called
    /// synchronously at a breakpoint or step, and the script resumes when the listener
    /// returns. No thread or lock is involved, so a UI shows its paused state with a
    /// modal (`invokeAndBlock`) loop on the EDT.
    ///
    /// #### Parameters
    ///
    /// - `debugger`: the debugger, or null to run at full speed
    public void setDebugger(ScriptDebugger debugger) {
        ctx.debugger = debugger;
    }

    /// Sets a global.
    ///
    /// #### Parameters
    ///
    /// - `name`: the name scripts use
    ///
    /// - `value`: the value, converted as described above
    public void set(String name, Object value) {
        globals.declare(name, fromHost(value), false);
    }

    /// Reads a global.
    ///
    /// #### Parameters
    ///
    /// - `name`: the name
    ///
    /// #### Returns
    ///
    /// its value, or null when it is not defined
    public Object get(String name) {
        if (!running) {
            // making a range a list is counted in steps, and a read on its own is no part of
            // the run before it: without this, reading one global often enough would fail
            ctx.steps = 0;
        }
        return globals.find(name) == null ? null : toHost(globals.get(name));
    }

    /// Calls a function the script defined.
    ///
    /// #### Parameters
    ///
    /// - `name`: the global function name
    ///
    /// - `args`: the arguments
    ///
    /// #### Returns
    ///
    /// what it returned
    ///
    /// #### Throws
    ///
    /// - `ScriptException`: if it is not a function or fails
    public Object call(String name, Object... args) {
        Object f = globals.find(name) == null ? null : globals.get(name);
        if (!(f instanceof ScriptFunction)) {
            throw new ScriptException((py ? "NameError: " : "TypeError: ") + name
                    + " is not a function", 0, null);
        }
        Object[] a = new Object[args == null ? 0 : args.length];
        for (int i = 0; i < a.length; i++) {
            a[i] = fromHost(args[i]);
        }
        return run(null, f, a, name);
    }

    // ------------------------------------------------------------------ package API

    void print(String text, String end, boolean partial) {
        String t = text + end;
        if (output != null) {
            output.print(t, partial);
        } else {
            // standard out rather than Log: the engine depends on nothing above
            // java.*, so it runs wherever the class library does
            System.out.print(partial ? t : t + "\n"); //NOPMD SystemPrintln - the documented default when no Output is set
        }
    }

    Object builtin(String name) {
        String[] fns = py ? Builtins.PY_GLOBALS : Builtins.JS_GLOBALS;
        for (String f : fns) {
            if (f.equals(name)) {
                return new Builtins.Fn(name, ctx);
            }
        }
        for (String e : py ? Builtins.PY_ERRORS : Builtins.JS_ERRORS) {
            if (e.equals(name)) {
                return new Builtins.ErrorType(name, ctx);
            }
        }
        if (!py && Builtins.functions(name) != null && Character.isUpperCase(name.charAt(0))
                || !py && "console".equals(name)) {
            return new Builtins.Module(name, ctx);
        }
        return null;
    }

    Object module(String name) {
        if (py && ("math".equals(name) || "json".equals(name) || "random".equals(name))) {
            return new Builtins.Module(name, ctx);
        }
        Object g = globals.find(name) == null ? null : globals.get(name);
        return g instanceof ScriptObject ? g : null;
    }

    /// Normalizes a Java value into the interpreter's value set.
    Object fromHost(Object v) {
        if (v == null || v instanceof String || v instanceof Boolean || v instanceof Double
                || v instanceof List || v instanceof Map || v instanceof ScriptObject
                || v instanceof ScriptFunction || v instanceof Range) {
            return v;
        }
        if (v instanceof Long) {
            return py ? v : Double.valueOf(((Long) v).doubleValue());
        }
        if (v instanceof Integer || v instanceof Short || v instanceof Byte) {
            long l = ((Number) v).longValue();
            return py ? (Object) Long.valueOf(l) : Double.valueOf(l);
        }
        if (v instanceof Float) {
            return Double.valueOf(((Float) v).doubleValue());
        }
        if (v instanceof Character) {
            return String.valueOf(((Character) v).charValue());
        }
        if (v instanceof Object[]) {
            Object[] a = (Object[]) v;
            List<Object> l = new ArrayList<Object>(a.length);
            for (Object o : a) {
                l.add(fromHost(o));
            }
            return l;
        }
        List<Object> prim = fromPrimitiveArray(v);
        if (prim != null) {
            return prim;
        }
        return String.valueOf(v);
    }

    /// A primitive array as a list of script values, or null when `v` is not one.
    /// `Object[]` does not match these, so each element type is its own case.
    private List<Object> fromPrimitiveArray(Object v) {
        List<Object> l = new ArrayList<Object>();
        if (v instanceof int[]) {
            for (int x : (int[]) v) {
                l.add(fromHost(Integer.valueOf(x)));
            }
        } else if (v instanceof long[]) {
            for (long x : (long[]) v) {
                l.add(fromHost(Long.valueOf(x)));
            }
        } else if (v instanceof double[]) {
            for (double x : (double[]) v) {
                l.add(Double.valueOf(x));
            }
        } else if (v instanceof float[]) {
            for (float x : (float[]) v) {
                l.add(Double.valueOf(x));
            }
        } else if (v instanceof short[]) {
            for (short x : (short[]) v) {
                l.add(fromHost(Short.valueOf(x)));
            }
        } else if (v instanceof byte[]) {
            for (byte x : (byte[]) v) {
                l.add(fromHost(Byte.valueOf(x)));
            }
        } else if (v instanceof char[]) {
            for (char x : (char[]) v) {
                l.add(String.valueOf(x));
            }
        } else if (v instanceof boolean[]) {
            for (boolean x : (boolean[]) v) {
                l.add(Boolean.valueOf(x));
            }
        } else {
            return null;
        }
        return l;
    }

    /// The value handed back to Java: ranges become lists, those inside a list or map too. The
    /// container itself is the script's own, so what Java changes in it the script sees.
    Object toHost(Object v) {
        if (v instanceof Range) {
            return Ops.iterate(v, ctx, 0, false);
        }
        if (v instanceof List || v instanceof Map) {
            hostRanges(v, new java.util.IdentityHashMap<Object, Object>(), 0);
        }
        return v;
    }

    @SuppressWarnings("unchecked")
    private void hostRanges(Object v, Map<Object, Object> seen, int nest) {
        if (seen.put(v, v) != null) {
            return;
        }
        if (nest > Ops.MAX_NEST) {
            // not left as it is: a range further in is a class Java does not know
            throw ctx.error(py ? "RecursionError" : "RangeError", "the value is nested too deeply", 0);
        }
        if (v instanceof List) {
            List<Object> l = (List<Object>) v;
            ctx.charge(l.size() / 16, 0);
            for (int i = 0; i < l.size(); i++) {
                Object o = l.get(i);
                if (o instanceof Range) {
                    l.set(i, toHost(o));
                } else if (o instanceof List || o instanceof Map) {
                    hostRanges(o, seen, nest + 1);
                }
            }
        } else {
            ctx.charge(((Map<?, ?>) v).size() / 16, 0);
            for (Map.Entry<Object, Object> e : ((Map<Object, Object>) v).entrySet()) {
                Object o = e.getValue();
                if (o instanceof Range) {
                    e.setValue(toHost(o));
                } else if (o instanceof List || o instanceof Map) {
                    hostRanges(o, seen, nest + 1);
                }
            }
        }
    }
}
