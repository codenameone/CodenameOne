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
package com.codenameone.examples.plaza;

import com.codename1.ui.Button;
import com.codenameone.examples.plaza.net.Session;
import com.codenameone.examples.plaza.ui.Nav;

/// Signing in, and what a role does and does not open.
public class SignInTest extends E2e {
    @Override
    protected boolean run() throws Exception {
        shot("welcome");

        // A wrong password says so and stays put.
        click("signIn");
        waitForForm("SignIn");
        type("email", MEMBER);
        type("password", "not-the-password");
        click("submit");
        until(() -> text("error").length() > 0, 20000, "the sign-in error");
        assertEqual("SignIn", com.codename1.ui.Display.getInstance().getCurrent().getName());
        assertNull(Session.user(), "nobody is signed in after a wrong password");

        // The right one lands a member on the feed.
        type("password", PASSWORD);
        click("submit");
        waitForForm("Feed");
        assertEqual(MEMBER, Session.user().username());
        assertTrue(Session.user().member() && !Session.user().moderator()
                && !Session.user().admin(), "the demo member has the member role and no other");
        shot("feed-home");

        // Asking for the admin's screens without the role gets the feed.
        onEdt(() -> Nav.switchTo(Nav.ADMIN));
        waitForForm("Feed");
        // And the server agrees, which is the part that matters: the same
        // person's token is refused on the admin's API.
        Actor member = Actor.signIn(MEMBER);
        member.get("/api/admin/stats");
        assertEqual(403, member.status, "a member asking for the admin's numbers");
        member.get("/api/me");
        assertEqual(200, member.status);

        // The menu offers no mode to switch to and leads to the settings.
        assertFalse(findByName("switch-admin") instanceof Button, "a member is offered admin");
        click("menu-open");
        click("menu-settings");
        waitForForm("Settings");
        click("signOut");
        waitForForm("Welcome");
        assertNull(Session.user());
        return true;
    }
}
