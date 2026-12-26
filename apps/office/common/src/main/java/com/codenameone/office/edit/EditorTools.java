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
import com.codename1.io.JSONParser;
import com.codename1.presentation.PresentationModel;
import com.codename1.spreadsheet.Sheet;
import com.codename1.spreadsheet.Workbook;
import com.codename1.wordprocessing.Document;
import com.codename1.wordprocessing.DocumentModel;
import com.codename1.wordprocessing.Paragraph;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStreamReader;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/// The suite's tools: what the AI panel's model, a desktop MCP client and the scripting
/// API can do to the open file. One set drives all three, so an agent connected over
/// MCP can do exactly what the built-in assistant can, and no more.
///
/// The tools act on whatever editor `Current` holds when they are called, so they are
/// registered once and follow the user from file to file. Every edit goes through the
/// editor's model, which makes it undoable and, in a shared file, collaborative.
public final class EditorTools {
    /// The editor the tools act on.
    public static final class Current {
        private PartEditor editor;
        private String title;
        private com.codenameone.office.model.OfficeFile file;
        private com.codenameone.office.commands.CommandSet commands;
        private byte[] source;

        /// Sets the commands of the open file: the editor's and the host's.
        ///
        /// #### Parameters
        ///
        /// - `set`: the commands, or null when nothing is open
        public void setCommands(com.codenameone.office.commands.CommandSet set) {
            commands = set;
        }

        /// Points the tools at an editor.
        ///
        /// #### Parameters
        ///
        /// - `e`: the editor, or null when no file is open
        /// - `fileTitle`: the open file's title
        public void set(PartEditor e, String fileTitle) {
            editor = e;
            title = fileTitle;
        }

        /// Renames the open file, when it is the one shown in `e`.
        ///
        /// #### Parameters
        ///
        /// - `e`: the editor of the file renamed
        /// - `fileTitle`: its new title
        public void retitle(PartEditor e, String fileTitle) {
            if (editor == e) { //NOPMD CompareObjectsWithEquals - identity
                title = fileTitle;
            }
        }

        /// Sets the open file, which a converted macro draft is saved into.
        ///
        /// #### Parameters
        ///
        /// - `f`: the file, or null when nothing is open
        public void setFile(com.codenameone.office.model.OfficeFile f) {
            file = f;
        }

        /// Records the open document's bytes as they were read, which the legacy macro tools read
        /// when they are given no path.
        ///
        /// #### Parameters
        ///
        /// - `data`: the package as opened, or null when it was not read from a file
        public void setSource(byte[] data) {
            source = data == null ? null : data.clone();
        }

        byte[] getSource() {
            return source;
        }

        com.codenameone.office.model.OfficeFile getFile() {
            return file;
        }

        PartEditor get() {
            return editor;
        }
    }

    private EditorTools() {
    }

    /// Opens a file by its path on the device.
    public interface PathOpener {
        /// Opens a file.
        ///
        /// #### Parameters
        ///
        /// - `path`: the file's path
        ///
        /// #### Returns
        ///
        /// null when opened, otherwise why not
        String open(String path);
    }

    /// The tools, bound to `current`, without opening files by path.
    ///
    /// #### Parameters
    ///
    /// - `current`: the holder the app updates as files open and close
    ///
    /// #### Returns
    ///
    /// the tools
    public static List<Tool> create(Current current) {
        return create(current, null);
    }

