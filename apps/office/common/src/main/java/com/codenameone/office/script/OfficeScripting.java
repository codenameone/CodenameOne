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
package com.codenameone.office.script;

import com.codename1.ai.Tool;
import com.codename1.io.JSONParser;
import com.codename1.script.ScriptDebugger;
import com.codename1.script.ScriptEngine;
import com.codename1.script.ScriptException;
import com.codename1.script.ScriptFunction;
import com.codename1.script.ScriptObject;
import com.codename1.spreadsheet.CellError;
import com.codename1.spreadsheet.CustomFunctions;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStreamReader;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/// Runs a macro against the open file. A script sees one global, `office`, whose
/// functions are the suite's tools (`EditorTools`), so a macro can do what the
/// assistant and an MCP client can and nothing else:
///
/// ```javascript
/// office.setCell("B1", "=SUM(A1:A9)");
/// office.append("Total: " + office.cell("B1"));
/// office.defineFunction("DOUBLE", x => x * 2);   // =DOUBLE(A1) in any cell
/// office.run("cell.bold");                        // any command, by its id
/// ```
///
/// Each run is limited in steps, so a loop that never ends stops with an error rather
/// than freezing the app.
public final class OfficeScripting {
    /// Steps a run may take.
    public static final long MAX_STEPS = 2000000L;
    private int errorLine;
    private String errorMessage;

    private final List<Tool> tools;
    private final Map<String, ScriptFunction> functions = new LinkedHashMap<String, ScriptFunction>();
    private final StringBuilder output = new StringBuilder(); //NOPMD AvoidStringBufferField - one run's output, cleared at the start of each run

    /// A host over the suite's tools.
    ///
    /// #### Parameters
    ///
    /// - `tools`: the tools, as `EditorTools.create` builds them
    public OfficeScripting(List<Tool> tools) {
        this.tools = new ArrayList<Tool>(tools);
    }

    /// Runs a script.
    ///
    /// #### Parameters
    ///
    /// - `name`: the macro name; `.py` runs Python, anything else JavaScript
    /// - `source`: the script
    ///
    /// #### Returns
    ///
    /// what it printed, then the error if it failed
    public String run(String name, String source) {
        return run(name, source, null);
    }

    /// Runs a script that may carry a detached signature (`macros/<name>.sig`).
    ///
    /// #### Parameters
    ///
    /// - `name`: the macro name; `.py` runs Python, anything else JavaScript
    /// - `source`: the script
    /// - `signature`: its Base64 signature, or null when unsigned
    ///
    /// #### Returns
    ///
    /// what it printed, then the error if it failed
    public String run(String name, String source, String signature) {
        return run(name, source, signature, null);
    }

    /// Runs a script under a debugger, with the same policy checks and sandbox as a plain run.
    ///
    /// #### Parameters
    ///
    /// - `name`: the macro name; `.py` runs Python, anything else JavaScript
    /// - `source`: the script
    /// - `signature`: its Base64 signature, or null when unsigned
    /// - `debugger`: the debugger, or null to run at full speed
    ///
    /// #### Returns
    ///
    /// what it printed, then the error if it failed
    public String run(String name, String source, String signature, ScriptDebugger debugger) {
        output.setLength(0);
        errorLine = 0;
        errorMessage = null;
        String refused = com.codenameone.office.server.OrgPolicy.macroRefusal(name, source, signature);
        if (refused != null) {
            errorMessage = refused;
            return errorMessage + "\n";
        }
        if (MacroGuidelines.isDisabled(source)) {
            // a converted draft waits for the user's review; it never runs, not even when asked
            errorMessage = "This macro is a draft awaiting review. Delete its first line to enable it.";
            return errorMessage + "\n";
        }
        if (name != null && name.endsWith(".java")) {
            // compiled by Codename One's javac and interpreted, debugged through the line hook
            Object[] failed = JavaMacros.run(source, new JavaOffice(), debugger);
            if (failed != null) {
                errorLine = ((Integer) failed[0]).intValue();
                errorMessage = (String) failed[1];
                output.append("Error on line ").append(errorLine).append(": ").append(errorMessage).append('\n');
            }
            return output.toString();
        }
        ScriptEngine e = engine(name);
        e.setDebugger(debugger);
        try {
            e.eval(source);
        } catch (ScriptException ex) {
            errorLine = ex.getLine();
            errorMessage = ex.getMessage();
            output.append("Error on line ").append(ex.getLine()).append(": ").append(ex.getMessage()).append('\n');
        }
        return output.toString();
    }

    /// A sandboxed engine for a macro: the language its name says, the step limit, the
    /// output captured and the `office` global installed.
    ScriptEngine engine(String name) {
        ScriptEngine e = name != null && name.endsWith(".py") ? ScriptEngine.python() : ScriptEngine.javascript();
        e.setMaxSteps(MAX_STEPS);
        e.setOutput((line, partial) -> {
            output.append(line);
            if (!partial) {
                output.append('\n');
            }
        });
        e.set("office", new Office());
        return e;
    }

