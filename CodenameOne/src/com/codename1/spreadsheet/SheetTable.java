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
package com.codename1.spreadsheet;

import java.util.ArrayList;
import java.util.Date;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/// A named range of a sheet read as a table of records: a header row naming typed columns
/// and one record per row below it. It is what an application built on a spreadsheet
/// works through -- a form appends and edits rows, a list searches them, a board groups
/// them by a choice column and a calendar by a date column -- while the sheet stays the
/// only copy of the data.
///
/// The definition lives in the workbook, so it survives an XLSX round trip and opening
/// the file in Excel: [#save(Workbook)] defines a workbook name for the range (an
/// ordinary name Excel lists), adds a data validation per typed column (choice lists,
/// number bounds), and keeps what Excel has no place for -- types, required flags,
/// sections, visible-if conditions, roles -- in workbook names beginning with
/// `CN1App.`, each a text constant. [#load(Workbook)] reads them back.
public final class SheetTable {
    /// Free text.
    public static final int TEXT = 0;
    /// A number.
    public static final int NUMBER = 1;
    /// A date.
    public static final int DATE = 2;
    /// One of a fixed list of choices.
    public static final int CHOICE = 3;
    /// True or false.
    public static final int BOOLEAN = 4;
    /// The key (first column) of a row of another table.
    public static final int REFERENCE = 5;
    /// An image, stored as its file name or URL.
    public static final int IMAGE = 6;
    /// A signature, stored as an image file name or URL.
    public static final int SIGNATURE = 7;

    private static final String[] TYPE_NAMES = {"text", "number", "date", "choice", "boolean", "reference",
        "image", "signature"};
    private static final String META = "CN1App.";
    /// Excel caps a text constant in a formula at 255 characters.
    private static final int CHUNK = 240;
    // the most values a column may repeat and still be a choice of them
    private static final int MAX_CHOICES = 8;

    /// Called after [#append(Map)] or [#update(int, Map)] wrote a row.
    public interface SubmitListener {
        /// A row was written.
        ///
        /// #### Parameters
        ///
        /// - `table`: the table
        ///
        /// - `row`: the record's index, 0 for the first row under the header
        void submitted(SheetTable table, int row);
    }

    /// One typed column of a table.
    public static final class Column {
        private final String name;
        private int type;
        private boolean required;
        private final List<String> choices = new ArrayList<String>();
        private String reference;
        private Double minimum;
        private Double maximum;
        private String visibleIfColumn;
        private String visibleIfValue;
        private String section;

        /// A column of the given header text and type.
        ///
        /// #### Parameters
        ///
        /// - `name`: the header text
        ///
        /// - `type`: one of the type constants, such as [SheetTable#TEXT]
        public Column(String name, int type) {
            this.name = name;
            this.type = type;
        }

        /// The header text.
        ///
        /// #### Returns
        ///
        /// the name
        public String getName() {
            return name;
        }

        /// The type, one of the type constants.
        ///
        /// #### Returns
        ///
        /// the type
        public int getType() {
            return type;
        }

        /// Whether a record must have a value here.
        ///
        /// #### Returns
        ///
        /// true when required
        public boolean isRequired() {
            return required;
        }

        /// Makes a value required or optional.
        ///
        /// #### Parameters
        ///
        /// - `value`: true to require a value
        ///
        /// #### Returns
        ///
        /// this column
        public Column required(boolean value) {
            required = value;
            return this;
        }

        /// The choices of a choice column, in order; live and editable.
        ///
        /// #### Returns
        ///
        /// the choices
        public List<String> getChoices() {
            return choices;
        }

        /// Adds choices.
        ///
        /// #### Parameters
        ///
        /// - `values`: the choices to add
        ///
        /// #### Returns
        ///
        /// this column
        public Column choices(String... values) {
            for (String item : values) {
                choices.add(item);
            }
            return this;
        }

        /// The name of the table a reference column points at.
        ///
        /// #### Returns
        ///
        /// the table name, or null
        public String getReference() {
            return reference;
        }

        /// Sets the table a reference column points at.
        ///
        /// #### Parameters
        ///
        /// - `table`: the name of the other table
        ///
        /// #### Returns
        ///
        /// this column
        public Column reference(String table) {
            reference = table;
            return this;
        }

        /// Bounds for a number column; null for none.
        ///
        /// #### Parameters
        ///
        /// - `min`: the smallest value accepted, or null
        ///
        /// - `max`: the largest value accepted, or null
        ///
        /// #### Returns
        ///
        /// this column
        public Column range(Double min, Double max) {
            minimum = min;
            maximum = max;
            return this;
        }

        /// The smallest number accepted, or null.
        ///
        /// #### Returns
        ///
        /// the minimum
        public Double getMinimum() {
            return minimum;
        }

        /// The largest number accepted, or null.
        ///
        /// #### Returns
        ///
        /// the maximum
        public Double getMaximum() {
            return maximum;
        }

        /// Shows this field in a form only while another column holds a value.
        ///
        /// #### Parameters
        ///
        /// - `column`: the other column's name
        ///
        /// - `value`: the value it must hold, compared as text ignoring case
        ///
        /// #### Returns
        ///
        /// this column
        public Column visibleIf(String column, String value) {
            visibleIfColumn = column;
            visibleIfValue = value;
            return this;
        }

        /// The column the visibility of this field depends on, or null.
        ///
        /// #### Returns
        ///
        /// the column name
        public String getVisibleIfColumn() {
            return visibleIfColumn;
        }

        /// The value [#getVisibleIfColumn()] must hold, or null.
        ///
        /// #### Returns
        ///
        /// the value
        public String getVisibleIfValue() {
            return visibleIfValue;
        }

        /// Puts this field in a named step of a multi-step form.
        ///
        /// #### Parameters
        ///
        /// - `value`: the section name, or null for the first step
        ///
        /// #### Returns
        ///
        /// this column
        public Column section(String value) {
            section = value;
            return this;
        }

        /// The section of this field, or null.
        ///
        /// #### Returns
        ///
        /// the section
        public String getSection() {
            return section;
        }
    }

    /// Who may see and change what. A role is data saved with the table.
    public static final class Role {
        private final String name;
        private final List<String> viewable = new ArrayList<String>();
        private final List<String> editable = new ArrayList<String>();
        private String ownerColumn;

