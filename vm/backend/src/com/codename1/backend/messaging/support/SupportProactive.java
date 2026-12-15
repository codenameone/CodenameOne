/*
 * Copyright (c) 2012, Codename One and/or its affiliates. All rights reserved.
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
package com.codename1.backend.messaging.support;

import java.util.LinkedHashMap;
import java.util.Map;

/// A message the team offers before the visitor writes: "Need a hand with
/// checkout?" on the pricing page after twenty seconds.
///
/// ```java
/// support.addProactive(new SupportProactive("pricing", "Questions about plans? We're here.")
///         .page("/pricing").afterSeconds(20));
/// support.addProactive(new SupportProactive("export", "Stuck exporting? Ask us.")
///         .form("Export"));
/// ```
///
/// The rules live on the server and the clients apply them: the web widget
/// matches the page address, the app matches the title of the form showing,
/// and either waits the delay and then shows the text in the reply preview
/// beside the chat button. Nothing is stored and no conversation starts until
/// the visitor answers, so a page view costs the inbox nothing; when they do,
/// the message they answered is in the conversation's context. Each rule
/// shows once per visitor, which the client remembers.
public final class SupportProactive {
    private final String id;
    private final String text;
    private String page;
    private String form;
    private int afterSeconds = 10;

    /// A rule.
    ///
    /// #### Parameters
    ///
    /// - `id`: stable name; a visitor sees each id once, so change it to show a
    ///   reworded message again
    /// - `text`: what the team says
    public SupportProactive(String id, String text) {
        if (id == null || id.length() == 0 || id.length() > 40 || text == null || text.length() == 0) {
            throw new IllegalArgumentException("a proactive message needs an id of at most 40"
                    + " characters and text");
        }
        this.id = id;
        this.text = text;
    }

    /// Shows only on the web page with this path, as `/pricing`; a pattern
    /// ending in `*` matches every path that starts with the rest
    /// (`/pricing*` covers `/pricing/plans`). Any page when unset.
    public SupportProactive page(String path) {
        page = path;
        return this;
    }

    /// Shows only in the app while a form whose title contains this is
    /// showing; any form when unset.
    public SupportProactive form(String titleContains) {
        form = titleContains;
        return this;
    }

    /// How long the visitor stays before it shows; 10 seconds by default.
    public SupportProactive afterSeconds(int seconds) {
        afterSeconds = Math.max(0, seconds);
        return this;
    }

    public String getId() {
        return id;
    }

    public String getText() {
        return text;
    }

    public String getPage() {
        return page;
    }

    public String getForm() {
        return form;
    }

    public int getAfterSeconds() {
        return afterSeconds;
    }

    Map<String, Object> toJson() {
        Map<String, Object> o = new LinkedHashMap<String, Object>();
        o.put("id", id);
        o.put("text", text);
        if (page != null) {
            o.put("page", page);
        }
        if (form != null) {
            o.put("form", form);
        }
        o.put("after", Integer.valueOf(afterSeconds));
        return o;
    }
}
