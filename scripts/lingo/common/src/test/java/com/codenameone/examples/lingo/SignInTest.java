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
package com.codenameone.examples.lingo;

import com.codename1.ui.Display;
import com.codenameone.examples.lingo.net.Session;
import com.codenameone.examples.lingo.ui.Nav;

/// Signing in, and what a role does and does not open.
public class SignInTest extends E2e {
    @Override
    protected boolean run() throws Exception {
        shot("welcome");

        // A wrong password says so and stays put.
        click("signIn");
        waitForForm("SignIn");
        type("email", LEARNER);
        type("password", "not-the-password");
        click("submit");
        until(() -> text("error").length() > 0, 20000, "the sign-in error");
        assertEqual("SignIn", Display.getInstance().getCurrent().getName());
        assertNull(Session.user(), "nobody is signed in after a wrong password");

        // The right one lands a learner on today's practice.
        type("password", PASSWORD);
        click("submit");
        waitForForm("LearnHome");
        assertEqual(LEARNER, Session.user().username());
        assertTrue(Session.user().learner() && !Session.user().creator()
                && !Session.user().admin(), "the demo learner has that role and no other");
        until(() -> findByName("hero") != null, 20000, "today's dashboard");
        shot("today");

        // Asking for the studio without the role keeps the learner home.
        onEdt(() -> Nav.switchTo(Nav.STUDIO));
        waitForForm("LearnHome");
        // And the server agrees, which is the part that matters.
        Actor learner = Actor.signIn(LEARNER);
        learner.get("/api/studio");
        assertEqual(403, learner.status, "a learner asking for the studio");
        learner.get("/api/me/stats");
        assertEqual(200, learner.status);
        signOut();

        // A creator lands in the studio.
        signIn(CREATOR, "StudioHome");
        until(() -> findByName("earnings") != null, 20000, "the studio dashboard");
        shot("studio");
        signOut();
        return true;
    }
}