        /// A role that may see and edit every column of every row until restricted.
        ///
        /// #### Parameters
        ///
        /// - `name`: the role name
        public Role(String name) {
            this.name = name;
        }

        /// The role name.
        ///
        /// #### Returns
        ///
        /// the name
        public String getName() {
            return name;
        }

        /// Restricts the columns this role sees; empty sees all.
        ///
        /// #### Parameters
        ///
        /// - `columns`: the columns it may see
        ///
        /// #### Returns
        ///
        /// this role
        public Role view(String... columns) {
            for (String item : columns) {
                viewable.add(item);
            }
            return this;
        }

        /// Restricts the columns this role may change; empty may change all it sees.
        ///
        /// #### Parameters
        ///
        /// - `columns`: the columns it may change
        ///
        /// #### Returns
        ///
        /// this role
        public Role edit(String... columns) {
            for (String item : columns) {
                editable.add(item);
            }
            return this;
        }

        /// Limits this role to the rows whose column holds the user's name.
        ///
        /// #### Parameters
        ///
        /// - `column`: the owner column, or null for every row
        ///
        /// #### Returns
        ///
        /// this role
        public Role ownedBy(String column) {
            ownerColumn = column;
            return this;
        }

        /// The owner column, or null.
        ///
        /// #### Returns
        ///
        /// the column name
        public String getOwnerColumn() {
            return ownerColumn;
        }

        /// Whether this role sees a column.
        ///
        /// #### Parameters
        ///
        /// - `column`: the column name
        ///
        /// #### Returns
        ///
        /// true when visible
        public boolean canView(String column) {
            return viewable.isEmpty() || containsIgnoreCase(viewable, column);
        }

        /// Whether this role may change a column.
        ///
        /// #### Parameters
        ///
        /// - `column`: the column name
        ///
        /// #### Returns
        ///
        /// true when editable
        public boolean canEdit(String column) {
            return canView(column) && (editable.isEmpty() || containsIgnoreCase(editable, column));
        }
    }

    private final String name;
    private final Sheet sheet;
    private int headerRow;
    private int firstColumn;
    // the sheet's table as it was when this was last matched with it, null before it is saved
    private TableDefinition followed;
    // a column of it was put in and its header has no text yet, so it is matched again
    private boolean unnamed;
    private final List<String> followedNames = new ArrayList<String>();
    // columns taken out of the sheet, which undo may put back
    private final List<Column> gone = new ArrayList<Column>();
    private final List<Column> columns = new ArrayList<Column>();
    private final List<Role> roles = new ArrayList<Role>();
    private final List<SubmitListener> listeners = new ArrayList<SubmitListener>();
    private String defaultView;
    // the header's row was taken out of the sheet: what is above the first record is not one
    private boolean headless;
    private String submitMacro;

    /// The sheet row of the header.
    ///
    /// #### Returns
    ///
    /// the header row, zero based; once that row was removed from the sheet, the row above the
    /// first record, which is -1 for a table at the top
    public int getHeaderRow() {
        follow();
        return headerRow;
    }

    /// The sheet column of the first field.
    ///
    /// #### Returns
    ///
    /// the first column, zero based
    public int getFirstColumn() {
        follow();
        return firstColumn;
    }

    /// A table whose header row is at the given place; [#addColumn(Column)] adds its
    /// columns left to right.
    ///
    /// #### Parameters
    ///
    /// - `name`: the table name, letters, digits and `_` only
    ///
    /// - `sheet`: the sheet holding it
    ///
    /// - `headerRow`: the row of the header
    ///
    /// - `firstColumn`: the column of the first field
    public SheetTable(String name, Sheet sheet, int headerRow, int firstColumn) {
        if (name == null || name.length() == 0) {
            throw new IllegalArgumentException("A table needs a name");
        }
        for (int i = 0; i < name.length(); i++) {
            char c = name.charAt(i);
            boolean ok = c == '_' || (c >= 'a' && c <= 'z') || (c >= 'A' && c <= 'Z') || (i > 0 && c >= '0' && c <= '9');
            if (!ok) {
                throw new IllegalArgumentException("A table name is letters, digits and _: " + name);
            }
        }
        this.name = name;
        this.sheet = sheet;
        this.headerRow = headerRow;
        this.firstColumn = firstColumn;
    }

    /// Builds a table from a range whose first row is the header, guessing each column's
    /// type from the values below it.
    ///
    /// #### Parameters
    ///
    /// - `name`: the table name
    ///
    /// - `sheet`: the sheet
    ///
    /// - `firstRow`: the header row
    ///
    /// - `firstCol`: the first column
    ///
    /// - `lastRow`: the last row of data to look at
    ///
    /// - `lastCol`: the last column
    ///
    /// #### Returns
    ///
    /// the table, not yet saved
    public static SheetTable infer(String name, Sheet sheet, int firstRow, int firstCol, int lastRow, int lastCol) {
        SheetTable t = new SheetTable(name, sheet, firstRow, firstCol);
        for (int c = firstCol; c <= lastCol; c++) {
            Object h = sheet.getCellValue(firstRow, c);
            String header = h == null ? "Column" + (c - firstCol + 1) : String.valueOf(h);
            List<Object> values = new ArrayList<Object>();
            for (int r = firstRow + 1; r <= lastRow; r++) {
                values.add(sheet.getCellValue(r, c));
            }
            Column col = new Column(header, inferType(values));
            if (col.type == CHOICE) {
                for (Object item : values) {
                    String v = text(item);
                    if (v.length() > 0 && !containsIgnoreCase(col.choices, v)) {
                        col.choices.add(v);
                    }
                }
            }
            t.addColumn(col);
        }
        return t;
    }

