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
package com.codenameone.office.edit;

import com.codename1.ai.Tool;
import com.codename1.ai.ToolHandler;
import com.codename1.impl.office.LegacyMacros;
import com.codename1.io.FileSystemStorage;
import com.codename1.io.Util;
import com.codenameone.office.model.OfficeFile;
import com.codenameone.office.script.MacroGuidelines;
import com.codenameone.office.script.OfficeScripting;

import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.List;

/// Tools for migrating legacy macros -- VBA and LibreOffice Basic -- to the suite's
/// JavaScript and Python macros. They read and scan legacy source; nothing here ever runs
/// it. A converted draft is saved only disabled, for the user to review and enable.
public final class LegacyMacroTools {
    /// The largest file the tools read.
    public static final long MAX_FILE = 64L * 1024 * 1024;

    // rule id, what to look for, severity, why it matters
    private static final String[][] RULES = {
        {"shell", "Shell", "high", "runs an operating system command"},
        {"shell", "WScript", "high", "uses Windows Script Host to run commands or touch the system"},
        {"shell", "powershell", "high", "starts PowerShell"},
        {"shell", "cmd.exe", "high", "starts the command prompt"},
        {"shell", "ShellExecute", "high", "launches a program or document"},
        {"object", "CreateObject", "high", "creates an arbitrary COM object (file system, network, other applications)"},
        {"object", "GetObject", "high", "attaches to another application or object"},
        {"network", "URLDownloadToFile", "high", "downloads a file from the internet"},
        {"network", "XMLHTTP", "high", "makes network requests"},
        {"network", "WinHttp", "high", "makes network requests"},
        {"network", "ADODB.Stream", "high", "writes binary files, typical of downloaders"},
        {"file", "Kill", "high", "deletes files"},
        {"file", "RmDir", "high", "deletes folders"},
        {"file", "FileCopy", "medium", "copies files"},
        {"file", "MkDir", "medium", "creates folders"},
        {"file", "Scripting.FileSystemObject", "high", "reads, writes or deletes files"},
        {"file", "SaveToFile", "medium", "writes a file"},
        {"native", "Declare", "high", "calls a native Windows API function"},
        {"native", "Lib \"", "high", "names a native library"},
        {"native", "CallByName", "medium", "calls a member chosen at run time"},
        {"native", "RegWrite", "high", "writes the Windows registry"},
        {"native", "RegDelete", "high", "deletes from the Windows registry"},
        {"native", "Environ", "medium", "reads environment variables"},
        {"native", "SendKeys", "medium", "types into other windows"},
        {"native", "ExecuteExcel4Macro", "high", "runs a legacy XLM macro"},
        {"native", "Application.Run", "medium", "runs another macro by name"},
        {"native", "VBProject", "high", "reads or rewrites macro code (self-modifying)"},
        {"native", "Application.OnTime", "medium", "schedules code to run later"},
        {"autoexec", "AutoOpen", "high", "runs automatically when the document opens"},
        {"autoexec", "Auto_Open", "high", "runs automatically when the workbook opens"},
        {"autoexec", "AutoExec", "high", "runs automatically"},
        {"autoexec", "AutoClose", "medium", "runs automatically on close"},
        {"autoexec", "Auto_Close", "medium", "runs automatically on close"},
        {"autoexec", "Document_Open", "high", "runs automatically when the document opens"},
        {"autoexec", "Workbook_Open", "high", "runs automatically when the workbook opens"},
        {"autoexec", "Workbook_BeforeClose", "medium", "runs automatically on close"},
        {"autoexec", "Document_Close", "medium", "runs automatically on close"},
        {"obfuscation", "StrReverse", "medium", "reverses strings, a common way to hide commands"},
        {"obfuscation", "Base64", "medium", "decodes hidden content"},
    };

    private LegacyMacroTools() {
    }

    /// A risk found in legacy source.
    public static final class Finding {
        final int line;
        final String rule;
        final String severity;
        final String text;

        Finding(int line, String rule, String severity, String text) {
            this.line = line;
            this.rule = rule;
            this.severity = severity;
            this.text = text;
        }

        String toJson(String module) {
            return "{\"module\":\"" + EditorTools.esc(module) + "\",\"line\":" + line + ",\"rule\":\"" + rule
                    + "\",\"severity\":\"" + severity + "\",\"text\":\"" + EditorTools.esc(text) + "\"}";
        }
    }

    private static boolean wordChar(char c) {
        return c >= 'a' && c <= 'z' || c >= 'A' && c <= 'Z' || c >= '0' && c <= '9' || c == '_';
    }

