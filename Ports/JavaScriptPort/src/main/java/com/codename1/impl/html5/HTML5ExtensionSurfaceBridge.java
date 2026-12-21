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
package com.codename1.impl.html5;

import com.codename1.extension.BrowserExtension;
import com.codename1.io.JSONParser;
import com.codename1.surfaces.spi.SurfaceBridge;
import com.codename1.util.Base64;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Random;

/// Renders `com.codename1.surfaces` in the companion browser extension. A published widget
/// timeline and a running live activity are sent to the extension, which keeps them and shows them
/// in its popup while the application's tabs are closed. Without the extension the browser has no
/// surface to show them on, and the bridge reports both features unsupported.
final class HTML5ExtensionSurfaceBridge implements SurfaceBridge {
    private int activityCounter;
    // Two tabs of the application share the extension's store; the clock and a per-page counter
    // alone collide when both start an activity in the same millisecond.
    private final Random random = new Random();

    @Override
    public boolean areWidgetsSupported() {
        return BrowserExtension.isInstalled();
    }

    @Override
    public boolean isLiveActivitySupported() {
        return BrowserExtension.isInstalled();
    }

    @Override
    public void registerWidgetKind(String kindJson) {
        Map<String, Object> m = message("surface.kind");
        m.put("kind", JSONParser.rawJson(kindJson));
        post(m);
    }

    @Override
    public void publishWidgetTimeline(String kindId, String timelineJson, Map<String, byte[]> images) {
        Map<String, Object> m = message("surface.timeline");
        m.put("kind", kindId);
        m.put("timeline", JSONParser.rawJson(timelineJson));
        m.put("images", encode(images));
        post(m);
    }

    @Override
    public void reloadWidgets(String kindId) {
        // The popup renders from what was published each time it opens.
    }

    @Override
    public int getInstalledWidgetCount(String kindId) {
        return BrowserExtension.isInstalled() ? 1 : 0;
    }

    @Override
    // The id is returned before the extension stores the activity, as on every other port: the
    // start is fire-and-forget there too, and waiting for an acknowledgement would block the EDT
    // or change the SurfaceBridge contract. A rejected write is reported in the extension.
    public String startLiveActivity(String descriptorJson, Map<String, byte[]> images) {
        if (!BrowserExtension.isInstalled()) {
            return null;
        }
        String id;
        synchronized (this) {
            activityCounter++;
            id = "la" + System.currentTimeMillis() + "-" + activityCounter + "-"
                    + (random.nextInt() & 0x7fffffff);
        }
        Map<String, Object> m = message("surface.activity.start");
        m.put("id", id);
        m.put("activity", JSONParser.rawJson(descriptorJson));
        m.put("images", encode(images));
        post(m);
        return id;
    }

    @Override
    public void updateLiveActivity(String activityId, String stateJson) {
        Map<String, Object> m = message("surface.activity.update");
        m.put("id", activityId);
        m.put("state", JSONParser.rawJson(stateJson));
        post(m);
    }

    @Override
    public void endLiveActivity(String activityId, String finalStateJson, boolean dismissImmediately) {
        Map<String, Object> m = message("surface.activity.end");
        m.put("id", activityId);
        if (finalStateJson != null) {
            m.put("state", JSONParser.rawJson(finalStateJson));
        }
        m.put("dismiss", Boolean.valueOf(dismissImmediately));
        post(m);
    }

    private static Map<String, Object> message(String type) {
        Map<String, Object> m = new LinkedHashMap<String, Object>();
        m.put("type", type);
        return m;
    }

    private static Map<String, Object> encode(Map<String, byte[]> images) {
        Map<String, Object> out = new LinkedHashMap<String, Object>();
        if (images != null) {
            for (Map.Entry<String, byte[]> e : images.entrySet()) {
                out.put(e.getKey(), Base64.encodeNoNewline(e.getValue()));
            }
        }
        return out;
    }

    private static void post(Map<String, Object> m) {
        if (BrowserExtension.isInstalled()) {
            HTML5ExtensionBridge.getInstance().post(JSONParser.toJson(m));
        }
    }
}
