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

/// The app in a desktop window: the learner's home, the catalogue and a
/// course, the studio, and the admin's accounts, each captured.
public class DesktopTourTest extends E2e {
    @Override
    protected boolean desktop() {
        return true;
    }

    @Override
    protected boolean run() throws Exception {
        signIn(LEARNER, "LearnHome");
        settle();
        pace();
        shot("desktop-today");
        click("tab-courses");
        settle();
        pace();
        shot("desktop-courses");
        click("course-spanish-travel");
        waitForForm("Course");
        settle();
        pace();
        shot("desktop-course");
        back();
        waitForForm("LearnHome");
        signOut();

        signIn(ADMIN, "StudioHome");
        settle();
        pace();
        shot("desktop-studio");
        click("accounts");
        waitForForm("Accounts");
        settle();
        pace();
        shot("desktop-accounts");
        back();
        waitForForm("StudioHome");
        signOut();
        return true;
    }
}
