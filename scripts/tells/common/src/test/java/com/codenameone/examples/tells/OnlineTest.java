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

import com.codename1.ui.Component;
import com.codename1.ui.Display;
import com.codename1.ui.Form;

/// A private table on the real server: open it, see its code, deal with
/// bots in the empty seats, play some hands by pressing the action bar,
/// throw a tomato, and leave.
public class OnlineTest extends E2e {
    @Override
    protected boolean run() throws Exception {
        click("signIn");
        signIn(PLAYER);
        waitForForm("home");
        click("playFriends");
        waitForForm("online");
        click("openTable");
        until(() -> has("roomCode"), 20000, "the table code");
        shot("online-room");
        click("startTable");
        until(() -> {
            Form f = Display.getInstance().getCurrent();
            return f != null && "onlinePlay".equals(f.getName());
        }, 20000, "the online table");
        long end = System.currentTimeMillis() + 20000;
        int acted = 0;
        boolean threw = false;
        while (System.currentTimeMillis() < end) {
            if (shown(findByName("call"))) {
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
        assertTrue(acted > 0, "it was the player's turn at least once");
        click("leaveTable");
        waitForForm("home");
        return true;
    }

    /// Whether `c` is on screen: it and every container above it visible.
    /// The answer buttons sit in a row inside the action bar, and the bar is
    /// what hides after an action; testing only the row clicked a hidden
    /// button and sent the server an action out of turn ("It is not your
    /// turn") every pass of the loop.
    private static boolean shown(Component c) {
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
}