    /// Guesses a column type from its values: all numbers is a number, all dates a date,
    /// all true/false a boolean, a few values repeated a choice, images by file
    /// extension, anything else text. Empty cells are ignored.
    ///
    /// #### Parameters
    ///
    /// - `values`: the cell values of the column
    ///
    /// #### Returns
    ///
    /// one of the type constants
    public static int inferType(List<Object> values) {
        int n = 0;
        int numbers = 0;
        int dates = 0;
        int booleans = 0;
        int images = 0;
        List<String> distinct = new ArrayList<String>();
        for (Object item : values) {
            Object v = item;
            String s = text(v);
            if (s.length() == 0) {
                continue;
            }
            n++;
            if (v instanceof Date || isIsoDate(s)) {
                dates++;
            } else if (v instanceof Boolean || "true".equalsIgnoreCase(s) || "false".equalsIgnoreCase(s)) {
                booleans++;
            } else if (v instanceof Number || parseNumber(s) != null) {
                numbers++;
            } else if (endsWithIgnoreCase(s, ".png") || endsWithIgnoreCase(s, ".jpg")
                    || endsWithIgnoreCase(s, ".jpeg") || endsWithIgnoreCase(s, ".gif")) {
                images++;
            }
            // more than that is no choice, however many there are
            if (distinct.size() <= MAX_CHOICES && !containsIgnoreCase(distinct, s)) {
                distinct.add(s);
            }
        }
        if (n == 0) {
            return TEXT;
        }
        if (dates == n) {
            return DATE;
        }
        if (booleans == n) {
            return BOOLEAN;
        }
        if (numbers == n) {
            return NUMBER;
        }
        if (images == n) {
            return IMAGE;
        }
        if (n >= 3 && distinct.size() <= MAX_CHOICES && distinct.size() * 2 <= n) {
            return CHOICE;
        }
        return TEXT;
    }

    /// Adds a column to the right of the others.
    ///
    /// #### Parameters
    ///
    /// - `c`: the column
    ///
    /// #### Returns
    ///
    /// the column
    public Column addColumn(Column c) {
        follow();
        columns.add(c);
        return c;
    }

    /// Adds a role.
    ///
    /// #### Parameters
    ///
    /// - `r`: the role
    ///
    /// #### Returns
    ///
    /// the role
    public Role addRole(Role r) {
        roles.add(r);
        return r;
    }

    /// Finds a role by name, ignoring case.
    ///
    /// #### Parameters
    ///
    /// - `roleName`: the role name
    ///
    /// #### Returns
    ///
    /// the role, or null
    public Role getRole(String roleName) {
        for (Role item : roles) {
            if (item.name.equalsIgnoreCase(roleName)) {
                return item;
            }
        }
        return null;
    }

    /// The table name.
    ///
    /// #### Returns
    ///
    /// the name
    public String getName() {
        return name;
    }

    /// The sheet holding the table.
    ///
    /// #### Returns
    ///
    /// the sheet
    public Sheet getSheet() {
        return sheet;
    }

    /// The columns, left to right; live.
    ///
    /// #### Returns
    ///
    /// the columns
    public List<Column> getColumns() {
        follow();
        return columns;
    }

    /// Finds a column by header text, ignoring case.
    ///
    /// #### Parameters
    ///
    /// - `columnName`: the header text
    ///
    /// #### Returns
    ///
    /// the column, or null
    public Column getColumn(String columnName) {
        follow();
        int i = indexOf(columnName);
        return i < 0 ? null : columns.get(i);
    }

    // Where the table is now. Rows and columns put in or taken out move the sheet's table, and its
    // columns with their names; a column put in between becomes one here, and one taken out goes.
    private void follow() {
        TableDefinition d = followed == null ? null : sheet.getTable(name);
        if (d == null || d == followed && !unnamed) { //NOPMD CompareObjectsWithEquals - a table is replaced and never changed
            return;
        }
        placeAt(d);
        firstColumn = d.getFirstColumn();
        match(d);
    }

    private void placeAt(TableDefinition d) {
        headless = !d.hasHeaderRow();
        headerRow = headless ? d.getFirstRow() - 1 : d.getFirstRow();
    }

    private void match(TableDefinition d) {
        int n = d.getLastColumn() - d.getFirstColumn() + 1;
        List<String> names = d.getColumnNames();
        List<Column> left = new ArrayList<Column>(columns);
        Column[] now = new Column[n];
        unnamed = false;
        // first the columns with names of their own, which one put in does not have yet: it has
        // the one its header is given, and until then none that could be another's
        for (int i = 0; i < 2 * n; i++) {
            matchNamed(d, i % n, i < n, left, now);
        }
        for (int i = 0; i < n; i++) {
            String id = i < names.size() ? names.get(i) : "";
            boolean blank = isUnnamed(d, i);
            unnamed |= blank;
            if (now[i] == null && n == columns.size() && (blank || !"".equals(id)) && left.remove(columns.get(i))) {
                // as many columns as before: this one was given another header
                now[i] = columns.get(i);
            }
            if (now[i] == null) {
                now[i] = new Column(unusedName(d.columnName(sheet, i), now), TEXT);
            }
        }
        List<Column> next = new ArrayList<Column>();
        for (Column c : now) {
            next.add(c);
        }
        for (Column c : left) {
            // added here and not saved yet, as opposed to taken out of the sheet
            if (!containsIgnoreCase(followedNames, c.name)) {
                next.add(c);
            } else {
                gone.add(c);
            }
        }
        columns.clear();
        columns.addAll(next);
        followed(d);
        // and not the ones added here, which the sheet does not have yet
        for (int i = followedNames.size() - 1; i >= n; i--) {
            followedNames.remove(i);
        }
    }

    // finds the column `i` was before, by the name the table has for it or, without one, by its
    // header or the name it has by its place
    private void matchNamed(TableDefinition d, int i, boolean byName, List<Column> left, Column[] now) {
        List<String> names = d.getColumnNames();
        boolean own = i < names.size() && names.get(i) != null && names.get(i).length() > 0;
        if (i >= names.size() || own != byName || now[i] != null || isUnnamed(d, i)) {
            return;
        }
        String id = own ? names.get(i) : d.columnName(sheet, i);
        now[i] = taken(left, id);
        if (now[i] == null) {
            now[i] = taken(gone, id);
        }
    }

    private static Column taken(List<Column> from, String id) {
        for (int k = 0; k < from.size(); k++) {
            if (from.get(k).name.equalsIgnoreCase(id)) {
                return from.remove(k);
            }
        }
        return null;
    }

    // a column just put in, whose header is still empty
    private boolean isUnnamed(TableDefinition d, int i) {
        List<String> names = d.getColumnNames();
        return d.hasHeaderRow() && i < names.size() && (names.get(i) == null || names.get(i).length() == 0)
                && sheet.getCellText(d.getFirstRow(), d.getFirstColumn() + i).length() == 0;
    }

