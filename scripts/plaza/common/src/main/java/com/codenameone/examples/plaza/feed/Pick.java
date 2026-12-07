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
package com.codenameone.examples.plaza.feed;

import com.codename1.ui.Button;
import com.codename1.ui.Dialog;
import com.codename1.ui.layouts.BoxLayout;
import com.codenameone.examples.plaza.ui.Lang;
import java.util.List;

/// A short list to choose one thing from, in a dialog.
public final class Pick {
    /// What was chosen.
    public interface Picked {
        void picked(int index);
    }

    private Pick() {
    }

    /// @param labels what each choice says, translated here
    public static void show(String title, List<String> labels, final Picked picked) {
        final Dialog dialog = new Dialog(Lang.tr(title));
        dialog.setLayout(BoxLayout.y());
        for (int iter = 0; iter < labels.size(); iter++) {
            final int index = iter;
            Button choice = new Button(Lang.tr(labels.get(iter)), "WlSheetRow");
            choice.setName("pick-" + iter);
            choice.addActionListener(e -> {
                dialog.dispose();
                picked.picked(index);
            });
            dialog.add(choice);
        }
        // A sheet the width of the screen, with a way out that is not a tap on
        // the shade, reads as the platform's action sheet.
        Button cancel = new Button(Lang.tr("Cancel"), "WlSheetCancel");
        cancel.setName("pick-cancel");
        cancel.addActionListener(e -> dialog.dispose());
        dialog.add(cancel);
        dialog.showStretched(com.codename1.ui.layouts.BorderLayout.SOUTH, true);
    }
}