    /// What the last run printed.
    ///
    /// #### Returns
    ///
    /// the output so far
    String output() {
        return output.toString();
    }

    /// What a script can call on `office`, each with how it is called and what it does,
    /// for the editor's completion and its reference.
    static final String[][] API = {
        {"cell(ref)", "A cell's value: a number, or its text"},
        {"setCell(ref, value)", "Writes a cell; a value starting with = is a formula"},
        {"read()", "The open document as Markdown"},
        {"append(text)", "Adds a paragraph at the end of the document"},
        {"addSlide()", "Adds a slide at the end of the presentation"},
        {"run(id, value)", "Runs a command by its id, as the menus do"},
        {"commands()", "Lists the open file's commands and their ids"},
        {"defineFunction(name, fn)", "A sheet function: =NAME(...) in any cell"},
    };

    /// What a script can call on `office`, as pairs of call and description.
    ///
    /// #### Returns
    ///
    /// a copy of the reference
    public static String[][] apiReference() {
        String[][] out = new String[API.length][];
        for (int i = 0; i < API.length; i++) {
            out[i] = new String[] {API[i][0], API[i][1]};
        }
        return out;
    }

    /// The line the last run failed on, 1 based.
    ///
    /// #### Returns
    ///
    /// the line, or 0 when the last run succeeded or the error has no line
    public int getErrorLine() {
        return errorLine;
    }

    /// The error the last run failed with.
    ///
    /// #### Returns
    ///
    /// the message, or null when the last run succeeded
    public String getErrorMessage() {
        return errorMessage;
    }

    /// The tools scripts call, which the assistant a macro is sent to also uses.
    ///
    /// #### Returns
    ///
    /// a copy of the tools
    public List<Tool> tools() {
        return new ArrayList<Tool>(tools);
    }

    /// The sheet functions scripts defined with `office.defineFunction`, for
    /// `Workbook.setCustomFunctions`.
    ///
    /// #### Returns
    ///
    /// the functions
    public CustomFunctions sheetFunctions() {
        return new CustomFunctions() {
            @Override
            public boolean has(String name) {
                return functions.containsKey(name);
            }

            @Override
            public Object call(String name, Object[] args) {
                ScriptFunction f = functions.get(name);
                Object[] in = new Object[args.length];
                for (int i = 0; i < args.length; i++) {
                    in[i] = toScript(args[i]);
                }
                try {
                    return fromScript(f.call(in));
                } catch (ScriptException ex) {
                    return CellError.VALUE;
                }
            }
        };
    }

    /// Whether any script defined a sheet function.
    ///
    /// #### Returns
    ///
    /// true when there is one
    public boolean hasSheetFunctions() {
        return !functions.isEmpty();
    }

    static Object toScript(Object v) {
        if (v instanceof Object[][]) {
            Object[][] m = (Object[][]) v;
            List<Object> rows = new ArrayList<Object>(m.length);
            for (Object[] r : m) {
                List<Object> row = new ArrayList<Object>(r.length);
                for (Object c : r) {
                    row.add(toScript(c));
                }
                rows.add(row);
            }
            return rows;
        }
        if (v instanceof CellError) {
            return v.toString();
        }
        return v;
    }

    static Object fromScript(Object v) {
        if (v instanceof List) {
            List<?> rows = (List<?>) v;
            Object[][] m = new Object[rows.size()][];
            for (int i = 0; i < m.length; i++) {
                Object r = rows.get(i);
                List<?> row = r instanceof List ? (List<?>) r : java.util.Collections.singletonList(r);
                m[i] = new Object[row.size()];
                for (int j = 0; j < m[i].length; j++) {
                    m[i][j] = fromScript(row.get(j));
                }
            }
            return m;
        }
        if (v instanceof Number && !(v instanceof Double)) {
            return Double.valueOf(((Number) v).doubleValue());
        }
        if (v == null || v instanceof Double || v instanceof String || v instanceof Boolean) {
            return v;
        }
        return String.valueOf(v);
    }

    private String tool(String name, String json) {
        for (Tool t : tools) {
            if (t.getName().equals(name)) {
                try {
                    return t.invoke(json);
                } catch (Exception ex) { //NOPMD AvoidCatchingGenericException - a tool failure becomes a script error the macro can catch
                    throw new ScriptException(ex.getMessage(), 0, ex.getMessage()); //NOPMD PreserveStackTrace - a script sees the message; ScriptException carries no cause
                }
            }
        }
        throw new ScriptException("No tool " + name, 0, name);
    }

    private static Object member(String json, String key) {
        try {
            Map<String, Object> m = new JSONParser().parseJSON(new InputStreamReader(
                    new ByteArrayInputStream(json.getBytes("UTF-8")), "UTF-8"));
            return m.get(key);
        } catch (IOException ex) {
            throw new ScriptException(ex.getMessage(), 0, json); //NOPMD PreserveStackTrace - a script sees the message; ScriptException carries no cause
        }
    }

