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
package com.codenameone.examples.tells;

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

/// The Python edition's journey, driven the way a player drives it: by
/// component name, from the Python main module the entry class runs.
///
/// Nothing here names a client class, because the client is Python. The
/// sign-in reaches the server through the generated REST clients, called
/// from Python, so a signed-in home screen (no "Sign in" button left on it)
/// is the proof that path works end to end. A cash game is played by
/// pressing the action bar and cashed out from the pause sheet, so the
/// result card carries the server's answer to the submitted session. The
/// trainer is entered without the camera. The private table goes through
/// the table socket: open, deal to the bots, play, throw a tomato, leave.
public class PythonJourneyTest extends AbstractTest {
    @Override
    public boolean shouldExecuteOnEDT() {
        return false;
    }

    @Override
    public boolean runTest() throws Exception {
        CN.callSeriallyAndWait(() -> com.codename1.generated.python.PythonModules.runMain());
        waitForForm("home");
        waitFor(2500);
        shot("home");
        // A session the simulator's secure storage kept from an earlier run
        // opens straight on the signed-in home screen.
        if (has("signIn")) {
            click("signIn");
            waitForForm("signin");
            type("email", "player@tells.example");
            type("password", "tells-demo");
            click("signInButton");
        }
        until(() -> isForm("home") && !has("signIn"), 30000, "the signed-in home screen");
        waitFor(1500);
        shot("signed-in");

        click("playSolo");
        waitForForm("play");
        playFor(15000);
        shot("solo");
        click("pause");
        click("cashOut");
        until(() -> has("menuFromResult"), 60000, "the end-of-session card");
        waitFor(1800);
        shot("result");
        click("menuFromResult");
        waitForForm("home");

        click("playTrainer");
        waitForForm("play");
        click("trainerNoCamera");
        playFor(6000);
        shot("trainer");
        click("pause");
        click("cashOut");
        until(() -> has("menuFromResult"), 60000, "the trainer's result card");
        click("menuFromResult");
        waitForForm("home");

        click("playFriends");
        waitForForm("online");
        click("openTable");
        until(() -> has("roomCode"), 20000, "the table code");
        waitFor(500);
        shot("online-room");
        click("startTable");
        waitForForm("onlinePlay");
        long end = System.currentTimeMillis() + 20000;
        int acted = 0;
        boolean threw = false;
        while (System.currentTimeMillis() < end) {
            if (visible("call")) {
                click("call");
                acted++;
                waitFor(600);
            }
            if (!threw && acted > 0) {
                click("emote-tomato");
                threw = true;
            }
            waitFor(150);
        }
        shot("online-table");
        if (acted == 0) {
            throw new RuntimeException("It was never the player's turn at the online table");
        }
        click("leaveTable");
        waitForForm("home");

        click("boards");
        waitForForm("boards");
        waitFor(2500);
        shot("boards");
        back();
        waitForForm("home");
        click("shop");
        waitForForm("shop");
        waitFor(2000);
        shot("shop");
        back();
        waitForForm("home");
        return true;
    }

    /// Answers whenever the action bar asks, for `millis` of real time.
    private void playFor(long millis) {
        long end = System.currentTimeMillis() + millis;
        while (System.currentTimeMillis() < end) {
            if (visible("call")) {
                click("call");
                waitFor(500);
            } else if (visible("fold")) {
                click("fold");
                waitFor(500);
            }
            waitFor(150);
        }
    }

    private boolean visible(String name) {
        // Every container above it too: the answer buttons sit in a row
        // inside the action bar, and the bar is what hides after an action.
        // Testing only the row clicked a hidden button and sent the server
        // an action out of turn ("It is not your turn").
        Component c = findByName(name);
        if (c == null) {
            return false;
        }
        for (Component x = c; x != null; x = x.getParent()) {
            if (!x.isVisible()) {
                return false;
            }
        }
        return true;
    }

    private void back() {
        CN.callSeriallyAndWait(() -> {
            Form f = Display.getInstance().getCurrent();
            Command c = f.getBackCommand();
            c.actionPerformed(new ActionEvent(f));
        });
    }

    private void click(final String name) {
        // pressed() works on a disabled button as well, which no player can press.
        // "Open a table" is one until the server is ready, and its message was lost.
        until(() -> {
            Component c = findByName(name);
            return c != null && c.isEnabled();
        }, 20000, "an enabled component called " + name);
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

    /// The screen as the player sees it: captured from the display, as the
    /// Java edition's tests do, so the GPU-drawn table is in the picture too.
    private void shot(final String name) {
        final String dir = System.getProperty("tells.shots.dir");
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