    private static int find(String line, String needle, int from) {
        int n = needle.length();
        for (int i = from; i + n <= line.length(); i++) {
            if (line.regionMatches(true, i, needle, 0, n)
                    && (i == 0 || !wordChar(line.charAt(i - 1)) || !wordChar(needle.charAt(0)))
                    && (i + n == line.length() || !wordChar(line.charAt(i + n)) || !wordChar(needle.charAt(n - 1)))) {
                return i;
            }
        }
        return -1;
    }

    // the code of a line, without its comment; strings stay, since a command hides in one
    private static String code(String line) {
        boolean quoted = false;
        for (int i = 0; i < line.length(); i++) {
            char c = line.charAt(i);
            if (c == '"') {
                quoted = !quoted;
            } else if (c == '\'' && !quoted) {
                return line.substring(0, i);
            }
        }
        String t = line.trim();
        if (t.regionMatches(true, 0, "Rem ", 0, 4) || t.regionMatches(true, 0, "Rem", 0, 3) && t.length() == 3) {
            return "";
        }
        return line;
    }

    /// Scans VBA or Basic source for what makes a macro dangerous. The source is only read.
    ///
    /// #### Parameters
    ///
    /// - `source`: the legacy source
    ///
    /// #### Returns
    ///
    /// what was found, in source order
    public static List<Finding> analyze(String source) {
        List<Finding> out = new ArrayList<Finding>();
        if (source == null) {
            return out;
        }
        int lineNo = 0;
        int start = 0;
        while (start <= source.length() && out.size() < 500) {
            int end = source.indexOf('\n', start);
            if (end < 0) {
                end = source.length();
            }
            lineNo++;
            String line = code(source.substring(start, end));
            start = end + 1;
            if (line.trim().length() == 0) {
                continue;
            }
            for (String[] rule : RULES) {
                if (find(line, rule[1], 0) >= 0) {
                    out.add(new Finding(lineNo, rule[0], rule[2], rule[1] + ": " + rule[3]));
                }
            }
            int open = find(line, "Open", 0);
            if (open >= 0 && find(line, "For", open) > open
                    && (find(line, "Output", open) > 0 || find(line, "Input", open) > 0
                    || find(line, "Binary", open) > 0 || find(line, "Append", open) > 0 || find(line, "Random", open) > 0)) {
                out.add(new Finding(lineNo, "file", "high", "Open ... For: reads or writes a file"));
            }
            int chr = 0;
            int at = 0;
            while (true) {
                int c = find(line, "Chr", at);
                int w = find(line, "ChrW", at);
                int hit = c < 0 ? w : w < 0 ? c : Math.min(c, w);
                if (hit < 0) {
                    break;
                }
                chr++;
                at = hit + 3;
            }
            if (chr >= 4) {
                out.add(new Finding(lineNo, "obfuscation", "medium", chr + " Chr() calls on one line: text built "
                        + "character by character, a common way to hide commands"));
            }
            if (line.length() > 1000) {
                out.add(new Finding(lineNo, "obfuscation", "low", "a very long line, which can hide code"));
            }
        }
        return out;
    }

    static byte[] readFile(String path) throws IOException {
        if (path == null || path.length() == 0) {
            throw new IOException("path is required");
        }
        FileSystemStorage fs = FileSystemStorage.getInstance();
        if (!fs.exists(path)) {
            throw new IOException("No file at " + path);
        }
        if (fs.getLength(path) > MAX_FILE) {
            throw new IOException("The file is too large");
        }
        try (InputStream in = fs.openInputStream(path)) {
            return Util.readInputStream(in);
        }
    }

    /// The bytes a tool reads: the file at `path`, or with no path the open document as it was
    /// opened, so a macro in the file being edited can be listed without knowing where it lives.
    static byte[] source(EditorTools.Current current, String path) throws IOException {
        if (path != null && path.length() > 0) {
            return readFile(path);
        }
        byte[] open = current == null ? null : current.getSource();
        if (open == null) {
            throw new IOException("path is required: no open document was read from a file");
        }
        return open;
    }

    static List<LegacyMacros.Module> modules(EditorTools.Current current, String path) throws IOException {
        return LegacyMacros.read(source(current, path));
    }

    static LegacyMacros.Module module(EditorTools.Current current, String path, String name)
            throws IOException {
        if (name == null || name.length() == 0) {
            throw new IOException("module is required");
        }
        return find(modules(current, path), name);
    }

    static List<LegacyMacros.Module> modules(String path) throws IOException {
        return LegacyMacros.read(readFile(path));
    }

