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
package com.codenameone.examples.slate;

import com.codename1.components.SpanLabel;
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
import java.io.OutputStream;

/// The Python edition's journey: every screen the Java edition's end-to-end
/// tests capture, against the real server, each shot written as
/// `python-<name>.png` to `slate.shots.dir`. The application is the
/// transpiled Python, started the way its entry class starts it; this test
/// presses what a person would, finding each control by the name the screen
/// gave it. The names are the same in both editions.
public class PythonJourneyTest extends AbstractTest {
    private static final String PASSWORD = "slate-demo";
    private static final String CLIENT = "client@slate.example";
    private static final String PROVIDER = "provider@slate.example";
    private static final String OWNER = "owner@slate.example";

    @Override
    public boolean shouldExecuteOnEDT() {
        return false;
    }

    @Override
    public int getTimeoutMillis() {
        return 900000;
    }

    @Override
    public boolean runTest() throws Exception {
        CN.callSeriallyAndWait(() -> com.codename1.generated.python.PythonModules.runMain());
        waitForForm("Welcome");
        waitFor(800);
        shot("welcome");
        register();
        client();
        settings();
        provider();
        owner();
        return true;
    }

    private void register() {
        click("register");
        waitForForm("Register");
        type("name", "Nico Newcomer");
        type("email", "new.phone@slate.example");
        type("phone", "+1 555 010 4242");
        type("password", PASSWORD);
        shot("register");
        click("submit");
        // Registered and signed in, and asked for the code. The test server
        // sends no text; it says what the code is.
        waitForForm("VerifyPhone");
        until(() -> text("demoCode").indexOf("code is ") > 0, 20000, "the demo code");
        shot("verify-phone");
        String notice = text("demoCode");
        int at = notice.indexOf("code is ") + 8;
        String code = notice.substring(at, at + 6);
        // A wrong code is refused by the server, and says so.
        type("code", "000000".equals(code) ? "111111" : "000000");
        click("submit");
        until(() -> text("error").length() > 0, 20000, "the wrong-code error");
        type("code", code);
        click("submit");
        home("Client");
        signOut();
    }

    private void client() {
        signIn(CLIENT, "Client");
        waitFor(1500);
        shot("client-home");
        until(() -> firstNamed("service-").length() > 0, 20000, "the services");
        click(firstNamed("service-"));
        waitForForm("Book");
        // The first day from tomorrow that has a free start: far enough that
        // no notice rule refuses it, and whichever weekday the run falls on.
        boolean found = false;
        long now = System.currentTimeMillis();
        for (int d = 1; d <= 7 && !found; d++) {
            click("day-" + iso(now + d * 86400000L));
            long deadline = System.currentTimeMillis() + 8000;
            while (!found && System.currentTimeMillis() < deadline) {
                found = firstNamed("slot-").length() > 0;
                waitFor(100);
            }
        }
        if (!found) {
            throw new RuntimeException("No day in the coming week has a free start");
        }
        waitFor(500);
        shot("book-slots");
        click(firstNamed("slot-"));
        waitForForm("Confirm");
        until(() -> findByName("confirm") != null, 20000, "the confirm button");
        shot("book-confirm");
        click("confirm");
        waitForForm("Booked");
        waitFor(800);
        shot("book-booked");
        click("details");
        waitForForm("Appointment");
        waitFor(800);
        shot("appointment");
        backTo("Client");
    }

    private void settings() {
        click("menu-open");
        click("menu-settings");
        waitForForm("Settings");
        until(() -> "Sign out".equals(text("signOut")), 20000, "the settings in English");
        shot("settings");
        // Another language, at once.
        click("language-he");
        until(() -> text("signOut").length() > 0 && !"Sign out".equals(text("signOut")), 20000,
                "the screen to be in Hebrew");
        waitFor(500);
        shot("settings-hebrew");
        click("language-en");
        until(() -> "Sign out".equals(text("signOut")), 20000, "the screen to be in English");
        // Dark, and the screen behind is dark as well.
        click("theme-dark");
        waitFor(1500);
        shot("settings-dark");
        back();
        waitForForm("Client");
        waitFor(500);
        shot("client-home-dark");
        click("menu-open");
        click("menu-settings");
        waitForForm("Settings");
        click("theme-system");
        waitFor(1000);
        click("signOut");
        waitForForm("Welcome");
    }

