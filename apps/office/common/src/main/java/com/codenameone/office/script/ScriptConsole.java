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

import com.codename1.components.MultiButton;
import com.codename1.ui.Button;
import com.codename1.ui.Container;
import com.codename1.ui.Dialog;
import com.codename1.ui.FontImage;
import com.codename1.ui.Form;
import com.codename1.ui.TextArea;
import com.codename1.ui.TextField;
import com.codename1.ui.layouts.BorderLayout;
import com.codename1.ui.layouts.BoxLayout;
import com.codename1.ui.layouts.GridLayout;
import com.codenameone.office.edit.MacroRecorder;
import com.codenameone.office.edit.PartEditor;
import com.codenameone.office.model.OfficeFile;

import java.util.Map;

/// The macro editor: the file's macros, a source editor, Run, Save, and Record for
/// spreadsheets. Saved macros go into the file and travel with it.
public final class ScriptConsole {
    /// The recording in progress, if any; EDT only.
    private static final MacroRecorder[] RECORDING = new MacroRecorder[1];

    private ScriptConsole() {
    }

    /// Whether a recording is in progress.
    ///
    /// #### Returns
    ///
    /// true while recording
    public static boolean isRecording() {
        return RECORDING[0] != null;
    }

    private static void stopInto(TextField name, TextArea source) {
        source.setText(RECORDING[0].stop());
        RECORDING[0] = null;
        name.setText("recorded.js");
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
        final Form f = new Form("Scripts", new BorderLayout());
        f.getToolbar().setBackCommand("", e -> back.showBack());
        final TextField name = new TextField("macro.js", "Name (.js or .py)", 20, TextField.ANY);
        final TextArea source = new TextArea("", 12, 40);
        source.setHint("office.setCell(\"A1\", \"=1+1\");");
        final TextArea out = new TextArea("", 4, 40);
        out.setEditable(false);
        Container list = new Container(BoxLayout.y());
        for (final Map.Entry<String, String> m : file.getMacros().entrySet()) {
            MultiButton b = new MultiButton(m.getKey());
            b.addActionListener(e -> {
                name.setText(m.getKey());
                source.setText(m.getValue());
                f.revalidate();
            });
            list.add(b);
        }
        Button run = new Button("Run");
        FontImage.setMaterialIcon(run, FontImage.MATERIAL_PLAY_ARROW);
        run.addActionListener(e -> {
            out.setText(host.run(name.getText(), source.getText()));
            if (afterRun != null) {
                afterRun.run();
            }
        });
        Button save = new Button("Save");
        save.addActionListener(e -> {
            if (!OfficeFile.isMacroName(name.getText())) {
                Dialog.show("Name", "Use letters, digits, _ or -, then .js or .py", "OK", null);
                return;
            }
            file.putMacro(name.getText(), source.getText());
            show(back, file, editor, host, afterRun);
        });
        // a recording outlives this form: the user edits the sheet, then comes back here
        final Button record = new Button(RECORDING[0] == null ? "Record" : "Stop");
        record.addActionListener(e -> {
            if (RECORDING[0] == null) {
                RECORDING[0] = MacroRecorder.start(editor);
                if (RECORDING[0] == null) {
                    Dialog.show("Record", "Recording works in spreadsheets", "OK", null);
                    return;
                }
                back.showBack();
            } else {
                stopInto(name, source);
                record.setText("Record");
                f.revalidate();
            }
        });
        if (RECORDING[0] != null) {
            stopInto(name, source);
            record.setText("Record");
        }
        Container top = BoxLayout.encloseY(list, name);
        f.add(BorderLayout.NORTH, top);
        f.add(BorderLayout.CENTER, source);
        f.add(BorderLayout.SOUTH, BoxLayout.encloseY(GridLayout.encloseIn(3, run, save, record), out));
        f.show();
    }
}
