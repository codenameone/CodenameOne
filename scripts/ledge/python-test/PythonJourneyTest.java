/*
 * Copyright (c) 2026, Codename One and/or its affiliates. All rights reserved.
 * DO NOT ALTER OR REMOVE COPYRIGHT NOTICES OR THIS FILE HEADER.
 * This code is free software; you can redistribute it and/or modify it
 * under the terms of the GNU General Public License version 2 only, as
 * published by the Free Software Foundation.  Codename One designates this
 * particular file as subject to the "Classpath" exception as provided
 * by Oracle in the LICENSE file that accompanied this code.
 */
package com.codenameone.examples.ledge;

import com.codename1.testing.AbstractTest;
import com.codename1.ui.Button;
import com.codename1.ui.CN;
import com.codename1.ui.Component;
import com.codename1.ui.Display;
import com.codename1.ui.Form;
import com.codename1.ui.Image;
import com.codename1.ui.TextArea;
import com.codename1.ui.util.ImageIO;
import java.io.FileOutputStream;
import java.io.OutputStream;

/// The Python edition's journey, driven the way a player drives it: by
/// component name, from the Python main module the entry class runs.
///
/// Nothing here names a client class, because the client is Python. The
/// sign-in reaches the server through the generated REST clients, called
/// from Python, so a signed-in home screen (no "Sign in" button left
/// on it) is the proof that path works end to end.
public class PythonJourneyTest extends AbstractTest {
    @Override
    public boolean shouldExecuteOnEDT() {
        return false;
    }

    @Override
    public boolean runTest() throws Exception {
        CN.callSeriallyAndWait(() -> com.codename1.generated.python.PythonModules.runMain());
        waitForForm("home");
        shot("home");
        waitFor(1500);
        // A session the simulator's secure storage kept from an earlier run
        // opens straight on the signed-in home screen.
        if (has("signIn")) {
            click("signIn");
            waitForForm("signin");
            type("email", "player@ledge.example");
            type("password", "ledge-demo");
            click("signInButton");
        }
        until(() -> isForm("home") && !has("signIn"), 30000, "the signed-in home screen");
        waitFor(1000);
        shot("signed-in");
        click("play");
        waitForForm("worlds");
        shot("worlds");
        click("level-1-1");
        waitForForm("play");
        waitFor(3000);
        shot("level-1-1");
        return true;
    }

    private void click(final String name) {
        until(() -> has(name), 20000, "a component called " + name);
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

    private void shot(final String name) {
        final String dir = System.getProperty("ledge.shots.dir");
        if (dir == null) {
            return;
        }
        CN.callSeriallyAndWait(() -> {
            Form f = Display.getInstance().getCurrent();
            if (f == null) {
                return;
            }
            Image img = Image.createImage(f.getWidth(), f.getHeight());
            f.paintComponent(img.getGraphics(), true);
            try (OutputStream out = new FileOutputStream(dir + "/python-" + name + ".png")) {
                ImageIO.getImageIO().save(img, out, ImageIO.FORMAT_PNG, 1);
            } catch (java.io.IOException e) {
                throw new RuntimeException(e);
            }
        });
    }
}
