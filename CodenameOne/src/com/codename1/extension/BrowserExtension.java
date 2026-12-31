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
import com.codename1.surfaces.Surfaces;
import com.codename1.ui.Display;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.Set;

/// The application's side of its companion browser extension. See the package documentation for
/// what the extension offers and how it is built.
///
/// Every method is safe to call on any platform: without an extension `isInstalled()` answers
/// false, `setBadge(String, int)` does nothing, and `startGuide(Guide, GuideListener)` cancels the
/// session at once with the reason `unavailable`.
public final class BrowserExtension {
    private static final long NEGATIVE_PROBE_MILLIS = 3000;

    private static String version;
    private static long lastProbe;
    private static int sessionCounter;
    private static boolean probing;
    private static GuideListener recoveryListener;
    // Matches MAX_OUTCOMES in the extension's background.js.
    private static final int MAX_HELD_OUTCOMES = 200;
    private static MessageListener messageListener;
    private static final List<Map<?, ?>> RECOVERED = new ArrayList<Map<?, ?>>();
    private static final Set<String> ISSUED = new HashSet<String>();
    // Sessions the application cancelled itself, whose completion may still be on its way.
    private static final Set<String> APP_CANCELLED = new HashSet<String>();
    private static final Set<String> RECOVERED_IDS = new HashSet<String>();
    private static final Random RANDOM = new Random();
    private static final Map<String, GuideSession> SESSIONS = new HashMap<String, GuideSession>();

    private BrowserExtension() {
    }

    /// Returns true when the companion extension is installed in this browser and answers the
    /// application. The first call may wait briefly for the extension; a positive answer is
    /// remembered, a negative one is asked again after a few seconds, so an application can offer
    /// to install the extension and notice once the user has.
    ///
    /// #### Returns
    ///
    /// true when the extension answers
    public static boolean isInstalled() {
        return getVersion() != null;
    }

    /// Returns the version of the installed extension.
    ///
    /// #### Returns
    ///
    /// the version, or null when no extension answers
    public static String getVersion() {
        ExtensionTransport b = bridgeInternal();
        if (b == null) {
            return null;
        }
        synchronized (SESSIONS) {
            if (version != null) {
                return version;
            }
            long now = System.currentTimeMillis();
            if (probing || lastProbe != 0 && now - lastProbe < NEGATIVE_PROBE_MILLIS) {
                return null;
            }
            boolean recheck = lastProbe != 0;
            lastProbe = now;
            // A probe waits for an answer that never comes when nothing is installed. Asked
            // again on the EDT, say from a timer, that would stall the UI every few seconds, so
            // a recheck there runs in the background and a later call sees its answer.
            if (recheck && Display.isInitialized() && Display.getInstance().isEdt()) {
                probing = true;
                final ExtensionTransport probeBridge = b;
                new Thread(new Runnable() {
                    @Override
                    public void run() {
                        probe(probeBridge);
                    }
                }, "cn1-extension-probe").start();
                return null;
            }
            probing = true;
        }
        return probe(b);
    }

    private static String probe(ExtensionTransport b) {
        String v = null;
        try {
            v = b.call("probe", null);
        } finally {
            synchronized (SESSIONS) {
                probing = false;
            }
        }
        synchronized (SESSIONS) {
            // The transport may have been replaced meanwhile; an answer about the old one is dropped.
            if (v == null || b != bridgeInternal()) { //NOPMD CompareObjectsWithEquals - identity of the bridge is the question
                return null;
            }
            version = v; // NOPMD LateCallback - both are the version that is installed
        }
        return v;
    }

    /// Sets the text of the extension's toolbar badge. The badge stays after the application's
    /// tabs close. Browsers show about four characters.
    ///
    /// #### Parameters
    ///
    /// - `text`: the text, or null or empty to clear the badge
    /// - `color`: the badge color as `0xRRGGBB`
    public static void setBadge(String text, int color) {
        Map<String, Object> m = message("badge");
        m.put("text", text == null ? "" : text);
        m.put("color", hexColor(color));
        post(m);
    }

