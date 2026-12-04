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
package com.codename1.components;

import com.codename1.ui.Button;
import com.codename1.ui.Container;
import com.codename1.ui.Label;
import com.codename1.ui.events.ActionEvent;
import com.codename1.ui.events.ActionListener;
import com.codename1.ui.layouts.FlowLayout;
import com.codename1.ui.util.EventDispatcher;

import java.util.ArrayList;
import java.util.List;

/// A trail of the places above the current one, such as folders in a path,
/// each of which goes back there when tapped.
///
/// ```java
/// Breadcrumbs crumbs = new Breadcrumbs("Home", "Documents", "Invoices");
/// crumbs.addActionListener(e -> Log.p("Back to " + crumbs.getSelectedItem()));
/// ```
///
/// Tapping an item drops the items after it and tells the listeners; with
/// `setTruncateOnSelect(false)` the trail is left as it is. The items use the
/// UIID `BreadcrumbItem`, the last one `BreadcrumbCurrent` and the separators
/// `BreadcrumbSeparator`. The trail wraps to more lines when it is too wide.
public class Breadcrumbs extends Container {
    private final List<String> items = new ArrayList<String>();
    private final EventDispatcher listeners = new EventDispatcher();
    private String separator = "/";
    private boolean truncateOnSelect = true;
    private int selected = -1;

    /// A trail of the given items, the current place last.
    ///
    /// #### Parameters
    ///
    /// - `path`: the items, from the top
    public Breadcrumbs(String... path) {
        // Each row centred on its own height: a separator or a plain current item is shorter than
        // a pill, and top alignment left it riding above the pills' text.
        super(new FlowLayout(LEFT, CENTER, true), "Container");
        setUIID(Palette.uiid(this, "Breadcrumbs", "Container"));
        setItems(path);
    }

    /// Replaces the items.
    ///
    /// #### Parameters
    ///
    /// - `path`: the items, from the top
    public void setItems(String... path) {
        items.clear();
        for (String p : path) {
            items.add(p);
        }
        rebuild();
    }

    /// Adds an item at the end, as the new current place.
    ///
    /// #### Parameters
    ///
    /// - `item`: the item
    public void push(String item) {
        items.add(item);
        rebuild();
    }

    /// Drops the items after an index.
    ///
    /// #### Parameters
    ///
    /// - `index`: the index of the item that becomes the last one
    public void truncate(int index) {
        while (items.size() > index + 1 && !items.isEmpty()) {
            items.remove(items.size() - 1);
        }
        rebuild();
    }

    /// The items, from the top.
    public String[] getItems() {
        String[] out = new String[items.size()];
        items.toArray(out);
        return out;
    }

    /// The index of the item tapped last, or -1.
    public int getSelectedIndex() {
        return selected;
    }

    /// The item tapped last, or null.
    public String getSelectedItem() {
        return selected >= 0 && selected < items.size() ? items.get(selected) : null;
    }

    /// Sets the text between items; "/" by default.
    ///
    /// #### Parameters
    ///
    /// - `separator`: the separator text
    public void setSeparator(String separator) {
        this.separator = separator;
        rebuild();
    }

    /// Sets whether tapping an item drops the items after it; true by default.
    ///
    /// #### Parameters
    ///
    /// - `truncate`: false to keep the trail
    public void setTruncateOnSelect(boolean truncate) {
        truncateOnSelect = truncate;
    }

    /// Adds a listener told when an item is tapped.
    ///
    /// #### Parameters
    ///
    /// - `l`: the listener
    public void addActionListener(ActionListener l) {
        listeners.addListener(l);
    }

    /// Removes a listener.
    ///
    /// #### Parameters
    ///
    /// - `l`: the listener
    public void removeActionListener(ActionListener l) {
        listeners.removeListener(l);
    }

    /// Selects an item as if the user tapped it.
    ///
    /// #### Parameters
    ///
    /// - `index`: the index of the item
    public void select(int index) {
        if (index < 0 || index >= items.size()) {
            return;
        }
        selected = index;
        if (truncateOnSelect) {
            truncate(index);
            revalidateLater();
        }
        listeners.fireActionEvent(new ActionEvent(this));
    }

    private void rebuild() {
        removeAll();
        int n = items.size();
        for (int i = 0; i < n; i++) {
            if (i > 0) {
                add(new Label(separator, Palette.uiid(this, "BreadcrumbSeparator", "Label")));
            }
            if (i == n - 1) {
                add(new Label(items.get(i), Palette.uiid(this, "BreadcrumbCurrent", "Label")));
            } else {
                Button b = new Button(items.get(i), Palette.uiid(this, "BreadcrumbItem", "Button"));
                b.addActionListener(new Select(this, i));
                add(b);
            }
        }
    }

    private static final class Select implements ActionListener {
        private final Breadcrumbs owner;
        private final int index;

        Select(Breadcrumbs owner, int index) {
            this.owner = owner;
            this.index = index;
        }

        @Override
        public void actionPerformed(ActionEvent evt) {
            owner.select(index);
        }
    }
}
