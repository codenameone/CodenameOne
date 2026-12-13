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
import com.codename1.ui.Display;
import com.codename1.ui.Form;
import com.codename1.ui.Image;
import com.codename1.ui.TextArea;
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
        until(() -> isForm("Welcome") || isForm("Today") || isForm("Board"), 30000, "the first screen");
        if (!isForm("Welcome")) {
            signOut();
        }
        waitFor(1000);
        shot("welcome");

        signIn("tech@fieldline.example", "Today");
        until(() -> findByName("nextJob") != null || findByName("timeline") != null, 30000, "the day's jobs");
        waitFor(2500);
        shot("today");
        Component job = firstNamed("job-");
        if (job == null) {
            throw new RuntimeException("The technician's day has no job on it");
        }
        click(job.getName());
        waitForForm("Job");
        until(() -> findByName("checklist") != null, 20000, "the job's checklist");
        waitFor(1000);
        shot("job");
        back();
        waitForForm("Today");
        click("menu-open");
        click("menu-settings");
        waitForForm("Settings");
        waitFor(500);
        shot("settings");
        click("signOut");
        waitForForm("Welcome");

        signIn("dispatch@fieldline.example", "Board");
        until(() -> findByName("kpiScheduled") != null, 30000, "the board's figures");
        until(() -> findByName("crewBoard") != null, 30000, "the crew timeline");
        waitFor(1500);
        shot("board");
        click("boardView-gantt", "Gantt");
        until(() -> findByName("gantt") != null, 20000, "the Gantt chart");
        waitFor(1500);
        shot("gantt");
        click("boardView-map", "Map");
        waitFor(3000);
        shot("map");
        click("boardView-crew", "Crew");
        click("menu-open");
        click("menu-intake");
        waitForForm("Intake");
        until(() -> findByName("intakeBoard") != null, 20000, "the intake board");
        waitFor(1500);
        shot("intake");
        click("scheduleOnBoard");
        waitForForm("Board");
        click("menu-open");
        click("menu-timeOffQueue");
        waitForForm("TimeOffQueue");
        waitFor(2000);
        shot("timeoff");
        back();
        waitForForm("Board");
        click("menu-open");
        click("menu-reports");
        waitForForm("Staffing");
        until(() -> findByName("dayChart") != null, 60000, "the staffing report");
        waitFor(1000);
        shot("staffing");
        back();
        waitForForm("Board");
        click("menu-open");
        click("menu-jobs");
        waitForForm("Jobs");
        Component row = null;
        long deadline = System.currentTimeMillis() + 20000;
        while (row == null && System.currentTimeMillis() < deadline) {
            row = firstNamed("job-");
            waitFor(200);
        }
        if (row == null) {
            throw new RuntimeException("The jobs list is empty");
        }
        click(row.getName());
        until(() -> isForm("Job"), 20000, "a job from the list");
        waitFor(800);
        shot("jobs-detail");
        back();
        waitForForm("Jobs");
        back();
        waitForForm("Board");
        signOut();

        signIn("admin@fieldline.example", "Board");
        until(() -> findByName("kpiScheduled") != null, 30000, "the board's figures");
        click("menu-open");
        click("menu-crew");
        waitForForm("Crew");
        until(() -> firstNamed("tech-") != null, 20000, "the crew");
        waitFor(800);
        shot("crew");
        click(firstNamed("tech-").getName());
        waitForForm("CrewMember");
        waitFor(1500);
        shot("crew-member");
        back();
        waitForForm("Crew");
        back();
        waitForForm("Board");
        click("menu-open");
        click("menu-rates");
        waitForForm("Labour rates");
        until(() -> firstNamed("rate-") != null, 20000, "the rates");
        waitFor(800);
        shot("rates");
        back();
        waitForForm("Board");
        click("menu-open");
        click("menu-rules");
        waitForForm("Company settings");
        until(() -> findByName("breakMinutes") != null, 20000, "the rules");
        waitFor(800);
        shot("rules");
        back();
        waitForForm("Board");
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

    private void signOut() {
        click("menu-open");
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
