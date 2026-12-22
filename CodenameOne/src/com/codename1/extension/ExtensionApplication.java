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

import com.codename1.ui.Form;

import java.util.Map;

/// The entry point of a browser extension written in Codename One. Subclass it anywhere in a
/// project and the JavaScript build produces a Chrome, Edge and Firefox extension beside the web
/// application (or instead of it, when the subclass is the project's main class).
///
/// The same class runs in every part of the extension, each in its own copy of the application:
///
/// - **The background.** The browser starts it for an event and stops it when it has been idle
///   for a while, so the `on...` callbacks below are all it sees. Keep state in
///   `Extension.storage()`, never in fields: the next event may arrive in a fresh process. The
///   background has no display; it must not create forms, dialogs or images.
/// - **The pages.** The toolbar popup, the options page and the side panel each run a normal
///   Codename One user interface. A page exists when its factory, `createPopup()`,
///   `createOptions()` or `createSidePanel()`, answers a form.
///
/// ```java
/// public class Notes extends ExtensionApplication {
///     public void onInstalled(String reason) {
///         Extension.addContextMenu("save", "Save selection to Notes", "selection");
///     }
///
///     public void onContextMenu(String menuId, BrowserTab tab, String selection) {
///         Extension.storage().put("note-" + System.currentTimeMillis(), selection);
///         Extension.setBadge("+1", 0x2e7d32);
///     }
///
///     public Form createPopup() {
///         Form f = new Form("Notes", BoxLayout.y());
///         for (String key : Extension.storage().keys()) {
///             f.add(new SpanLabel(Extension.storage().get(key)));
///         }
///         return f;
///     }
/// }
/// ```
///
/// Every callback in the background runs on the thread that waits for browser events, one at a
/// time and in order. In a page, callbacks run on the EDT.
public abstract class ExtensionApplication {

    /// Called once when the extension is installed or updated.
    ///
    /// #### Parameters
    ///
    /// - `reason`: `install`, `update`, `browser_update` or `shared_module_update`
    public void onInstalled(String reason) {
    }

    /// Called when the browser starts with the extension already installed.
    public void onStartup() {
    }

    /// Called for a message from another part of the extension, from a page the extension runs
    /// on, or from the paired web application. Answer it with `ExtensionMessage.reply(Object)`.
    ///
    /// #### Parameters
    ///
    /// - `message`: the message
    public void onMessage(ExtensionMessage message) {
    }

    /// Called when an alarm set with `Extension.setAlarm(String, double, double)` goes off.
    ///
    /// #### Parameters
    ///
    /// - `name`: the alarm's name
    public void onAlarm(String name) {
    }

    /// Called for a keyboard command declared in `@WebExtension(commands=...)`.
    ///
    /// #### Parameters
    ///
    /// - `command`: the command's name
    public void onCommand(String command) {
    }

    /// Called when the user picks an item added with `Extension.addContextMenu(String, String,
    /// String)`.
    ///
    /// #### Parameters
    ///
    /// - `menuId`: the item's id
    /// - `tab`: the tab the menu was opened in, or null
    /// - `selection`: the selected text, a link or image address, or null, depending on what was
    ///   clicked
    public void onContextMenu(String menuId, BrowserTab tab, String selection) {
    }

    /// Called when the user clicks a notification shown with `Extension.notify(String, String,
    /// String)`.
    ///
    /// #### Parameters
    ///
    /// - `notificationId`: the notification's id
    public void onNotificationClicked(String notificationId) {
    }

    /// Called when a guide started with `Extension.startGuide` reaches a step.
    ///
    /// #### Parameters
    ///
    /// - `session`: the session id
    /// - `step`: the step, from 0
    public void onGuideStep(String session, int step) {
    }

    /// Called when the user finishes a guide started with `Extension.startGuide`.
    ///
    /// #### Parameters
    ///
    /// - `session`: the session id
    /// - `values`: what the user entered or confirmed, by step value name
    public void onGuideComplete(String session, Map<String, String> values) {
    }

    /// Called when a guide started with `Extension.startGuide` ends without finishing: the user
    /// cancelled it or closed its tab, the extension cancelled it, or it could not start.
    ///
    /// #### Parameters
    ///
    /// - `session`: the session id
    /// - `reason`: `user`, `closed`, `app`, or a description of what went wrong
    public void onGuideCancelled(String session, String reason) {
    }

    /// Called for an event from a web page: the user clicked an element a `Page` watches, a
    /// watched element appeared or changed, or the user pressed a button on a panel the
    /// extension showed there.
    ///
    /// #### Parameters
    ///
    /// - `event`: the event
    public void onPageEvent(PageEvent event) {
    }

    /// Creates the toolbar popup. Runs in the popup's own process each time it opens.
    ///
    /// #### Returns
    ///
    /// the popup's form, or null when the extension has no popup
    public Form createPopup() {
        return null;
    }

    /// Creates the options page, opened from the browser's extension settings.
    ///
    /// #### Returns
    ///
    /// the options form, or null when the extension has no options page
    public Form createOptions() {
        return null;
    }

    /// Creates the side panel (Chrome and Edge) or sidebar (Firefox).
    ///
    /// #### Returns
    ///
    /// the side panel's form, or null when the extension has none
    public Form createSidePanel() {
        return null;
    }

    /// The theme the pages load, as `Lifecycle.getThemeName()`.
    ///
    /// #### Returns
    ///
    /// `/theme` by default
    protected String getThemeName() {
        return "/theme";
    }

    String themeName() {
        return getThemeName();
    }
}