    /// Receives the messages the extension sends with `Extension.sendToApp(String, Map)`.
    public interface MessageListener {
        /// Called on the EDT for each message.
        ///
        /// #### Parameters
        ///
        /// - `type`: the message type
        /// - `data`: the payload, never null
        void messageReceived(String type, Map<String, Object> data);
    }

    /// Sets the listener for messages from the extension. Messages that arrive while no listener
    /// is set are dropped.
    ///
    /// #### Parameters
    ///
    /// - `listener`: the listener, or null
    public static void setMessageListener(MessageListener listener) {
        synchronized (SESSIONS) {
            messageListener = listener;
        }
    }

    /// Sends a message to the extension's background, where it reaches
    /// `ExtensionApplication.onMessage(ExtensionMessage)` with the source
    /// `ExtensionMessage.SOURCE_APP`. Nothing happens when no extension is installed.
    ///
    /// #### Parameters
    ///
    /// - `type`: the message type
    /// - `data`: a JSON-shaped payload, or null
    public static void send(String type, Map<String, Object> data) {
        Map<String, Object> m = message("app.message");
        m.put("messageType", type);
        m.put("data", data);
        post(m);
    }

    /// Starts a guide in a new tab. The listener hears about progress and the outcome on the EDT.
    ///
    /// #### Parameters
    ///
    /// - `guide`: the guide
    /// - `listener`: the listener
    ///
    /// #### Returns
    ///
    /// the session, which can be cancelled
    public static GuideSession startGuide(Guide guide, GuideListener listener) {
        if (guide == null || listener == null) {
            throw new IllegalArgumentException("A guide and a listener are required");
        }
        Map<String, Object> body = guide.toMap();
        String id;
        synchronized (SESSIONS) {
            sessionCounter++;
            // Not a counter, so a script on the page cannot simply guess another session's id.
            id = "g" + (RANDOM.nextLong() & Long.MAX_VALUE) + "-" + sessionCounter;
        }
        synchronized (SESSIONS) {
            ISSUED.add(id);
        }
        GuideSession session = new GuideSession(id, guide, listener);
        ExtensionTransport b = bridgeInternal();
        if (b == null || !isInstalled()) {
            endLater(session, "unavailable");
            return session;
        }
        synchronized (SESSIONS) {
            SESSIONS.put(id, session);
        }
        // No deadline: a guide runs as long as the user takes, so a timeout cannot tell a slow
        // user from a lost start. A start the extension cannot honour is answered with
        // guide.cancelled, and cancel() always ends the session here.
        Map<String, Object> m = message("guide.start");
        m.put("session", id);
        m.put("guide", body);
        b.call("post", JSONParser.toJson(m));
        return session;
    }

    static void cancelGuide(GuideSession session) {
        Map<String, Object> m = message("guide.cancel");
        m.put("session", session.getId());
        post(m);
        synchronized (SESSIONS) {
            if (SESSIONS.remove(session.getId()) == null) {
                return;
            }
            APP_CANCELLED.add(session.getId());
        }
        endLater(session, "app");
    }

    /// Framework/port entry point: delivers a message the extension sent. Ports call it on any
    /// thread; the work happens on the EDT. Unknown message types are ignored, so an older
    /// application keeps working with a newer extension.
    ///
    /// #### Parameters
    ///
    /// - `json`: the message, a JSON object with a `type` member
    public static void dispatchMessage(final String json) {
        final Map<?, ?> m;
        if (json == null) {
            return;
        }
        Object root;
        try {
            root = JSONParser.parseStrict(json);
        } catch (Exception e) {
            Log.p("Ignoring a malformed browser extension message: " + e);
            return;
        }
        // The cast stays outside the try: on iOS a failed cast does not throw, so only the instanceof guard protects it.
        if (!(root instanceof Map)) {
            return;
        }
        m = (Map<?, ?>) root;
        if (Display.isInitialized() && !Display.getInstance().isEdt()) {
            Display.getInstance().callSerially(new Runnable() {
                @Override
                public void run() {
                    handle(m);
                }
            });
        } else {
            handle(m);
        }
    }

