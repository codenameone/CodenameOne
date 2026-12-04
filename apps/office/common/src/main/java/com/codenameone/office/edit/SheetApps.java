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
import com.codenameone.office.script.OfficeScripting;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.WeakHashMap;

/// Builds apps on top of a spreadsheet: a [SheetTable] from a short description, and
/// the on-submit hook that runs a macro.
///
/// A description is `Name: Column type, Column type required, ...`. Types are `text`,
/// `number`, `date`, `boolean`, `image`, `signature`, `choice(A|B|C)` and
/// `reference(OtherTable)`; an unknown or missing type is text. With no columns, the
/// sheet's existing data under the header row is read and the types inferred.
public final class SheetApps {
    private SheetApps() {
    }

    /// Creates and saves a table described in text, writing its header row at the given
    /// place when the columns are spelled out.
    ///
    /// #### Parameters
    ///
    /// - `sheet`: the sheet
    ///
    /// - `description`: the description
    ///
    /// - `row`: the header row
    ///
    /// - `column`: the first column
    ///
    /// #### Returns
    ///
    /// the saved table
    public static SheetTable create(Sheet sheet, String description, int row, int column) {
        return create(sheet, description, row, column, null);
    }

    /// Creates and saves a table described in text, as [#create(Sheet, String, int, int)],
    /// with the view its app opens with.
    ///
    /// #### Parameters
    ///
    /// - `sheet`: the sheet
    ///
    /// - `description`: the description
    ///
    /// - `row`: the header row
    ///
    /// - `column`: the first column
    ///
    /// - `view`: `form`, `list`, `board` or `calendar`, or null for the app's choice
    ///
    /// #### Returns
    ///
    /// the saved table
    public static SheetTable create(Sheet sheet, String description, int row, int column, String view) {
        String d = description == null ? "" : description.trim();
        int colon = d.indexOf(':');
        String name = safeName(colon < 0 ? d : d.substring(0, colon));
        String spec = colon < 0 ? "" : d.substring(colon + 1).trim();
        SheetTable t;
        if (spec.length() == 0) {
            int lastCol = column;
            while (sheet.getCellValue(row, lastCol + 1) != null) {
                lastCol++;
            }
            int lastRow = row;
            while (lastRow + 1 < sheet.getRowCount() && sheet.getCellValue(lastRow + 1, column) != null) {
                lastRow++;
            }
            t = SheetTable.infer(name, sheet, row, column, lastRow, lastCol);
        } else {
            t = new SheetTable(name, sheet, row, column);
            int c = column;
            for (String part : fields(spec)) {
                SheetTable.Column col = column(part);
                if (col != null) {
                    t.addColumn(col);
                    sheet.setCellValue(row, c++, col.getName());
                }
            }
        }
        t.defaultView(view);
        t.save(sheet.getWorkbook());
        return t;
    }

    /// Runs a macro after every row a table writes.
    ///
    /// #### Parameters
    ///
    /// - `table`: the table
    ///
    /// - `scripting`: the scripting engine
    ///
    /// - `macroName`: the name reported in errors
    ///
    /// - `source`: the macro source
    ///
    /// - `signature`: the macro's detached signature from the file
    ///   (`macros/<name>.sig`), or null when it is unsigned. It is passed on so a
    ///   signed-only organization runs a signed hook instead of refusing it.
    public static void runMacroOnSubmit(SheetTable table, final OfficeScripting scripting, final String macroName,
            final String source, final String signature) {
        table.addSubmitListener(new SheetTable.SubmitListener() {
            @Override
            public void submitted(SheetTable t, int row) {
                scripting.run(macroName, source, signature);
            }
        });
    }

    /// Where a running app finds the macro a table names: the open file's macros and
    /// their detached signatures.
    public interface MacroSource {
        /// The macro's source, or null when the file has no such macro.
        ///
        /// #### Parameters
        ///
        /// - `name`: the macro name
        ///
        /// #### Returns
        ///
        /// the source, or null
        String source(String name);

        /// The macro's detached signature, or null when it is unsigned.
        ///
        /// #### Parameters
        ///
        /// - `name`: the macro name
        ///
        /// #### Returns
        ///
        /// the Base64 signature, or null
        String signature(String name);
    }

    /// Tables whose submit macro is already hooked; weak so a closed app's table goes.
    private static final Map<SheetTable, Boolean> HOOKED = new WeakHashMap<SheetTable, Boolean>();