    private static String unusedName(String wanted, Column[] now) {
        String id = wanted;
        for (int k = 1; isUsed(id, now); k++) {
            id = "Column" + k;
        }
        return id;
    }

    private static boolean isUsed(String id, Column[] now) {
        for (Column c : now) {
            if (c != null && c.name.equalsIgnoreCase(id)) {
                return true;
            }
        }
        return false;
    }

    private void followed(TableDefinition d) {
        followed = d;
        followedNames.clear();
        for (Column c : columns) {
            followedNames.add(c.name);
        }
    }

    private int indexOf(String columnName) {
        for (int i = 0; i < columns.size(); i++) {
            if (columns.get(i).name.equalsIgnoreCase(columnName)) {
                return i;
            }
        }
        return -1;
    }

    /// Listens for rows written through this table.
    ///
    /// #### Parameters
    ///
    /// - `l`: the listener
    public void addSubmitListener(SubmitListener l) {
        listeners.add(l);
    }

    /// Stops listening.
    ///
    /// #### Parameters
    ///
    /// - `l`: the listener
    public void removeSubmitListener(SubmitListener l) {
        listeners.remove(l);
    }

    /// The number of records: rows under the header up to the first empty one.
    ///
    /// #### Returns
    ///
    /// the record count
    public int getRowCount() {
        follow();
        int r = headerRow + 1;
        int last = sheet.getRowCount();
        while (r < last && !emptyRow(r)) {
            r++;
        }
        return r - headerRow - 1;
    }

    private boolean emptyRow(int r) {
        for (int c = 0; c < columns.size(); c++) {
            if (text(sheet.getCellValue(r, firstColumn + c)).length() > 0) {
                return false;
            }
        }
        return true;
    }

    /// Reads a record as column name to value.
    ///
    /// #### Parameters
    ///
    /// - `row`: the record index
    ///
    /// #### Returns
    ///
    /// the values in column order
    public Map<String, Object> getRow(int row) {
        follow();
        Map<String, Object> m = new LinkedHashMap<String, Object>();
        for (int c = 0; c < columns.size(); c++) {
            m.put(columns.get(c).name, sheet.getCellValue(headerRow + 1 + row, firstColumn + c));
        }
        return m;
    }

    /// Whether a form shows a field, given the values entered so far.
    ///
    /// #### Parameters
    ///
    /// - `c`: the column
    ///
    /// - `values`: the values entered, by column name
    ///
    /// #### Returns
    ///
    /// true when the field is shown
    public boolean isVisible(Column c, Map<String, Object> values) {
        if (c.visibleIfColumn == null) {
            return true;
        }
        return text(lookup(values, c.visibleIfColumn)).equalsIgnoreCase(c.visibleIfValue == null ? "" : c.visibleIfValue);
    }

    /// The form steps in order: the distinct sections of the columns, null for columns
    /// without one.
    ///
    /// #### Returns
    ///
    /// the sections
    public List<String> getSections() {
        follow();
        List<String> out = new ArrayList<String>();
        for (Column item : columns) {
            String s = item.section;
            if (!out.contains(s)) {
                out.add(s);
            }
        }
        return out;
    }

    /// Checks a record before it is written. A hidden field is not checked.
    ///
    /// #### Parameters
    ///
    /// - `values`: the values, by column name
    ///
    /// #### Returns
    ///
    /// one message per problem, empty when the record is valid
    public List<String> validate(Map<String, Object> values) {
        follow();
        List<String> errors = new ArrayList<String>();
        for (Column item : columns) {
            Column c = item;
            if (!isVisible(c, values)) {
                continue;
            }
            Object v = lookup(values, c.name);
            String s = text(v);
            if (s.length() == 0) {
                if (c.required) {
                    errors.add(c.name + " is required");
                }
                continue;
            }
            switch (c.type) {
                case NUMBER: {
                    Double d = v instanceof Number ? Double.valueOf(((Number) v).doubleValue()) : parseNumber(s);
                    if (d == null || Double.isNaN(d.doubleValue()) || Double.isInfinite(d.doubleValue())) {
                        errors.add(c.name + " must be a number");
                    } else if ((c.minimum != null && d.doubleValue() < c.minimum.doubleValue())
                            || (c.maximum != null && d.doubleValue() > c.maximum.doubleValue())) {
                        errors.add(c.name + " is out of range");
                    }
                    break;
                }
                case DATE:
                    if (!(v instanceof Date) && !isIsoDate(s)) {
                        errors.add(c.name + " must be a date (YYYY-MM-DD)");
                    }
                    break;
                case BOOLEAN:
                    if (!(v instanceof Boolean) && !"true".equalsIgnoreCase(s) && !"false".equalsIgnoreCase(s)) {
                        errors.add(c.name + " must be true or false");
                    }
                    break;
                case CHOICE:
                    if (!c.choices.isEmpty() && !containsIgnoreCase(c.choices, s)) {
                        errors.add(c.name + " must be one of " + c.choices);
                    }
                    break;
                default:
                    break;
            }
        }
        return errors;
    }

    /// Validates a record and writes it in the first empty row under the table, then
    /// tells the submit listeners.
    ///
    /// #### Parameters
    ///
    /// - `values`: the values, by column name
    ///
    /// #### Returns
    ///
    /// the index of the new record
    ///
    /// #### Throws
    ///
    /// - `IllegalArgumentException`: when the record is not valid; nothing is written
    public int append(Map<String, Object> values) {
        int row = getRowCount();
        write(row, values);
        return row;
    }

    /// Validates a record and writes it over an existing one, then tells the listeners.
    ///
    /// #### Parameters
    ///
    /// - `row`: the record index
    ///
    /// - `values`: the values, by column name
    ///
    /// #### Throws
    ///
    /// - `IllegalArgumentException`: when the record is not valid
    public void update(int row, Map<String, Object> values) {
        write(row, values);
    }

    private void write(int row, Map<String, Object> values) {
        follow();
        List<String> errors = validate(values);
        if (!errors.isEmpty()) {
            throw new IllegalArgumentException(errors.get(0));
        }
        int r = headerRow + 1 + row;
        for (int i = 0; i < columns.size(); i++) {
            Column c = columns.get(i);
            Object v = isVisible(c, values) ? lookup(values, c.name) : null;
            sheet.setCellValue(r, firstColumn + i, stored(c, v));
        }
        for (SubmitListener item : listeners) {
            item.submitted(this, row);
        }
    }

