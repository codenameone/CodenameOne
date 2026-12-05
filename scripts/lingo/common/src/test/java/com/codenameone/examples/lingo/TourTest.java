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

import com.codename1.ui.CN;
import com.codename1.ui.Form;

/// A walk past the screens the other tests do not stop at, as a learner, a
/// creator and an admin, capturing each: the catalogue, a course, a
/// conversation, the Live tab, badges, the leaderboard, certificates, the
/// wallet, the tutor, the studio's editors and the accounts.
public class TourTest extends E2e {
    @Override
    protected boolean run() throws Exception {
        signIn(LEARNER, "LearnHome");
        click("tab-courses");
        settle();
        shot("catalog");
        click("course-spanish-travel");
        waitForForm("Course");
        shot("course");
        back();
        waitForForm("LearnHome");

        click("tab-today");
        click("practice");
        until(() -> named("ConversationLesson") || named("PhraseLesson"), 20000,
                "the next lesson to open");
        settle();
        shot("next-lesson");
        click("close-lesson");
        waitForForm("LearnHome");

        click("tab-live");
        settle();
        shot("live");

        visit("me-badges", "Achievements", "achievements");
        visit("me-board", "Leaderboard", "leaderboard");
        visit("me-certificates", "Certificates", "certificates");
        visit("me-wallet", "Wallet", "wallet");
        visit("me-tutor", "Tutor", "tutor");

        // The same screens dark, then the device's own mode again.
        dark(Boolean.TRUE);
        try {
            visit("me-badges", "Achievements", "achievements-dark");
            click("tab-courses");
            settle();
            shot("catalog-dark");
            click("course-spanish-travel");
            waitForForm("Course");
            settle();
            shot("course-dark");
            back();
            waitForForm("LearnHome");
            click("tab-live");
            settle();
            shot("live-dark");
        } finally {
            dark(null);
        }
        signOut();

        signIn(CREATOR, "StudioHome");
        click("more-Courses");
        waitForForm("NewCourse");
        settle();
        shot("course-editor");
        back();
        waitForForm("StudioHome");
        signOut();

        signIn(ADMIN, "StudioHome");
        click("accounts");
        waitForForm("Accounts");
        settle();
        shot("accounts");
        back();
        waitForForm("StudioHome");
        signOut();
        return true;
    }

    private void visit(String row, String form, String shot) {
        click("tab-me");
        reveal(row);
        click(row);
        waitForForm(form);
        settle();
        shot(shot);
        back();
        waitForForm("LearnHome");
    }

    private void dark(final Boolean on) {
        onEdt(() -> {
            CN.setDarkMode(on);
            com.codename1.ui.plaf.UIManager.getInstance().refreshTheme();
            Form f = CN.getCurrentForm();
            if (f != null) {
                f.refreshTheme();
                f.revalidate();
            }
        });
    }

    private static boolean named(String name) {
        Form f = CN.getCurrentForm();
        return f != null && name.equals(f.getName());
    }
}
