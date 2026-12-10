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
package com.codenameone.examples.ledge;

import com.codenameone.examples.ledge.play.LedgeView;
import com.codenameone.examples.ledge.ui.Runs;

/// A guest plays with no account: the map, the first level cleared by the
/// solver's recorded run, the result card with its stars, and the sky world
/// in 2.5D. Nothing is submitted, and the card says how to get on the boards.
public class GuestTest extends E2e {
    @Override
    protected boolean run() throws Exception {
        shot("home");
        click("play");
        waitForForm("worlds");
        shot("worlds");
        pilot("1-1");
        click("level-1-1");
        waitForForm("play");
        LedgeView view = level();
        shot("level-1-1-start", view, 900);
        shot("level-1-1-run", view, 4000);
        shot("level-1-1-later", view, 9000);
        assertTrue(playFor(view, 60000), "the solver's run reaches the end of 1-1");
        awaitResult("the end of the guest run");
        assertTrue(has("stars"), "a cleared level shows its stars");
        shot("result-cleared");
        click("menuFromResult");
        waitForForm("worlds");

        pilot("4-1");
        onEdt(() -> Runs.play("4-1"));
        waitForForm("play");
        view = level();
        shot("level-4-1-depth", view, 5000);
        shot("level-4-1-depth-later", view, 6000);
        onEdt(() -> com.codenameone.examples.ledge.ui.Nav.home());
        waitForForm("home");
        return true;
    }
}
