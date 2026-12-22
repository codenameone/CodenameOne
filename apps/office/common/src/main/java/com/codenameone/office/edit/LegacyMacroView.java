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

import com.codenameone.office.commands.Trouble;
import com.codename1.impl.office.LegacyMacros;
import com.codename1.io.filechooser.FileTypeFilter;
import com.codename1.io.filechooser.OpenFileRequest;
import com.codename1.ui.Button;
import com.codename1.ui.CN;
import com.codename1.ui.CodeDiagnostic;
import com.codename1.ui.CodeEditor;
import com.codename1.ui.Container;
import com.codename1.ui.Dialog;
import com.codename1.ui.Display;
import com.codename1.ui.Form;
import com.codename1.ui.Label;
import com.codename1.ui.layouts.BorderLayout;
import com.codename1.ui.layouts.BoxLayout;
import com.codename1.ui.layouts.FlowLayout;
import com.codename1.ui.layouts.GridLayout;
import com.codenameone.office.model.OfficeFile;
import com.codenameone.office.ui.DockedPanel;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;

/// A read-only view of a legacy file's VBA or Basic modules, each beside the draft converted
/// from it, with what `analyzeMacroRisk` finds marked on the lines it found it on. Nothing
/// here runs the legacy code.
public final class LegacyMacroView {
    private LegacyMacroView() {
    }

    /// The names of the modules in a legacy file, in file order.
    ///
    /// #### Parameters
    ///
    /// - `path`: the file's path on the device
    ///
    /// #### Returns
    ///
    /// the module names
    ///
    /// #### Throws
    ///
    /// - `IOException`: when the file cannot be read
    public static List<String> moduleNames(String path) throws IOException {
        List<String> out = new ArrayList<String>();
        for (LegacyMacros.Module m : LegacyMacroTools.modules(path)) {
            out.add(m.getName());
        }
        return out;
    }

    /// The risk findings in a module's source as editor markers: high is an error, medium
    /// a warning, low a note.
    ///
    /// #### Parameters
    ///
    /// - `source`: the legacy source
    ///
    /// #### Returns
    ///
    /// one marker per finding
    public static List<CodeDiagnostic> markers(String source) {
        List<CodeDiagnostic> out = new ArrayList<CodeDiagnostic>();
        for (LegacyMacroTools.Finding f : LegacyMacroTools.analyze(source)) {
            String sev = "high".equals(f.severity) ? CodeDiagnostic.ERROR
                    : "medium".equals(f.severity) ? CodeDiagnostic.WARNING : CodeDiagnostic.INFO;
            out.add(new CodeDiagnostic(f.line, 1, f.line, 200, f.rule + ": " + f.text).setSeverity(sev));
        }
        return out;
    }

    /// The draft converted from a module, if the file has one.
    ///
    /// #### Parameters
    ///
    /// - `file`: the open file
    /// - `module`: the module's name
    ///
    /// #### Returns
    ///
    /// the draft's name and source, or an empty array when there is none
    static String[] draft(OfficeFile file, String module) {
        for (int i = 0; i < 2; i++) {
            String n = LegacyMacroTools.draftName(module, i == 1);
            String src = file.getMacros().get(n);
            if (src != null) {
                return new String[] {n, src};
            }
        }
        return new String[0];
    }

    /// Asks for a legacy file and shows its modules, returning to `back`.
    ///
    /// #### Parameters
    ///
    /// - `back`: the form to return to
    /// - `file`: the open file, whose converted drafts are shown beside the modules
    public static void pick(final Form back, final OfficeFile file) {
        OpenFileRequest req = new OpenFileRequest().title("Legacy macros");
        req.addFilter(new FileTypeFilter("Files with macros").extensions("xlsm", "docm", "pptm", "xls", "doc",
                "ppt", "ods", "odt", "odp"));
        Display.getInstance().showOpenDialog(req, r -> {
            if (r == null || r.isCancelled() || r.getPath() == null) {
                return;
            }
            try {
                List<LegacyMacros.Module> mods = LegacyMacroTools.modules(r.getPath());
                if (mods.isEmpty()) {
                    Dialog.show("Legacy macros", "This file has no macros", "OK", null);
                    return;
                }
                show(back, file, mods, 0);
            } catch (IOException e) {
                Trouble.show("Legacy macros", e);
            }
        });
    }

    private static CodeEditor viewer(String language, String text) {
        CodeEditor e = new CodeEditor(language, text);
        e.setUIID("ScriptSource");
        e.setAccessibilityText("Macro source");
        e.setReadOnly(true);
        e.setShowLineNumbers(true);
        e.setFontSizeDips(3);
        e.setTheme(Boolean.TRUE.equals(CN.isDarkMode()) ? "dark" : "light");
        return e;
    }

    static void show(final Form back, final OfficeFile file, final List<LegacyMacros.Module> mods, int index) {
        DockedPanel open = DockedPanel.current(back);
        DockedPanel panel = open != null && "Legacy macros".equals(open.getTitle()) ? open
                : DockedPanel.open(back, "Legacy macros", "The VBA or Basic macros this file came with, "
                + "read only: they never run here. Each shows above its converted JavaScript draft.");
        Container tabs = new Container(new FlowLayout());
        tabs.setUIID("Segmented");
        tabs.setScrollableX(true);
        for (int i = 0; i < mods.size(); i++) {
            final int at = i;
            Button b = new Button(mods.get(i).getName(), i == index ? "SegmentSelected" : "Segment");
            b.addActionListener(e -> show(back, file, mods, at));
            tabs.add(b);
        }
        LegacyMacros.Module m = mods.get(index);
        CodeEditor legacy = viewer("vb", m.getSource());
        legacy.setDiagnostics(markers(m.getSource()));
        String[] found = draft(file, m.getName());
        String[] d = found.length == 0 ? null : found;
        CodeEditor converted = viewer(d != null && d[0].endsWith(".py") ? "python" : "javascript",
                d == null ? "// Not converted yet. Ask the assistant to convert " + m.getName() + "." : d[1]);
        Container left = BorderLayout.north(new Label(m.getLanguage() + " (" + m.getType() + "), read only",
                "PanelTitle")).add(BorderLayout.CENTER, legacy);
        Container right = BorderLayout.north(new Label(d == null ? "Converted draft" : d[0], "PanelTitle"))
                .add(BorderLayout.CENTER, converted);
        // stacked: the panel is a sidebar, too narrow for two editors side by side
        Container sides = new Container(new GridLayout(2, 1));
        sides.add(left).add(right);
        Container content = new Container(new BorderLayout());
        content.add(BorderLayout.NORTH, BoxLayout.encloseY(tabs));
        content.add(BorderLayout.CENTER, sides);
        panel.setContent(content);
    }
}
