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

import com.codename1.components.Switch;
import com.codename1.ui.Component;

import java.util.Map;

/// The admin's screens, and a role granted from them taking effect on a token
/// that was issued before the grant.
public class AdminTest extends E2e {
    @Override
    protected boolean run() throws Exception {
        // Someone to promote.
        Actor member = Actor.signIn(MEMBER);
        member.get("/api/admin/stats");
        assertEqual(403, member.status);

        onEdt(() -> AppConfig.setMode("admin"));
        signIn(ADMIN, "Admin");
        until(() -> text("statUsers").length() > 0 && !"0".equals(text("statUsers")), 20000,
                "the number of users");
        shot("admin-dashboard");
        // The charts are under the fold.
        reveal("chartPosts");
        shot("admin-trends");

        // Make the member an admin.
        click("users");
        waitForForm("Users");
        click("user-" + MEMBER);
        waitForForm("User");
        onEdt(() -> {
            Component toggle = findByName("admin");
            ((Switch) toggle).setValue(true);
        });
        // The token the member was holding all along now opens the admin API:
        // the server reads the account's roles on every request.
        until(() -> {
            member.get("/api/admin/stats");
            return member.status == 200;
        }, 20000, "the grant to reach the member's existing token");
        Map<String, Object> me = member.get("/api/me");
        assertEqual(Boolean.TRUE, bool(me.get("admin")), "/api/me reports the new role");

        // And taking it away closes it again.
        onEdt(() -> ((Switch) findByName("admin")).setValue(false));
        until(() -> {
            member.get("/api/admin/stats");
            return member.status == 403;
        }, 20000, "the role to be taken away again");

        // Blocking signs the account out wherever it is, and says why.
        click("block");
        waitForForm("Reason");
        click("confirm");
        until(() -> text("error").length() > 0, 20000, "a block with no reason to be refused");
        type("reason", "Asked to be locked while travelling");
        click("confirm");
        untilText("standing", "Blocked");
        member.get("/api/me");
        assertEqual(401, member.status, "a blocked account's token");
        click("unblock");
        untilText("standing", "In good standing");
        until(() -> {
            member.get("/api/me");
            return member.status == 200;
        }, 20000, "the block to be lifted");
        assertTrue(findByName("event-1") != null, "both are in the account's history");
        back();
        waitForForm("Users");
        back();
        waitForForm("Admin");

        return true;
    }

    private static Boolean bool(Object value) {
        return Boolean.valueOf(Boolean.TRUE.equals(value) || "true".equals(value));
    }
}