    private static void handle(Map<?, ?> m) {
        String type = GuideStep.string(m.get("type"));
        if ("ready".equals(type)) {
            String v = GuideStep.string(m.get("version"));
            if (v != null) {
                synchronized (SESSIONS) {
                    version = v;
                }
            }
            return;
        }
        if ("ext.message".equals(type)) {
            MessageListener l;
            synchronized (SESSIONS) {
                l = messageListener;
            }
            if (l != null) {
                l.messageReceived(GuideStep.string(m.get("messageType")), Extension.copy(m.get("data")));
            }
            return;
        }
        if ("surface.action".equals(type)) {
            Map<String, Object> params = new LinkedHashMap<String, Object>();
            Object p = m.get("params");
            if (p instanceof Map) {
                for (Map.Entry<?, ?> e : ((Map<?, ?>) p).entrySet()) {
                    params.put(String.valueOf(e.getKey()), e.getValue());
                }
            }
            Surfaces.dispatchAction(GuideStep.string(m.get("source")), GuideStep.string(m.get("action")), params);
            return;
        }
        if (type == null || !type.startsWith("guide.")) {
            return;
        }
        String id = GuideStep.string(m.get("session"));
        GuideSession session;
        synchronized (SESSIONS) {
            session = id == null ? null : SESSIONS.get(id);
            if (session != null && !"guide.step".equals(type)) {
                SESSIONS.remove(id);
            }
        }
        if (session == null) {
            boolean thisRun;
            boolean crossedCancel;
            synchronized (SESSIONS) {
                thisRun = id != null && ISSUED.contains(id);
                crossedCancel = id != null && APP_CANCELLED.remove(id) && "guide.complete".equals(type);
            }
            // A late outcome of a session this run started and already ended is not an earlier
            // run's result, so only those go to the recovery listener -- with one exception. The
            // extension's commit decides the outcome: a Send it committed before the app's cancel
            // arrived is the result, though cancel() already reported cancellation here, so that
            // completion is handed to the recovery listener rather than dropped. Only the first
            // message after the cancel can be it: the worker answers a cancel it could act on
            // with nothing, and one that crossed a Send with that completion.
            if (id != null && (!thisRun || crossedCancel) && !"guide.step".equals(type)) {
                recover(id, m);
            }
            return;
        }
        if ("guide.step".equals(type)) {
            int step = GuideStep.integer(m.get("step"));
            session.setStep(step);
            try {
                session.getListener().stepChanged(session, step);
            } catch (RuntimeException e) {
                Log.e(e);
            }
        } else if ("guide.complete".equals(type)) {
            end(session, GuideSession.STATE_COMPLETED, valuesOf(m), null);
        } else {
            String reason = GuideStep.string(m.get("reason"));
            end(session, GuideSession.STATE_CANCELLED, null, reason == null ? "user" : reason);
        }
    }

    /// Sets the listener for guide outcomes that belong to no session of this run: a guide
    /// finished while the application's tab was closed, and the extension delivered the result
    /// when the application opened again. The session it receives has the original id and no
    /// guide. Outcomes that arrive before a listener is set are held for it.
    ///
    /// #### Parameters
    ///
    /// - `listener`: the listener, or null to hold outcomes again
    public static void setRecoveryListener(GuideListener listener) {
        List<Map<?, ?>> held;
        synchronized (SESSIONS) {
            recoveryListener = listener;
            if (listener == null || RECOVERED.isEmpty()) {
                return;
            }
            held = new ArrayList<Map<?, ?>>(RECOVERED);
            RECOVERED.clear();
            // Held outcomes were counted when they arrived; let their delivery through.
            for (Map<?, ?> m : held) {
                RECOVERED_IDS.remove(GuideStep.string(m.get("session")));
            }
        }
        final List<Map<?, ?>> drain = held;
        Runnable deliver = new Runnable() {
            @Override
            public void run() {
                for (Map<?, ?> m : drain) {
                    recover(GuideStep.string(m.get("session")), m);
                }
            }
        };
        // Listeners run on the EDT, whichever thread sets the listener.
        if (Display.isInitialized() && !Display.getInstance().isEdt()) {
            Display.getInstance().callSerially(deliver);
        } else {
            deliver.run();
        }
    }

