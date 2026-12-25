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

import com.codename1.ui.Command;
import com.codename1.ui.Component;
import com.codename1.ui.ContextMenu;
import com.codename1.ui.events.ActionEvent;
import com.codename1.ui.events.ActionListener;
import com.codename1.ui.table.DataGrid;
import com.codename1.wordprocessing.DocumentView;
import com.codename1.wordprocessing.TextPosition;
import com.codenameone.office.commands.CommandSet;
import com.codenameone.office.commands.OfficeCommand;

import java.util.ArrayList;
import java.util.List;

/// The menu a right click (or a long press) opens over a document or a sheet: the clipboard
/// first, then what applies where the pointer is. Items come from the editor's command set,
/// so a menu item is the toolbar's command, with its enabled state and its undo step.
///
/// A click outside the selection moves the caret (or selects the cell) there first, so the
/// menu acts on what was clicked; one inside the selection keeps it.
public final class EditorContextMenu {
    // null is a separator. The clipboard rows always show, disabled when they cannot act;
    // the rest only where they apply, so a menu outside a table lists no table commands.
    private static final String[] DOC_ALWAYS = {"edit.cut", "edit.copy", "edit.paste"};
    private static final String[] DOC_WHERE = {"edit.pasteText", null,
        "table.insertRowAbove", "table.insertRowBelow", "table.deleteRow",
        "table.insertColumnLeft", "table.insertColumnRight", "table.deleteColumn", null,
        "insert.comment", "insert.link", null, "format.clear"};
    private static final String[] SHEET_ALWAYS = {"edit.cut", "edit.copy", "edit.paste"};
    private static final String[] SHEET_WHERE = {"edit.pasteValues", null,
        "row.insertAbove", "row.insertBelow", "row.delete", null,
        "column.insertLeft", "column.insertRight", "column.delete", null,
        "edit.clear", "cell.comment", "cell.link", "cell.format"};

    private EditorContextMenu() {
    }

    /// Gives an editor its context menu. A slide or drawing editor gets none: its objects are
    /// chosen by the press a right click never makes.
    ///
    /// #### Parameters
    ///
    /// - `editor`: the editor
    /// - `set`: its commands
    public static void install(PartEditor editor, final CommandSet set) {
        if (set == null) {
            return;
        }
        if (editor instanceof PartEditors.DocEditor) {
            final DocumentView view = ((PartEditors.DocEditor) editor).getView();
            view.addContextMenuListener(new ActionListener() {
                @Override
                public void actionPerformed(ActionEvent evt) {
                    placeCaret(view, evt.getX() - view.getAbsoluteX(), evt.getY() - view.getAbsoluteY());
                    show(view, evt, docItems(set));
                }
            });
        } else if (editor instanceof PartEditors.SheetEditor) {
            // the grid selects the cell under the pointer itself, before this is told
            final DataGrid grid = ((PartEditors.SheetEditor) editor).getGrid();
            grid.addContextMenuListener(new ActionListener() {
                @Override
                public void actionPerformed(ActionEvent evt) {
                    show(grid, evt, sheetItems(set));
                }
            });
        }
    }

    private static void show(Component anchor, ActionEvent evt, Command[] items) {
        evt.consume();
        ContextMenu.show(anchor, evt.getX(), evt.getY(), items);
    }

    // A click outside the selection puts the caret where it landed.
    private static void placeCaret(DocumentView view, int x, int y) {
        TextPosition at = view.positionAt(x, y);
        if (at != null && !inSelection(view, at)) {
            view.setCaret(at);
        }
    }

    // Whether a position lies in the selection, its two ends included.
    static boolean inSelection(DocumentView view, TextPosition at) {
        TextPosition[] sel = view.getSelection();
        return sel != null && view.getModel().order(sel[0], at)[0].equals(sel[0])
                && view.getModel().order(at, sel[1])[0].equals(at);
    }

    // A document's menu, as the caret stands now.
    static Command[] docItems(CommandSet set) {
        return items(set, DOC_ALWAYS, DOC_WHERE);
    }

    // A sheet's menu, as the selection stands now.
    static Command[] sheetItems(CommandSet set) {
        return items(set, SHEET_ALWAYS, SHEET_WHERE);
    }

    // The menu's items, from the command set: no separator first or last, none doubled.
    private static Command[] items(CommandSet set, String[] always, String[] where) {
        List<Command> out = new ArrayList<Command>();
        for (String id : always) {
            OfficeCommand c = set.get(id);
            if (c != null && !c.isHidden()) {
                out.add(item(set, id, c));
            }
        }
        for (String id : where) {
            if (id == null) {
                if (!out.isEmpty() && out.get(out.size() - 1) != null) {
                    out.add(null);
                }
                continue;
            }
            OfficeCommand c = set.get(id);
            if (c != null && !c.isHidden() && c.isEnabled()) {
                if (out.size() == always.length && !out.isEmpty()) {
                    out.add(null);
                }
                out.add(item(set, id, c));
            }
        }
        while (!out.isEmpty() && out.get(out.size() - 1) == null) {
            out.remove(out.size() - 1);
        }
        return out.toArray(new Command[out.size()]);
    }

    // runs as the menu bar runs it, so a recorder and the history see the same step
    private static Command item(final CommandSet set, final String id, OfficeCommand c) {
        Command cmd = new Command(c.getLabel()) {
            @Override
            public void actionPerformed(ActionEvent evt) {
                set.run(id, null);
            }
        };
        cmd.setEnabled(c.isEnabled());
        return cmd;
    }
}