    static LegacyMacros.Module module(String path, String name) throws IOException {
        if (name == null || name.length() == 0) {
            throw new IOException("module is required");
        }
        return find(modules(path), name);
    }

    private static LegacyMacros.Module find(List<LegacyMacros.Module> all, String name) throws IOException {
        for (LegacyMacros.Module m : all) {
            if (m.getName().equals(name)) {
                return m;
            }
        }
        for (LegacyMacros.Module m : all) {
            if (m.getName().equalsIgnoreCase(name)) {
                return m;
            }
        }
        throw new IOException("No macro module named " + name);
    }

    private static String findingsJson(String module, List<Finding> f) {
        StringBuilder b = new StringBuilder("[");
        for (int i = 0; i < f.size(); i++) {
            if (i > 0) {
                b.append(',');
            }
            b.append(f.get(i).toJson(module));
        }
        return b.append(']').toString();
    }

    private static String error(IOException e) {
        return "{\"error\":\"" + EditorTools.esc(e.getMessage()) + "\"}";
    }

    /// A macro name for a converted module, valid for `OfficeFile.putMacro`.
    ///
    /// #### Parameters
    ///
    /// - `module`: the legacy module's name
    /// - `python`: whether the draft is Python
    ///
    /// #### Returns
    ///
    /// the name
    static String draftName(String module, boolean python) {
        StringBuilder b = new StringBuilder();
        for (int i = 0; i < module.length() && b.length() < 40; i++) {
            char c = module.charAt(i);
            b.append(wordChar(c) || c == '-' ? c : '_');
        }
        if (b.length() == 0) {
            b.append("macro");
        }
        return b.append("_converted").append(python ? ".py" : ".js").toString();
    }

    /// The brief an assistant converts a module from: the rules, the target API, what was
    /// found unsafe, and the source.
    ///
    /// #### Parameters
    ///
    /// - `m`: the legacy module
    /// - `python`: whether to write Python rather than JavaScript
    ///
    /// #### Returns
    ///
    /// the brief
    static String brief(LegacyMacros.Module m, boolean python) {
        StringBuilder b = new StringBuilder();
        b.append("Convert this ").append(m.getLanguage()).append(" module (").append(m.getType())
                .append(") into a ").append(python ? "Python" : "JavaScript")
                .append(" macro for Codename One Office. Do not run the original.\n\n")
                .append(MacroGuidelines.TEXT).append("\n\nThe macro reaches the open file only through the global `office`:\n");
        String[][] api = OfficeScripting.apiReference();
        for (String[] call : api) {
            b.append("- office.").append(call[0]).append(": ").append(call[1]).append('\n');
        }
        b.append("print(...) shows output. There is no file system, network, shell, COM, timer or UI form API: "
                + "anything that needs one is not converted and goes into the report.\n\n"
                + "Reply with the draft, then a 'Not converted' list. Then call convertMacro again with `draft` "
                + "set to save it, disabled, for the user to review.\n\nSource:\n")
                .append(m.getSource());
        return b.toString();
    }

