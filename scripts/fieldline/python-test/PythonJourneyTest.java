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

import com.codename1.io.FileSystemStorage;
import com.codename1.testing.AbstractTest;
import com.codename1.ui.Button;
import com.codename1.ui.CN;
import com.codename1.ui.Component;
import com.codename1.ui.Container;
import com.codename1.ui.Display;
import com.codename1.ui.Form;
import com.codename1.ui.Image;
import com.codename1.ui.TextArea;
import com.codename1.ui.animations.ComponentAnimation;
import com.codename1.ui.util.ImageIO;
import java.io.OutputStream;

/// The Python edition's journey, driven the way the crew drives it: by
/// component name, from the Python main module the entry class runs.
///
/// Nothing here names a client class, because the client is Python. Every
/// screen past the welcome is filled from the server through the generated
/// REST clients, called from Python, so a technician's day with a job on it
/// and a board with figures on it are the proof that path works end to end.
/// The technician opens a job and the settings and signs out; the
/// dispatcher goes through the board's three views, intake, time off and the
/// staffing report; the admin opens the crew, the rates and the rules.
public class PythonJourneyTest extends AbstractTest {
    private static final String PASSWORD = "fieldline-demo";

    @Override
    public boolean shouldExecuteOnEDT() {
        return false;
    }

    @Override
    public boolean runTest() throws Exception {
        CN.callSeriallyAndWait(() -> com.codename1.generated.python.PythonModules.runMain());
        // A session the simulator's secure storage kept from an earlier run
        // opens straight on a home screen: sign that one out first.
        until(() -> isForm("Welcome") || isForm("Today") || isForm("Board") || isForm("Console"), 30000, "the first screen");
        if (!isForm("Welcome")) {
            signOut();
        }
        waitFor(1000);
        shot("welcome");
        click("server");
        waitForForm("Server");
        waitFor(500);
        shot("server");
        back();
        waitForForm("Welcome");
        click("register");
        waitForForm("Register");
        waitFor(500);
        shot("register");
        back();
        waitForForm("Welcome");

        technician();
        dispatcher();
        admin();
        return true;
    }

    /// The technician's day: a job, the assistant, time off, working hours,
    /// the customer's sign-off and the profile. On a phone a job is a screen
    /// of its own; on a tablet the day shows it beside the route.
    private void technician() {
        signIn("tech@fieldline.example", "Today");
        until(() -> findByName("timeline") != null, 30000, "the day's jobs");
        until(() -> firstNamed("job-") != null, 30000, "a job on the day");
        waitFor(2500);
        shot("today");
        click(firstNamed("job-").getName());
        until(() -> findByName("checklist") != null, 20000, "the job's checklist");
        waitFor(1000);
        shot("job");
        int lines = 0;
        while (findByName("check-" + lines + "-PASS") != null) {
            lines++;
        }
        typedWhileItMoves();
        // What is typed while an answer is stored and the job read again stays.
        CN.callSeriallyAndWait(() -> {
            press("check-0-FAIL");
            ((TextArea) findByName("notes")).setText("Typed while it was stored");
        });
        until(() -> findByName("checkNote-0") != null, 20000, "the note under the failed line");
        waitFor(1500);
        assertEqual("Typed while it was stored", ((TextArea) findByName("notes")).getText());
        // Two taps are one step: they are not there yet.
        assertEqual("Start driving", ((Button) findByName("jobAction")).getText());
        CN.callSeriallyAndWait(() -> {
            press("jobAction");
            press("jobAction");
        });
        until(() -> findByName("jobAction") instanceof Button && enabled("jobAction"), 20000, "the next step");
        waitFor(3000);
        assertEqual("I've arrived", ((Button) findByName("jobAction")).getText());
        // Arrive and answer the rest: the customer can sign then. The server answers
        // the arrival when the plan is made again, after some of the lines are
        // answered, and must not take them back.
        click("jobAction");
        until(() -> "Complete job".equals(((Button) findByName("jobAction")).getText()), 20000, "the work on site");
        assertFalse(enabled("getSignature"));
        for (int i = 1; i < lines; i++) {
            click("check-" + i + "-PASS");
        }
        // A screen that is filled while it moves is without its lines for a moment.
        until(() -> enabled("getSignature")
                && !Display.getInstance().getCurrent().getAnimationManager().isAnimating(), 20000, "the customer's turn");
        // An answer that changes while the record is stored is signed as it is then.
        CN.callSeriallyAndWait(() -> {
            press("getSignature");
            press("check-1-FAIL");
        });
        waitForForm("SignOff");
        assertEqual(2, failures(Display.getInstance().getCurrent().getContentPane()));
        until(() -> findByName("signaturePad") != null, 20000, "the signature pad");
        waitFor(800);
        shot("signoff");
        back();
        until(() -> findByName("checklist") != null, 20000, "the job again");
        if (isForm("Job")) {
            back();
            waitForForm("Today");
        }
        go("assistant", "Assistant");
        until(() -> findByName("thread") != null, 20000, "the assistant's thread");
        waitFor(1000);
        shot("assistant");
        back();
        waitForForm("Today");
        go("timeOff", "TimeOff");
        waitFor(1500);
        shot("timeoff-request");
        back();
        waitForForm("Today");
        go("availability", "Availability");
        waitFor(1500);
        shot("availability");
        back();
        waitForForm("Today");
        go("settings", "Settings");
        waitFor(500);
        shot("settings");
        click("profile");
        waitForForm("Profile");
        waitFor(800);
        shot("profile");
        back();
        waitForForm("Settings");
        click("signOut");
        waitForForm("Welcome");
    }

