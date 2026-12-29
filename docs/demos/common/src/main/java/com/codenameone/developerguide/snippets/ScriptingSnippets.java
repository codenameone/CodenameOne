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
package com.codenameone.developerguide.snippets;

import com.codename1.io.Log;
import com.codename1.script.ScriptDebugger;
import com.codename1.script.ScriptEngine;
import com.codename1.script.ScriptException;
import com.codename1.script.ScriptFunction;
import com.codename1.script.ScriptObject;

import java.util.HashMap;
import java.util.Map;

/** The scripting chapter's examples, compiled so they cannot drift. */
public final class ScriptingSnippets {
    private ScriptingSnippets() {
    }

    public static Object run() {
        // tag::scripting-run[]
        ScriptEngine js = ScriptEngine.javascript();
        js.set("price", Integer.valueOf(40));
        Object total = js.eval("const tax = 0.2; price * (1 + tax)");   // 48.0

        ScriptEngine py = ScriptEngine.python();
        py.eval("def label(name, n):\n    return f'{name}: {n:>3}'");
        Object label = py.call("label", "apples", Integer.valueOf(12)); // "apples:  12"
        // end::scripting-run[]
        return total + String.valueOf(label);
    }

    public static ScriptEngine host() {
        // tag::scripting-host[]
        final Map<String, String> cells = new HashMap<>();
        cells.put("A1", "42");

        ScriptEngine engine = ScriptEngine.javascript();
        engine.set("sheet", new ScriptObject() {
            @Override
            public Object getMember(String name) {
                if ("value".equals(name)) {
                    return (ScriptFunction) args -> cells.get(String.valueOf(args[0]));
                }
                return null;            // the script sees no other member
            }

            @Override
            public boolean setMember(String name, Object value) {
                return false;           // assigning is an error in the script
            }
        });
        Log.p("A1 is " + engine.eval("sheet.value('A1')"));
        // end::scripting-host[]
        return engine;
    }

    public static void limits() {
        // tag::scripting-limits[]
        ScriptEngine engine = ScriptEngine.javascript();
        engine.setMaxSteps(200000);
        engine.setOutput((text, partial) -> Log.p("script: " + text));
        try {
            engine.eval("console.log('counting'); let n = 0; while (true) { n++ }");
        } catch (ScriptException e) {
            Log.p("Line " + e.getLine() + ", column " + e.getColumn() + ": " + e.getMessage());
        }
        // end::scripting-limits[]
    }

    public static void debug() {
        // tag::scripting-debug[]
        ScriptDebugger debugger = new ScriptDebugger();
        debugger.setBreakpoint(3);
        debugger.setListener((d, line) -> {
            Log.p("Stopped at line " + line + " in " + d.getFrameName(0));
            Log.p("Variables: " + d.getVariables(0, true));
            Log.p("total * 2 is " + d.evaluate("total * 2", 0));
            return ScriptDebugger.STEP_OVER;
        });

        ScriptEngine engine = ScriptEngine.javascript();
        engine.setDebugger(debugger);
        engine.eval("let price = 40;\nlet total = price * 1.2;\ntotal = Math.round(total);\ntotal");
        // end::scripting-debug[]
    }
}
