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
import com.codename1.ui.layouts.BorderLayout;
import com.codename1.ui.layouts.BoxLayout;
import com.codename1.ui.spinner.Picker;

import java.util.ArrayList;
import java.util.Calendar;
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
    private final Map<String, byte[]> pictures = new LinkedHashMap<String, byte[]>();
    private int step;
    private int editing = -1;
    private String view;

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
            placePictures(editing);
        }
        return errors;
    }

    /// Sets an image or signature column to a picture. The cell keeps the picture's name and
    /// the picture itself is embedded in the sheet, anchored on that cell, when the record is
    /// submitted, so the workbook carries both.
    ///
    /// #### Parameters
    ///
    /// - `column`: the column name
    /// - `png`: the encoded image
    public void setPicture(String column, byte[] png) {
        pictures.put(column, png);
        values.put(column, table.getName() + "_" + safe(column) + "_" + Long.toString(System.currentTimeMillis(), 36)
                + "_" + pictures.size());
    }

    private static String safe(String s) {
        StringBuilder b = new StringBuilder();
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if ((c >= 'a' && c <= 'z') || (c >= 'A' && c <= 'Z') || (c >= '0' && c <= '9')) {
                b.append(c);
            }
        }
        return b.toString();
    }

    private void placePictures(int record) {
        if (pictures.isEmpty() || record < 0) {
            return;
        }
        com.codename1.spreadsheet.Sheet sheet = table.getSheet();
        List<com.codename1.spreadsheet.SheetPicture> all = sheet.getPictures();
        int row = table.getHeaderRow() + 1 + record;
        for (Map.Entry<String, byte[]> e : pictures.entrySet()) {
            int col = table.getFirstColumn() + table.getColumns().indexOf(table.getColumn(e.getKey()));
            for (int i = all.size() - 1; i >= 0; i--) {
                if (all.get(i).getRow() == row && all.get(i).getColumn() == col) {
                    all.remove(i);
                }
            }
            all.add(new com.codename1.spreadsheet.SheetPicture(e.getValue(),
                    e.getValue().length > 0 && e.getValue()[0] == (byte) 0xff ? "image/jpeg" : "image/png", row, col, 1, 1)
                    .withName(String.valueOf(values.get(e.getKey()))));
        }
        sheet.setPictures(all);
        pictures.clear();
    }

    /// The keys a reference column can point at: the first column of every record of the
    /// referenced table in the same workbook.
    ///
    /// #### Parameters
    ///
    /// - `table`: the table holding the column
    /// - `c`: a reference column
    ///
    /// #### Returns
    ///
    /// the keys, in record order; empty when the table is not found
    public static List<String> referenceKeys(SheetTable table, SheetTable.Column c) {
        List<String> out = new ArrayList<String>();
        if (c.getReference() == null) {
            return out;
        }
        for (SheetTable t : SheetTable.load(table.getSheet().getWorkbook())) {
            if (t.getName().equalsIgnoreCase(c.getReference()) && !t.getColumns().isEmpty()) {
                String key = t.getColumns().get(0).getName();
                for (int r = 0; r < t.getRowCount(); r++) {
                    Object v = t.getRow(r).get(key);
                    if (v != null && !out.contains(String.valueOf(v))) {
                        out.add(String.valueOf(v));
                    }
                }
            }
        }
        return out;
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
            case SheetTable.REFERENCE: {
                List<String> keys = referenceKeys(table, c);
                Picker p = new Picker();
                p.setType(com.codename1.ui.Display.PICKER_TYPE_STRINGS);
                p.setStrings(keys.toArray(new String[keys.size()]));
                if (v != null) {
                    p.setSelectedString(String.valueOf(v));
                }
                return p;
            }
            case SheetTable.IMAGE:
                return imageEditor(c.getName(), v);
            case SheetTable.SIGNATURE: {
                final String col = c.getName();
                final com.codename1.components.SignatureComponent sig = new com.codename1.components.SignatureComponent();
                sig.addActionListener(evt -> {
                    byte[] png = encode(sig.getSignatureImage());
                    if (png.length > 0) {
                        setPicture(col, png);
                    }
                });
                return sig;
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

    private Component imageEditor(final String col, Object v) {
        final Label state = new Label(v == null ? "No picture" : "Picture attached");
        Button camera = new Button("Capture photo");
        camera.addActionListener(evt -> com.codename1.capture.Capture.capturePhoto(r -> attach(col, r, state)));
        Button gallery = new Button("Gallery");
        gallery.addActionListener(evt -> com.codename1.ui.CN.openGallery(r -> attach(col, r, state),
                com.codename1.ui.CN.GALLERY_IMAGE));
        return BoxLayout.encloseY(state, BoxLayout.encloseX(camera, gallery));
    }

    private void attach(String col, com.codename1.ui.events.ActionEvent r, Label state) {
        if (r == null || !(r.getSource() instanceof String)) {
            return;
        }
        try {
            java.io.InputStream in = com.codename1.io.FileSystemStorage.getInstance().openInputStream(
                    (String) r.getSource());
            try {
                byte[] png = encode(com.codename1.ui.EncodedImage.create(in));
                if (png.length > 0) {
                    setPicture(col, png);
                    state.setText("Picture attached");
                    state.getParent().revalidate();
                }
            } finally {
                in.close();
            }
        } catch (java.io.IOException e) {
            state.setText(com.codenameone.office.commands.Trouble.explain(e));
        }
    }

    private static byte[] encode(com.codename1.ui.Image img) {
        if (img == null) {
            return new byte[0];
        }
        if (img instanceof com.codename1.ui.EncodedImage) {
            return ((com.codename1.ui.EncodedImage) img).getImageData();
        }
        try {
            java.io.ByteArrayOutputStream out = new java.io.ByteArrayOutputStream();
            com.codename1.ui.util.ImageIO.getImageIO().save(img, out, com.codename1.ui.util.ImageIO.FORMAT_PNG, 1);
            return out.toByteArray();
        } catch (java.io.IOException | RuntimeException e) {
            return new byte[0];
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

    /// The views an app on a table can show: the form and the list always, the board when a
    /// column has choices to lay lanes out by, the calendar when a column holds dates.
    ///
    /// #### Parameters
    ///
    /// - `table`: the table
    ///
    /// #### Returns
    ///
    /// the view names, in switcher order
    public static List<String> views(SheetTable table) {
        List<String> out = new ArrayList<String>();
        out.add("form");
        out.add("list");
        if (firstOfType(table, SheetTable.CHOICE) != null) {
            out.add("board");
        }
        if (firstOfType(table, SheetTable.DATE) != null) {
            out.add("calendar");
        }
        return out;
    }

    /// The view an app on a table opens with: the table's default view when it can show it,
    /// the form otherwise.
    ///
    /// #### Parameters
    ///
    /// - `table`: the table
    ///
    /// #### Returns
    ///
    /// the view name
    public static String initialView(SheetTable table) {
        String v = table.getDefaultView();
        return v != null && views(table).contains(v) ? v : "form";
    }

    static String firstOfType(SheetTable table, int type) {
        for (SheetTable.Column c : table.getColumns()) {
            if (c.getType() == type) {
                return c.getName();
            }
        }
        return null;
    }

    private static String titleColumn(SheetTable table) {
        String t = firstOfType(table, SheetTable.TEXT);
        return t != null ? t : table.getColumns().get(0).getName();
    }

    /// Builds the whole app: a switcher between the views the table can show over the
    /// current view, opening on [#initialView(SheetTable)].
    ///
    /// #### Returns
    ///
    /// the app container
    public Container createApp() {
        final Container root = new Container(new BorderLayout());
        final Container switcher = new Container(BoxLayout.x());
        root.add(BorderLayout.NORTH, switcher);
        for (final String v : views(table)) {
            Button b = new Button(Character.toUpperCase(v.charAt(0)) + v.substring(1));
            b.setName("view-" + v);
            b.addActionListener(evt -> show(root, v));
            switcher.add(b);
        }
        show(root, initialView(table));
        return root;
    }

    /// The view the app shows, as [#createApp()] last switched to.
    ///
    /// #### Returns
    ///
    /// the view name
    public String getView() {
        return view;
    }

    void show(Container root, String name) {
        Component old = ((BorderLayout) root.getLayout()).getCenter();
        if (old != null) {
            root.removeComponent(old);
        }
        view = name;
        Component body;
        SheetAppViews views = new SheetAppViews(table, role, user);
        if ("board".equals(name)) {
            body = views.createBoard(firstOfType(table, SheetTable.CHOICE), titleColumn(table));
        } else if ("calendar".equals(name)) {
            Calendar now = Calendar.getInstance();
            body = views.createCalendar(firstOfType(table, SheetTable.DATE), titleColumn(table),
                    now.get(Calendar.YEAR), now.get(Calendar.MONTH) + 1);
        } else if ("list".equals(name)) {
            body = createList(null);
        } else {
            body = createForm();
        }
        root.add(BorderLayout.CENTER, body);
        root.revalidate();
    }
}
