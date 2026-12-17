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

import com.codename1.io.FileSystemStorage;
import com.codename1.testing.AbstractTest;
import com.codename1.ui.Button;
import com.codename1.ui.CN;
import com.codename1.ui.Command;
import com.codename1.ui.Component;
import com.codename1.ui.Display;
import com.codename1.ui.Form;
import com.codename1.ui.Image;
import com.codename1.ui.TextArea;
import com.codename1.ui.events.ActionEvent;
import com.codename1.ui.util.ImageIO;
import java.io.OutputStream;

/// The Python edition's journey, driven the way a learner drives it: by
/// component name, from the Python main module the entry class runs.
///
/// Nothing here names a client class, because the client is Python. It is
/// the Java edition's tour: a learner signs in through the generated REST
/// clients, opens the catalog and a course, starts the next lesson, looks at
/// the live classes and every screen of the Me tab; a creator opens the new
/// course editor; the admin opens the accounts.
public class PythonJourneyTest extends AbstractTest {
    private static final String PASSWORD = "lingo-demo";

    @Override
    public boolean shouldExecuteOnEDT() {
        return false;
    }

    @Override
    public boolean runTest() throws Exception {
        CN.callSeriallyAndWait(() -> com.codename1.generated.python.PythonModules.runMain());
        until(() -> isForm("Welcome") || isForm("LearnHome") || isForm("StudioHome"), 30000,
                "the first screen");
        // A session the simulator's secure storage kept from an earlier run
        // opens straight on a home screen.
        if (!isForm("Welcome")) {
            signOut();
        }
        waitFor(1500);
        shot("welcome");

        signIn("learner@lingo.example", "LearnHome");
        waitFor(2000);
        shot("today");
        click("tab-courses");
        waitFor(2000);
        shot("catalog");
        click("course-spanish-travel");
        waitForForm("Course");
        waitFor(2000);
        shot("course");
        back();
        waitForForm("LearnHome");

        click("tab-today");
        click("practice");
        until(() -> isForm("ConversationLesson") || isForm("PhraseLesson"), 20000,
                "the next lesson to open");
        waitFor(2000);
        shot("next-lesson");
        click("close-lesson");
        waitForForm("LearnHome");

        click("tab-live");
        waitFor(2000);
        shot("live");

        visit("me-badges", "Achievements", "achievements");
        visit("me-board", "Leaderboard", "leaderboard");
        visit("me-certificates", "Certificates", "certificates");
        visit("me-wallet", "Wallet", "wallet");
        visit("me-tutor", "Tutor", "tutor");
        click("tab-me");
        waitFor(1500);
        shot("me");
        signOut();

        signIn("creator@lingo.example", "StudioHome");
        waitFor(2000);
        shot("studio");
        click("more-Courses");
        waitForForm("NewCourse");
        waitFor(1500);
        shot("course-editor");
        back();
        waitForForm("StudioHome");
        signOut();

        signIn("admin@lingo.example", "StudioHome");
        click("accounts");
        waitForForm("Accounts");
        waitFor(2000);
        shot("accounts");
        back();
        waitForForm("StudioHome");
        signOut();
        return true;
    }

    private void signIn(String email, String home) {
        click("signIn");
        waitForForm("SignIn");
        type("email", email);
        type("password", PASSWORD);
        click("submit");
        // The first sign-in on a device asks about usage statistics.
        until(() -> isForm(home) || isForm("Consent"), 30000, "the " + home + " screen");
        if (isForm("Consent")) {
            click("consentNo");
        }
        waitForForm(home);
    }

    /// The way out is on each home's own page: the Me tab, or the studio's
    /// header -- through the learner's home when the account learns too.
    private void signOut() {
        if (isForm("StudioHome") && !has("sign-out")) {
            click("to-learn");
            waitForForm("LearnHome");
        }
        if (isForm("LearnHome")) {
            click("tab-me");
        }
        click("sign-out");
        waitForForm("Welcome");
    }

    private void visit(String button, String form, String shot) {
        click("tab-me");
        click(button);
        waitForForm(form);
        waitFor(2000);
        shot(shot);
        back();
        waitForForm("LearnHome");
    }

    private void back() {
        CN.callSeriallyAndWait(() -> {
            Form f = Display.getInstance().getCurrent();
            Command c = f.getBackCommand();
            c.actionPerformed(new ActionEvent(f));
        });
    }

    private void click(final String name) {
        until(() -> has(name), 20000, "a component called " + name);
        CN.callSeriallyAndWait(() -> {
            Component c = findByName(name);
            if (c.getParent() != null) {
                Form f = c.getComponentForm();
                if (f != null) {
                    f.scrollComponentToVisible(c);
                }
            }
            if (c instanceof Button) {
                ((Button) c).pressed();
                ((Button) c).released();
            } else {
                c.pointerPressed(c.getAbsoluteX() + 2, c.getAbsoluteY() + 2);
                c.pointerReleased(c.getAbsoluteX() + 2, c.getAbsoluteY() + 2);
            }
        });
    }

    private void type(final String name, final String text) {
        until(() -> findByName(name) instanceof TextArea, 20000, "a field called " + name);
        CN.callSeriallyAndWait(() -> ((TextArea) findByName(name)).setText(text));
    }

    private boolean has(String name) {
        return findByName(name) != null;
    }

    private boolean isForm(String name) {
        Form f = Display.getInstance().getCurrent();
        return f != null && name.equals(f.getName());
    }

    private void waitForForm(final String name) {
        until(() -> isForm(name), 30000, "the " + name + " screen");
        waitFor(300);
    }

    private interface Check {
        boolean ok();
    }

    private void until(Check check, int millis, String what) {
        long deadline = System.currentTimeMillis() + millis;
        while (!check.ok()) {
            if (System.currentTimeMillis() > deadline) {
                Form f = Display.getInstance().getCurrent();
                shot("timed-out");
                throw new RuntimeException("Timed out waiting for " + what + " (on "
                        + (f == null ? "no form" : f.getName()) + ")");
            }
            waitFor(100);
        }
    }

    /// The screen as the learner sees it, captured from the display as the
    /// Java edition's tests do.
    private void shot(final String name) {
        final String dir = System.getProperty("lingo.shots.dir");
        if (dir == null) {
            return;
        }
        final Image[] captured = new Image[1];
        CN.callSeriallyAndWait(() -> captured[0] = Display.getInstance().captureScreen());
        if (captured[0] == null) {
            return;
        }
        String out = dir.startsWith("file:") ? dir : "file://" + dir;
        FileSystemStorage files = FileSystemStorage.getInstance();
        try {
            files.mkdir(out);
            try (OutputStream png = files.openOutputStream(out + "/python-" + name + ".png")) {
                ImageIO.getImageIO().save(captured[0], png, ImageIO.FORMAT_PNG, 1f);
            }
        } catch (java.io.IOException e) {
            throw new RuntimeException(e);
        }
    }
}
