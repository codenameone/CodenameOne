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

import com.codename1.components.SpanLabel;
import com.codename1.ui.Button;
import com.codename1.ui.CN;
import com.codename1.ui.CodeCompletion;
import com.codename1.ui.CodeDiagnostic;
import com.codename1.ui.CodeEditor;
import com.codename1.ui.Command;
import com.codename1.ui.Container;
import com.codename1.ui.Dialog;
import com.codename1.ui.FontImage;
import com.codename1.ui.Form;
import com.codename1.ui.Label;
import com.codename1.ui.TextField;
import com.codename1.ui.layouts.BorderLayout;
import com.codename1.ui.layouts.BoxLayout;
import com.codename1.ui.layouts.FlowLayout;
import com.codename1.ui.util.UITimer;
import com.codenameone.office.ai.AiPanel;
import com.codenameone.office.edit.LegacyMacroView;
import com.codenameone.office.edit.MacroRecorder;
import com.codenameone.office.edit.PartEditor;
import com.codenameone.office.model.OfficeFile;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/// The macro editor: the file's macros as tabs, a code editor with highlighting, line
/// numbers, completion of the `office` functions and the failing line marked, an output
/// pane, and Run, Save, Record and Delete. Saved macros go into the file and travel with it.
public final class ScriptConsole {
    /// The recording in progress, if any; EDT only.
    private static final String STARTER_JS = "// Type office. to see what a script can do\n"
            + "office.setCell(\"A1\", \"=1+1\");\nprint(office.cell(\"A1\"));\n";
    private static final String STARTER_PY = "# Type office. to see what a script can do\n"
            + "office.setCell(\"A1\", \"=1+1\")\nprint(office.cell(\"A1\"))\n";

    private ScriptConsole() {
    }

    /// Whether a recording is in progress.
    ///
    /// #### Returns
    ///
    /// true while recording
    public static boolean isRecording() {
        return MacroRecorder.recording() != null;
    }

    /// The language a macro name is highlighted as.
    static String language(String name) {
        return name != null && name.endsWith(".py") ? "python" : "javascript";
    }

    /// A starter for a new macro, in the language its name picks.
    static String starter(String name) {
        return "python".equals(language(name)) ? STARTER_PY : STARTER_JS;
    }

    /// Completions at the cursor of a macro with the given name.
    static List<CodeCompletion> complete(String name, String code, int cursor) {
        return MacroAssist.complete(MacroAssist.isPython(name), code, cursor);
    }

    /// Shows the console for the open file, returning to `back`.
    ///
    /// #### Parameters
    ///
    /// - `back`: the editor's form
    /// - `file`: the open file
    /// - `editor`: its editor
    /// - `host`: the scripting host bound to the editor's tools
    /// - `afterRun`: runs after each run, so the app can install sheet functions
    public static void show(final Form back, final OfficeFile file, final PartEditor editor,
            final OfficeScripting host, final Runnable afterRun) {
        Map<String, String> macros = file.getMacros();
        if (macros.isEmpty()) {
            show(back, file, editor, host, afterRun, "macro.js", starter("macro.js"));
            return;
        }
        Map.Entry<String, String> first = macros.entrySet().iterator().next();
        show(back, file, editor, host, afterRun, first.getKey(), first.getValue());
    }