    /// An answer that redraws the page while something on the form moves, as a toast
    /// does when it slides away. What is typed then is not lost.
    private void typedWhileItMoves() {
        final boolean[] moving = {true};
        CN.callSeriallyAndWait(() -> {
            Display.getInstance().getCurrent().getAnimationManager().addAnimation(new ComponentAnimation() {
                @Override
                public boolean isInProgress() {
                    return moving[0];
                }

                @Override
                protected void updateState() {
                    // It only takes its time.
                }
            });
            press("check-0-FAIL");
        });
        // The answer is stored and the job read again meanwhile.
        waitFor(2000);
        type("notes", "Typed while something moved");
        CN.callSeriallyAndWait(() -> moving[0] = false);
        until(() -> findByName("checkNote-0") != null && findByName("notes") != null
                && !Display.getInstance().getCurrent().getAnimationManager().isAnimating(), 20000,
                "the note under the failed line");
        assertEqual("Typed while something moved", ((TextArea) findByName("notes")).getText());
        // Stored with the next answer, which takes the note under the line away again.
        CN.callSeriallyAndWait(() -> press("check-0-PASS"));
        until(() -> findByName("checklist") != null && findByName("checkNote-0") == null, 20000, "the line to pass");
        waitFor(500);
        assertEqual("Typed while something moved", ((TextArea) findByName("notes")).getText());
    }

    /// The dispatcher: the board in its three views, a new job, intake, the
    /// planner's runs, time off and staffing. On a wide screen the board is
    /// the console's, and the other places are pages of it.
    private void dispatcher() {
        String home = signIn("dispatch@fieldline.example", "Board", "Console");
        until(() -> findByName("kpiScheduled") != null, 30000, "the board's figures");
        until(() -> findByName("crewBoard") != null, 30000, "the crew timeline");
        waitFor(1500);
        shot(isForm("Console") ? "console" : "board");
        click("boardView-gantt", "Gantt");
        until(() -> findByName("gantt") != null, 20000, "the Gantt chart");
        waitFor(1500);
        shot("gantt");
        click("boardView-map", "Map");
        waitFor(3000);
        shot("map");
        click("boardView-crew", "Crew");
        if (findByName("newJob") != null) {
            click("newJob");
        } else {
            go("newJob", "NewJob");
        }
        waitForForm("NewJob");
        waitFor(800);
        shot("newjob");
        back();
        waitForForm(home);
        page("intake", "Intake", home);
        until(() -> findByName("intakeBoard") != null, 20000, "the intake board");
        waitFor(1500);
        shot("intake");
        leave(home);
        page("runs", "Runs", home);
        until(() -> firstNamed("run-") != null, 30000, "a planner run");
        waitFor(800);
        shot("runs");
        click(firstNamed("run-").getName());
        until(() -> findByName("runCard") != null || findByName("changes") != null, 20000, "the run");
        waitFor(1000);
        shot("run");
        back();
        waitFor(500);
        leave(home);
        page(isForm("Console") ? "timeoff" : "timeOffQueue", "TimeOffQueue", home);
        waitFor(2000);
        shot("timeoff");
        leave(home);
        page("reports", "Staffing", home);
        until(() -> findByName("dayChart") != null, 60000, "the staffing report");
        waitFor(1000);
        shot("staffing");
        leave(home);
        page("jobs", "Jobs", home);
        until(() -> firstNamed("job-") != null, 20000, "the jobs");
        click(firstNamed("job-").getName());
        until(() -> findByName("jobDetails") != null || isForm("Job"), 20000, "a job from the list");
        waitFor(800);
        shot("jobs-detail");
        if (isForm("Job")) {
            back();
            waitForForm("Jobs");
        }
        leave(home);
        signOut();
    }

    /// The admin's pages: the crew and a member, the rates and the rules.
    private void admin() {
        String home = signIn("admin@fieldline.example", "Board", "Console");
        until(() -> findByName("kpiScheduled") != null, 30000, "the board's figures");
        page("crew", "Crew", home);
        until(() -> firstNamed("tech-") != null, 20000, "the crew");
        waitFor(800);
        shot("crew");
        click(firstNamed("tech-").getName());
        until(() -> findByName("saveTech") != null, 20000, "a crew member");
        waitFor(1500);
        shot("crew-member");
        if (!isForm("Console")) {
            back();
            waitForForm("Crew");
        }
        leave(home);
        page("rates", "Labour rates", home);
        until(() -> firstNamed("rate-") != null, 20000, "the rates");
        waitFor(800);
        shot("rates");
        leave(home);
        page("rules", "Company settings", home);
        until(() -> findByName("breakMinutes") != null, 20000, "the rules");
        waitFor(800);
        shot("rules");
        leave(home);
        signOut();
    }

