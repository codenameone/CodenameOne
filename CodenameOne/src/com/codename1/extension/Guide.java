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

import com.codename1.io.JSONParser;

import java.io.IOException;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/// A walk-through of a task on another web site, run by the browser extension. The extension
/// opens `getStartUrl()` in a new tab and shows a panel with the current `GuideStep`, outlines what
/// to click, reads values off the page, and finally shows every collected value for the user to
/// check and edit before it is sent to the application.
///
/// A guide is data. `toJson()` and `fromJson(String)` round-trip it, so a server can hand the
/// application a revised guide when the site changes, without a new build of the application or
/// of the extension. The guide's pages must be among the sites the extension was built for (the
/// `javascript.extension.guideHosts` build hint); the extension refuses any other.
public final class Guide {
    private final String id;
    private final String title;
    private final String startUrl;
    private boolean returnToApp = true;
    private final List<GuideStep> steps = new ArrayList<GuideStep>();

    /// Creates a guide.
    ///
    /// #### Parameters
    ///
    /// - `id`: the guide id
    /// - `title`: the title shown in the extension's panel
    /// - `startUrl`: the `https` or `http` address the guide's tab opens
    public Guide(String id, String title, String startUrl) {
        if (id == null || id.length() == 0) {
            throw new IllegalArgumentException("A guide needs an id");
        }
        if (startUrl == null || !(startUrl.startsWith("https://") || startUrl.startsWith("http://"))) {
            throw new IllegalArgumentException("A guide needs an http(s) start address, not " + startUrl);
        }
        this.id = id;
        this.title = title == null ? id : title;
        this.startUrl = startUrl;
    }

    /// Appends a step.
    ///
    /// #### Parameters
    ///
    /// - `step`: the step
    ///
    /// #### Returns
    ///
    /// this guide
    public Guide addStep(GuideStep step) {
        for (GuideStep s : steps) {
            if (s.getId().equals(step.getId())) {
                throw new IllegalArgumentException("Duplicate guide step id " + step.getId());
            }
            for (String name : step.getValueNames()) {
                if (s.getValueNames().contains(name)) {
                    throw new IllegalArgumentException("Two guide steps collect the value " + name);
                }
            }
        }
        Set<String> own = new HashSet<String>();
        for (String name : step.getValueNames()) {
            if (!own.add(name)) {
                throw new IllegalArgumentException("A guide step collects the value " + name + " twice");
            }
        }
        steps.add(step);
        return this;
    }

    /// Sets whether the application's tab is brought to the front when the guide ends. True by
    /// default.
    ///
    /// #### Parameters
    ///
    /// - `returnToApp`: true to switch back to the application
    ///
    /// #### Returns
    ///
    /// this guide
    public Guide setReturnToApp(boolean returnToApp) {
        this.returnToApp = returnToApp;
        return this;
    }

    /// Returns the guide id.
    ///
    /// #### Returns
    ///
    /// the id
    public String getId() {
        return id;
    }

    /// Returns the title.
    ///
    /// #### Returns
    ///
    /// the title
    public String getTitle() {
        return title;
    }

    /// Returns the address the guide's tab opens.
    ///
    /// #### Returns
    ///
    /// the start address
    public String getStartUrl() {
        return startUrl;
    }

    /// Returns whether the application's tab is brought to the front when the guide ends.
    ///
    /// #### Returns
    ///
    /// true to switch back to the application
    public boolean isReturnToApp() {
        return returnToApp;
    }

    /// Returns the steps.
    ///
    /// #### Returns
    ///
    /// a copy of the step list
    public List<GuideStep> getSteps() {
        return new ArrayList<GuideStep>(steps);
    }

    /// Serializes the guide.
    ///
    /// #### Returns
    ///
    /// the guide as JSON
    public String toJson() {
        return JSONParser.toJson(toMap());
    }

    Map<String, Object> toMap() {
        if (steps.isEmpty()) {
            throw new IllegalStateException("Guide " + id + " has no steps");
        }
        Map<String, Object> out = new LinkedHashMap<String, Object>();
        out.put("v", Integer.valueOf(1));
        out.put("id", id);
        out.put("title", title);
        out.put("start", startUrl);
        out.put("returnToApp", Boolean.valueOf(returnToApp));
        List<Object> list = new ArrayList<Object>(steps.size());
        for (GuideStep s : steps) {
            list.add(s.toMap());
        }
        out.put("steps", list);
        return out;
    }

    /// Reads a guide written by `toJson()`.
    ///
    /// #### Parameters
    ///
    /// - `json`: the guide as JSON
    ///
    /// #### Returns
    ///
    /// the guide
    ///
    /// #### Throws
    ///
    /// - `IOException`: when the text is not JSON
    /// - `IllegalArgumentException`: when the JSON is not a valid guide
    public static Guide fromJson(String json) throws IOException {
        Object root = JSONParser.parseStrict(json);
        if (!(root instanceof Map)) {
            throw new IllegalArgumentException("A guide must be a JSON object");
        }
        Map<?, ?> m = (Map<?, ?>) root;
        Guide g = new Guide(GuideStep.string(m.get("id")), GuideStep.string(m.get("title")),
                GuideStep.string(m.get("start")));
        Object rta = m.get("returnToApp");
        g.returnToApp = rta == null || Boolean.TRUE.equals(rta) || "true".equals(rta.toString());
        Object list = m.get("steps");
        if (list instanceof List) {
            for (Object s : (List<?>) list) {
                g.addStep(GuideStep.fromMap(s));
            }
        }
        if (g.steps.isEmpty()) {
            throw new IllegalArgumentException("Guide " + g.id + " has no steps");
        }
        return g;
    }
}
