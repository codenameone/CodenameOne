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

/// A message delivered to `ExtensionApplication.onMessage(ExtensionMessage)`.
///
/// A message has a type and a JSON-shaped payload: maps, lists, strings, numbers and booleans,
/// as `com.codename1.io.JSONParser` reads them. Whoever sent it may be waiting for an answer;
/// give one with `reply(Object)`, at most once. A message nobody answers resolves to null for
/// the sender.
public final class ExtensionMessage {
    /// Sent by the background.
    public static final String SOURCE_BACKGROUND = "background";

    /// Sent by one of the extension's pages: the popup, the options page or the side panel.
    public static final String SOURCE_PAGE = "page";

    /// Sent by the paired web application, through `BrowserExtension.send(String, Map)`.
    public static final String SOURCE_APP = "app";

    private final String type;
    private final Map<String, Object> data;
    private final String source;
    private final BrowserTab tab;
    private final String replyId;
    private boolean replied;

    ExtensionMessage(String type, Map<String, Object> data, String source, BrowserTab tab, String replyId) {
        this.type = type;
        this.data = data == null ? new LinkedHashMap<String, Object>() : data;
        this.source = source;
        this.tab = tab;
        this.replyId = replyId;
    }

    /// Returns the message type the sender chose.
    ///
    /// #### Returns
    ///
    /// the type
    public String getType() {
        return type;
    }

    /// Returns the payload.
    ///
    /// #### Returns
    ///
    /// the payload, never null
    public Map<String, Object> getData() {
        return Collections.unmodifiableMap(data);
    }

    /// Returns one payload value as a string.
    ///
    /// #### Parameters
    ///
    /// - `key`: the key
    ///
    /// #### Returns
    ///
    /// the value when it is a string, otherwise null
    public String getString(String key) {
        return Json.string(data.get(key));
    }

    /// Returns where the message came from: `SOURCE_BACKGROUND`, `SOURCE_PAGE` or `SOURCE_APP`.
    ///
    /// #### Returns
    ///
    /// the source
    public String getSource() {
        return source;
    }

    /// Returns the tab that sent the message, for a message from the paired web application.
    ///
    /// #### Returns
    ///
    /// the tab, or null
    public BrowserTab getTab() {
        return tab;
    }

    /// Answers the message. Only the first answer counts, and only when the sender asked for one.
    ///
    /// #### Parameters
    ///
    /// - `value`: a JSON-shaped value, or null
    public void reply(Object value) {
        synchronized (this) {
            if (replied || replyId == null) {
                return;
            }
            replied = true;
        }
        Map<String, Object> args = new LinkedHashMap<String, Object>();
        args.put("id", replyId);
        args.put("value", value);
        Extension.api("reply", args);
    }

    /// Answers null when the application did not; the browser would otherwise keep the sender
    /// waiting for as long as the background lives.
    void finish() {
        reply(null);
    }
}
