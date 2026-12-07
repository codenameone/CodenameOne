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
import com.codenameone.examples.plaza.net.Account;
import java.util.Map;

/// The settings: a language and a theme that change the app on the spot, and
/// a privacy preference that reaches the server.
public class SettingsTest extends E2e {
    @Override
    protected boolean run() throws Exception {
        final Actor member = Actor.signIn(MEMBER);
        signIn(MEMBER, "Feed");
        click("menu-open");
        click("menu-settings");
        waitForForm("Settings");
        untilText("signOut", "Sign out");
        shot("settings");

        // Another language, at once and on the account.
        click("language-he");
        until(() -> text("signOut").length() > 0 && !"Sign out".equals(text("signOut")), 20000,
                "the screen to be in Hebrew");
        until(() -> "he".equals(Actor.text(member.get("/api/account/preferences"), "language")),
                20000, "the language to be kept with the account");
        shot("settings-hebrew");
        click("language-en");
        untilText("signOut", "Sign out");

        // Dark, and the screen behind is dark as well.
        click("theme-dark");
        until(() -> "dark".equals(Actor.text(member.get("/api/account/preferences"), "theme")),
                20000, "the theme to be kept with the account");
        shot("settings-dark");
        back();
        waitForForm("Feed");
        shot("member-home-dark");
        click("menu-open");
        click("menu-settings");
        waitForForm("Settings");
        click("theme-system");

        // A private account: kept with the account.
        onEdt(() -> ((Switch) findByName("privateAccount")).setValue(true));
        until(() -> Account.lastSent() != null && Account.lastSent().privateAccount(), 20000,
                "the preference to be sent");
        until(() -> {
            Map<String, Object> kept = member.get("/api/account/preferences");
            Object privateAccount = kept.get("privateAccount");
            return (Boolean.TRUE.equals(privateAccount) || "true".equals(privateAccount))
                    && "system".equals(Actor.text(kept, "theme"))
                    && "en".equals(Actor.text(kept, "language"));
        }, 20000, "the account to hold what was chosen");
        back();
        waitForForm("Feed");

        // Back as it was, for whoever uses the account next.
        click("menu-open");
        click("menu-settings");
        waitForForm("Settings");
        onEdt(() -> ((Switch) findByName("privateAccount")).setValue(false));
        until(() -> {
            Object now = member.get("/api/account/preferences").get("privateAccount");
            return Boolean.FALSE.equals(now) || "false".equals(now);
        }, 20000, "the preference to be put back");
        click("signOut");
        waitForForm("Welcome");
        return true;
    }
}
