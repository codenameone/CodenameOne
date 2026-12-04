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
import com.codename1.spreadsheet.SheetTable;
import com.codename1.spreadsheet.Workbook;

import java.util.ArrayList;
import java.util.List;

/// What the app builder edits before it writes a [SheetTable]: the columns inferred from a
/// selected range, each with its type, whether it is required, its choices, bounds and the
/// table a reference points at; the roles; the default view and the macro that runs on
/// submit. [#save(Workbook)] writes the definition into the workbook.
public final class SheetAppDraft {
    /// One column as the builder edits it.
    public static final class Field {
        private final String name;
        private int type;
        private boolean required;
        private String choices = "";
        private String minimum = "";
        private String maximum = "";
        private String reference = "";

        Field(String name, int type) {
            this.name = name;
            this.type = type;
        }

        /// #### Returns
        ///
        /// the column header
        public String getName() {
            return name;
        }

        /// #### Returns
        ///
        /// the [SheetTable] column type
        public int getType() {
            return type;
        }

        /// #### Parameters
        ///
        /// - `t`: a [SheetTable] column type
        public void setType(int t) {
            type = t;
        }

        /// #### Returns
        ///
        /// whether a submitted record must fill it
        public boolean isRequired() {
            return required;
        }

        /// #### Parameters
        ///
        /// - `r`: whether a submitted record must fill it
        public void setRequired(boolean r) {
            required = r;
        }

        /// #### Returns
        ///
        /// the choices, separated by `|`
        public String getChoices() {
            return choices;
        }

        /// #### Parameters
        ///
        /// - `c`: the choices, separated by `|` or `,`
        public void setChoices(String c) {
            choices = c == null ? "" : c;
        }

        /// #### Returns
        ///
        /// the lowest number allowed, or empty
        public String getMinimum() {
            return minimum;
        }

        /// #### Parameters
        ///
        /// - `m`: the lowest number allowed, or empty
        public void setMinimum(String m) {
            minimum = m == null ? "" : m.trim();
        }

        /// #### Returns
        ///
        /// the highest number allowed, or empty
        public String getMaximum() {
            return maximum;
        }

        /// #### Parameters
        ///
        /// - `m`: the highest number allowed, or empty
        public void setMaximum(String m) {
            maximum = m == null ? "" : m.trim();
        }

        /// #### Returns
        ///
        /// the table a reference column points at, or empty
        public String getReference() {
            return reference;
        }

        /// #### Parameters
        ///
        /// - `r`: the table a reference column points at
        public void setReference(String r) {
            reference = r == null ? "" : r.trim();
        }
    }

    /// A role: who may see and edit which columns, and the column naming a record's owner.
    public static final class RoleSpec {
        private final String name;
        private final List<String> view = new ArrayList<String>();
        private final List<String> edit = new ArrayList<String>();
        private String owner;

        RoleSpec(String name) {
            this.name = name;
        }

        /// #### Returns
        ///
        /// the role name
        public String getName() {
            return name;
        }

        /// #### Returns
        ///
        /// the columns the role sees; empty means all
        public List<String> getView() {
            return new ArrayList<String>(view);
        }

        /// #### Parameters
        ///
        /// - `columns`: the columns the role sees; empty means all
        public void setView(List<String> columns) {
            view.clear();
            view.addAll(columns);
        }

        /// #### Returns
        ///
        /// the columns the role edits; empty means all
        public List<String> getEdit() {
            return new ArrayList<String>(edit);
        }

        /// #### Parameters
        ///
        /// - `columns`: the columns the role edits; empty means all
        public void setEdit(List<String> columns) {
            edit.clear();
            edit.addAll(columns);
        }

        /// #### Returns
        ///
        /// the owner column, or null
        public String getOwner() {
            return owner;
        }

        /// #### Parameters
        ///
        /// - `column`: the column holding a record's owner, or null
        public void setOwner(String column) {
            owner = column == null || column.length() == 0 ? null : column;
        }
    }

    private final Sheet sheet;
    private final int headerRow;
    private final int firstColumn;
    private String name;
    private final List<Field> fields = new ArrayList<Field>();
    private final List<RoleSpec> roles = new ArrayList<RoleSpec>();
    private String defaultView;
    private String submitMacro;

    private SheetAppDraft(Sheet sheet, int headerRow, int firstColumn, String name) {
        this.sheet = sheet;
        this.headerRow = headerRow;
        this.firstColumn = firstColumn;
        this.name = name;
    }