    private static String q(Object o) {
        String s = o == null ? "" : String.valueOf(o);
        StringBuilder b = new StringBuilder(s.length() + 2).append('"');
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (c == '"' || c == '\\') {
                b.append('\\').append(c);
            } else if (c == '\n') {
                b.append("\\n");
            } else if (c >= 0x20) {
                b.append(c);
            }
        }
        return b.append('"').toString();
    }

    private static String text(Object[] a, int i) {
        return a.length > i && a[i] != null ? String.valueOf(a[i]) : null;
    }

    /// The `office` variable of a Java macro: the same calls over the same tools.
    private final class JavaOffice extends office.Office {
        @Override
        public Object cell(String ref) {
            Object cells = member(tool("sheet_read", "{\"values\":true,\"range\":" + q(ref) + "}"), "cells");
            String v = cells instanceof String ? ((String) cells).trim() : "";
            try {
                return Double.valueOf(Double.parseDouble(v));
            } catch (NumberFormatException ex) {
                return v;
            }
        }

        @Override
        public void setCell(String ref, Object value) {
            tool("sheet_write", "{\"cell\":" + q(ref) + ",\"value\":" + q(fmt(value)) + "}");
        }

        @Override
        public String read() {
            Object m = member(tool("document_read", "{}"), "markdown");
            return m == null ? "" : String.valueOf(m);
        }

        @Override
        public void append(String text) {
            tool("document_append", "{\"text\":" + q(text) + "}");
        }

        @Override
        public Object addSlide() {
            return member(tool("deck_add_slide", "{}"), "slide");
        }

        @Override
        public String run(String id, Object value) {
            return tool("office_run_command", "{\"id\":" + q(id)
                    + (value != null ? ",\"value\":" + q(fmt(value)) : "") + "}");
        }

        @Override
        public String commands() {
            return tool("office_list_commands", "{}");
        }

        @Override
        public void print(Object value) {
            output.append(fmt(value)).append('\n');
        }

        @Override
        public void defineFunction(String name, java.util.function.Function<Object[], Object> fn) {
            if (name == null || fn == null) {
                throw new IllegalArgumentException("defineFunction(name, function)");
            }
            functions.put(asciiUpper(name), (ScriptFunction) fn::apply);
        }
    }

    /// The `office` global.
    private final class Office implements ScriptObject {
        @Override
        public Object getMember(final String n) {
            if ("cell".equals(n)) {
                return (ScriptFunction) a -> {
                    Object cells = member(tool("sheet_read", "{\"values\":true,\"range\":" + q(text(a, 0)) + "}"), "cells");
                    String v = cells instanceof String ? ((String) cells).trim() : "";
                    try {
                        return Double.valueOf(Double.parseDouble(v));
                    } catch (NumberFormatException ex) {
                        return v;
                    }
                };
            }
            if ("setCell".equals(n)) {
                return (ScriptFunction) a -> {
                    tool("sheet_write", "{\"cell\":" + q(text(a, 0)) + ",\"value\":" + q(fmt(a.length > 1 ? a[1] : null)) + "}");
                    return null;
                };
            }
            if ("read".equals(n)) {
                return (ScriptFunction) a -> member(tool("document_read", "{}"), "markdown");
            }
            if ("append".equals(n)) {
                return (ScriptFunction) a -> {
                    tool("document_append", "{\"text\":" + q(text(a, 0)) + "}");
                    return null;
                };
            }
            if ("addSlide".equals(n)) {
                return (ScriptFunction) a -> member(tool("deck_add_slide", "{}"), "slide");
            }
            if ("run".equals(n)) {
                // any command of the open file, as the menus and the palette run it
                return (ScriptFunction) a -> tool("office_run_command", "{\"id\":" + q(text(a, 0))
                        + (a.length > 1 && a[1] != null ? ",\"value\":" + q(fmt(a[1])) : "") + "}");
            }
            if ("commands".equals(n)) {
                return (ScriptFunction) a -> tool("office_list_commands", "{}");
            }
            if ("defineFunction".equals(n)) {
                return (ScriptFunction) a -> {
                    String name = text(a, 0);
                    if (name == null || a.length < 2 || !(a[1] instanceof ScriptFunction)) {
                        throw new ScriptException("defineFunction(name, function)", 0, name);
                    }
                    functions.put(asciiUpper(name), (ScriptFunction) a[1]);
                    return null;
                };
            }
            return null;
        }

        @Override
        public boolean setMember(String n, Object v) {
            return false;
        }
    }

    /// A number a script computed, written the way a user would type it: `3`, not `3.0`.
    static String fmt(Object v) {
        if (v instanceof Double) {
            double d = ((Double) v).doubleValue();
            if (d == Math.rint(d) && !Double.isInfinite(d) && Math.abs(d) < 1e15) {
                return Long.toString((long) d);
            }
        }
        return v == null ? "" : String.valueOf(v);
    }

    private static String asciiUpper(String s) {
        StringBuilder b = new StringBuilder(s.length());
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            b.append(c >= 'a' && c <= 'z' ? (char) (c - 32) : c);
        }
        return b.toString();
    }
}
