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
package com.codename1.messaging.support;

import com.codename1.analytics.Analytics;

import java.util.HashMap;
import java.util.Map;

/// The support chat's events, sent through [Analytics] to whatever providers
/// the app registered, under the category `support`. They carry counts and
/// states only, never a message's text, a name or an address, so they need
/// no more consent than the app's other analytics, and they are dropped when
/// that consent is missing.
///
/// | Event | Parameters |
/// |---|---|
/// | `support_open` | `source`: `launcher` or `form` |
/// | `support_message` | `channel`: `app` |
/// | `support_handoff` | none |
/// | `support_email` | none |
/// | `support_signed_in` | none |
/// | `support_rating` | `rating`: 1 to 5 |
/// | `support_proactive` | `rule`: the rule's id, `action`: `shown` or `opened` |
final class SupportAnalytics {
    static final String CATEGORY = "support";

    private SupportAnalytics() {
    }

    @SuppressWarnings("deprecation")
    static void event(String name, String key, Object value) {
        Map<String, Object> p = null;
        if (key != null) {
            p = new HashMap<String, Object>();
            p.put(key, value);
        }
        Analytics.autoEvent(name, CATEGORY, p);
    }

    @SuppressWarnings("deprecation")
    static void proactive(String rule, String action) {
        Map<String, Object> p = new HashMap<String, Object>();
        p.put("rule", rule);
        p.put("action", action);
        Analytics.autoEvent("support_proactive", CATEGORY, p);
    }

    static void opened(String source) {
        event("support_open", "source", source);
    }

    static void messageSent() {
        event("support_message", "channel", "app");
    }

    static void handoff() {
        event("support_handoff", null, null);
    }

    static void emailLeft() {
        event("support_email", null, null);
    }

    static void signedIn() {
        event("support_signed_in", null, null);
    }

    static void rated(int stars) {
        event("support_rating", "rating", Integer.valueOf(stars));
    }
}