    private static Object stored(Column c, Object v) {
        String s = text(v);
        if (s.length() == 0) {
            return null;
        }
        if (c.type == NUMBER && !(v instanceof Number)) {
            return parseNumber(s);
        }
        if (c.type == BOOLEAN && !(v instanceof Boolean)) {
            return Boolean.valueOf("true".equalsIgnoreCase(s));
        }
        if (v instanceof Number || v instanceof Boolean || v instanceof Date) {
            return v;
        }
        return s;
    }

    /// The records a role may see, optionally narrowed by a search.
    ///
    /// #### Parameters
    ///
    /// - `role`: the role, or null for everything
    ///
    /// - `user`: the user, matched against the role's owner column
    ///
    /// - `query`: text a visible value must contain, ignoring case; null or empty for all
    ///
    /// #### Returns
    ///
    /// the record indexes
    public List<Integer> search(Role role, String user, String query) {
        List<Integer> out = new ArrayList<Integer>();
        int n = getRowCount();
        for (int r = 0; r < n; r++) {
            Map<String, Object> row = getRow(r);
            if (role != null && role.ownerColumn != null
                    && !text(lookup(row, role.ownerColumn)).equalsIgnoreCase(user == null ? "" : user)) {
                continue;
            }
            if (query == null || query.length() == 0 || matches(row, role, query)) {
                out.add(Integer.valueOf(r));
            }
        }
        return out;
    }

    private boolean matches(Map<String, Object> row, Role role, String query) {
        follow();
        for (Column item : columns) {
            Column c = item;
            if ((role == null || role.canView(c.name)) && indexOfIgnoreCase(text(row.get(c.name)), query) >= 0) {
                return true;
            }
        }
        return false;
    }

    /// Groups records by a column, for a board: one lane per choice in order, then any
    /// other values met, then an empty-named lane for records with none.
    ///
    /// #### Parameters
    ///
    /// - `rows`: the records to group, as [#search(Role, String, String)] answers
    ///
    /// - `columnName`: the column to group by
    ///
    /// #### Returns
    ///
    /// lane name to record indexes
    public Map<String, List<Integer>> groupBy(List<Integer> rows, String columnName) {
        Map<String, List<Integer>> lanes = new LinkedHashMap<String, List<Integer>>();
        Column c = getColumn(columnName);
        if (c == null) {
            throw new IllegalArgumentException("No column " + columnName);
        }
        for (String item : c.choices) {
            lanes.put(item, new ArrayList<Integer>());
        }
        for (Integer item : rows) {
            Integer r = item;
            Object v = getRow(r.intValue()).get(c.name);
            String key = c.type == DATE ? dateKey(v) : text(v);
            String lane = key;
            for (String k : lanes.keySet()) {
                if (k.equalsIgnoreCase(key)) {
                    lane = k;
                    break;
                }
            }
            List<Integer> l = lanes.get(lane);
            if (l == null) {
                l = new ArrayList<Integer>();
                lanes.put(lane, l);
            }
            l.add(r);
        }
        return lanes;
    }

    /// Groups records by a date column for a calendar, keyed `YYYY-MM-DD`.
    ///
    /// #### Parameters
    ///
    /// - `rows`: the records
    ///
    /// - `columnName`: a date column
    ///
    /// #### Returns
    ///
    /// day to record indexes
    public Map<String, List<Integer>> byDay(List<Integer> rows, String columnName) {
        return groupBy(rows, columnName);
    }

    private String dateKey(Object v) {
        if (v instanceof Date) {
            double serial = sheet.getWorkbook().toSerial((Date) v);
            long epoch = sheet.getWorkbook().isDate1904() ? 24107L : 25569L;
            int[] ymd = civil((long) Math.floor(serial) - epoch);
            return pad(ymd[0], 4) + "-" + pad(ymd[1], 2) + "-" + pad(ymd[2], 2);
        }
        String s = text(v);
        return s.length() >= 10 ? s.substring(0, 10) : s;
    }

    /// Days since 1970-01-01 to year, month, day (proleptic Gregorian).
    private static int[] civil(long days) {
        long z = days + 719468L;
        long era = (z >= 0 ? z : z - 146096L) / 146097L;
        long doe = z - era * 146097L;
        long yoe = (doe - doe / 1460L + doe / 36524L - doe / 146096L) / 365L;
        long doy = doe - (365L * yoe + yoe / 4L - yoe / 100L);
        long mp = (5L * doy + 2L) / 153L;
        long d = doy - (153L * mp + 2L) / 5L + 1L;
        long m = mp < 10 ? mp + 3 : mp - 9;
        long y = yoe + era * 400L + (m <= 2 ? 1 : 0);
        return new int[] {(int) y, (int) m, (int) d};
    }

    private static String pad(int v, int width) {
        StringBuilder b = new StringBuilder();
        b.append(v);
        while (b.length() < width) {
            b.insert(0, '0');
        }
        return b.toString();
    }

    /// Writes the definition into the workbook: a name for the range, a data validation
    /// per choice or bounded number column, and the rest as `CN1App.` names. Saving
    /// again replaces what an earlier save wrote.
    ///
    /// #### Parameters
    ///
    /// - `book`: the workbook holding the table's sheet
    public void save(Workbook book) {
        // one step to undo, and none that keeps half of the definition
        WorkbookHistory history = book.history;
        if (history != null) {
            history.beginGroup();
        }
        try {
            store(book);
        } finally {
            if (history != null) {
                history.endGroup();
            }
        }
    }

    // The most characters Excel takes in a list of choices written in its rule; it refuses to
    // open a file with more.
    private static final int MAX_LISTED = 255;