    /// Adds the tools to `t`.
    ///
    /// #### Parameters
    ///
    /// - `t`: the suite's tools
    /// - `current`: the open file, which a converted draft is saved into
    static void add(List<Tool> t, final EditorTools.Current current) {
        final String pathProp = "\"path\":{\"type\":\"string\",\"description\":\"the legacy file's path on the device; leave it out to read the open document's original bytes\"}";
        t.add(new Tool("listLegacyMacros", "Lists the legacy macro modules (VBA or LibreOffice Basic) in an office file "
                + "without running them: name, kind, language and size.",
                "{\"type\":\"object\",\"properties\":{" + pathProp + "}}",
                new ToolHandler() {
                    @Override
                    public String invoke(String args) {
                        try {
                            List<LegacyMacros.Module> all = modules(current, EditorTools.arg(args, "path"));
                            StringBuilder b = new StringBuilder("{\"modules\":[");
                            for (int i = 0; i < all.size(); i++) {
                                LegacyMacros.Module m = all.get(i);
                                if (i > 0) {
                                    b.append(',');
                                }
                                b.append("{\"name\":\"").append(EditorTools.esc(m.getName())).append("\",\"type\":\"")
                                        .append(m.getType()).append("\",\"language\":\"").append(m.getLanguage())
                                        .append("\",\"chars\":").append(m.getSource().length()).append('}');
                            }
                            return b.append("]}").toString();
                        } catch (IOException e) {
                            return error(e);
                        }
                    }
                }));
        t.add(new Tool("readLegacyMacro", "Returns the source of one legacy macro module. The code is only read, never run.",
                "{\"type\":\"object\",\"properties\":{" + pathProp + ",\"module\":{\"type\":\"string\"}},"
                        + "\"required\":[\"module\"]}",
                new ToolHandler() {
                    @Override
                    public String invoke(String args) {
                        try {
                            LegacyMacros.Module m = module(current, EditorTools.arg(args, "path"), EditorTools.arg(args, "module"));
                            return "{\"name\":\"" + EditorTools.esc(m.getName()) + "\",\"language\":\"" + m.getLanguage()
                                    + "\",\"source\":\"" + EditorTools.esc(m.getSource()) + "\"}";
                        } catch (IOException e) {
                            return error(e);
                        }
                    }
                }));
        t.add(new Tool("analyzeMacroRisk", "Statically scans legacy macros (VBA or Basic) for dangerous behaviour: shell "
                + "commands, COM objects, downloads, file deletion and I/O, native API calls, auto-run on open and "
                + "obfuscation. Give `path` (and optionally `module`), or `source`. Nothing is run.",
                "{\"type\":\"object\",\"properties\":{" + pathProp + ",\"module\":{\"type\":\"string\"},"
                        + "\"source\":{\"type\":\"string\"}}}",
                new ToolHandler() {
                    @Override
                    public String invoke(String args) {
                        try {
                            String source = EditorTools.arg(args, "source");
                            if (source != null) {
                                return "{\"findings\":" + findingsJson("source", analyze(source)) + "}";
                            }
                            String path = EditorTools.arg(args, "path");
                            String name = EditorTools.arg(args, "module");
                            List<LegacyMacros.Module> all = new ArrayList<LegacyMacros.Module>();
                            if (name != null) {
                                all.add(module(current, path, name));
                            } else {
                                all.addAll(modules(current, path));
                            }
                            StringBuilder b = new StringBuilder("{\"findings\":[");
                            boolean first = true;
                            for (LegacyMacros.Module m : all) {
                                for (Finding f : analyze(m.getSource())) {
                                    if (!first) {
                                        b.append(',');
                                    }
                                    first = false;
                                    b.append(f.toJson(m.getName()));
                                }
                            }
                            return b.append("]}").toString();
                        } catch (IOException e) {
                            return error(e);
                        }
                    }
                }));
        t.add(new Tool("convertMacro", "Converts a legacy macro module to a JavaScript or Python macro. Without `draft` "
                + "it returns the conversion brief (source, the office script API, the security rules) and a report "
                + "of what cannot be converted; write the draft from it, then call again with `draft` to save it into "
                + "the open file as a DISABLED macro the user must review and enable.",
                "{\"type\":\"object\",\"properties\":{" + pathProp + ",\"module\":{\"type\":\"string\"},"
                        + "\"language\":{\"type\":\"string\",\"enum\":[\"javascript\",\"python\"]},"
                        + "\"draft\":{\"type\":\"string\"},\"name\":{\"type\":\"string\"}},"
                        + "\"required\":[\"module\"]}",
                EditorTools.onEdt(new ToolHandler() {
                    @Override
                    public String invoke(String args) {
                        try {
                            LegacyMacros.Module m = module(current, EditorTools.arg(args, "path"), EditorTools.arg(args, "module"));
                            boolean python = "python".equalsIgnoreCase(EditorTools.arg(args, "language"));
                            String report = findingsJson(m.getName(), analyze(m.getSource()));
                            String draft = EditorTools.arg(args, "draft");
                            if (draft == null) {
                                return "{\"brief\":\"" + EditorTools.esc(brief(m, python)) + "\",\"notConverted\":"
                                        + report + "}";
                            }
                            OfficeFile file = current.getFile();
                            if (file == null) {
                                return "{\"error\":\"Open the file the macro should be saved into first\"}";
                            }
                            String name = EditorTools.arg(args, "name");
                            if (name == null || !OfficeFile.isMacroName(name) || name.endsWith(".py") != python) {
                                name = draftName(m.getName(), python);
                            }
                            file.putMacro(name, MacroGuidelines.disable(draft, python));
                            return "{\"saved\":\"" + EditorTools.esc(name) + "\",\"disabled\":true,"
                                    + "\"note\":\"The draft is saved disabled. Explain what it does; the user enables it "
                                    + "by deleting its first line after reviewing it.\",\"notConverted\":" + report + "}";
                        } catch (IOException e) {
                            return error(e);
                        }
                    }
                })));
    }
}
