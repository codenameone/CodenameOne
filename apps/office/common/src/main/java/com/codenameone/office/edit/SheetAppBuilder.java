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

import com.codename1.spreadsheet.Sheet;
import com.codename1.ui.Button;
import com.codename1.ui.CheckBox;
import com.codename1.ui.Container;
import com.codename1.ui.Dialog;
import com.codename1.ui.Display;
import com.codename1.ui.FontImage;
import com.codename1.ui.Label;
import com.codename1.ui.TextField;
import com.codename1.ui.layouts.BorderLayout;
import com.codename1.ui.layouts.BoxLayout;
import com.codename1.ui.layouts.GridLayout;
import com.codename1.ui.spinner.Picker;
import com.codename1.ui.table.DataGrid;
import com.codenameone.office.commands.Ask;
import com.codenameone.office.commands.CommandSet;
import com.codenameone.office.commands.OfficeCommand;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.function.Supplier;

/// The app builder dialog: turns the selected range into an app table. It shows the
/// columns [SheetAppDraft] inferred, lets the person change each one's type, whether it is
/// required, its choices, bounds and referenced table, set a role (columns it sees and
/// edits, the owner column), the default view and the macro that runs on submit, and saves
/// the definition into the workbook.
public final class SheetAppBuilder {
    /// The column type labels, indexed by [com.codename1.spreadsheet.SheetTable] type.
    static final String[] TYPE_LABELS = {"Text", "Number", "Date", "Choice", "Yes/no", "Reference", "Image",
        "Signature"};
    static final String[] VIEWS = {"(automatic)", "form", "list", "board", "calendar"};
    static final String NO_MACRO = "(none)";

    private SheetAppBuilder() {
    }

    /// Registers the builder command when `editor` edits a spreadsheet.
    ///
    /// #### Parameters
    ///
    /// - `set`: the document's commands
    /// - `editor`: the open part's editor
    /// - `macros`: the open file's macros, by name
    public static void register(CommandSet set, PartEditor editor, Supplier<Map<String, String>> macros) {
        if (editor instanceof PartEditors.SheetEditor) {
            register(set, ((PartEditors.SheetEditor) editor).getGrid(), macros);
        }
    }

    /// Registers the builder command.
    ///
    /// #### Parameters
    ///
    /// - `set`: the sheet's commands
    /// - `grid`: the sheet grid, whose selection is the range
    /// - `macros`: the open file's macros, by name
    public static void register(CommandSet set, final DataGrid grid, final Supplier<Map<String, String>> macros) {
        set.add(new OfficeCommand("data.buildApp", "Data", "Apps", "Build app", FontImage.MATERIAL_APPS,
                a -> show(grid, macros.get())).hide().keywords("form app table no-code database"));
    }

    private static void show(DataGrid grid, Map<String, String> macros) {
        int[] r = SheetData.selection(grid);
        if (r.length < 4) {
            Ask.tell("Build app", "Select the data first, its header row on top.");
            return;
        }
        Sheet sheet = SheetData.sheetOf(grid);
        SheetAppDraft draft = SheetAppDraft.infer(sheet, sheet.getName() + "App", r[0], r[1], r[2], r[3]);
        edit(draft, macros == null ? new ArrayList<String>() : new ArrayList<String>(macros.keySet()));
    }

    /// The labels the macro picker offers: none, then the file's macros.
    static String[] macroChoices(List<String> macroNames) {
        String[] out = new String[macroNames.size() + 1];
        out[0] = NO_MACRO;
        for (int i = 0; i < macroNames.size(); i++) {
            out[i + 1] = macroNames.get(i);
        }
        return out;
    }

    /// Splits a comma separated column list, keeping only names the draft has.
    static List<String> columnList(SheetAppDraft d, String text) {
        List<String> out = new ArrayList<String>();
        int start = 0;
        for (int i = 0; i <= text.length(); i++) {
            if (i == text.length() || text.charAt(i) == ',') {
                String v = text.substring(start, i).trim();
                for (SheetAppDraft.Field f : d.getFields()) {
                    if (f.getName().equalsIgnoreCase(v) && !out.contains(f.getName())) {
                        out.add(f.getName());
                    }
                }
                start = i + 1;
            }
        }
        return out;
    }

