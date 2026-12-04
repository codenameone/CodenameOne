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
package com.codenameone.office.ui;

import com.codename1.spreadsheet.SheetTable;
import com.codename1.ui.Button;
import com.codename1.ui.CheckBox;
import com.codename1.ui.Component;
import com.codename1.ui.Container;
import com.codename1.ui.Label;
import com.codename1.ui.TextField;
import com.codename1.ui.layouts.BoxLayout;
import com.codename1.ui.spinner.Picker;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/// The surfaces generated from a [SheetTable]: a multi-step form that adds or edits a
/// row, and a searchable list of rows. Every value is read from and written to the
/// sheet through the table, so the sheet stays the only copy.
public final class SheetAppForm {
    private final SheetTable table;
    private final SheetTable.Role role;
    private final String user;
    private final Map<String, Component> editors = new LinkedHashMap<String, Component>();
    private final Map<String, Object> values = new LinkedHashMap<String, Object>();
    private int step;
    private int editing = -1;

    /// A form for a table.
    ///
    /// #### Parameters
    ///
    /// - `table`: the table
    ///
    /// - `role`: the viewer's role, or null for full access
    ///
    /// - `user`: the viewer's name, matched against the role's owner column
    public SheetAppForm(SheetTable table, SheetTable.Role role, String user) {
        this.table = table;
        this.role = role;
        this.user = user;
    }

    /// Starts editing an existing record instead of adding one.
    ///
    /// #### Parameters
    ///
    /// - `row`: the record index, or -1 to add
    public void edit(int row) {
        editing = row;
        values.clear();
        if (row >= 0) {
            values.putAll(table.getRow(row));
        }
        step = 0;
    }

    /// The values entered so far, by column name; live.
    ///
    /// #### Returns
    ///
    /// the values
    public Map<String, Object> getValues() {
        return values;
    }

    /// Validates and writes the entered values.
    ///
    /// #### Returns
    ///
    /// the problems; empty when the row was written
    public List<String> submit() {
        List<String> errors = table.validate(values);
        if (errors.isEmpty()) {
            if (editing >= 0) {
                table.update(editing, values);
            } else {
                editing = table.append(values);
            }
        }
        return errors;
    }

    /// Builds the form's current step.
    ///
    /// #### Returns
    ///
    /// a container that rebuilds itself as the user moves between steps
    public Container createForm() {
        Container root = new Container(BoxLayout.y());
        fill(root);
        return root;
    }

    private void fill(final Container root) {
        root.removeAll();
        editors.clear();
        final List<String> sections = table.getSections();
        String section = sections.get(Math.min(step, sections.size() - 1));
        if (section != null) {
            root.add(new Label(section));
        }
        for (SheetTable.Column c : table.getColumns()) {
            boolean here = section == null ? c.getSection() == null : section.equals(c.getSection());
            if (!here || !table.isVisible(c, values) || (role != null && !role.canView(c.getName()))) {
                continue;
            }
            root.add(new Label(c.getName() + (c.isRequired() ? " *" : "")));
            Component e = editor(c, root);
            e.setEnabled(role == null || role.canEdit(c.getName()));
            editors.put(c.getName(), e);
            root.add(e);
        }
        final Label error = new Label("");
        root.add(error);
        Container buttons = new Container(BoxLayout.x());
        if (step > 0) {
            Button back = new Button("Back");
            back.addActionListener(evt -> {
                collect();
                step--;
                fill(root);
            });
            buttons.add(back);
        }
        if (step < sections.size() - 1) {
            Button next = new Button("Next");
            next.addActionListener(evt -> {
                collect();
                step++;
                fill(root);
            });
            buttons.add(next);
        } else {
            Button save = new Button("Submit");
            save.addActionListener(evt -> {
                collect();
                List<String> errors = submit();
                error.setText(errors.isEmpty() ? "Saved" : errors.get(0));
                root.revalidate();
            });
            buttons.add(save);
        }
        root.add(buttons);
        root.revalidate();
    }

    private Component editor(final SheetTable.Column c, final Container root) {
        Object v = values.get(c.getName());
        switch (c.getType()) {
            case SheetTable.BOOLEAN: {
                CheckBox b = new CheckBox();
                b.setSelected(Boolean.TRUE.equals(v) || "true".equalsIgnoreCase(String.valueOf(v)));
                return b;
            }
            case SheetTable.CHOICE: {
                Picker p = new Picker();
                p.setType(com.codename1.ui.Display.PICKER_TYPE_STRINGS);
                p.setStrings(c.getChoices().toArray(new String[c.getChoices().size()]));
                if (v != null) {
                    p.setSelectedString(String.valueOf(v));
                }
                p.addActionListener(evt -> {
                    collect();
                    fill(root);
                });
                return p;
            }
            case SheetTable.DATE: {
                Picker p = new Picker();
                p.setType(com.codename1.ui.Display.PICKER_TYPE_DATE);
                if (v instanceof java.util.Date) {
                    p.setDate((java.util.Date) v);
                }
                return p;
            }
            default: {
                TextField f = new TextField(v == null ? "" : String.valueOf(v), c.getName());
                if (c.getType() == SheetTable.NUMBER) {
                    f.setConstraint(TextField.DECIMAL);
                }
                return f;
            }
        }
    }

    private void collect() {
        for (Map.Entry<String, Component> e : editors.entrySet()) {
            Component c = e.getValue();
            Object v;
            if (c instanceof CheckBox) {
                v = Boolean.valueOf(((CheckBox) c).isSelected());
            } else if (c instanceof Picker) {
                Picker p = (Picker) c;
                v = p.getType() == com.codename1.ui.Display.PICKER_TYPE_DATE ? p.getDate() : p.getSelectedString();
            } else if (c instanceof TextField) {
                v = ((TextField) c).getText();
            } else {
                continue;
            }
            values.put(e.getKey(), v);
        }
    }

    /// Builds the list view: a search field over the rows the viewer may see, each row a
    /// button that opens it in the form.
    ///
    /// #### Parameters
    ///
    /// - `form`: the container [#createForm()] made, refilled when a row is picked
    ///
    /// #### Returns
    ///
    /// the list container
    public Container createList(final Container form) {
        final Container root = new Container(BoxLayout.y());
        final TextField search = new TextField("", "Search");
        final Container rows = new Container(BoxLayout.y());
        root.add(search);
        root.add(rows);
        listRows(rows, form, "");
        search.addDataChangedListener((type, index) -> listRows(rows, form, search.getText()));
        return root;
    }

    private void listRows(Container rows, final Container form, String query) {
        rows.removeAll();
        for (Integer r : table.search(role, user, query)) {
            final int row = r.intValue();
            Map<String, Object> m = table.getRow(row);
            StringBuilder b = new StringBuilder();
            for (Map.Entry<String, Object> e : m.entrySet()) {
                if (e.getValue() != null && (role == null || role.canView(e.getKey()))) {
                    if (b.length() > 0) {
                        b.append(" - ");
                    }
                    b.append(e.getValue());
                }
            }
            Button open = new Button(b.toString());
            open.addActionListener(evt -> {
                edit(row);
                if (form != null) {
                    fill(form);
                }
            });
            rows.add(open);
        }
        rows.revalidate();
    }
}
