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

import com.codenameone.examples.tells.ui.Nav;
import com.codenameone.examples.tells.ui.PlayForm;

/// The desktop window, for the developer guide's figures: the home page, a
/// table in a wide room, the boards, the shop and the admin console with its
/// side bar. Runs only in the desktop pass (`tells.e2e.desktop=true`).
public class DesktopShotsTest extends E2e {
    @Override
    protected boolean desktop() {
        return true;
    }

    @Override
    public int getTimeoutMillis() {
        return 300000;
    }

    @Override
    protected boolean run() throws Exception {
        click("signIn");
        waitForForm("signin");
        signIn(ADMIN);
        waitForForm("home");
        waitFor(1500);
        shot("desktop-home");
        click("playSolo");
        waitForForm("play");
        PlayForm view = table();
        driveFor(view, 5000);
        shot("desktop-table", view);
        finish(view);
        onEdt(Nav::home);
        waitForForm("home");
        click("boards");
        waitForForm("boards");
        waitFor(1500);
        shot("desktop-boards");
        onEdt(Nav::home);
        waitForForm("home");
        click("shop");
        waitForForm("shop");
        waitFor(1500);
        shot("desktop-shop");
        onEdt(Nav::home);
        waitForForm("home");
        click("console");
        waitForForm("console");
        waitFor(3500);
        shot("desktop-console");
        return true;
    }
}