    private static void show(final Form back, final OfficeFile file, final PartEditor editor,
            final OfficeScripting host, final Runnable afterRun, String current, String text) {
        final Form f = new Form("Scripts", new BorderLayout());
        f.getToolbar().setBackCommand("", e -> back.showBack());
        final TextField name = new TextField(current, "Name, ending .js or .py", 20, TextField.ANY);
        name.setUIID("SearchInput");
        final CodeEditor source = new CodeEditor(language(current), text);
        source.setUIID("ScriptSource");
        source.setShowLineNumbers(true);
        source.setFontSizeDips(3);
        source.setTheme(Boolean.TRUE.equals(CN.isDarkMode()) ? "dark" : "light");
        source.setCompletionProvider((ed, code, cursor, results) ->
                results.onSucess(complete(name.getText(), code, cursor)));
        source.setHoverProvider((ed, code, offset, result) -> result.onSucess(MacroAssist.hoverDoc(code, offset)));
        source.setSignatureHelpProvider((ed, code, offset, argument, result) ->
                result.onSucess(MacroAssist.signatureHelp(code, offset)));
        name.addDataChangedListener((type, index) -> source.setLanguage(language(name.getText())));
        source.setDiagnostics(MacroAssist.diagnose(MacroAssist.isPython(current), text));
        liveDiagnostics(source, name, f);

        // the file's macros, one tab each, the open one marked; + starts a new one
        Container tabs = new Container(new FlowLayout());
        tabs.setUIID("Segmented");
        tabs.setScrollableX(true);
        for (final String m : file.getMacros().keySet()) {
            Button b = new Button(m, m.equals(current) ? "SegmentSelected" : "Segment");
            b.addActionListener(e -> show(back, file, editor, host, afterRun, m, file.getMacros().get(m)));
            tabs.add(b);
        }
        Button add = new Button("", "Segment");
        add.setMaterialIcon(FontImage.MATERIAL_ADD);
        add.setAccessibilityText("New macro");
        add.addActionListener(e -> {
            String n = freeName(file);
            show(back, file, editor, host, afterRun, n, starter(n));
        });
        tabs.add(add);

        final Label status = new Label("Output", "PanelTitle");
        final SpanLabel out = new SpanLabel(" ");
        out.setTextUIID("SecondaryLabel");
        Container output = BorderLayout.north(status).add(BorderLayout.CENTER, out);
        output.setUIID("SidePanel");

        f.getToolbar().addCommandToRightBar(command("Run", FontImage.MATERIAL_PLAY_ARROW, () ->
                source.getText(code -> {
                    String said = host.run(name.getText(), code, file.getMacroSignature(name.getText()));
                    List<CodeDiagnostic> marks = new ArrayList<CodeDiagnostic>();
                    if (host.getErrorMessage() != null) {
                        status.setText("Failed");
                        if (host.getErrorLine() > 0) {
                            marks.add(new CodeDiagnostic(host.getErrorLine(), 1, host.getErrorMessage()));
                        }
                    } else {
                        status.setText("Ran");
                    }
                    if (marks.isEmpty()) {
                        marks = MacroAssist.diagnose(MacroAssist.isPython(name.getText()), code);
                    }
                    source.setDiagnostics(marks);
                    out.setText(said.length() == 0 ? "Finished, nothing printed." : said);
                    if (afterRun != null) {
                        afterRun.run();
                    }
                    f.revalidate();
                })));
        f.getToolbar().addCommandToOverflowMenu(command("Save", FontImage.MATERIAL_SAVE, () ->
                source.getText(code -> {
                    String n = name.getText();
                    if (!OfficeFile.isMacroName(n)) {
                        Dialog.show("Name", "Use letters, digits, _ or -, then .js or .py", "OK", null);
                        return;
                    }
                    file.putMacro(n, code);
                    show(back, file, editor, host, afterRun, n, code);
                })));
        f.getToolbar().addCommandToOverflowMenu(command("Sign macro", FontImage.MATERIAL_VERIFIED, () ->
                source.getText(code -> {
                    // the administrator's tool: signs the macro as it stands with the
                    // organization's private key, which is never stored in the file
                    String n = name.getText();
                    if (!OfficeFile.isMacroName(n)) {
                        Dialog.show("Name", "Use letters, digits, _ or -, then .js or .py", "OK", null);
                        return;
                    }
                    TextField key = new TextField("", "Private signing key (Base64)", 20, TextField.PASSWORD);
                    Command picked = Dialog.show("Sign macro", key, new Command("Cancel"), new Command("Sign"));
                    if (picked == null || !"Sign".equals(picked.getCommandName())) {
                        return;
                    }
                    String sig = MacroSigning.sign(key.getText(), n, code);
                    if (sig == null) {
                        Dialog.show("Sign macro", "That is not a macro signing key.", "OK", null);
                        return;
                    }
                    file.putMacro(n, code);
                    file.putMacroSignature(n, sig);
                    show(back, file, editor, host, afterRun, n, code);
                })));
        f.getToolbar().addCommandToOverflowMenu(command(MacroRecorder.recording() == null ? "Record actions" : "Stop recording",
                FontImage.MATERIAL_FIBER_MANUAL_RECORD, () -> {
                    if (MacroRecorder.recording() == null) {
                        MacroRecorder.setRecording(MacroRecorder.start(editor));
                        if (MacroRecorder.recording() == null) {
                            Dialog.show("Record", "Recording works in spreadsheets", "OK", null);
                            return;
                        }
                        back.showBack();
                    } else {
                        stopAndShow(back, file, editor, host, afterRun);
                    }
                }));
        f.getToolbar().addCommandToOverflowMenu(command("Delete", FontImage.MATERIAL_DELETE, () -> {
            String n = name.getText();
            if (file.getMacros().containsKey(n)
                    && Dialog.show("Delete", "Delete " + n + " from this file?", "Delete", "Cancel")) {
                file.putMacro(n, null);
                show(back, file, editor, host, afterRun);
            }
        }));
        f.getToolbar().addCommandToOverflowMenu(command("Enable or disable", FontImage.MATERIAL_BLOCK, () ->
                source.getText(code -> {
                    String n = name.getText();
                    if (!OfficeFile.isMacroName(n)) {
                        return;
                    }
                    String changed = toggle(n, code);
                    file.putMacro(n, changed);
                    show(back, file, editor, host, afterRun, n, changed);
                })));
        f.getToolbar().addCommandToOverflowMenu(command("Ask AI", FontImage.MATERIAL_AUTO_AWESOME, () ->
                source.getText(code -> new AiPanel(host.tools()).ask(askBrief(name.getText(), code)).show(f))));
        f.getToolbar().addCommandToOverflowMenu(command("Ask AI about selection", FontImage.MATERIAL_AUTO_AWESOME, () ->
                source.getSelection(sel -> source.getText(code -> new AiPanel(host.tools())
                        .ask(askSelectionBrief(name.getText(), code, sel.getText())).show(f)))));
        f.getToolbar().addCommandToOverflowMenu(command("Legacy macros", FontImage.MATERIAL_HISTORY_EDU,
                () -> LegacyMacroView.pick(f, file)));
        f.getToolbar().addCommandToOverflowMenu(command("Reference", FontImage.MATERIAL_HELP_OUTLINE,
                () -> reference()));

        f.add(BorderLayout.NORTH, BoxLayout.encloseY(tabs, name));
        f.add(BorderLayout.CENTER, source);
        f.add(BorderLayout.SOUTH, output);
        if (MacroRecorder.recording() != null) {
            // back from the sheet with a recording running: stopping it is the next step
            stopAndShow(back, file, editor, host, afterRun);
            return;
        }
        f.show();
    }