    /// Infers a draft from a range whose first row holds the headers.
    ///
    /// #### Parameters
    ///
    /// - `sheet`: the sheet
    /// - `name`: the app's name; anything but letters, digits and `_` is dropped
    /// - `top`: the header row, zero based
    /// - `left`: the first column
    /// - `bottom`: the last row, inclusive
    /// - `right`: the last column, inclusive
    ///
    /// #### Returns
    ///
    /// the draft, its columns typed from the data under each header
    public static SheetAppDraft infer(Sheet sheet, String name, int top, int left, int bottom, int right) {
        SheetAppDraft d = new SheetAppDraft(sheet, top, left, SheetApps.safeName(name == null ? "" : name));
        SheetTable t = SheetTable.infer(d.name, sheet, top, left, Math.max(top, bottom), Math.max(left, right));
        for (SheetTable.Column c : t.getColumns()) {
            Field f = new Field(c.getName(), c.getType());
            f.setRequired(c.isRequired());
            StringBuilder b = new StringBuilder();
            for (String v : c.getChoices()) {
                if (b.length() > 0) {
                    b.append('|');
                }
                b.append(v);
            }
            f.setChoices(b.toString());
            d.fields.add(f);
        }
        return d;
    }

    /// #### Returns
    ///
    /// the app's name
    public String getName() {
        return name;
    }

    /// #### Parameters
    ///
    /// - `n`: the app's name; anything but letters, digits and `_` is dropped
    public void setName(String n) {
        name = SheetApps.safeName(n == null ? "" : n);
    }

    /// #### Returns
    ///
    /// the columns, in order; each one edits the draft
    public List<Field> getFields() {
        return new ArrayList<Field>(fields);
    }

    /// #### Returns
    ///
    /// the roles; each one edits the draft
    public List<RoleSpec> getRoles() {
        return new ArrayList<RoleSpec>(roles);
    }

    /// Adds a role.
    ///
    /// #### Parameters
    ///
    /// - `roleName`: its name
    ///
    /// #### Returns
    ///
    /// the role, to fill in
    public RoleSpec addRole(String roleName) {
        RoleSpec r = new RoleSpec(roleName);
        roles.add(r);
        return r;
    }

    /// #### Returns
    ///
    /// the default view, or null for the inferred one
    public String getDefaultView() {
        return defaultView;
    }

    /// #### Parameters
    ///
    /// - `v`: form, list, board or calendar; null for the inferred one
    public void setDefaultView(String v) {
        defaultView = v == null || v.length() == 0 ? null : v;
    }

    /// #### Returns
    ///
    /// the macro run when a record is submitted, or null
    public String getSubmitMacro() {
        return submitMacro;
    }

    /// #### Parameters
    ///
    /// - `m`: the name of one of the file's macros, or null for none
    public void setSubmitMacro(String m) {
        submitMacro = m == null || m.length() == 0 ? null : m;
    }

    /// Builds the table the draft describes, without writing it.
    ///
    /// #### Returns
    ///
    /// the table
    public SheetTable build() {
        SheetTable t = new SheetTable(name, sheet, headerRow, firstColumn);
        for (Field f : fields) {
            t.addColumn(column(f));
        }
        for (RoleSpec r : roles) {
            SheetTable.Role role = t.addRole(new SheetTable.Role(r.name));
            if (!r.view.isEmpty()) {
                role.view(r.view.toArray(new String[r.view.size()]));
            }
            if (!r.edit.isEmpty()) {
                role.edit(r.edit.toArray(new String[r.edit.size()]));
            }
            if (r.owner != null) {
                role.ownedBy(r.owner);
            }
        }
        t.defaultView(defaultView);
        t.submitMacro(submitMacro);
        return t;
    }

    private static SheetTable.Column column(Field f) {
        SheetTable.Column c = new SheetTable.Column(f.name, f.type);
        c.required(f.required);
        if (f.type == SheetTable.CHOICE) {
            int start = 0;
            String s = f.choices;
            for (int i = 0; i <= s.length(); i++) {
                if (i == s.length() || s.charAt(i) == '|' || s.charAt(i) == ',') {
                    String v = s.substring(start, i).trim();
                    if (v.length() > 0) {
                        c.choices(v);
                    }
                    start = i + 1;
                }
            }
        } else if (f.type == SheetTable.REFERENCE && f.reference.length() > 0) {
            c.reference(f.reference);
        } else if (f.type == SheetTable.NUMBER) {
            Double lo = number(f.minimum);
            Double hi = number(f.maximum);
            if (lo != null || hi != null) {
                c.range(lo, hi);
            }
        }
        return c;
    }

    /// Writes the definition into the workbook.
    ///
    /// #### Parameters
    ///
    /// - `book`: the sheet's workbook
    ///
    /// #### Returns
    ///
    /// the saved table
    public SheetTable save(Workbook book) {
        SheetTable t = build();
        t.save(book);
        return t;
    }

    private static Double number(String s) {
        if (s == null || s.length() == 0) {
            return null;
        }
        try {
            return Double.valueOf(s);
        } catch (NumberFormatException e) {
            return null;
        }
    }
}
