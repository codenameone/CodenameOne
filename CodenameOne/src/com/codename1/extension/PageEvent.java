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

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;

/// Something that happened in a web page the extension drives; see `Page.watch(String, Locator)`
/// and `Page.showPanel(PagePanel)`.
public final class PageEvent {
    /// The user clicked a watched element.
    public static final String KIND_CLICK = "click";

    /// A watched element appeared.
    public static final String KIND_APPEAR = "appear";

    /// The text or value of a watched element changed.
    public static final String KIND_CHANGE = "change";

    /// The user pressed a panel button.
    public static final String KIND_PANEL = "panel";

    /// The tab loaded a new document, which ends its watches and panel.
    public static final String KIND_NAVIGATED = "navigated";

    private final int tabId;
    private final String kind;
    private final String id;
    private final String value;
    private final String url;
    private final Map<String, String> values;

    PageEvent(int tabId, String kind, String id, String value, String url, Map<String, String> values) {
        this.tabId = tabId;
        this.kind = kind;
        this.id = id;
        this.value = value;
        this.url = url;
        this.values = values;
    }

    static PageEvent fromMap(Map<?, ?> m) {
        int tab = Json.integer(m.get("tabId"), -1);
        String kind = Json.string(m.get("kind"));
        if (tab < 0 || kind == null) {
            return null;
        }
        Map<String, String> values = new LinkedHashMap<String, String>();
        Map<?, ?> v = Json.map(m.get("values"));
        if (v != null) {
            for (Map.Entry<?, ?> e : v.entrySet()) {
                if (e.getKey() instanceof String && e.getValue() instanceof String) {
                    values.put((String) e.getKey(), (String) e.getValue());
                }
            }
        }
        return new PageEvent(tab, kind, Json.string(m.get("id")), Json.string(m.get("value")),
                Json.string(m.get("url")), values);
    }

    /// Returns the page the event happened in.
    ///
    /// #### Returns
    ///
    /// the page
    public Page getPage() {
        return new Page(tabId);
    }

    /// Returns the id of the tab the event happened in.
    ///
    /// #### Returns
    ///
    /// the tab id
    public int getTabId() {
        return tabId;
    }

    /// Returns what happened: one of the `KIND_` constants.
    ///
    /// #### Returns
    ///
    /// the kind
    public String getKind() {
        return kind;
    }

    /// Returns the watch id, or the panel button id.
    ///
    /// #### Returns
    ///
    /// the id, or null for `KIND_NAVIGATED`
    public String getId() {
        return id;
    }

    /// Returns the element's text or value, for `KIND_CHANGE`, `KIND_APPEAR` and `KIND_CLICK`.
    ///
    /// #### Returns
    ///
    /// the value, or null
    public String getValue() {
        return value;
    }

    /// Returns the document's address when the event happened.
    ///
    /// #### Returns
    ///
    /// the address
    public String getUrl() {
        return url;
    }

    /// Returns the panel's field values, for `KIND_PANEL`.
    ///
    /// #### Returns
    ///
    /// the values by field name, never null
    public Map<String, String> getValues() {
        return Collections.unmodifiableMap(values);
    }
}
