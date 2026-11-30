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

import com.codename1.io.Storage;
import com.codename1.ui.Button;
import com.codename1.components.SpanLabel;
import com.codenameone.examples.ledge.play.LedgeView;
import com.codenameone.examples.ledge.ui.EditorForm;

/// The level editor: a fresh level painted on, a generated one proven
/// finishable by the solver, and the solver's own run watched in the game's
/// view before going back to editing.
public class EditorTest extends E2e {
    @Override
    protected boolean run() throws Exception {
        onEdt(() -> Storage.getInstance().deleteStorageFile("ledge-editor.sketch"));
        onEdt(EditorForm::open);
        waitForForm("editor");
        shot("editor");
        click("brush-94");
        touch("editorCanvas");
        click("theme");
        shot("editor-cavern");
        click("surprise");
        until(() -> status().startsWith("A new level"), 120000, "a generated level");
        shot("editor-generated");
        click("check");
        until(() -> ((Button) findByName("watch")).isEnabled(), 120000, "the solver's proof");
        shot("editor-proven");
        click("watch");
        waitForForm("play");
        LedgeView view = level();
        shot("editor-watch", view, 3000);
        assertTrue(playFor(view, 90000), "the solver's run finishes the generated level");
        until(() -> has("backToEditor"), 30000, "the play-test card");
        shot("editor-test-result");
        click("backToEditor");
        waitForForm("editor");
        onEdt(() -> com.codenameone.examples.ledge.ui.Nav.home());
        waitForForm("home");
        return true;
    }

    private String status() {
        SpanLabel l = (SpanLabel) findByName("editorStatus");
        return l == null ? "" : l.getText();
    }
}
