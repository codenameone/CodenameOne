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
package com.codenameone.examples.ledge;

import com.codenameone.examples.ledge.net.Session;
import com.codenameone.examples.ledge.play.LedgeView;
import com.codenameone.examples.ledge.ui.SettingsForm;

/// A new player opens an account, plays a run the server accepts, and finds
/// it on the boards; then signs out again.
public class AccountTest extends E2e {
    @Override
    protected boolean run() throws Exception {
        click("signIn");
        waitForForm("signin");
        shot("signin");
        click("registerButton");
        waitForForm("register");
        String stamp = String.valueOf(System.currentTimeMillis() % 100000);
        type("displayName", "Hopper" + stamp);
        type("email", "new" + stamp + "@ledge.example");
        type("password", "a-long-password");
        click("createButton");
        until(() -> Session.user() != null, 30000, "the new account");
        waitForForm("home");
        assertEqual("Hopper" + stamp, Session.user().displayName());

        click("play");
        waitForForm("worlds");
        pilot("1-1");
        click("level-1-1");
        waitForForm("play");
        LedgeView view = level();
        assertTrue(playFor(view, 60000), "the run reaches the end of 1-1");
        awaitResult("the submitted run");
        // The server replays the log; its verdict is what the card shows.
        until(() -> has("resultNote"), 20000, "the server's verdict");
        String note = ((com.codename1.components.SpanLabel) findByName("resultNote")).getText();
        assertTrue(note.startsWith("New best") || note.startsWith("#"), "the server took the run: " + note);
        shot("result-submitted");
        click("menuFromResult");
        waitForForm("worlds");
        onEdt(() -> com.codenameone.examples.ledge.ui.Nav.home());
        waitForForm("home");

        click("boards");
        waitForForm("boards");
        until(() -> has("boardRows"), 10000, "the board");
        shot("boards");
        // Race the best run on the board: the ghost sets off, the hero (left
        // standing) falls behind, and the HUD says by how much.
        until(() -> findByNamePrefix("race-") != null, 10000, "a run to race");
        click(findByNamePrefix("race-").getName());
        waitForForm("play");
        shot("race", level(), 5000);
        onEdt(() -> com.codenameone.examples.ledge.ui.Nav.home());
        waitForForm("home");
        onEdt(SettingsForm::show);
        waitForForm("settings");
        shot("settings");
        click("signOut");
        until(() -> Session.user() == null, 20000, "signing out");
        waitForForm("home");
        return true;
    }
}