    // the rule a save writes for a column, null for none
    private static DataValidation ruleOf(Column c, int firstRow, int lastRow, int col) {
        if (c.type == CHOICE && !c.choices.isEmpty()) {
            StringBuilder b = new StringBuilder();
            boolean listed = true;
            for (int k = 0; k < c.choices.size(); k++) {
                if (k > 0) {
                    b.append(',');
                }
                String choice = c.choices.get(k);
                // a rule's list is parted at commas: a choice holding one would be read as two
                listed &= choice.indexOf(',') < 0 && choice.indexOf('"') < 0;
                b.append(choice);
            }
            return listed && b.length() <= MAX_LISTED
                    ? DataValidation.list(firstRow, col, lastRow, col, '"' + b.toString() + '"') : null;
        }
        if (c.type == NUMBER && (c.minimum != null || c.maximum != null)) {
            return DataValidation.between(DataValidation.DECIMAL, firstRow, col, lastRow, col,
                    c.minimum == null ? -1e300 : c.minimum.doubleValue(),
                    c.maximum == null ? 1e300 : c.maximum.doubleValue());
        }
        return null;
    }

    // this table as the workbook holds it from an earlier save, null before the first one
    private SheetTable saved(Workbook book) {
        StringBuilder b = new StringBuilder();
        for (int part = 0;; part++) {
            String piece = book.getDefinedName(META + name + "." + part);
            if (piece == null) {
                break;
            }
            b.append(unquote(piece));
        }
        return b.length() == 0 ? null : decode(book, b.toString());
    }

    private void store(Workbook book) {
        follow();
        SheetTable before = saved(book);
        int last = headerRow + Math.max(1, getRowCount());
        int lastCol = firstColumn + columns.size() - 1;
        int top = headless ? headerRow + 1 : headerRow;
        String ref = quoteSheet(sheet.getName()) + "!$" + columnLetters(firstColumn) + "$" + (top + 1)
                + ":$" + columnLetters(lastCol) + "$" + (last + 1);
        book.setDefinedName(name, ref);
        // and as a real Excel table, which Excel shows with its filter buttons and banding and
        // formulas name by its columns; a table already there keeps its style
        List<TableDefinition> tables = new ArrayList<TableDefinition>();
        TableDefinition previous = null;
        for (TableDefinition t : sheet.getTables()) {
            if (t.getName().equalsIgnoreCase(name)) {
                previous = t;
            } else {
                tables.add(t);
            }
        }
        List<String> columnNames = new ArrayList<String>();
        for (Column c : columns) {
            columnNames.add(c.name);
        }
        TableDefinition real = new TableDefinition(name, top, firstColumn, last, lastCol).headerRow(!headless)
                .columnNames(columnNames);
        if (previous != null) {
            real.styleName(previous.getStyleName()).rowStripes(previous.hasRowStripes()).autoFilter(previous.hasAutoFilter());
        }
        tables.add(real);
        sheet.setTables(tables);
        followed(sheet.getTable(name));
        int validRows = Math.min(Node.MAX_ROW, Math.max(last, headerRow + 1000));
        for (int i = 0; i < columns.size(); i++) {
            Column c = columns.get(i);
            int col = firstColumn + i;
            DataValidation rule = ruleOf(c, headerRow + 1, validRows, col);
            // the one an earlier save wrote goes, whether or not another takes its place; one
            // from elsewhere goes only for another
            Column old = before == null ? null : before.getColumn(c.name);
            DataValidation written = old == null ? null : ruleOf(old, headerRow + 1, validRows, col);
            if (rule != null || written != null) {
                List<DataValidation> keep = new ArrayList<DataValidation>();
                for (DataValidation d : sheet.getDataValidations()) {
                    boolean here = d.getFirstColumn() == col && d.getLastColumn() == col
                            && d.getFirstRow() == headerRow + 1;
                    if (!here || rule == null && !d.withRange(written).equals(written)) {
                        keep.add(d);
                    }
                }
                if (rule != null) {
                    keep.add(rule);
                }
                sheet.setDataValidations(keep);
            }
        }
        String meta = encode();
        String prefix = META + name + ".";
        String[] names = book.getDefinedNames();
        for (String item : names) {
            if (startsWithIgnoreCase(item, prefix)) {
                book.setDefinedName(item, null);
            }
        }
        int part = 0;
        for (int at = 0; at < meta.length(); at += CHUNK) {
            String piece = meta.substring(at, Math.min(meta.length(), at + CHUNK));
            book.setDefinedName(prefix + part, "\"" + piece + "\"");
            part++;
        }
    }

    /// The view an app built on this table opens with: `form`, `list`, `board` or
    /// `calendar`, or null for the app's own choice.
    ///
    /// #### Returns
    ///
    /// the view name, or null
    public String getDefaultView() {
        return defaultView;
    }

    /// Sets the view an app built on this table opens with.
    ///
    /// #### Parameters
    ///
    /// - `view`: `form`, `list`, `board` or `calendar`, or null
    ///
    /// #### Returns
    ///
    /// this table
    public SheetTable defaultView(String view) {
        defaultView = view == null || view.length() == 0 ? null : view;
        return this;
    }

    /// The macro an app runs when a record of this table is submitted, or null.
    ///
    /// #### Returns
    ///
    /// the macro name, or null
    public String getSubmitMacro() {
        return submitMacro;
    }

    /// Sets the macro an app runs when a record of this table is submitted.
    ///
    /// #### Parameters
    ///
    /// - `macro`: the macro name, or null for none
    ///
    /// #### Returns
    ///
    /// this table
    public SheetTable submitMacro(String macro) {
        submitMacro = macro == null || macro.length() == 0 ? null : macro;
        return this;
    }

    /// Reads every table [#save(Workbook)] wrote into a workbook.
    ///
    /// #### Parameters
    ///
    /// - `book`: the workbook
    ///
    /// #### Returns
    ///
    /// the tables, in name order of their definitions
    public static List<SheetTable> load(Workbook book) {
        Map<String, Map<Integer, String>> parts = new LinkedHashMap<String, Map<Integer, String>>();
        String[] names = book.getDefinedNames();
        for (String item : names) {
            String n = item;
            if (!startsWithIgnoreCase(n, META)) {
                continue;
            }
            int dot = n.lastIndexOf('.');
            if (dot <= META.length()) {
                continue;
            }
            Double idx = parseNumber(n.substring(dot + 1));
            if (idx == null) {
                continue;
            }
            String table = n.substring(META.length(), dot);
            Map<Integer, String> m = parts.get(table);
            if (m == null) {
                m = new LinkedHashMap<Integer, String>();
                parts.put(table, m);
            }
            m.put(Integer.valueOf(idx.intValue()), unquote(book.getDefinedName(n)));
        }
        List<SheetTable> out = new ArrayList<SheetTable>();
        for (Map.Entry<String, Map<Integer, String>> e : parts.entrySet()) {
            StringBuilder b = new StringBuilder();
            Map<Integer, String> m = e.getValue();
            for (int k = 0; m.containsKey(Integer.valueOf(k)); k++) {
                b.append(m.get(Integer.valueOf(k)));
            }
            SheetTable t = decode(book, b.toString());
            if (t != null) {
                out.add(t);
            }
        }
        // the Excel tables of the workbook that carry no definition of ours, with the types
        // of their columns guessed from the values
        for (int i = 0; i < book.getSheetCount(); i++) {
            Sheet s = book.getSheet(i);
            for (TableDefinition d : s.getTables()) {
                if (!d.hasHeaderRow() || !isTableName(d.getName()) || find(out, d.getName()) != null) {
                    continue;
                }
                SheetTable guessed = infer(d.getName(), s, d.getFirstRow(), d.getFirstColumn(),
                        Math.max(d.getFirstRow() + 1, d.getLastRow()), d.getLastColumn());
                guessed.followed(d);
                out.add(guessed);
            }
        }
        return out;
    }

