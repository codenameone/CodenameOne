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
package com.codenameone.examples.dash;

import com.codename1.io.FileSystemStorage;
import com.codename1.testing.AbstractTest;
import com.codename1.ui.Button;
import com.codename1.ui.CN;
import com.codename1.ui.Component;
import com.codename1.ui.Container;
import com.codename1.ui.Display;
import com.codename1.ui.Form;
import com.codename1.ui.Image;
import com.codename1.ui.Label;
import com.codename1.ui.TextArea;
import com.codename1.ui.util.ImageIO;
import com.codenameone.examples.dash.rules.Content;
import java.io.OutputStream;

/// The Python edition's journey: every screen a player and an admin reach,
/// against the real server, each shot written as `python-<name>.png` to
/// `dash.shots.dir`. The application is the transpiled Python, started the
/// way its entry class starts it; this test only presses what a person would.
public class PythonJourneyTest extends AbstractTest {
    private static final String PASSWORD = "dash-demo";

    @Override
    public boolean shouldExecuteOnEDT() {
        return false;
    }

    @Override
    public int getTimeoutMillis() {
        return 600000;
    }

    @Override
    public boolean runTest() throws Exception {
        CN.callSeriallyAndWait(() -> com.codename1.generated.python.PythonModules.runMain());
        until(() -> isForm("signin") || isForm("home"), 30000, "the first screen");
        if (isForm("home")) {
            signOut();
        }
        waitFor(800);
        shot("signin");
        click("registerButton");
        waitForForm("register");
        shot("register");
        back();
        waitForForm("signin");

        player();
        admin();
        racer();
        return true;
    }

    private void player() {
        signIn("player@dash.example");
        // The chests come with the player's progress and the banner with the
        // spotlight, both fetched after home shows.
        until(() -> findByName("chests") != null, 30000, "the chests");
        until(() -> findByName("spotlight") != null, 30000, "the spotlight");
        waitFor(1500);
        shot("home");
        click("runButton");
        waitForForm("levels");
        shot("levels");
        click("play-" + Content.CAUSEWAY);
        waitForForm("run");
        until(() -> findByName("track") != null, 20000, "the track");
        waitFor(3000);
        shot("run");
        click("quit");
        waitForForm("levels");
        click("scores-" + Content.CAUSEWAY);
        waitForForm("scores");
        waitFor(1500);
        shot("scores");
        back();
        waitForForm("levels");
        click("cityButton");
        waitForForm("city");
        waitFor(2500);
        shot("city-route");
        back();
        waitForForm("levels");
        back();
        waitForForm("home");

        page("shopButton", "shop");
        page("friendsButton", "friends");
        page("runnerButton", "runner");
        page("leadersButton", "leaders");
        page("achievementsButton", "achievements");
        page("replaysButton", "history");
        page("crewsButton", "crews");

        click("forgeButton");
        waitForForm("forge");
        waitFor(2000);
        shot("forge-home");
        until(() -> firstNamed("pack-") != null, 20000, "a pack");
        click(firstNamed("pack-").getName());
        waitForForm("pack");
        waitFor(1000);
        shot("forge-pack");
        back();
        waitForForm("forge");
        back();
        waitForForm("home");

        click("partyButton");
        waitForForm("party");
        waitFor(1500);
        shot("party");
        back();
        waitForForm("home");

        click("settingsButton");
        waitForForm("settings");
        shot("settings");
        click("signOut");
        waitForForm("signin");
    }

    private void admin() {
        signIn("admin@dash.example");
        click("adminButton");
        waitForForm("admin");
        until(() -> findByName("stat-Open flags") != null, 30000, "the overview");
        waitFor(1500);
        shot("admin-overview");
        // The console has no back command; its tool bar's game pad goes home.
        CN.callSeriallyAndWait(() -> {
            for (com.codename1.ui.Command c : Display.getInstance().getCurrent().getToolbar().getRightBarCommands()) {
                c.actionPerformed(new com.codename1.ui.events.ActionEvent(c));
                return;
            }
        });
        waitForForm("home");
        signOut();
    }

    private void racer() {
        signIn("rival@dash.example");
        click("quickRaceButton");
        waitForForm("run");
        until(() -> findByName("track") != null, 30000, "the race");
        waitFor(5000);
        shot("race");
        // Leaving a race asks first; the dialog is modal, so the press goes
        // in without waiting for it.
        until(() -> findByName("quit") instanceof Button, 20000, "the quit button");
        CN.callSerially(() -> {
            Button b = (Button) findByName("quit");
            b.pressed();
            b.released();
        });
        until(() -> byText("Leave") != null, 20000, "the leave dialog");
        CN.callSerially(() -> {
            Button b = (Button) byText("Leave");
            b.pressed();
            b.released();
        });
        until(() -> isForm("home"), 30000, "home after the race");
        signOut();
    }

    private void page(String button, String form) {
        click(button);
        waitForForm(form);
        waitFor(1500);
        shot(form);
        back();
        waitForForm("home");
    }

    private void signIn(String email) {
        waitForForm("signin");
        type("email", email);
        type("password", PASSWORD);
        click("signInButton");
        waitForForm("home");
    }

    private void signOut() {
        click("settingsButton");
        waitForForm("settings");
        click("signOut");
        waitForForm("signin");
    }

    private void type(final String name, final String text) {
        until(() -> findByName(name) instanceof TextArea, 20000, "a field called " + name);
        CN.callSeriallyAndWait(() -> ((TextArea) findByName(name)).setText(text));
    }

    private void back() {
        CN.callSeriallyAndWait(() -> Display.getInstance().getCurrent().getBackCommand().actionPerformed(null));
        waitFor(300);
    }

    private void click(final String name) {
        until(() -> findByName(name) != null, 20000, "a component called " + name);
        CN.callSeriallyAndWait(() -> {
            Component c = findByName(name);
            if (c.getComponentForm() != null) {
                c.getComponentForm().scrollComponentToVisible(c);
            }
            if (c instanceof Button) {
                ((Button) c).pressed();
                ((Button) c).released();
            } else {
                // A list row is a MultiButton, a container holding its
                // button: tap the form where the row is, as a finger would.
                Form f = c.getComponentForm();
                int x = c.getAbsoluteX() + c.getWidth() / 2;
                int y = c.getAbsoluteY() + c.getHeight() / 2;
                f.pointerPressed(x, y);
                f.pointerReleased(x, y);
            }
        });
        waitFor(300);
    }

    private Component firstNamed(String prefix) {
        Form f = Display.getInstance().getCurrent();
        return f == null ? null : firstNamed(f, prefix);
    }

    private static Component firstNamed(Component c, String prefix) {
        if (c.getName() != null && c.getName().startsWith(prefix)) {
            return c;
        }
        if (c instanceof Container) {
            Container box = (Container) c;
            for (int i = 0; i < box.getComponentCount(); i++) {
                Component found = firstNamed(box.getComponentAt(i), prefix);
                if (found != null) {
                    return found;
                }
            }
        }
        return null;
    }

    private Component byText(String text) {
        Form f = Display.getInstance().getCurrent();
        return f == null ? null : byText(f, text);
    }

    private static Component byText(Component c, String text) {
        if (c instanceof Label && text.equals(((Label) c).getText())) {
            return c;
        }
        if (c instanceof Container) {
            Container box = (Container) c;
            for (int i = 0; i < box.getComponentCount(); i++) {
                Component found = byText(box.getComponentAt(i), text);
                if (found != null) {
                    return found;
                }
            }
        }
        return null;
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

    private void shot(final String name) {
        final String dir = System.getProperty("dash.shots.dir");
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
