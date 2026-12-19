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

import com.codename1.impl.ExtensionTransport;
import com.codename1.io.JSONParser;
import com.codename1.io.Log;
import com.codename1.system.Lifecycle;
import com.codename1.ui.Display;
import com.codename1.ui.Form;
import com.codename1.ui.Label;
import com.codename1.ui.layouts.BoxLayout;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/// The browser's extension APIs, for code running in an `ExtensionApplication`: storage, alarms,
/// the toolbar badge, notifications, context menus, tabs, host permissions and messaging. The
/// same calls work in Chrome, Edge and Firefox.
///
/// Every call blocks the calling thread until the browser answers, which takes a few
/// milliseconds; on the JavaScript port only the calling Java thread waits. Outside an extension
/// every call is a safe no-op: reads answer null, false or an empty list.
public final class Extension {
    private static final java.util.Random RANDOM = new java.util.Random();
    /// The background: no display, started for an event.
    public static final String CONTEXT_BACKGROUND = "background";

    /// The toolbar popup.
    public static final String CONTEXT_POPUP = "popup";

    /// The options page.
    public static final String CONTEXT_OPTIONS = "options";

    /// The side panel, or Firefox's sidebar.
    public static final String CONTEXT_SIDE_PANEL = "sidepanel";

    /// A web application tab paired with the extension; see `BrowserExtension`.
    public static final String CONTEXT_APP = "app";

    private static final ExtensionStorage LOCAL = new ExtensionStorage("local");
    private static final ExtensionStorage SYNC = new ExtensionStorage("sync");
    private static String context;
    private static boolean contextKnown;

    private Extension() {
    }

    /// Returns where this code runs: one of the `CONTEXT_` constants, or null outside an
    /// extension.
    ///
    /// #### Returns
    ///
    /// the context, or null
    public static String getContext() {
        synchronized (LOCAL) {
            if (!contextKnown) {
                ExtensionTransport t = ExtensionTransport.get();
                context = t == null ? null : t.call("context", null);
                contextKnown = t != null;
            }
            return context;
        }
    }

    /// Returns true when this code runs inside the extension itself: the background or one of
    /// its pages.
    ///
    /// #### Returns
    ///
    /// true inside the extension
    public static boolean isExtension() {
        String c = getContext();
        return c != null && !CONTEXT_APP.equals(c);
    }

    /// Returns the storage kept on this device.
    ///
    /// #### Returns
    ///
    /// local storage
    public static ExtensionStorage storage() {
        return LOCAL;
    }

    /// Returns the storage the browser syncs across the user's devices.
    ///
    /// #### Returns
    ///
    /// sync storage
    public static ExtensionStorage syncStorage() {
        return SYNC;
    }

    /// Schedules `ExtensionApplication.onAlarm(String)`. Alarms survive the background being
    /// stopped; that is what they are for. Browsers enforce a minimum of about 30 seconds.
    ///
    /// #### Parameters
    ///
    /// - `name`: the alarm's name; setting an existing name replaces it
    /// - `delayMinutes`: minutes until it first goes off
    /// - `periodMinutes`: minutes between later firings, or 0 for once
    public static void setAlarm(String name, double delayMinutes, double periodMinutes) {
        Map<String, Object> a = args();
        a.put("name", name);
        a.put("delay", Double.valueOf(delayMinutes));
        a.put("period", Double.valueOf(periodMinutes));
        api("alarm.set", a);
    }

    /// Cancels an alarm.
    ///
    /// #### Parameters
    ///
    /// - `name`: the alarm's name
    public static void cancelAlarm(String name) {
        Map<String, Object> a = args();
        a.put("name", name);
        api("alarm.cancel", a);
    }

    /// Sets the toolbar badge.
    ///
    /// #### Parameters
    ///
    /// - `text`: a few characters, or null or empty to clear it
    /// - `color`: the background, as `0xRRGGBB`
    public static void setBadge(String text, int color) {
        Map<String, Object> a = args();
        a.put("text", text == null ? "" : text);
        a.put("color", BrowserExtension.hexColor(color));
        api("badge", a);
    }

    /// Shows a system notification. A click calls
    /// `ExtensionApplication.onNotificationClicked(String)`.
    ///
    /// #### Parameters
    ///
    /// - `id`: the notification's id; reusing one replaces it
    /// - `title`: the title
    /// - `message`: the body
    public static void notify(String id, String title, String message) {
        Map<String, Object> a = args();
        a.put("id", id);
        a.put("title", title);
        a.put("message", message);
        api("notify", a);
    }

