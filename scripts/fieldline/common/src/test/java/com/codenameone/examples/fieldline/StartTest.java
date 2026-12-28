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
import com.codename1.util.AsyncResource;
import com.codenameone.examples.fieldline.field.FieldWork;
import com.codenameone.examples.fieldline.live.LiveChannel;
import com.codenameone.examples.fieldline.net.Session;
import com.codenameone.examples.fieldline.ui.Nav;

/// Starting the app where nothing can be heard about the session: a technician
/// goes on with the copy of their work, and stays signed in.
public class StartTest extends E2e {
    /// A keychain that is locked at times.
    private static final class Keychain extends MemoryStore {
        private boolean locked;

        @Override
        public AsyncResource<OidcTokens> load(String key) {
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
        return 240000;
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
        until(() -> {
            final boolean[] out = new boolean[1];
            onEdt(() -> out[0] = FieldWork.isSettled() && FieldWork.sync().getLastSync() != null);
            return out[0];
        }, 60000, "everything to be sent");

        keychain.locked = true;
        startAgain();
        keychain.locked = false;
        // Without another start.
        until(() -> {
            final boolean[] out = new boolean[1];
            onEdt(() -> out[0] = !FieldWork.isOffline() && FieldWork.sync().getError() == null);
            return out[0];
        }, 90000, "the unlocked keychain to be read");
        startAgain();

        if (controlsServer()) {
            stall(true);
            try {
                startAgain();
            } finally {
                stall(false);
            }
        }
        startAgain();
        signOut();
        assertTrue(Session.remembered() == null, "nobody is remembered after signing out");
        return true;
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