    /// The tools, bound to `current`.
    ///
    /// #### Parameters
    ///
    /// - `current`: the holder the app updates as files open and close
    /// - `opener`: opens a file by path, as the Open dialog does, or null for no such tool
    ///
    /// #### Returns
    ///
    /// the tools
    public static List<Tool> create(final Current current, final PathOpener opener) {
        List<Tool> t = new ArrayList<Tool>();
        if (opener != null) {
            // the Open dialog for an agent: the file is edited in place and saved back in its format
            t.add(new Tool("office_open_path", "Opens a file from the device by its path, as the Open dialog does.",
                    "{\"type\":\"object\",\"properties\":{\"path\":{\"type\":\"string\"}},\"required\":[\"path\"]}",
                    onEdt(new ToolHandler() {
                        @Override
                        public String invoke(String args) {
                            String path;
                            try {
                                path = arg(args, "path");
                            } catch (IOException bad) {
                                path = null;
                            }
                            if (path == null || path.length() == 0) {
                                return "{\"error\":\"path is required\"}";
                            }
                            String problem = opener.open(path);
                            return problem == null ? "{\"opened\":true}" : "{\"error\":\"" + esc(problem) + "\"}";
                        }
                    })));
        }
        t.add(new Tool("searchDocuments", "Searches the text of every file saved on this device, privately: "
                + "words, 'quoted phrases' in double quotes and prefixes. Returns the file, where in it, and a snippet.",
                "{\"type\":\"object\",\"properties\":{\"query\":{\"type\":\"string\"}},\"required\":[\"query\"]}",
                onEdt(new ToolHandler() {
                    @Override
                    public String invoke(String args) throws IOException {
                        String q = arg(args, "query");
                        if (q == null || q.length() == 0) {
                            return "{\"error\":\"query is required\"}";
                        }
                        StringBuilder sb = new StringBuilder("{\"results\":[");
                        List<com.codename1.search.SearchHit> hits =
                                com.codenameone.office.search.LocalSearch.get().search(q, 10);
                        for (int i = 0; i < hits.size(); i++) {
                            com.codename1.search.SearchHit h = hits.get(i);
                            sb.append(i == 0 ? "" : ",").append("{\"id\":\"").append(esc(h.getDocumentId()))
                                    .append("\",\"file\":\"").append(esc(h.getTitle()))
                                    .append("\",\"location\":\"").append(esc(h.getLocation()))
                                    .append("\",\"snippet\":\"").append(esc(h.getSnippet())).append("\"}");
                        }
                        return sb.append("]}").toString();
                    }
                })));
        t.add(new Tool("office_open_file", "Describes the open file: its title and kind.", "{\"type\":\"object\",\"properties\":{}}",
                onEdt(new ToolHandler() {
                    @Override
                    public String invoke(String args) {
                        PartEditor e = current.get();
                        if (e == null) {
                            return "{\"open\":false}";
                        }
                        return "{\"open\":true,\"title\":\"" + esc(current.title) + "\",\"kind\":\"" + e.getKind().getId() + "\"}";
                    }
                })));
        // every command of the open file, the host's included, so an agent can do anything a
        // person can from the menus or the command search, by the same ids
        t.add(new Tool("office_list_commands", "Lists the commands of the open file: id, label, whether it "
                + "is enabled and, for a command that takes a value, what value.",
                "{\"type\":\"object\",\"properties\":{}}",
                onEdt(new ToolHandler() {
                    @Override
                    public String invoke(String args) {
                        com.codenameone.office.commands.CommandSet set = current.commands;
                        if (set == null) {
                            return "No file is open.";
                        }
                        StringBuilder sb = new StringBuilder();
                        for (com.codenameone.office.commands.OfficeCommand c : set.all()) {
                            sb.append(c.getId()).append('\t').append(c.getLabel())
                                    .append('\t').append(c.isEnabled() ? "enabled" : "disabled");
                            if (c.getArgHint() != null) {
                                sb.append('\t').append(c.getArgHint());
                            }
                            sb.append('\n');
                        }
                        return sb.toString();
                    }
                })));
        t.add(new Tool("office_run_command", "Runs a command of the open file by its id, from "
                + "office_list_commands, with an optional value. No dialog opens: a choice the command "
                + "asks is answered by the value's text up to the first '=', and the question after it by "
                + "the rest, so chart.edit with \"Title...=Q1 sales\" names a chart.",
                "{\"type\":\"object\",\"properties\":{\"id\":{\"type\":\"string\"},"
                + "\"value\":{\"type\":\"string\"}},\"required\":[\"id\"]}",
                onEdt(new ToolHandler() {
                    @Override
                    public String invoke(String args) throws IOException {
                        com.codenameone.office.commands.CommandSet set = current.commands;
                        String id = arg(args, "id");
                        if (set == null || id == null || id.length() == 0) {
                            return "No file is open, or no id was given.";
                        }
                        // A command run for an agent must not open a dialog: this runs inside
                        // a serial call the MCP request waits on, a modal dialog there waits
                        // for a person who is not looking, and every later request queues
                        // behind it. Questions take the given value (or a choice by its
                        // label); what the command would have said comes back as the result.
                        final String value = arg(args, "value");
                        com.codenameone.office.commands.ScriptedAnswers said =
                                new com.codenameone.office.commands.ScriptedAnswers(value);
                        com.codenameone.office.commands.Ask.Answers before = com.codenameone.office.commands.Ask.getAnswers();
                        com.codenameone.office.commands.Ask.setAnswers(said);
                        String out;
                        try {
                            out = set.run(id, value);
                        } finally {
                            com.codenameone.office.commands.Ask.setAnswers(before);
                        }
                        String shown = said.getSaid();
                        if (shown.length() > 0) {
                            return out == null ? shown : out + "\n" + shown;
                        }
                        return out == null ? "Done." : out;
                    }
                })));
        t.add(new Tool("document_read", "Returns the open document as Markdown.", "{\"type\":\"object\",\"properties\":{}}",
                onEdt(new ToolHandler() {
                    @Override
                    public String invoke(String args) throws IOException {
                        DocumentModel m = doc(current);
                        return "{\"markdown\":\"" + esc(m.getDocument().toString(Document.Format.MARKDOWN)) + "\"}";
                    }
                })));
        t.add(new Tool("document_append", "Appends paragraphs to the end of the open document. "
                + "Each line of text becomes one paragraph.",
                "{\"type\":\"object\",\"properties\":{\"text\":{\"type\":\"string\"}},\"required\":[\"text\"]}",
                onEdt(new ToolHandler() {
                    @Override
                    public String invoke(String args) throws IOException {
                        DocumentModel m = doc(current);
                        String text = arg(args, "text");
                        int added = appendParagraphs(m, text);
                        return "{\"paragraphs\":" + added + "}";
                    }
                })));
        t.add(new Tool("sheet_read", "Returns cells of the open spreadsheet as rows of values, tab separated. "
                + "Formulas are shown as =FORMULA unless values is true.",
                "{\"type\":\"object\",\"properties\":{\"sheet\":{\"type\":\"string\"},\"range\":{\"type\":\"string\","
                + "\"description\":\"A1:D20 style\"},\"values\":{\"type\":\"boolean\"}},\"required\":[\"range\"]}",
                onEdt(new ToolHandler() {
                    @Override
                    public String invoke(String args) throws IOException {
                        Sheet s = sheet(current, arg(args, "sheet"));
                        int[] r = range(arg(args, "range"));
                        boolean values = "true".equals(arg(args, "values"));
                        StringBuilder b = new StringBuilder();
                        for (int row = r[0]; row <= r[2]; row++) {
                            for (int col = r[1]; col <= r[3]; col++) {
                                if (col > r[1]) {
                                    b.append('\t');
                                }
                                String f = values ? null : s.getCellFormula(row, col);
                                Object v = s.getCellValue(row, col);
                                b.append(f != null ? (f.startsWith("=") ? f : "=" + f) : v == null ? "" : String.valueOf(v));
                            }
                            b.append('\n');
                        }
                        return "{\"cells\":\"" + esc(b.toString()) + "\"}";
                    }
                })));
        t.add(new Tool("sheet_write", "Sets one cell of the open spreadsheet. A value starting with = is a formula; "
                + "a number is stored as a number.",
                "{\"type\":\"object\",\"properties\":{\"sheet\":{\"type\":\"string\"},\"cell\":{\"type\":\"string\"},"
                + "\"value\":{\"type\":\"string\"}},\"required\":[\"cell\",\"value\"]}",
                onEdt(new ToolHandler() {
                    @Override
                    public String invoke(String args) throws IOException {
                        Sheet s = sheet(current, arg(args, "sheet"));
                        String cell = arg(args, "cell");
                        String v = arg(args, "value");
                        setCell(s, cell, v);
                        Object now = s.getCellValue(cell);
                        return "{\"cell\":\"" + esc(cell) + "\",\"value\":\"" + esc(now == null ? "" : String.valueOf(now)) + "\"}";
                    }
                })));
        t.add(new Tool("createSheetApp", "Turns a range of the open spreadsheet into an app table (form, list, "
                + "board, calendar) saved in the workbook. description is 'Name: Column type, Column type required, "
                + "...' with types text, number, date, boolean, image, signature, choice(A|B), reference(Table); "
                + "'Name' alone infers the columns from the data whose header row is at cell; view is the app's "
                + "default view: form, list, board or calendar.",
                "{\"type\":\"object\",\"properties\":{\"sheet\":{\"type\":\"string\"},\"description\":{\"type\":"
                + "\"string\"},\"cell\":{\"type\":\"string\",\"description\":\"header row's first cell, A1 if "
                + "omitted\"},\"view\":{\"type\":\"string\",\"enum\":[\"form\",\"list\",\"board\",\"calendar\"]}},"
                + "\"required\":[\"description\"]}",
                onEdt(new ToolHandler() {
                    @Override
                    public String invoke(String args) throws IOException {
                        Sheet s = sheet(current, arg(args, "sheet"));
                        String cell = arg(args, "cell");
                        int[] r = range(cell == null || cell.length() == 0 ? "A1" : cell);
                        com.codename1.spreadsheet.SheetTable table = SheetApps.create(s, arg(args, "description"),
                                r[0], r[1], arg(args, "view"));
                        StringBuilder b = new StringBuilder();
                        for (com.codename1.spreadsheet.SheetTable.Column c : table.getColumns()) {
                            if (b.length() > 0) {
                                b.append(", ");
                            }
                            b.append(c.getName()).append(' ').append(c.getType());
                        }
                        String view = com.codenameone.office.ui.SheetAppForm.initialView(table);
                        return "{\"table\":\"" + esc(table.getName()) + "\",\"columns\":\"" + esc(b.toString())
                                + "\",\"rows\":" + table.getRowCount() + ",\"view\":\"" + esc(view) + "\"}";
                    }
                })));
        t.add(new Tool("deck_add_slide", "Adds a slide at the end of the open presentation.", "{\"type\":\"object\",\"properties\":{}}",
                onEdt(new ToolHandler() {
                    @Override
                    public String invoke(String args) throws IOException {
                        PresentationModel m = deck(current);
                        String id = m.addSlide(m.getSlideCount());
                        return "{\"slide\":\"" + esc(id) + "\",\"count\":" + m.getSlideCount() + "}";
                    }
                })));
        // what Play does: an agent (or a test driving the desktop app) starts the show, full
        // screen with its narration, without anyone at the keyboard
        t.add(new Tool("deck_present", "Presents the open presentation full screen from a slide, "
                + "playing its recorded narration if it has one.",
                "{\"type\":\"object\",\"properties\":{\"from\":{\"type\":\"integer\"}}}",
                onEdt(new ToolHandler() {
                    @Override
                    public String invoke(String args) throws IOException {
                        PresentationModel m = deck(current);
                        String from = arg(args, "from");
                        int index = 0;
                        if (from != null) {
                            try {
                                index = Math.max(0, (int) Double.parseDouble(from));
                            } catch (NumberFormatException e) {
                                IOException bad = new IOException("from is not a slide number: "
                                        + from);
                                bad.initCause(e);
                                throw bad;
                            }
                        }
                        Presenting.start(m, index);
                        return showState();
                    }
                })));
        t.add(new Tool("deck_show_state", "Reports the show on screen: its slide, whether its "
                + "narration plays and where, and whether its control bar shows.",
                "{\"type\":\"object\",\"properties\":{}}",
                onEdt(new ToolHandler() {
                    @Override
                    public String invoke(String args) {
                        return showState();
                    }
                })));
        // legacy macro migration: read and scan VBA or Basic, convert to a disabled draft, never run
        LegacyMacroTools.add(t, current);
        return t;
    }