    /// Adds an item to the browser's context menu. Menus persist until removed, so add them from
    /// `ExtensionApplication.onInstalled(String)`.
    ///
    /// #### Parameters
    ///
    /// - `id`: the item's id, passed to `ExtensionApplication.onContextMenu(String, BrowserTab, String)`
    /// - `title`: the label; `%s` is replaced with the selected text
    /// - `contexts`: where it shows, comma separated: `page`, `selection`, `link`, `image`,
    ///   `editable` or `all`
    public static void addContextMenu(String id, String title, String contexts) {
        Map<String, Object> a = args();
        a.put("id", id);
        a.put("title", title);
        a.put("contexts", contexts == null ? "page" : contexts);
        api("menu.add", a);
    }

    /// Removes a context menu item.
    ///
    /// #### Parameters
    ///
    /// - `id`: the item's id
    public static void removeContextMenu(String id) {
        Map<String, Object> a = args();
        a.put("id", id);
        api("menu.remove", a);
    }

    /// Returns the selected tab of the focused window.
    ///
    /// #### Returns
    ///
    /// the tab, or null
    public static BrowserTab getActiveTab() {
        return BrowserTab.fromMap(api("tabs.active", args()));
    }

    /// Returns every open tab.
    ///
    /// #### Returns
    ///
    /// the tabs
    public static List<BrowserTab> getTabs() {
        Object o = api("tabs.all", args());
        if (!(o instanceof List)) {
            return Collections.emptyList();
        }
        List<BrowserTab> out = new ArrayList<BrowserTab>();
        for (Object t : (List<?>) o) {
            BrowserTab tab = BrowserTab.fromMap(t);
            if (tab != null) {
                out.add(tab);
            }
        }
        return out;
    }

    /// Opens a tab.
    ///
    /// #### Parameters
    ///
    /// - `url`: the address
    /// - `active`: true to select it
    ///
    /// #### Returns
    ///
    /// the new tab, or null
    public static BrowserTab openTab(String url, boolean active) {
        Map<String, Object> a = args();
        a.put("url", url);
        a.put("active", Boolean.valueOf(active));
        return BrowserTab.fromMap(api("tabs.open", a));
    }

    /// Selects a tab and focuses its window.
    ///
    /// #### Parameters
    ///
    /// - `tabId`: the tab
    public static void focusTab(int tabId) {
        Map<String, Object> a = args();
        a.put("tabId", Integer.valueOf(tabId));
        api("tabs.focus", a);
    }

    /// Closes a tab.
    ///
    /// #### Parameters
    ///
    /// - `tabId`: the tab
    public static void closeTab(int tabId) {
        Map<String, Object> a = args();
        a.put("tabId", Integer.valueOf(tabId));
        api("tabs.close", a);
    }

    /// Returns true when the extension may run on sites matching a pattern.
    ///
    /// #### Parameters
    ///
    /// - `pattern`: a match pattern, such as `https://example.com/*`
    ///
    /// #### Returns
    ///
    /// true when granted
    public static boolean hasHostPermission(String pattern) {
        Map<String, Object> a = args();
        a.put("origin", pattern);
        return Boolean.TRUE.equals(api("permissions.has", a));
    }

    /// Asks the user to let the extension run on sites matching a pattern. The pattern must be
    /// declared in `@WebExtension(optionalHosts=...)`. Browsers accept this only while handling a
    /// user action in one of the extension's pages, such as a button press in the popup.
    ///
    /// #### Parameters
    ///
    /// - `pattern`: a match pattern
    ///
    /// #### Returns
    ///
    /// true when the user granted it
    public static boolean requestHostPermission(String pattern) {
        Map<String, Object> a = args();
        a.put("origin", pattern);
        return Boolean.TRUE.equals(api("permissions.request", a));
    }

    /// Sends a message to the other parts of the extension: from a page to the background, or
    /// from the background to the open pages. The receiver gets
    /// `ExtensionApplication.onMessage(ExtensionMessage)`.
    ///
    /// #### Parameters
    ///
    /// - `type`: the message type
    /// - `data`: a JSON-shaped payload, or null
    ///
    /// #### Returns
    ///
    /// the receiver's reply, or null when nobody answered within 10 seconds
    ///
    /// The call waits for the reply. A handler that sends to a side whose own handler sends back
    /// and waits would hold both until the deadline; use `post(String, Map)` for a notification
    /// that needs no answer.
    public static Object send(String type, Map<String, Object> data) {
        Map<String, Object> a = args();
        a.put("type", type);
        a.put("data", data);
        return api("send", a);
    }