    private void provider() {
        signIn(PROVIDER, "Provider");
        until(() -> findByName("timeline-grid") != null, 20000, "today's grid");
        waitFor(2500);
        shot("provider-day");
        click("view-week");
        waitFor(2500);
        shot("provider-week");
        click("view-agenda");
        click("later");
        click("menu-open");
        click("menu-calendars");
        waitForForm("Calendars");
        until(() -> findByName("connect-ics") != null, 20000, "the ways to connect a calendar");
        shot("provider-calendars");
        // The demo server simulates Google: connecting needs no account.
        click("connect-google");
        waitFor(1500);
        back();
        click("menu-open");
        click("menu-hours");
        waitForForm("Hours");
        until(() -> findByName("save") != null, 20000, "the week");
        shot("provider-hours");
        backTo("Provider");
        signOut();
    }

    private void owner() {
        signIn(OWNER, "Owner");
        until(() -> findByName("chart-booked") != null, 20000, "the dashboard's chart");
        waitFor(800);
        shot("owner-dashboard");
        click("open-board");
        waitForForm("Board");
        until(() -> findByName("board-grid") != null, 20000, "the board");
        waitFor(2500);
        shot("owner-board");
        back();
        click("open-staffing");
        waitForForm("Staffing");
        until(() -> findByName("staffing-gantt") != null, 20000, "the staffing plan");
        waitFor(3000);
        shot("owner-staffing");
        back();
        click("menu-open");
        click("menu-policy");
        waitForForm("Policy");
        until(() -> findByName("run-preview") != null, 20000, "the rules");
        type("step", "30");
        click("run-preview");
        until(() -> firstNamed("preview-").length() > 0, 20000, "the preview");
        waitFor(500);
        shot("owner-preview");
        backTo("Owner");
        signOut();
    }

    private static String iso(long millis) {
        java.util.Calendar c = java.util.Calendar.getInstance();
        c.setTimeInMillis(millis);
        return c.get(java.util.Calendar.YEAR) + "-" + two(c.get(java.util.Calendar.MONTH) + 1) + "-"
                + two(c.get(java.util.Calendar.DAY_OF_MONTH));
    }

    private static String two(int v) {
        return v < 10 ? "0" + v : String.valueOf(v);
    }

    private void signIn(String email, String name) {
        waitForForm("Welcome");
        click("signIn");
        waitForForm("SignIn");
        type("email", email);
        type("password", PASSWORD);
        click("submit");
        home(name);
    }

    // The first sign-in on a device asks whether usage may be reported; the
    // answer is no, as the Java edition's tests give it.
    private void home(String name) {
        until(() -> isForm(name) || findByName("consentNo") != null, 30000, "the " + name + " screen");
        if (findByName("consentNo") != null) {
            click("consentNo");
        }
        waitForForm(name);
    }

    private void signOut() {
        // Behind its button on a phone; docked beside the screen on a wide window.
        if (findByName("menu-open") != null) {
            click("menu-open");
        }
        click("menu-signOut");
        waitForForm("Welcome");
    }

    private void backTo(String name) {
        for (int i = 0; i < 8 && !isForm(name); i++) {
            back();
            waitFor(300);
        }
        waitForForm(name);
    }

    private void back() {
        CN.callSeriallyAndWait(() -> Display.getInstance().getCurrent().getBackCommand().actionPerformed(null));
        waitFor(300);
    }

    private String text(String name) {
        Component found = findByName(name);
        if (found instanceof SpanLabel) {
            return ((SpanLabel) found).getText();
        }
        if (found instanceof Label) {
            return ((Label) found).getText();
        }
        if (found instanceof TextArea) {
            return ((TextArea) found).getText();
        }
        return "";
    }

    private void type(final String name, final String text) {
        until(() -> findByName(name) instanceof TextArea, 20000, "a field called " + name);
        CN.callSeriallyAndWait(() -> ((TextArea) findByName(name)).setText(text));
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
                // A row is a container holding its button: tap the form where
                // the row is, as a finger would.
                Form f = c.getComponentForm();
                int x = c.getAbsoluteX() + c.getWidth() / 2;
                int y = c.getAbsoluteY() + c.getHeight() / 2;
                f.pointerPressed(x, y);
                f.pointerReleased(x, y);
            }
        });
        waitFor(300);
    }

    private String firstNamed(final String prefix) {
        final String[] found = {""};
        CN.callSeriallyAndWait(() -> found[0] = firstNamed(Display.getInstance().getCurrent(), prefix));
        return found[0];
    }

    private static String firstNamed(Component c, String prefix) {
        if (c == null) {
            return "";
        }
        if (c.getName() != null && c.getName().startsWith(prefix) && c.isVisible()) {
            return c.getName();
        }
        if (c instanceof Container) {
            Container box = (Container) c;
            for (int i = 0; i < box.getComponentCount(); i++) {
                String inner = firstNamed(box.getComponentAt(i), prefix);
                if (inner.length() > 0) {
                    return inner;
                }
            }
        }
        return "";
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
        final String dir = System.getProperty("slate.shots.dir");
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
