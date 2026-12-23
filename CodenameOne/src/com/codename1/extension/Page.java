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
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/// The document in one browser tab, driven from Java. The extension runs a small script in the
/// page that answers these calls; no Java runs there. Everything a `Page` does is visible to the
/// user and reversible: it reads, highlights, watches and shows a panel, but it never clicks,
/// types or submits for the user.
///
/// A site is reachable when the extension has host permission for it (`@WebExtension(hosts=...)`
/// or `Extension.requestHostPermission(String)`), or for the active tab right after the user
/// invoked the extension from its toolbar button, context menu or a keyboard command.
///
/// ```java {class="cn1-no-try"}
/// Page page = Extension.getActiveTab().getPage();
/// String total = page.read(Locator.label("Total"));
/// page.highlight(Locator.role("button", "Checkout"), "Total is " + total);
/// page.watch("checkout", Locator.role("button", "Checkout"));
/// // ExtensionApplication.onPageEvent receives a "click" event with id "checkout".
/// ```
///
/// Each call fails with an `ExtensionException` when the tab is gone or the extension may not
/// run there.
public final class Page {
    private final int tabId;

    Page(int tabId) {
        this.tabId = tabId;
    }

    /// Returns the page of a tab.
    ///
    /// #### Parameters
    ///
    /// - `tabId`: the tab's id, as `BrowserTab.getId()`
    ///
    /// #### Returns
    ///
    /// the page
    public static Page of(int tabId) {
        return new Page(tabId);
    }

    /// Returns the tab this page is in.
    ///
    /// #### Returns
    ///
    /// the tab id
    public int getTabId() {
        return tabId;
    }

    /// Returns the address of the document now in the tab.
    ///
    /// #### Returns
    ///
    /// the address
    public String getUrl() {
        return Json.string(command("url", null));
    }

    /// Loads an address in the tab.
    ///
    /// #### Parameters
    ///
    /// - `url`: the address
    public void navigate(String url) {
        Map<String, Object> a = new LinkedHashMap<String, Object>();
        a.put("url", url);
        command("navigate", a);
    }

    /// Counts the visible elements a locator matches.
    ///
    /// #### Parameters
    ///
    /// - `locator`: what to look for
    ///
    /// #### Returns
    ///
    /// the number of matches
    public int count(Locator locator) {
        return Json.integer(command("count", target(locator)), 0);
    }

    /// Waits until a locator matches, or the time runs out.
    ///
    /// #### Parameters
    ///
    /// - `locator`: what to wait for
    /// - `timeoutMillis`: the longest wait, at most two minutes
    ///
    /// #### Returns
    ///
    /// true when it matched in time
    public boolean waitFor(Locator locator, int timeoutMillis) {
        Map<String, Object> a = target(locator);
        a.put("timeout", Integer.valueOf(Math.max(0, Math.min(timeoutMillis, 120000))));
        return Boolean.TRUE.equals(command("waitFor", a));
    }

    /// Reads the text of the element a locator matches; for a form field, its value.
    ///
    /// #### Parameters
    ///
    /// - `locator`: the element
    ///
    /// #### Returns
    ///
    /// the text, or null when nothing matches
    public String read(Locator locator) {
        return read(locator, null);
    }

    /// Reads one attribute of the element a locator matches.
    ///
    /// #### Parameters
    ///
    /// - `locator`: the element
    /// - `attribute`: the attribute, such as `href`; null reads the text
    ///
    /// #### Returns
    ///
    /// the value, or null when nothing matches
    public String read(Locator locator, String attribute) {
        Map<String, Object> a = target(locator);
        a.put("attribute", attribute);
        return Json.string(command("read", a));
    }

    /// Reads the text of every element a locator matches.
    ///
    /// #### Parameters
    ///
    /// - `locator`: the elements
    ///
    /// #### Returns
    ///
    /// the texts, in document order
    public List<String> readAll(Locator locator) {
        Object o = command("readAll", target(locator));
        if (!(o instanceof List)) {
            return Collections.emptyList();
        }
        List<String> out = new ArrayList<String>();
        for (Object s : (List<?>) o) {
            out.add(s instanceof String ? (String) s : "");
        }
        return out;
    }

    /// Outlines the element a locator matches and scrolls it into view, with an optional note
    /// beside it. Replaces the previous highlight.
    ///
    /// #### Parameters
    ///
    /// - `locator`: the element
    /// - `note`: a short text shown beside it, or null
    ///
    /// #### Returns
    ///
    /// true when something matched
    public boolean highlight(Locator locator, String note) {
        Map<String, Object> a = target(locator);
        a.put("note", note);
        return Boolean.TRUE.equals(command("highlight", a));
    }

    /// Removes the highlight.
    public void clearHighlight() {
        command("clearHighlight", null);
    }

    /// Watches the elements a locator matches. `ExtensionApplication.onPageEvent(PageEvent)`
    /// then receives `PageEvent.KIND_CLICK` when the user clicks one, `PageEvent.KIND_APPEAR`
    /// when the first one appears and `PageEvent.KIND_CHANGE` when the text or value of the
    /// first one changes, each with `id`. Watches end when the document is replaced.
    ///
    /// #### Parameters
    ///
    /// - `id`: names the watch in its events; reusing one replaces it
    /// - `locator`: the elements
    public void watch(String id, Locator locator) {
        Map<String, Object> a = target(locator);
        a.put("id", id);
        command("watch", a);
    }

    /// Stops a watch.
    ///
    /// #### Parameters
    ///
    /// - `id`: the watch's id
    public void unwatch(String id) {
        Map<String, Object> a = new LinkedHashMap<String, Object>();
        a.put("id", id);
        command("unwatch", a);
    }

    /// Shows a panel over the page, in a frame the page cannot read or restyle. Its buttons
    /// deliver `PageEvent.KIND_PANEL` events carrying the button id and the fields' values.
    /// Replaces any panel already shown.
    ///
    /// #### Parameters
    ///
    /// - `panel`: the panel
    public void showPanel(PagePanel panel) {
        command("panel", panel.toMap());
    }

    /// Removes the panel.
    public void hidePanel() {
        command("hidePanel", null);
    }

    private static Map<String, Object> target(Locator locator) {
        Map<String, Object> a = new LinkedHashMap<String, Object>();
        a.put("locator", locator.toMap());
        return a;
    }

    private Object command(String cmd, Map<String, Object> args) {
        Map<String, Object> a = new LinkedHashMap<String, Object>();
        a.put("tabId", Integer.valueOf(tabId));
        a.put("cmd", cmd);
        a.put("args", args == null ? new LinkedHashMap<String, Object>() : args);
        return Extension.api("page", a);
    }
}
