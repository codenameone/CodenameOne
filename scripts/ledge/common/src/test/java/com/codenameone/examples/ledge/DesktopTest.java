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
import com.codename1.ui.Tabs;
import com.codenameone.examples.ledge.play.LedgeView;
import com.codenameone.examples.ledge.ui.EditorForm;
import com.codenameone.examples.ledge.ui.Nav;
import com.codenameone.examples.ledge.ui.Runs;

/// The desktop pass, and the tour the demo recording follows: the app in a
/// laptop-sized window -- a level and the 2.5D sky, the editor proving a
/// generated level and watching the solver finish it, a race against the
/// best run on the boards, and the console's death heat map.
public class DesktopTest extends E2e {
    @Override
    protected boolean desktop() {
        return true;
    }

    @Override
    protected boolean run() throws Exception {
        shot("desktop-home");
        waitFor(3000);
        click("play");
        waitForForm("worlds");
        shot("desktop-worlds");
        pilot("2-1");
        onEdt(() -> Runs.play("2-1"));
        waitForForm("play");
        LedgeView view = level();
        shot("desktop-level-2-1", view, 8000);
        pilot("4-1");
        onEdt(() -> Runs.play("4-1"));
        waitForForm("play");
        view = level();
        shot("desktop-level-4-1-depth", view, 9000);

        onEdt(() -> Storage.getInstance().deleteStorageFile("ledge-editor.sketch"));
        onEdt(EditorForm::open);
        waitForForm("editor");
        shot("desktop-editor");
        click("surprise");
        until(() -> status().startsWith("A new level"), 120000, "a generated level");
        waitFor(1500);
        click("check");
        until(() -> ((Button) findByName("watch")).isEnabled(), 120000, "the solver's proof");
        shot("desktop-editor-proven");
        waitFor(1500);
        click("watch");
        waitForForm("play");
        shot("desktop-editor-watch", level(), 8000);

        onEdt(Nav::home);
        waitForForm("home");
        click("signIn");
        waitForForm("signin");
        signIn(ADMIN);
        waitForForm("home");
        shot("desktop-home-signed-in");
        click("boards");
        waitForForm("boards");
        until(() -> has("boardRows"), 10000, "the board");
        shot("desktop-boards");
        waitFor(1500);
        until(() -> findByNamePrefix("race-") != null, 10000, "a run to race");
        pilot("1-1");
        click(findByNamePrefix("race-").getName());
        waitForForm("play");
        shot("desktop-race", level(), 8000);

        onEdt(Nav::home);
        waitForForm("home");
        click("console");
        waitForForm("console");
        shot("desktop-console-today");
        waitFor(1500);
        final Tabs tabs = (Tabs) findByType(Tabs.class);
        onEdt(() -> tabs.setSelectedIndex(5));
        until(() -> has("heatmap"), 15000, "the death map");
        waitFor(2500);
        shot("desktop-console-deaths");
        return true;
    }

    private String status() {
        SpanLabel l = (SpanLabel) findByName("editorStatus");
        return l == null ? "" : l.getText();
    }
}
