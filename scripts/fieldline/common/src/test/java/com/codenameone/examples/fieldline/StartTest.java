/*
 * Copyright (c) 2026, Codename One and/or its affiliates.
 *
 * Permission is hereby granted, free of charge, to any person obtaining a copy
 * of this software and associated documentation files (the "Software"), to
 * deal in the Software without restriction, including without limitation the
 * rights to use, copy, modify, merge, publish, distribute, sublicense, and/or
 * sell copies of the Software, and to permit persons to whom the Software is
 * furnished to do so.
 *
 * THE SOFTWARE IS PROVIDED "AS IS", WITHOUT WARRANTY OF ANY KIND, EXPRESS OR
 * IMPLIED, INCLUDING BUT NOT LIMITED TO THE WARRANTIES OF MERCHANTABILITY,
 * FITNESS FOR A PARTICULAR PURPOSE AND NONINFRINGEMENT. IN NO EVENT SHALL THE
 * AUTHORS OR COPYRIGHT HOLDERS BE LIABLE FOR ANY CLAIM, DAMAGES OR OTHER
 * LIABILITY, WHETHER IN AN ACTION OF CONTRACT, TORT OR OTHERWISE, ARISING
 * FROM, OUT OF OR IN CONNECTION WITH THE SOFTWARE OR THE USE OR OTHER DEALINGS
 * IN THE SOFTWARE.
 */
package com.codenameone.examples.fieldline;

import com.codename1.io.oidc.OidcException;
import com.codename1.io.oidc.OidcTokens;
import com.codename1.ui.CN;
import com.codename1.ui.Form;
import com.codename1.util.AsyncResource;
import com.codenameone.examples.fieldline.field.FieldWork;
import com.codenameone.examples.fieldline.live.LiveChannel;
import com.codenameone.examples.fieldline.net.Session;
import com.codenameone.examples.fieldline.ui.Nav;

import java.util.Map;

/// Starting the app where nothing can be heard about the session: a technician
/// goes on with the copy of their work, and stays signed in.
public class StartTest extends E2e {
    private static final String PREFERENCES = "/api/account/preferences";

    /// A keychain that is locked at times.
    private static final class Keychain extends MemoryStore {
        private boolean locked;
        /// One that takes its time: what it was asked and has not answered.
        private boolean slow;
        private AsyncResource<OidcTokens> asked;

        @Override
        public AsyncResource<OidcTokens> load(String key) {
            if (slow) {
                asked = new AsyncResource<OidcTokens>();
                return asked;
            }
            if (!locked) {
                return super.load(key);
            }
            AsyncResource<OidcTokens> out = new AsyncResource<OidcTokens>();
            out.error(new OidcException(OidcException.STORAGE_UNAVAILABLE, "locked"));
            return out;
        }
    }

    @Override
    public int getTimeoutMillis() {
        return 480000;
    }

    @Override
    protected boolean run() throws Exception {
        nobodyThere();
        final Keychain keychain = new Keychain();
        onEdt(() -> {
            Session.useStore(keychain);
            Session.start(AppConfig.serverUrl());
        });
        signIn(TECH, "Today");
        until(FieldWork::isLocal, 60000, "the first copy");
        settled();

        keychain.locked = true;
        startAgain();
        keychain.locked = false;
        // Without another start.
        until(() -> ask(() -> !FieldWork.isOffline() && FieldWork.sync() != null && FieldWork.sync().getError() == null
                && FieldWork.sync().getLastSync() != null), 90000, "the unlocked keychain to be read");
        startAgain();

        if (controlsServer()) {
            stall(true);
            try {
                startAgain();
            } finally {
                stall(false);
            }
            settingsMeanwhile();
        }
        // It has nobody after all, which it says when the day is open already.
        keychain.slow = true;
        startAgain();
        keychain.slow = false;
        onEdt(() -> keychain.asked.complete(null));
        waitForForm("Welcome");
        assertNull(Session.user());
        assertTrue(Session.remembered() == null, "nor is anybody remembered");
        signIn(TECH, "Today");
        until(FieldWork::isLocal, 60000, "the copy");
        startAgain();
        signOut();
        assertTrue(Session.remembered() == null, "nobody is remembered after signing out");
        return true;
    }

    /// The account's settings after a start without a server: what was chosen on
    /// another device comes, and what was chosen here meanwhile is not lost to it.
    private void settingsMeanwhile() throws Exception {
        final Actor tablet = Actor.signIn(TECH);
        final Map<String, Object> was = tablet.get(PREFERENCES);
        tablet.put(PREFERENCES, "{\"language\":\"en\",\"theme\":\"dark\",\"notifyAssignments\":true,"
                + "\"notifyScheduleChanges\":true,\"calendarSync\":false,\"aiAssist\":true}");
        final Form[] first = new Form[1];
        stall(true);
        try {
            startAgain();
            first[0] = CN.getCurrentForm();
        } finally {
            stall(false);
        }
        until(() -> Prefs.THEME_DARK.equals(Prefs.theme()), 90000, "the tablet's theme");
        until(() -> CN.getCurrentForm() != first[0], 20000, "the day to be drawn in it");
        waitForForm("Today");

        stall(true);
        try {
            startAgain();
            onEdt(() -> {
                Prefs.setTheme(Prefs.THEME_LIGHT);
                Prefs.setNotifyScheduleChanges(false);
            });
            // Longer than a change waits to be sent.
            waitFor(4000);
        } finally {
            stall(false);
        }
        until(() -> {
            Map<String, Object> kept = tablet.get(PREFERENCES);
            return "false".equals(String.valueOf(kept.get("notifyScheduleChanges")))
                    && Prefs.THEME_LIGHT.equals(kept.get("theme"));
        }, 90000, "what was chosen on the phone to reach the account");
        assertFalse(Prefs.notifyScheduleChanges(), "and to stay on the phone");
        onEdt(() -> {
            Prefs.setNotifyScheduleChanges(true);
            Prefs.setTheme(String.valueOf(was.get("theme")));
        });
        until(() -> {
            Map<String, Object> kept = tablet.get(PREFERENCES);
            return "true".equals(String.valueOf(kept.get("notifyScheduleChanges")))
                    && was.get("theme").equals(kept.get("theme"));
        }, 30000, "the settings to be put back");
    }

    /// Signing in to a server that cannot be reached is answered too.
    private void nobodyThere() {
        final int[] answer = {-1};
        onEdt(() -> {
            Session.start("http://127.0.0.1:9");
            Session.signIn(TECH, PASSWORD, () -> answer[0] = 200, (status, message) -> answer[0] = status);
        });
        until(() -> answer[0] >= 0, 60000, "the sign-in to give up");
        assertEqual(0, answer[0], "nothing answered");
        assertNull(Session.user());
    }

    /// As by a phone that was off.
    private void startAgain() {
        onEdt(() -> {
            LiveChannel.stop();
            FieldWork.stop();
            Session.start(AppConfig.serverUrl());
            Nav.launch();
        });
        waitForForm("Today");
        assertEqual(TECH, Session.user().username());
        assertEqual(TECH, Session.remembered().username());
        assertTrue(FieldWork.isLocal(), "the copy is still here");
    }
}
