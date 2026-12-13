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

import com.codename1.ui.Button;
import com.codename1.ui.Component;
import com.codename1.ui.Container;
import com.codename1.ui.FontImage;
import com.codename1.ui.layouts.BorderLayout;
import com.codename1.ui.layouts.BoxLayout;

import java.util.List;

/// A list whose rows are put in order by dragging them, the way Keynote's Build Order
/// drawer and its slide navigator are: each row has a grip at its leading edge that drags
/// the row onto another row's place and, tapped, selects it. The rows themselves are the
/// caller's, so any inspector (build order, sheet columns, layers) lists its own content
/// in the same frame.
///
/// The list knows positions, not what they stand for: moving a row tells the listener
/// from where to where, and the listener changes its model and calls `setRows` again.
public final class ReorderList extends Container {
    /// What a list reports.
    public interface Listener {
        /// A row was dragged to another place.
        ///
        /// #### Parameters
        ///
        /// - `from`: its index before the move
        /// - `to`: the index it now has
        void moved(int from, int to);

        /// A row was selected.
        ///
        /// #### Parameters
        ///
        /// - `index`: the row
        void selected(int index);
    }

    private static final String INDEX = "office.reorder.index";
    private final String name;
    private final Listener listener;
    private int selected = -1;

    /// A list.
    ///
    /// #### Parameters
    ///
    /// - `name`: the prefix its rows and grips are named with: `name:i`, `name.grip:i`
    /// - `listener`: what hears of moves and selection
    public ReorderList(String name, Listener listener) {
        super(BoxLayout.y(), "ReorderList");
        this.name = name;
        this.listener = listener;
        setName(name);
    }

    /// Lists these rows, in this order.
    ///
    /// #### Parameters
    ///
    /// - `rows`: the content of each row
    public void setRows(List<Component> rows) {
        removeAll();
        for (int i = 0; i < rows.size(); i++) {
            final int at = i;
            Container row = new Container(new BorderLayout(), "ReorderRow");
            row.setName(name + ":" + i);
            row.putClientProperty(INDEX, Integer.valueOf(i));
            row.setDropTarget(true);
            Button grip = new Button("", "ReorderGrip");
            grip.setMaterialIcon(FontImage.MATERIAL_DRAG_INDICATOR, 3);
            grip.setName(name + ".grip:" + i);
            grip.setAccessibilityText("Drag to reorder, tap to select");
            grip.setFocusable(false);
            grip.setDraggable(true);
            grip.addActionListener(e -> select(at));
            grip.addDropListener(evt -> {
                int to = indexOf(evt.getDropTarget());
                if (to >= 0 && to != at) {
                    evt.consume();
                    move(at, to);
                }
            });
            row.add(BorderLayout.WEST, grip);
            row.add(BorderLayout.CENTER, rows.get(i));
            add(row);
        }
        if (selected >= rows.size()) {
            selected = -1;
        }
        paintSelection();
    }

    private static int indexOf(Component c) {
        for (Component at = c; at != null; at = at.getParent()) {
            Object v = at.getClientProperty(INDEX);
            if (v instanceof Integer) {
                return ((Integer) v).intValue();
            }
        }
        return -1;
    }

    /// Moves a row, as a drag that ends on another row does.
    ///
    /// #### Parameters
    ///
    /// - `from`: the row
    /// - `to`: where it goes
    public void move(int from, int to) {
        int n = getComponentCount();
        if (from < 0 || from >= n || to < 0 || to >= n || from == to) {
            return;
        }
        if (selected == from) {
            selected = to;
        }
        listener.moved(from, to);
    }

    /// Selects a row, as tapping its grip does.
    ///
    /// #### Parameters
    ///
    /// - `index`: the row, or -1 for none
    public void select(int index) {
        selected = index < getComponentCount() ? index : -1;
        paintSelection();
        if (selected >= 0) {
            listener.selected(selected);
        }
    }

    /// Shows a row as selected without telling the listener, for a list rebuilt to match a
    /// selection made elsewhere.
    ///
    /// #### Parameters
    ///
    /// - `index`: the row, or -1 for none
    public void setSelected(int index) {
        selected = index < getComponentCount() ? index : -1;
        paintSelection();
    }

    /// The selected row.
    ///
    /// #### Returns
    ///
    /// its index, or -1
    public int getSelected() {
        return selected;
    }

    private void paintSelection() {
        for (int i = 0; i < getComponentCount(); i++) {
            getComponentAt(i).setUIID(i == selected ? "ReorderRowSelected" : "ReorderRow");
        }
        repaint();
    }
}