    /// A place from the side menu: a screen of its own on a phone.
    private void go(String place, String form) {
        if (findByName("menu-open") != null) {
            click("menu-open");
        }
        click("menu-" + place);
        waitForForm(form);
    }

    /// A back-office place: a page of the console, or a screen from the
    /// board's menu on a phone.
    private void page(String place, String form, String home) {
        if ("Console".equals(home)) {
            click("nav-" + place);
            waitFor(1000);
        } else {
            go(place, form);
        }
    }

    /// Back to the board from a page reached with [#page].
    private void leave(String home) {
        if ("Console".equals(home)) {
            click("nav-board");
            return;
        }
        if (!isForm(home)) {
            back();
        }
        waitForForm(home);
    }

    private boolean enabled(String name) {
        Component c = findByName(name);
        return c != null && c.isEnabled();
    }

    /// Signs in and answers the home screen it opened on: one of `homes`.
    private String signIn(String email, String... homes) {
        click("signIn");
        waitForForm("SignIn");
        type("email", email);
        type("password", PASSWORD);
        click("submit");
        // The first sign-in on a device asks about usage statistics.
        until(() -> home(homes) != null || isForm("Consent"), 30000, "the home screen");
        if (isForm("Consent")) {
            click("consentNo");
        }
        until(() -> home(homes) != null, 30000, "the home screen");
        waitFor(300);
        return home(homes);
    }

    private String home(String... homes) {
        for (String h : homes) {
            if (isForm(h)) {
                return h;
            }
        }
        return null;
    }

    private void signOut() {
        if (findByName("menu-open") != null) {
            click("menu-open");
        }
        click("menu-signOut");
        waitForForm("Welcome");
    }

    /// The first component on the screen whose name starts with `prefix`.
    private Component firstNamed(String prefix) {
        Form f = Display.getInstance().getCurrent();
        return f == null ? null : firstNamed(f, prefix);
    }

    private static Component firstNamed(Component c, String prefix) {
        if (c.getName() != null && c.getName().startsWith(prefix)) {
            return c;
        }
        if (c instanceof com.codename1.ui.Container) {
            com.codename1.ui.Container box = (com.codename1.ui.Container) c;
            for (int i = 0; i < box.getComponentCount(); i++) {
                Component found = firstNamed(box.getComponentAt(i), prefix);
                if (found != null) {
                    return found;
                }
            }
        }
        return null;
    }

    private void back() {
        CN.callSeriallyAndWait(() -> Display.getInstance().getCurrent().getBackCommand().actionPerformed(null));
    }

    /// A segment of a choice row: found by `name`, or else by its `text`.
    private void click(String name, String text) {
        if (findByName(name) == null) {
            final String label = text;
            CN.callSeriallyAndWait(() -> {
                Component b = byText(Display.getInstance().getCurrent(), label);
                if (b instanceof Button) {
                    ((Button) b).pressed();
                    ((Button) b).released();
                }
            });
            return;
        }
        click(name);
    }

    private static Component byText(Component c, String text) {
        if (c instanceof Button && text.equals(((Button) c).getText())) {
            return c;
        }
        if (c instanceof com.codename1.ui.Container) {
            com.codename1.ui.Container box = (com.codename1.ui.Container) c;
            for (int i = 0; i < box.getComponentCount(); i++) {
                Component found = byText(box.getComponentAt(i), text);
                if (found != null) {
                    return found;
                }
            }
        }
        return null;
    }

    private void click(final String name) {
        until(() -> findByName(name) != null, 20000, "a component called " + name);
        CN.callSeriallyAndWait(() -> {
            Component c = findByName(name);
            if (c instanceof Button) {
                ((Button) c).pressed();
                ((Button) c).released();
            } else {
                c.pointerPressed(c.getAbsoluteX() + 2, c.getAbsoluteY() + 2);
                c.pointerReleased(c.getAbsoluteX() + 2, c.getAbsoluteY() + 2);
            }
        });
        waitFor(300);
    }

    /// How many failed lines the summary of the sign-off names.
    private static int failures(Container in) {
        int out = 0;
        for (int i = 0; i < in.getComponentCount(); i++) {
            Component c = in.getComponentAt(i);
            if (c instanceof TextArea && ((TextArea) c).getText().startsWith("\u2022 ")) {
                out++;
            } else if (c instanceof Container) {
                out += failures((Container) c);
            }
        }
        return out;
    }

    private void press(String name) {
        Button b = (Button) findByName(name);
        b.pressed();
        b.released();
    }

    private void type(final String name, final String text) {
        until(() -> findByName(name) instanceof TextArea, 20000, "a field called " + name);
        CN.callSeriallyAndWait(() -> ((TextArea) findByName(name)).setText(text));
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

    /// The screen as the crew sees it, captured from the display.
    private void shot(final String name) {
        final String dir = System.getProperty("fieldline.shots.dir");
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
