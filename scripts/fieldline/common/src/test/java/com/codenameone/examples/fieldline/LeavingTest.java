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

import com.codename1.io.Preferences;
import com.codename1.io.oidc.OidcTokens;
import com.codename1.util.AsyncResource;
import com.codenameone.examples.fieldline.api.ChecklistDto;
import com.codenameone.examples.fieldline.api.JobDto;
import com.codenameone.examples.fieldline.api.UserDto;
import com.codenameone.examples.fieldline.field.FieldWork;
import com.codenameone.examples.fieldline.net.Session;
import com.codenameone.examples.fieldline.ui.Nav;

/// The ways out of an account other than signing out: closing it, going to
/// another server, and a server that answers with nothing of use.
public class LeavingTest extends E2e {
    private static final String GONE = "gone@fieldline.example";
    private static final String PINNED = "fieldline.server.url";
    private Runnable deleted;
    private JobDto job;
    private String failure;
    private int refused = -1;

    /// Has the tokens whatever server is asked for.
    private static final class Anywhere extends MemoryStore {
        @Override
        public AsyncResource<Boolean> clear(String key) {
            AsyncResource<Boolean> out = new AsyncResource<Boolean>();
            out.complete(Boolean.TRUE);
            return out;
        }
    }

    @Override
    public int getTimeoutMillis() {
        return 300000;
    }

    @Override
    protected boolean run() throws Exception {
        closing();
        if (controlsServer()) {
            anotherServer();
        }
        nothingOfUse();
        return true;
    }

    private void closing() {
        click("register");
        waitForForm("Register");
        type("name", "Gene Goer");
        type("email", GONE);
        type("phone", "+1 555 010 4343");
        type("password", PASSWORD);
        uses(GONE);
        click("submit");
        waitForForm("Today");
        until(FieldWork::isLocal, 60000, "the first copy");
        final UserDto who = Session.user();
        onEdt(() -> {
            Nav.switchTo(Nav.FIELD);
            deleted = Nav.deleting();
        });
        waitForForm("Today");
        assertTrue(FieldWork.hasCopy(who), "a copy to delete");
        click("menu-open");
        click("menu-settings");
        waitForForm("Settings");
        click("deleteAccount");
        waitForForm("DeleteAccount");
        type("password", PASSWORD);
        click("confirmDelete");
        waitForForm("Welcome");
        assertNull(Session.user());
        assertFalse(FieldWork.hasCopy(who), "the copy went with the account");
        assertEqual("", Preferences.get(AppConfig.MODE_OWNER_KEY, ""), "and its address");
        // Whoever comes next is asked about the usage reports again.
        assertFalse(Telemetry.asked());
        onEdt(() -> Telemetry.allow(false));

        // The same answer, once somebody else has signed in.
        signIn(TECH2, "Today");
        until(FieldWork::isLocal, 60000, "the first copy");
        onEdt(deleted);
        waitFor(500);
        assertEqual(TECH2, Session.user().username());
        assertTrue(FieldWork.isLocal(), "their copy is still in use");
        waitForForm("Today");
    }

    /// Still signed in as the second technician.
    private void anotherServer() throws Exception {
        final UserDto who = Session.user();
        settled();
        final String id = Actor.scheduled(who.techId()).get(0);
        onEdt(() -> FieldWork.job(id, got -> job = got, this::failed));
        check();
        final String home = Session.serverUrl();
        final String chosen = Preferences.get(AppConfig.SERVER_KEY, null);
        server(false);
        try {
            onEdt(() -> FieldWork.saveChecklist(id, new ChecklistDto(job.checklist(), "Before changing the server"),
                    saved -> { }, this::failed));
            check();
            // Which would go before the address that is chosen in the app.
            System.setProperty(PINNED, "");
            onEdt(() -> Nav.changeServer("http://127.0.0.1:9"));
            waitForForm("Unsent");
            assertEqual(home, Session.serverUrl(), "nothing has changed yet");
            click("leaveUnsent");
            waitForForm("Welcome");
            assertEqual("http://127.0.0.1:9", Session.serverUrl());
        } finally {
            onEdt(() -> Nav.changeServer(home));
            System.setProperty(PINNED, home);
            // For whoever uses the app on this machine.
            if (chosen == null) {
                Preferences.delete(AppConfig.SERVER_KEY);
            } else {
                Preferences.set(AppConfig.SERVER_KEY, chosen);
            }
            server(true);
        }
        until(() -> home.equals(Session.serverUrl()), 20000, "the first server");
        waitForForm("Welcome");
        assertTrue(FieldWork.hasCopy(who), "the work is still on the phone");
        signIn(TECH2, "Today");
        until(FieldWork::isLocal, 60000, "the copy");
        settled();
        assertEqual("Before changing the server",
                Actor.text(Actor.signIn(TECH2).get("/api/jobs/" + id), "notes"));
    }

    /// An address where there is a server, but not this app's.
    private void nothingOfUse() {
        final Anywhere store = new Anywhere();
        final String nowhere = AppConfig.serverUrl() + "/nowhere";
        final OidcTokens[] tokens = new OidcTokens[1];
        onEdt(() -> Session.authenticate(TECH2, PASSWORD, got -> tokens[0] = got, this::failed));
        until(() -> tokens[0] != null || failure != null, 30000, "the tokens");
        check();
        onEdt(() -> {
            FieldWork.stop();
            store.save("", tokens[0]);
            Session.useStore(store);
            Session.start(nowhere);
            Nav.launch();
        });
        waitForForm("Unreachable");
        shot("unreachable");
        click("signInAgain");
        waitForForm("Welcome");
        onEdt(() -> Session.signIn(TECH2, PASSWORD, () -> refused = 0, (status, message) -> {
            refused = status;
            failure = message;
        }));
        until(() -> refused >= 0, 30000, "the sign-in to be answered");
        assertEqual("Signing in failed. Try again.", failure, "it says nothing about the password");
        failure = null;
    }

    private void failed(int status, String message) {
        failure = status + " " + message;
    }

    private void check() {
        assertTrue(failure == null, "unexpected: " + failure);
    }
}