    /// Sends a message like `send(String, Map)` without waiting for a reply, so it is safe from
    /// inside `ExtensionApplication.onMessage(ExtensionMessage)`. The receiver's reply, if any,
    /// is discarded.
    ///
    /// #### Parameters
    ///
    /// - `type`: the message type
    /// - `data`: a JSON-shaped payload, or null
    public static void post(String type, Map<String, Object> data) {
        Map<String, Object> a = args();
        a.put("type", type);
        a.put("data", data);
        api("post", a);
    }

    /// Sends a message to the paired web application's open tabs, where it reaches the listener
    /// set with `BrowserExtension.setMessageListener(BrowserExtension.MessageListener)`.
    ///
    /// #### Parameters
    ///
    /// - `type`: the message type
    /// - `data`: a JSON-shaped payload, or null
    ///
    /// #### Returns
    ///
    /// true when an application tab received it
    public static boolean sendToApp(String type, Map<String, Object> data) {
        Map<String, Object> a = args();
        a.put("type", type);
        a.put("data", data);
        return Boolean.TRUE.equals(api("sendToApp", a));
    }

    /// Opens the extension's options page.
    public static void openOptionsPage() {
        api("openOptions", args());
    }

    /// Closes the popup, the page this is called from. Does nothing elsewhere.
    public static void closePopup() {
        api("closePopup", args());
    }

    /// Runs the background: delivers browser events to the application until there are none
    /// left. Called by the platform's launcher, never by application code.
    ///
    /// #### Parameters
    ///
    /// - `app`: the application
    public static void runBackground(ExtensionApplication app) {
        ExtensionTransport t = ExtensionTransport.get();
        if (t == null) {
            return;
        }
        while (true) {
            String event = t.call("next", null);
            if (event == null) {
                return;
            }
            dispatch(app, event);
        }
    }

    /// Returns the lifecycle a page of the extension runs: it shows the form the matching
    /// factory creates and delivers browser events on the EDT. Called by the platform's launcher.
    ///
    /// #### Parameters
    ///
    /// - `app`: the application
    ///
    /// #### Returns
    ///
    /// the page lifecycle
    public static Lifecycle createPageLifecycle(ExtensionApplication app) {
        return new PageLifecycle(app);
    }

    static Object api(String method, Map<String, Object> args) {
        ExtensionTransport t = ExtensionTransport.get();
        if (t == null) {
            return null;
        }
        args.put("method", method);
        String answer = t.call("api", JSONParser.toJson(args));
        if (answer == null) {
            return null;
        }
        Object parsed;
        try {
            parsed = JSONParser.parseStrict(answer);
        } catch (Exception e) {
            return null;
        }
        Map<?, ?> m = Json.map(parsed);
        if (m == null) {
            return null;
        }
        Object error = m.get("error");
        if (error instanceof String) {
            throw new ExtensionException((String) error);
        }
        return m.get("value");
    }

    private static Map<String, Object> args() {
        return new LinkedHashMap<String, Object>();
    }

    /// Hands one browser event to the application. Package visible for the tests.
    static void dispatch(ExtensionApplication app, String json) {
        Map<?, ?> m;
        try {
            m = Json.map(JSONParser.parseStrict(json));
        } catch (Exception e) {
            // The runtime writes these events itself; one that does not parse is dropped,
            // never allowed to stop the events after it.
            Log.e(e);
            return;
        }
        if (m == null) {
            return;
        }
        String event = Json.string(m.get("event"));
        if (event == null) {
            return;
        }
        ExtensionMessage message = null;
        try {
            if ("installed".equals(event)) {
                app.onInstalled(Json.string(m.get("reason")));
            } else if ("startup".equals(event)) {
                app.onStartup();
            } else if ("alarm".equals(event)) {
                app.onAlarm(Json.string(m.get("name")));
            } else if ("command".equals(event)) {
                app.onCommand(Json.string(m.get("name")));
            } else if ("menu".equals(event)) {
                app.onContextMenu(Json.string(m.get("id")), BrowserTab.fromMap(m.get("tab")),
                        Json.string(m.get("selection")));
            } else if ("notificationClicked".equals(event)) {
                app.onNotificationClicked(Json.string(m.get("id")));
            } else if ("message".equals(event)) {
                message = new ExtensionMessage(Json.string(m.get("type")), copy(m.get("data")),
                        Json.string(m.get("source")), BrowserTab.fromMap(m.get("tab")),
                        Json.string(m.get("replyId")));
                app.onMessage(message);
            } else if ("page".equals(event)) {
                PageEvent pe = PageEvent.fromMap(m);
                if (pe != null) {
                    app.onPageEvent(pe);
                }
            } else if ("guide".equals(event)) {
                dispatchGuide(app, m);
            }
        } catch (Throwable t) {
            // One failing callback must not end the event loop, which would leave the
            // background deaf until the browser restarts it. No Log here: the background has
            // no display, and Log reaches for one.
            System.out.println("Extension callback for " + event + " failed: " + t);
            t.printStackTrace();
        } finally {
            if (message != null) {
                message.finish();
            }
        }
    }

