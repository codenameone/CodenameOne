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

import com.codename1.components.SpanLabel;
import com.codename1.io.Storage;
import com.codename1.ui.Button;
import com.codename1.ui.CN;
import com.codename1.ui.Component;
import com.codename1.ui.Container;
import com.codename1.ui.Display;
import com.codenameone.examples.ledge.net.Session;
import com.codenameone.examples.ledge.play.LedgeView;
import com.codenameone.examples.ledge.ui.EditorForm;

/// A level from words: a signed-in player asks for one in the editor, the
/// server has a language model draw it (or, with no model configured, builds
/// it from the words itself), the solver proves it, and the solver's run
/// finishes it. Either way the level is proven before it reaches the editor.
public class AiTest extends E2e {
    /// A model on a laptop can take minutes for one level; the simulator's
    /// default three minutes would end the run while it is still drawing.
    @Override
    public int getTimeoutMillis() {
        return 15 * 60 * 1000;
    }

    @Override
    protected boolean run() throws Exception {
        Film film = Film.start(System.getProperty("ledge.film.dir"));
        filming = film != null;
        try {
            return walk();
        } finally {
            if (film != null) {
                film.stop();
            }
        }
    }

    private boolean filming;

    /// Lets a filmed screen be seen before the walk moves on.
    private void dwell(int millis) {
        if (filming) {
            waitFor(millis);
        }
    }

    private boolean walk() throws Exception {
        click("signIn");
        waitForForm("signin");
        dwell(1200);
        click("registerButton");
        waitForForm("register");
        dwell(1000);
        String stamp = String.valueOf(System.currentTimeMillis() % 100000);
        type("displayName", "Painter" + stamp);
        type("email", "ai" + stamp + "@ledge.example");
        type("password", "a-long-password");
        dwell(1200);
        click("createButton");
        until(() -> Session.user() != null, 30000, "the new account");
        waitForForm("home");
        onEdt(() -> Storage.getInstance().deleteStorageFile("ledge-editor.sketch"));
        onEdt(EditorForm::open);
        waitForForm("editor");
        shot("ai-editor");
        dwell(2000);
        until(() -> has("describe"), 20000, "the Ask AI button");
        // Not click(): the press opens a modal dialog, which does not return
        // until it closes, and waiting for it here would wait forever.
        CN.callSerially(() -> {
            Button ask = (Button) findByName("describe");
            ask.pressed();
            ask.released();
        });
        until(() -> has("describeField"), 20000, "the describe dialog");
        type("describeField", "A cavern climb with ladders, spikes and a few coins");
        shot("ai-describe");
        dwell(2000);
        onEdt(() -> {
            Button make = button(Display.getInstance().getCurrent(), "Make it");
            make.pressed();
            make.released();
        });
        waitForForm("editor");
        until(() -> status().startsWith("Drawn by the model") || status().contains("built from your words")
                || status().startsWith("Built from your words"),
                600000, "the level from words");
        log("AI level: " + status());
        shot("ai-level");
        dwell(3000);
        click("check");
        until(() -> ((Button) findByName("watch")).isEnabled(), 120000, "the solver's proof");
        shot("ai-proven");
        dwell(2500);
        click("watch");
        waitForForm("play");
        LedgeView view = level();
        shot("ai-watch", view, 3000);
        assertTrue(playFor(view, filming ? 900000 : 90000), "the solver's run finishes the level made from words");
        until(() -> has("backToEditor"), 30000, "the play-test card");
        dwell(3000);
        click("backToEditor");
        waitForForm("editor");
        onEdt(com.codenameone.examples.ledge.ui.Nav::signOut);
        waitForForm("home");
        until(() -> Session.user() == null, 20000, "the sign-out");
        return true;
    }

    private String status() {
        SpanLabel l = (SpanLabel) findByName("editorStatus");
        return l == null ? "" : l.getText();
    }

    private static Button button(Component c, String text) {
        if (c instanceof Button && text.equals(((Button) c).getText())) {
            return (Button) c;
        }
        if (c instanceof Container) {
            Container k = (Container) c;
            for (int i = 0; i < k.getComponentCount(); i++) {
                Button b = button(k.getComponentAt(i), text);
                if (b != null) {
                    return b;
                }
            }
        }
        return null;
    }
}