    private static Picker strings(String[] values, String selected) {
        Picker p = new Picker();
        p.setType(Display.PICKER_TYPE_STRINGS);
        p.setStrings(values);
        p.setSelectedString(selected);
        return p;
    }

    private static void edit(final SheetAppDraft d, List<String> macroNames) {
        final Dialog dlg = new Dialog("Build app", new BorderLayout());
        Container body = new Container(BoxLayout.y());
        body.setScrollableY(true);
        final TextField name = new TextField(d.getName(), "App name");
        body.add(new Label("Name")).add(name);
        final List<Runnable> apply = new ArrayList<Runnable>();
        String[] columns = new String[d.getFields().size() + 1];
        columns[0] = "";
        int i = 1;
        for (final SheetAppDraft.Field f : d.getFields()) {
            columns[i++] = f.getName();
            final Picker type = strings(TYPE_LABELS, TYPE_LABELS[Math.max(0, Math.min(f.getType(),
                    TYPE_LABELS.length - 1))]);
            final CheckBox required = new CheckBox("Required");
            required.setSelected(f.isRequired());
            final TextField choices = new TextField(f.getChoices(), "Choices: A|B|C");
            final TextField min = new TextField(f.getMinimum(), "Minimum");
            final TextField max = new TextField(f.getMaximum(), "Maximum");
            final TextField ref = new TextField(f.getReference(), "Referenced table");
            body.add(new Label(f.getName()));
            body.add(GridLayout.encloseIn(2, type, required));
            body.add(choices).add(GridLayout.encloseIn(2, min, max)).add(ref);
            apply.add(() -> {
                int t = indexOf(TYPE_LABELS, type.getSelectedString());
                f.setType(t < 0 ? f.getType() : t);
                f.setRequired(required.isSelected());
                f.setChoices(choices.getText());
                f.setMinimum(min.getText());
                f.setMaximum(max.getText());
                f.setReference(ref.getText());
            });
        }
        final TextField role = new TextField("", "Role name, e.g. Staff (optional)");
        final TextField view = new TextField("", "Columns it sees: A, B (empty: all)");
        final TextField editCols = new TextField("", "Columns it edits: A, B (empty: all)");
        final Picker owner = strings(columns, "");
        body.add(new Label("Role")).add(role).add(view).add(editCols).add(new Label("Owner column")).add(owner);
        final Picker defView = strings(VIEWS, VIEWS[0]);
        final Picker macro = strings(macroChoices(macroNames), NO_MACRO);
        body.add(new Label("Default view")).add(defView).add(new Label("On submit, run")).add(macro);
        Button save = new Button("Save");
        Button cancel = new Button("Cancel");
        cancel.addActionListener(e -> dlg.dispose());
        save.addActionListener(e -> {
            for (Runnable a : apply) {
                a.run();
            }
            d.setName(name.getText());
            String rn = role.getText().trim();
            if (rn.length() > 0) {
                SheetAppDraft.RoleSpec rs = d.addRole(rn);
                rs.setView(columnList(d, view.getText()));
                rs.setEdit(columnList(d, editCols.getText()));
                rs.setOwner(owner.getSelectedString());
            }
            String v = defView.getSelectedString();
            d.setDefaultView(VIEWS[0].equals(v) ? null : v);
            String m = macro.getSelectedString();
            d.setSubmitMacro(NO_MACRO.equals(m) ? null : m);
            dlg.dispose();
            try {
                d.save(d.build().getSheet().getWorkbook());
                Ask.tell("Build app", "Saved the app \"" + d.getName() + "\" in this workbook.");
            } catch (IllegalArgumentException ex) {
                Ask.tell("Build app", ex.getMessage());
            }
        });
        dlg.add(BorderLayout.CENTER, body);
        dlg.add(BorderLayout.SOUTH, GridLayout.encloseIn(2, cancel, save));
        dlg.show();
    }

    private static int indexOf(String[] values, String v) {
        for (int i = 0; i < values.length; i++) {
            if (values[i].equals(v)) {
                return i;
            }
        }
        return -1;
    }
}
