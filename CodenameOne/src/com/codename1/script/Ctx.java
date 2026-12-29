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

/// One run's state: the dialect, the control flow signal and the limits.
final class Ctx {
    static final int NORMAL = 0;
    static final int BREAK = 1;
    static final int CONTINUE = 2;
    static final int RETURN = 3;

    final boolean py;
    final ScriptEngine engine;
    int flow;
    Object ret;
    long steps;
    long maxSteps;
    int depth;
    int maxDepth;
    ScriptDebugger debugger;
    /// Set inside an optional chain once a `?.` met null or undefined: the rest of the
    /// chain is skipped. [Node.Chain] saves and restores it around each chain.
    boolean shorted;

    Ctx(ScriptEngine engine, boolean py, long maxSteps, int maxDepth) {
        this.engine = engine;
        this.py = py;
        this.maxSteps = maxSteps;
        this.maxDepth = maxDepth;
    }

    /// The line of the last step that named one. Work charged where no line is at hand
    /// (writing a list, the JSON writer) passes 0 and is reported at this line.
    int lastLine;

    void step(int line) {
        if (line > 0) {
            lastLine = line;
        }
        steps++;
        if (steps > maxSteps) {
            throw new ScriptException("The script ran more than " + maxSteps + " steps", lastLine,
                    new ScriptError("RuntimeError", "Step limit reached"));
        }
    }

    /// Counts work done in one operation that grows with a number the script chose,
    /// such as the length of `"x" * n`: one step per unit, so a single expression
    /// cannot do what the step limit forbids a loop.
    void charge(long units, int line) {
        if (units > maxSteps - steps) {
            steps = maxSteps;
            step(line);
        }
        steps += units > 0 ? units : 0;
    }

    private static final long FREE_BYTES = 32 << 20;
    private long made;

    /// Counts memory a script asked for. Copying is charged a small fraction of a step, which
    /// is right for its time and lets a script that keeps the copies fill the heap; past the
    /// first megabytes of a run each step therefore buys 16 bytes, whatever made them: the default
    /// budget ends near 200 MB.
    void made(long bytes, int line) {
        made += bytes;
        if (made > FREE_BYTES) {
            charge(Math.min(bytes, made - FREE_BYTES) / 16, line);
        }
    }

    /// Starts a run with its whole budget.
    void begin() {
        steps = 0;
        depth = 0;
        made = 0;
    }

    /// Counts reading through `units` characters, or moving as many list elements.
    void scan(long units, int line) {
        if (units > 1024) {
            charge(units / 1024, line);
        }
    }

    /// Text and lists up to this size are allowed whatever the step limit: a host that gives
    /// a formula a few hundred steps still hands it ordinary text.
    private static final long FREE_SIZE = 1 << 20;

    /// Refuses a string or list of `size` characters or elements when the script could not
    /// have built it one step at a time. Copies are charged a fraction of a step for each
    /// unit, and doubling reaches gigabytes in thirty of them.
    void limitSize(long size, int line) {
        if (size > FREE_SIZE && size > maxSteps) {
            charge(Long.MAX_VALUE, line);
        }
    }

    ScriptException error(String type, String message, int line) {
        return new ScriptException(type + ": " + message, line, new ScriptError(type, message));
    }
}