    /// Runs a handler on the EDT. The desktop MCP server calls tools from its socket
    /// thread, and the models are EDT only, so a call from any other thread waits for
    /// the EDT to run it.
    static ToolHandler onEdt(final ToolHandler h) {
        return new EdtHandler(h);
    }

    private static final class EdtHandler implements ToolHandler {
        private final ToolHandler h;

        EdtHandler(ToolHandler h) {
            this.h = h;
        }

        @Override
        public String invoke(final String args) throws Exception {
            if (com.codename1.ui.CN.isEdt()) {
                return h.invoke(args);
            }
            final String[] out = new String[1];
            final Exception[] err = new Exception[1];
            com.codename1.ui.CN.callSeriallyAndWait(() -> {
                try {
                    out[0] = h.invoke(args);
                } catch (Exception ex) { //NOPMD AvoidCatchingGenericException - rethrown on the calling thread below
                    err[0] = ex;
                }
            });
            if (err[0] != null) {
                throw err[0];
            }
            return out[0];
        }
    }

    /// Gives a spreadsheet editor's workbook functions defined by scripts.
    ///
    /// #### Parameters
    ///
    /// - `editor`: the open editor
    /// - `functions`: the functions
    ///
    /// #### Returns
    ///
    /// false when the editor is not a spreadsheet
    public static boolean installFunctions(PartEditor editor, com.codename1.spreadsheet.CustomFunctions functions) {
        if (editor instanceof PartEditors.SheetEditor) {
            ((PartEditors.SheetEditor) editor).getWorkbook().setCustomFunctions(functions);
            return true;
        }
        return false;
    }

