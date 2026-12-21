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

import java.util.Map;

/// A browser tab, as the extension sees it.
public final class BrowserTab {
    private final int id;
    private final int windowId;
    private final String url;
    private final String title;
    private final boolean active;

    BrowserTab(int id, int windowId, String url, String title, boolean active) {
        this.id = id;
        this.windowId = windowId;
        this.url = url;
        this.title = title;
        this.active = active;
    }

    static BrowserTab fromMap(Object o) {
        if (!(o instanceof Map)) {
            return null;
        }
        Map<?, ?> m = (Map<?, ?>) o;
        int id = Json.integer(m.get("id"), -1);
        if (id < 0) {
            return null;
        }
        return new BrowserTab(id, Json.integer(m.get("windowId"), -1), Json.string(m.get("url")),
                Json.string(m.get("title")), Boolean.TRUE.equals(m.get("active")));
    }

    /// Returns the browser's id for the tab.
    ///
    /// #### Returns
    ///
    /// the tab id
    public int getId() {
        return id;
    }

    /// Returns the id of the window the tab is in.
    ///
    /// #### Returns
    ///
    /// the window id, or -1
    public int getWindowId() {
        return windowId;
    }

    /// Returns the tab's address. Readable only for sites the extension has host permission for,
    /// or for the active tab right after the user invoked the extension.
    ///
    /// #### Returns
    ///
    /// the address, or null
    public String getUrl() {
        return url;
    }

    /// Returns the tab's title, under the same conditions as `getUrl()`.
    ///
    /// #### Returns
    ///
    /// the title, or null
    public String getTitle() {
        return title;
    }

    /// Returns true for the selected tab of its window.
    ///
    /// #### Returns
    ///
    /// true when active
    public boolean isActive() {
        return active;
    }

    /// Returns a `Page` for driving this tab's document.
    ///
    /// #### Returns
    ///
    /// the page
    public Page getPage() {
        return new Page(id);
    }

    @Override
    public String toString() {
        return "BrowserTab[" + id + ", " + url + "]";
    }
}