    /// Hooks the macro the table names ([SheetTable#getSubmitMacro()]) to run after
    /// every row the table writes, at most once per table instance.
    ///
    /// #### Parameters
    ///
    /// - `table`: the table an app is opened or created over
    /// - `scripting`: the open document's scripting engine
    /// - `macros`: the open file's macros, or null
    ///
    /// #### Returns
    ///
    /// true when a hook was installed by this call
    public static boolean hookSubmitMacro(SheetTable table, OfficeScripting scripting, MacroSource macros) {
        String name = table.getSubmitMacro();
        if (name == null || macros == null || scripting == null || HOOKED.containsKey(table)) {
            return false;
        }
        String source = macros.source(name);
        if (source == null) {
            return false;
        }
        HOOKED.put(table, Boolean.TRUE);
        runMacroOnSubmit(table, scripting, name, source, macros.signature(name));
        return true;
    }

    /// Opens the generated form over a table, hooking its submit macro first.
    ///
    /// #### Parameters
    ///
    /// - `table`: the table
    /// - `scripting`: the open document's scripting engine
    /// - `macros`: the open file's macros, or null
    ///
    /// #### Returns
    ///
    /// the form
    public static com.codenameone.office.ui.SheetAppForm openForm(SheetTable table, OfficeScripting scripting,
            MacroSource macros) {
        hookSubmitMacro(table, scripting, macros);
        return new com.codenameone.office.ui.SheetAppForm(table, null, null);
    }

    /// Splits on commas outside parentheses.
    static List<String> fields(String spec) {
        List<String> out = new ArrayList<String>();
        int depth = 0;
        int start = 0;
        for (int i = 0; i <= spec.length(); i++) {
            char c = i < spec.length() ? spec.charAt(i) : ',';
            if (c == '(') {
                depth++;
            } else if (c == ')') {
                depth--;
            } else if (c == ',' && depth <= 0) {
                String f = spec.substring(start, i).trim();
                if (f.length() > 0) {
                    out.add(f);
                }
                start = i + 1;
            }
        }
        return out;
    }

    /// Reads `Name type [required]`; the name may have spaces.
    static SheetTable.Column column(String part) {
        String p = part;
        boolean required = false;
        if (endsWithWord(p, "required")) {
            required = true;
            p = p.substring(0, p.length() - "required".length()).trim();
        }
        String arg = null;
        int open = p.indexOf('(');
        if (open > 0 && p.endsWith(")")) {
            arg = p.substring(open + 1, p.length() - 1);
            p = p.substring(0, open).trim();
        }
        int space = p.lastIndexOf(' ');
        String typeWord = space < 0 ? "" : p.substring(space + 1);
        int type = typeOf(typeWord);
        String name = type < 0 ? p : p.substring(0, space).trim();
        if (name.length() == 0) {
            return null;
        }
        SheetTable.Column c = new SheetTable.Column(name, type < 0 ? SheetTable.TEXT : type);
        c.required(required);
        if (arg != null && type == SheetTable.CHOICE) {
            int start = 0;
            for (int i = 0; i <= arg.length(); i++) {
                if (i == arg.length() || arg.charAt(i) == '|') {
                    String v = arg.substring(start, i).trim();
                    if (v.length() > 0) {
                        c.choices(v);
                    }
                    start = i + 1;
                }
            }
        } else if (arg != null && type == SheetTable.REFERENCE) {
            c.reference(arg.trim());
        }
        return c;
    }

    private static final String[] TYPES = {"text", "number", "date", "choice", "boolean", "reference", "image",
        "signature"};

    private static int typeOf(String word) {
        for (int i = 0; i < TYPES.length; i++) {
            if (TYPES[i].equalsIgnoreCase(word)) {
                return i;
            }
        }
        return -1;
    }

    private static boolean endsWithWord(String s, String w) {
        return s.length() > w.length() && s.regionMatches(true, s.length() - w.length(), w, 0, w.length())
                && s.charAt(s.length() - w.length() - 1) == ' ';
    }

    static String safeName(String s) {
        StringBuilder b = new StringBuilder();
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if ((c >= 'a' && c <= 'z') || (c >= 'A' && c <= 'Z') || c == '_' || (b.length() > 0 && c >= '0' && c <= '9')) {
                b.append(c);
            }
        }
        return b.length() == 0 ? "App" : b.toString();
    }
}