    /// Enables a disabled macro, or disables an enabled one.
    static String toggle(String name, String code) {
        return MacroGuidelines.isDisabled(code) ? MacroGuidelines.enable(code)
                : MacroGuidelines.disable(code, MacroAssist.isPython(name));
    }

    /// What Ask AI sends: the rules, the API and the macro.
    static String askBrief(String name, String code) {
        StringBuilder b = new StringBuilder("Help me with this ")
                .append(MacroAssist.isPython(name) ? "Python" : "JavaScript").append(" macro, ").append(name)
                .append(". Explain problems and suggest a corrected version.\n\n").append(MacroGuidelines.TEXT)
                .append("\n\nThe macro reaches the file only through `office`:\n");
        for (String[] call : OfficeScripting.apiReference()) {
            b.append("- office.").append(call[0]).append(": ").append(call[1]).append('\n');
        }
        return b.append("\nMacro:\n").append(code).toString();
    }

    /// What Ask AI about selection sends: the brief for the whole macro, pointed at the selected
    /// lines. With nothing selected it is the plain brief.
    static String askSelectionBrief(String name, String code, String selection) {
        String brief = askBrief(name, code);
        if (selection == null || selection.trim().length() == 0) {
            return brief;
        }
        return "Focus on this part of the macro and explain or fix only it:\n" + selection + "\n\n" + brief;
    }

    // re-parses the macro a moment after typing stops; the timer runs on the EDT
    private static void liveDiagnostics(final CodeEditor source, final TextField name, Form f) {
        final UITimer timer = new UITimer(() -> source.getText(code ->
                source.setDiagnostics(MacroAssist.diagnose(MacroAssist.isPython(name.getText()), code))));
        source.addKeyListener(e -> timer.schedule(400, false, f));
    }

    private static void stopAndShow(Form back, OfficeFile file, PartEditor editor, OfficeScripting host,
            Runnable afterRun) {
        String recorded = MacroRecorder.recording().stop();
        MacroRecorder.setRecording(null);
        show(back, file, editor, host, afterRun, freeName(file, "recorded"), recorded);
    }

    private static void reference() {
        Container c = new Container(BoxLayout.y());
        for (String[] fn : OfficeScripting.API) {
            Label l = new Label("office." + fn[0], "MenuItem");
            SpanLabel d = new SpanLabel(fn[1]);
            d.setTextUIID("MenuHint");
            c.add(l).add(d);
        }
        c.add(new SpanLabel("print(...) writes to the output. A .py name runs Python, anything else "
                + "JavaScript. A run stops after " + OfficeScripting.MAX_STEPS + " steps."));
        Dialog.show("Scripting reference", c, new Command("Close"));
    }

    static String freeName(OfficeFile file) {
        return freeName(file, "macro");
    }

    static String freeName(OfficeFile file, String base) {
        Map<String, String> m = file.getMacros();
        String n = base + ".js";
        for (int i = 2; m.containsKey(n); i++) {
            n = base + i + ".js";
        }
        return n;
    }

    private static Command command(String label, char icon, final Runnable r) {
        return Command.createMaterial(label, icon, e -> r.run());
    }
}