    private static SheetTable find(List<SheetTable> list, String tableName) {
        for (SheetTable t : list) {
            if (t.name.equalsIgnoreCase(tableName)) {
                return t;
            }
        }
        return null;
    }

    // whether a name can name a SheetTable: Excel allows more in a table name than this does
    private static boolean isTableName(String n) {
        if (n.length() == 0) {
            return false;
        }
        for (int i = 0; i < n.length(); i++) {
            char c = n.charAt(i);
            boolean ok = c == '_' || (c >= 'a' && c <= 'z') || (c >= 'A' && c <= 'Z') || (i > 0 && c >= '0' && c <= '9');
            if (!ok) {
                return false;
            }
        }
        return true;
    }

    // Format: records separated by ';', fields by ',', key=value; '%XX' escapes.
    // T,name,sheet,headerRow,firstColumn,view,submitMacro ; C,name,type,req,choices(|),ref,min,max,visCol,visVal,section ;
    // R,name,view(|),edit(|),owner
    private String encode() {
        StringBuilder b = new StringBuilder();
        b.append("T,").append(esc(name)).append(',').append(esc(sheet.getName())).append(',').append(headerRow)
                .append(',').append(firstColumn).append(',').append(esc(defaultView)).append(',')
                .append(esc(submitMacro));
        for (Column item : columns) {
            Column c = item;
            b.append(";C,").append(esc(c.name)).append(',').append(TYPE_NAMES[c.type]).append(',')
                    .append(c.required ? '1' : '0').append(',').append(escList(c.choices)).append(',')
                    .append(esc(c.reference)).append(',').append(c.minimum == null ? "" : String.valueOf(c.minimum))
                    .append(',').append(c.maximum == null ? "" : String.valueOf(c.maximum)).append(',')
                    .append(esc(c.visibleIfColumn)).append(',').append(esc(c.visibleIfValue)).append(',')
                    .append(esc(c.section));
        }
        for (Role item : roles) {
            Role r = item;
            b.append(";R,").append(esc(r.name)).append(',').append(escList(r.viewable)).append(',')
                    .append(escList(r.editable)).append(',').append(esc(r.ownerColumn));
        }
        return b.toString();
    }

    private static SheetTable decode(Workbook book, String meta) {
        List<String> records = cut(meta, ';');
        if (records.isEmpty()) {
            return null;
        }
        List<String> t = cut(records.get(0), ',');
        if (t.size() < 5 || !"T".equals(t.get(0))) {
            return null;
        }
        String name = unesc(t.get(1));
        Sheet s = book.getSheet(unesc(t.get(2)));
        Double hr = parseNumber(t.get(3));
        Double fc = parseNumber(t.get(4));
        if (hr == null || fc == null) {
            return null;
        }
        int top = hr.intValue();
        int left = fc.intValue();
        // where the table is now: rows, columns and the sheet's name may have changed since it
        // was saved, which the table and the name of its range follow and this text does not
        boolean found = false;
        for (int i = 0; i < book.getSheetCount() && !found; i++) {
            TableDefinition d = book.getSheet(i).getTable(name);
            if (d != null) {
                s = book.getSheet(i);
                top = d.hasHeaderRow() ? d.getFirstRow() : d.getFirstRow() - 1;
                left = d.getFirstColumn();
                found = true;
            }
        }
        Node range = found ? null : book.definedNameNode(name);
        if (range != null && range.kind == Node.REF && range.sheet != null && book.getSheet(range.sheet) != null) {
            s = book.getSheet(range.sheet);
            top = range.r1;
            left = range.c1;
        }
        if (s == null) {
            return null;
        }
        SheetTable table = new SheetTable(name, s, top, left);
        table.headless = found && !s.getTable(name).hasHeaderRow();
        // the view and the submit macro, absent from a definition written before them
        if (t.size() >= 7) {
            table.defaultView = nullIfEmpty(unesc(t.get(5)));
            table.submitMacro = nullIfEmpty(unesc(t.get(6)));
        }
        for (int i = 1; i < records.size(); i++) {
            List<String> f = cut(records.get(i), ',');
            if (f.size() >= 11 && "C".equals(f.get(0))) {
                int type = TEXT;
                for (int k = 0; k < TYPE_NAMES.length; k++) {
                    if (TYPE_NAMES[k].equals(f.get(2))) {
                        type = k;
                    }
                }
                Column c = new Column(unesc(f.get(1)), type);
                c.required = "1".equals(f.get(3));
                c.choices.addAll(unescList(f.get(4)));
                c.reference = nullIfEmpty(unesc(f.get(5)));
                c.minimum = parseNumber(f.get(6));
                c.maximum = parseNumber(f.get(7));
                c.visibleIfColumn = nullIfEmpty(unesc(f.get(8)));
                c.visibleIfValue = nullIfEmpty(unesc(f.get(9)));
                c.section = nullIfEmpty(unesc(f.get(10)));
                table.columns.add(c);
            } else if (f.size() >= 5 && "R".equals(f.get(0))) {
                Role r = new Role(unesc(f.get(1)));
                r.viewable.addAll(unescList(f.get(2)));
                r.editable.addAll(unescList(f.get(3)));
                r.ownerColumn = nullIfEmpty(unesc(f.get(4)));
                table.roles.add(r);
            }
        }
        TableDefinition real = s.getTable(name);
        if (real != null) {
            for (Column c : table.columns) {
                table.followedNames.add(c.name);
            }
            table.match(real);
        }
        return table;
    }