    /// Appends one paragraph per line; returns how many.
    static int appendParagraphs(DocumentModel m, String text) {
        int added = 0;
        int start = 0;
        String s = text == null ? "" : text;
        while (start <= s.length()) {
            int nl = s.indexOf('\n', start);
            String line = nl < 0 ? s.substring(start) : s.substring(start, nl);
            if (line.length() > 0 || nl >= 0) {
                m.insertBlock(m.size(), new Paragraph(m.newId('p'), com.codename1.wordprocessing.RichText.of(line)));
                added++;
            }
            if (nl < 0) {
                break;
            }
            start = nl + 1;
        }
        return added;
    }

    /// Sets a cell from text the way a user typing it would.
    static void setCell(Sheet s, String cell, String v) {
        if (v.startsWith("=")) {
            s.setCellFormula(cell, v);
            return;
        }
        try {
            s.setCellValue(cell, Double.valueOf(Double.parseDouble(v)));
        } catch (NumberFormatException e) {
            s.setCellValue(cell, v);
        }
    }

    /// `A1:D20` (or a single `B3`) as zero based {row0, col0, row1, col1}.
    static int[] range(String a1) throws IOException {
        String r = asciiUpper(a1 == null ? "" : a1.trim());
        int colon = r.indexOf(':');
        int[] a = cell(colon < 0 ? r : r.substring(0, colon));
        int[] b = colon < 0 ? a : cell(r.substring(colon + 1));
        return new int[] {Math.min(a[0], b[0]), Math.min(a[1], b[1]), Math.max(a[0], b[0]), Math.max(a[1], b[1])};
    }