    private static void recover(String id, Map<?, ?> m) {
        GuideListener l;
        synchronized (SESSIONS) {
            // One outcome per session: the extension may deliver an ending twice when storage
            // failed to drop it, and the listener must not act on the same values again.
            if (!RECOVERED_IDS.add(id)) {
                return;
            }
            l = recoveryListener;
            if (l == null) {
                // Bounded by what the extension holds for a closed app (MAX_OUTCOMES in
                // background.js, one per session), so a page that never sets a listener cannot
                // grow without limit. Past the bound the outcome is not marked seen, so a later
                // delivery of it is not mistaken for a duplicate. The extension drops an outcome
                // once a tab of the application receives it, not once Java holds it: an outcome
                // past this bound is logged and lost. Reaching it takes 200 guides finished
                // while the application was closed and never asked about.
                if (RECOVERED.size() < MAX_HELD_OUTCOMES) {
                    RECOVERED.add(m);
                } else {
                    RECOVERED_IDS.remove(id);
                    Log.p("BrowserExtension: no recovery listener and " + MAX_HELD_OUTCOMES
                            + " outcomes already held; the outcome of guide " + id + " is dropped", Log.WARNING);
                }
                return;
            }
        }
        GuideSession session = new GuideSession(id, null, l);
        if ("guide.complete".equals(GuideStep.string(m.get("type")))) {
            end(session, GuideSession.STATE_COMPLETED, valuesOf(m), null);
        } else {
            String reason = GuideStep.string(m.get("reason"));
            end(session, GuideSession.STATE_CANCELLED, null, reason == null ? "user" : reason);
        }
    }

    private static Map<String, String> valuesOf(Map<?, ?> m) {
        Map<String, String> values = new LinkedHashMap<String, String>();
        Object v = m.get("values");
        if (v instanceof Map) {
            for (Map.Entry<?, ?> e : ((Map<?, ?>) v).entrySet()) {
                values.put(String.valueOf(e.getKey()), e.getValue() == null ? "" : String.valueOf(e.getValue()));
            }
        }
        return values;
    }

    private static void end(GuideSession session, int state, Map<String, String> values, String reason) {
        // A deferred cancel can meet a completion delivered in between; the first one wins.
        synchronized (SESSIONS) {
            if (session.getState() != GuideSession.STATE_RUNNING) {
                return;
            }
            session.setState(state);
        }
        try {
            if (state == GuideSession.STATE_COMPLETED) {
                session.getListener().completed(session, values);
            } else {
                session.getListener().cancelled(session, reason);
            }
        } catch (RuntimeException e) {
            Log.e(e);
        }
    }

    /// Forgets the cached extension version and ends every running session, as when the
    /// transport changes. For the tests, which install their own `ExtensionTransport`.
    static void reset() {
        List<GuideSession> dropped;
        synchronized (SESSIONS) {
            version = null;
            lastProbe = 0;
            probing = false;
            dropped = new ArrayList<GuideSession>(SESSIONS.values());
            SESSIONS.clear();
            APP_CANCELLED.clear();
        }
        // A session the old bridge was running can no longer finish; tell its listener so.
        for (GuideSession s : dropped) {
            endLater(s, "unavailable");
        }
    }

    /// Cancels a session from outside the message path, on the EDT and after the caller returns,
    /// as the listener contract promises. Without a display (unit tests) it ends at once.
    private static void endLater(final GuideSession session, final String reason) {
        if (!Display.isInitialized()) {
            end(session, GuideSession.STATE_CANCELLED, null, reason);
            return;
        }
        Display.getInstance().callSerially(new Runnable() {
            @Override
            public void run() {
                end(session, GuideSession.STATE_CANCELLED, null, reason);
            }
        });
    }

    private static Map<String, Object> message(String type) {
        Map<String, Object> m = new LinkedHashMap<String, Object>();
        m.put("type", type);
        return m;
    }

    private static void post(Map<String, Object> m) {
        ExtensionTransport b = bridgeInternal();
        if (b != null) {
            b.call("post", JSONParser.toJson(m));
        }
    }

    static String hexColor(int color) {
        String hex = Integer.toHexString(color & 0xffffff);
        StringBuilder sb = new StringBuilder("#");
        for (int i = hex.length(); i < 6; i++) {
            sb.append('0');
        }
        return sb.append(hex).toString();
    }

    private static ExtensionTransport bridgeInternal() {
        return ExtensionTransport.get();
    }
}