    private static String nullIfEmpty(String s) {
        return s == null || s.length() == 0 ? null : s;
    }

    private static String unquote(String formula) {
        if (formula == null) {
            return "";
        }
        String f = formula.startsWith("=") ? formula.substring(1) : formula;
        if (f.length() >= 2 && f.charAt(0) == '"' && f.charAt(f.length() - 1) == '"') {
            return f.substring(1, f.length() - 1);
        }
        return f;
    }

    private static String escList(List<String> l) {
        StringBuilder b = new StringBuilder();
        for (int i = 0; i < l.size(); i++) {
            if (i > 0) {
                b.append('|');
            }
            b.append(esc(l.get(i)));
        }
        return b.toString();
    }

    private static List<String> unescList(String s) {
        List<String> out = new ArrayList<String>();
        if (s.length() == 0) {
            return out;
        }
        List<String> raw = cut(s, '|');
        for (String item : raw) {
            out.add(unesc(item));
        }
        return out;
    }

    private static final String HEX = "0123456789ABCDEF";

    private static String esc(String s) {
        if (s == null) {
            return "";
        }
        StringBuilder b = new StringBuilder();
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (c == ';' || c == ',' || c == '|' || c == '%' || c == '"' || c < 32 || c > 126) {
                if (c > 255) {
                    b.append("%u").append(HEX.charAt((c >> 12) & 15)).append(HEX.charAt((c >> 8) & 15));
                } else {
                    b.append('%');
                }
                b.append(HEX.charAt((c >> 4) & 15)).append(HEX.charAt(c & 15));
            } else {
                b.append(c);
            }
        }
        return b.toString();
    }

    private static String unesc(String s) {
        StringBuilder b = new StringBuilder();
        int i = 0;
        while (i < s.length()) {
            char c = s.charAt(i);
            if (c == '%' && i + 5 < s.length() && s.charAt(i + 1) == 'u') {
                b.append((char) Integer.parseInt(s.substring(i + 2, i + 6), 16));
                i += 6;
            } else if (c == '%' && i + 2 < s.length()) {
                b.append((char) Integer.parseInt(s.substring(i + 1, i + 3), 16));
                i += 3;
            } else {
                b.append(c);
                i++;
            }
        }
        return b.toString();
    }

    private static List<String> cut(String s, char sep) {
        List<String> out = new ArrayList<String>();
        int start = 0;
        for (int i = 0; i <= s.length(); i++) {
            if (i == s.length() || s.charAt(i) == sep) {
                out.add(s.substring(start, i));
                start = i + 1;
            }
        }
        return out;
    }

    private static String quoteSheet(String n) {
        StringBuilder b = new StringBuilder("'");
        for (int i = 0; i < n.length(); i++) {
            char c = n.charAt(i);
            if (c == '\'') {
                b.append('\'');
            }
            b.append(c);
        }
        return b.append('\'').toString();
    }

    /// `A` for 0, `AA` for 26.
    static String columnLetters(int column) {
        StringBuilder b = new StringBuilder();
        int c = column + 1;
        while (c > 0) {
            int m = (c - 1) % 26;
            b.insert(0, (char) ('A' + m));
            c = (c - 1) / 26;
        }
        return b.toString();
    }

    private static Object lookup(Map<String, Object> values, String key) {
        if (values.containsKey(key)) {
            return values.get(key);
        }
        for (Map.Entry<String, Object> e : values.entrySet()) {
            if (e.getKey() != null && e.getKey().equalsIgnoreCase(key)) {
                return e.getValue();
            }
        }
        return null;
    }

    private static String text(Object v) {
        if (v == null) {
            return "";
        }
        if (v instanceof Double) {
            double d = ((Double) v).doubleValue();
            if (d == Math.floor(d) && Math.abs(d) < 1e15) {
                return String.valueOf((long) d);
            }
        }
        return String.valueOf(v).trim();
    }

    private static Double parseNumber(String s) {
        if (s == null || s.length() == 0) {
            return null;
        }
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (!((c >= '0' && c <= '9') || c == '.' || c == '-' || c == '+' || c == 'e' || c == 'E')) {
                return null;
            }
        }
        try {
            return Double.valueOf(Double.parseDouble(s));
        } catch (NumberFormatException e) {
            return null;
        }
    }

    private static boolean isIsoDate(String s) {
        if (s.length() != 10 || s.charAt(4) != '-' || s.charAt(7) != '-') {
            return false;
        }
        for (int i = 0; i < 10; i++) {
            if (i != 4 && i != 7 && (s.charAt(i) < '0' || s.charAt(i) > '9')) {
                return false;
            }
        }
        int m = (s.charAt(5) - '0') * 10 + s.charAt(6) - '0';
        int d = (s.charAt(8) - '0') * 10 + s.charAt(9) - '0';
        int y = (s.charAt(0) - '0') * 1000 + (s.charAt(1) - '0') * 100 + (s.charAt(2) - '0') * 10 + s.charAt(3) - '0';
        int days = m == 2 ? y % 4 == 0 && (y % 100 != 0 || y % 400 == 0) ? 29 : 28
                : m == 4 || m == 6 || m == 9 || m == 11 ? 30 : 31;
        return m >= 1 && m <= 12 && d >= 1 && d <= days;
    }

    static boolean containsIgnoreCase(List<String> l, String s) {
        for (String item : l) {
            if (item.equalsIgnoreCase(s)) {
                return true;
            }
        }
        return false;
    }

    private static boolean endsWithIgnoreCase(String s, String suffix) {
        return s.length() >= suffix.length() && s.regionMatches(true, s.length() - suffix.length(), suffix, 0,
                suffix.length());
    }

    private static boolean startsWithIgnoreCase(String s, String prefix) {
        return s.regionMatches(true, 0, prefix, 0, prefix.length());
    }

    private static int indexOfIgnoreCase(String s, String q) {
        for (int i = 0; i + q.length() <= s.length(); i++) {
            if (s.regionMatches(true, i, q, 0, q.length())) {
                return i;
            }
        }
        return -1;
    }
}