    private static void dispatchGuide(ExtensionApplication app, Map<?, ?> m) {
        String type = Json.string(m.get("type"));
        String session = Json.string(m.get("session"));
        if (type == null || session == null) {
            return;
        }
        if ("guide.step".equals(type)) {
            app.onGuideStep(session, Json.integer(m.get("step"), 0));
        } else if ("guide.complete".equals(type)) {
            Map<String, String> values = new LinkedHashMap<String, String>();
            Object v = m.get("values");
            if (v instanceof Map) {
                for (Object e : ((Map<?, ?>) v).entrySet()) {
                    Map.Entry<?, ?> en = (Map.Entry<?, ?>) e;
                    if (en.getKey() instanceof String && en.getValue() instanceof String) {
                        values.put((String) en.getKey(), (String) en.getValue());
                    }
                }
            }
            app.onGuideComplete(session, values);
        } else if ("guide.cancelled".equals(type)) {
            String reason = Json.string(m.get("reason"));
            app.onGuideCancelled(session, reason == null ? "cancelled" : reason);
        }
    }

    /// Starts a guide from the extension itself: it opens the guide's start page in a new tab
    /// and walks the user through its steps there. Progress and the outcome arrive as
    /// `ExtensionApplication.onGuideStep`, `onGuideComplete` and `onGuideCancelled`, which keep
    /// working across a restart of the background, so keep what the outcome is for in
    /// `storage()` under the session id rather than in a field. The guide's start page must
    /// match the `hosts` (or `guideHosts`) build hint.
    ///
    /// #### Parameters
    ///
    /// - `guide`: the guide to run
    ///
    /// #### Returns
    ///
    /// the session id the callbacks name
    public static String startGuide(Guide guide) {
        if (guide == null) {
            throw new IllegalArgumentException("A guide is required");
        }
        String session = "x" + Long.toString(System.currentTimeMillis(), 36) + "-"
                + Long.toString(RANDOM.nextLong() & Long.MAX_VALUE, 36);
        Map<String, Object> a = new LinkedHashMap<String, Object>();
        a.put("session", session);
        a.put("guide", guide.toMap());
        api("guide.start", a);
        return session;
    }

    /// Ends a guide started with `startGuide`; `onGuideCancelled` follows with reason `app`.
    ///
    /// #### Parameters
    ///
    /// - `session`: the session id `startGuide` answered
    public static void cancelGuide(String session) {
        Map<String, Object> a = new LinkedHashMap<String, Object>();
        a.put("session", session);
        api("guide.cancel", a);
    }

    @SuppressWarnings("unchecked")
    static Map<String, Object> copy(Object o) {
        Map<String, Object> out = new LinkedHashMap<String, Object>();
        Map<?, ?> m = Json.map(o);
        if (m != null) {
            for (Map.Entry<?, ?> e : m.entrySet()) {
                if (e.getKey() instanceof String) {
                    out.put((String) e.getKey(), e.getValue());
                }
            }
        }
        return out;
    }

    /// The lifecycle of one of the extension's pages.
    static final class PageLifecycle extends Lifecycle {
        private final ExtensionApplication app;

        PageLifecycle(ExtensionApplication app) {
            this.app = app;
        }

        @Override
        protected String getThemeName() {
            return app.themeName();
        }

        @Override
        public void runApp() {
            String c = getContext();
            Form f = null;
            if (CONTEXT_POPUP.equals(c)) {
                f = app.createPopup();
            } else if (CONTEXT_OPTIONS.equals(c)) {
                f = app.createOptions();
            } else if (CONTEXT_SIDE_PANEL.equals(c)) {
                f = app.createSidePanel();
            }
            if (f == null) {
                f = new Form(BoxLayout.y());
                f.add(new Label("This extension has no " + c + " page."));
            }
            f.show();
            startEvents();
        }

        private void startEvents() {
            final ExtensionTransport t = ExtensionTransport.get();
            if (t == null) {
                return;
            }
            Thread th = new Thread(new Runnable() {
                @Override
                public void run() {
                    while (true) {
                        final String event = t.call("next", null);
                        if (event == null) {
                            return;
                        }
                        Display.getInstance().callSerially(new Runnable() {
                            @Override
                            public void run() {
                                dispatch(app, event);
                            }
                        });
                    }
                }
            }, "cn1-extension-events");
            th.setDaemon(true);
            th.start();
        }
    }
}