    /// Cell references are ASCII; `toUpperCase` would fold an `i` to a dotted capital
    /// on a Turkish device.
    private static String asciiUpper(String s) {
        StringBuilder b = new StringBuilder(s.length());
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            b.append(c >= 'a' && c <= 'z' ? (char) (c - 32) : c);
        }
        return b.toString();
    }

    private static int[] cell(String ref) throws IOException {
        int i = 0;
        int col = 0;
        while (i < ref.length() && ref.charAt(i) >= 'A' && ref.charAt(i) <= 'Z') {
            col = col * 26 + ref.charAt(i) - 'A' + 1;
            i++;
        }
        if (i == 0 || i == ref.length()) {
            throw new IOException("Not a cell reference: " + ref);
        }
        try {
            return new int[] {Integer.parseInt(ref.substring(i)) - 1, col - 1};
        } catch (NumberFormatException e) {
            throw new IOException("Not a cell reference: " + ref, e);
        }
    }

    private static DocumentModel doc(Current c) throws IOException {
        PartEditor e = c.get();
        if (e instanceof PartEditors.DocEditor) {
            return ((PartEditors.DocEditor) e).getModel();
        }
        throw new IOException("The open file is not a document");
    }

    private static Sheet sheet(Current c, String name) throws IOException {
        PartEditor e = c.get();
        if (!(e instanceof PartEditors.SheetEditor)) {
            throw new IOException("The open file is not a spreadsheet");
        }
        Workbook w = ((PartEditors.SheetEditor) e).getWorkbook();
        Sheet s = name == null || name.length() == 0 ? w.getSheet(0) : w.getSheet(name);
        if (s == null) {
            throw new IOException("No sheet named " + name);
        }
        return s;
    }

    private static PresentationModel deck(Current c) throws IOException {
        PartEditor e = c.get();
        if (e instanceof PartEditors.DeckEditor) {
            return ((PartEditors.DeckEditor) e).getModel();
        }
        throw new IOException("The open file is not a presentation");
    }

    /// The show on screen as the deck tools report it, a JSON object.
    ///
    /// #### Returns
    ///
    /// its slide, narration, narration position and control bar, or presenting false
    public static String showState() {
        Presenting p = Presenting.active();
        if (p == null || p.isEnded()) {
            return "{\"presenting\":false}";
        }
        com.codename1.presentation.SlideShow s = p.getShow();
        return "{\"presenting\":true,\"slide\":" + s.getSlideIndex() + ",\"narration\":"
                + s.isPlayingRecording() + ",\"narrationPosition\":" + s.getNarrationPosition()
                + ",\"controls\":" + p.isControlsShown() + "}";
    }

    /// One argument of a tool call.
    ///
    /// #### Parameters
    ///
    /// - `json`: the call's arguments, as JSON
    /// - `key`: the argument's name
    ///
    /// #### Returns
    ///
    /// its value as text, or null when it is absent
    public static String arg(String json, String key) throws IOException {
        if (json == null || json.length() == 0) {
            return null;
        }
        Map<String, Object> m = new JSONParser().parseJSON(new InputStreamReader(
                new ByteArrayInputStream(json.getBytes("UTF-8")), "UTF-8"));
        Object v = m.get(key);
        return v == null ? null : String.valueOf(v);
    }

    /// Escapes text for a JSON string.
    static String esc(String s) {
        if (s == null) {
            return "";
        }
        StringBuilder b = new StringBuilder(s.length() + 8);
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            switch (c) {
                case '"':
                    b.append("\\\"");
                    break;
                case '\\':
                    b.append("\\\\");
                    break;
                case '\n':
                    b.append("\\n");
                    break;
                case '\t':
                    b.append("\\t");
                    break;
                case '\r':
                    b.append("\\r");
                    break;
                default:
                    if (c < 0x20) {
                        String h = Integer.toHexString(c);
                        b.append("\\u00").append(h.length() < 2 ? "0" : "").append(h);
                    } else {
                        b.append(c);
                    }
            }
        }
        return b.toString();
    }

    /// The word processor's view, when the editor is one.
    ///
    /// #### Parameters
    ///
    /// - `editor`: the editor
    ///
    /// #### Returns
    ///
    /// the view, or null
    public static com.codename1.wordprocessing.DocumentView documentView(PartEditor editor) {
        return editor instanceof PartEditors.DocEditor ? ((PartEditors.DocEditor) editor).getView() : null;
    }

    /// The slide editor's view, when the editor is one.
    ///
    /// #### Parameters
    ///
    /// - `editor`: the editor
    ///
    /// #### Returns
    ///
    /// the view, or null
    public static com.codename1.presentation.SlideView slideView(PartEditor editor) {
        return editor instanceof PartEditors.DeckEditor ? ((PartEditors.DeckEditor) editor).getView() : null;
    }

    /// The spreadsheet's grid, when the editor is one.
    ///
    /// #### Parameters
    ///
    /// - `editor`: the editor
    ///
    /// #### Returns
    ///
    /// the grid, or null
    public static com.codename1.ui.table.DataGrid grid(PartEditor editor) {
        return editor instanceof PartEditors.SheetEditor ? ((PartEditors.SheetEditor) editor).getGrid() : null;
    }
}
