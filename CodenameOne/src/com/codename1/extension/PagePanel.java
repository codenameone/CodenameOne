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
package com.codename1.extension;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/// A small panel `Page.showPanel(PagePanel)` shows over a web page: a title, some text, labeled
/// text fields and buttons. It is plain markup rather than a Codename One form, because no Java
/// runs in the page.
///
/// ```java {class="cn1-no-try"}
/// page.showPanel(new PagePanel("Save this page")
///         .setText("Add a note to keep with it.")
///         .addField("note", "Note", "")
///         .addButton("save", "Save")
///         .addButton("cancel", "Cancel"));
/// ```
public final class PagePanel {
    private final String title;
    private String text;
    private final List<Map<String, Object>> fields = new ArrayList<Map<String, Object>>();
    private final List<Map<String, Object>> buttons = new ArrayList<Map<String, Object>>();

    /// Creates a panel.
    ///
    /// #### Parameters
    ///
    /// - `title`: its title
    public PagePanel(String title) {
        this.title = title;
    }

    /// Sets the body text.
    ///
    /// #### Parameters
    ///
    /// - `text`: plain text; line breaks are kept
    ///
    /// #### Returns
    ///
    /// this panel
    public PagePanel setText(String text) {
        this.text = text;
        return this;
    }

    /// Adds a text field. Its value comes back in `PageEvent.getValues()` under `name`.
    ///
    /// #### Parameters
    ///
    /// - `name`: the value's name
    /// - `label`: the label shown
    /// - `value`: the initial text
    ///
    /// #### Returns
    ///
    /// this panel
    public PagePanel addField(String name, String label, String value) {
        Map<String, Object> f = new LinkedHashMap<String, Object>();
        f.put("name", name);
        f.put("label", label);
        f.put("value", value == null ? "" : value);
        fields.add(f);
        return this;
    }

    /// Adds a button. Pressing it sends a `PageEvent.KIND_PANEL` event with `id`.
    ///
    /// #### Parameters
    ///
    /// - `id`: the button's id
    /// - `label`: its label
    ///
    /// #### Returns
    ///
    /// this panel
    public PagePanel addButton(String id, String label) {
        Map<String, Object> b = new LinkedHashMap<String, Object>();
        b.put("id", id);
        b.put("label", label);
        buttons.add(b);
        return this;
    }

    Map<String, Object> toMap() {
        Map<String, Object> m = new LinkedHashMap<String, Object>();
        m.put("title", title);
        m.put("text", text);
        m.put("fields", fields);
        m.put("buttons", buttons);
        return m;
    }
}
