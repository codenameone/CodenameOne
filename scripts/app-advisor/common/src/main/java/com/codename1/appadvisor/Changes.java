/*
 * Copyright (c) 2026, Codename One and/or its affiliates. All rights reserved.
 * DO NOT ALTER OR REMOVE COPYRIGHT NOTICES OR THIS FILE HEADER.
 * This code is free software; you can redistribute it and/or modify it
 * under the terms of the GNU General Public License version 2 only, as
 * published by the Free Software Foundation.  Codename One designates this
 * particular file as subject to the "Classpath" exception as provided
 * by Oracle in the LICENSE file that accompanied this code.
 *
 * This code is distributed in the hope that it will be useful, but WITHOUT
 * ANY WARRANTY; without even the implied warranty of MERCHANTABILITY or
 * FITNESS FOR A PARTICULAR PURPOSE.  See the GNU General Public License
 * version 2 for more details (a copy is included in the LICENSE file that
 * accompanied this code).
 *
 * You should have received a copy of the GNU General Public License version
 * 2 along with this work; if not, write to the Free Software Foundation,
 * Inc., 51 Franklin St, Fifth Floor, Boston, MA 02110-1301 USA.
 *
 * Please contact Codename One through http://www.codenameone.com/ if you
 * need additional information or have any questions.
 */
package com.codename1.appadvisor;

import com.codename1.components.SpanLabel;
import com.codename1.ui.Button;
import com.codename1.ui.CN;
import com.codename1.ui.Component;
import com.codename1.ui.Dialog;
import com.codename1.ui.TextArea;
import com.codename1.ui.layouts.BorderLayout;
import com.codename1.ui.layouts.BoxLayout;
import com.codename1.ui.layouts.FlowLayout;

import java.util.Map;

/// The dialogs beside the editor: dismissing a finding and leaving a change that is not saved.
final class Changes {
    private Changes() {
    }

    /// Whether a finding can be dismissed. One about the file of dismissed findings is put right there.
    static boolean canDismiss(Map<String, Object> check) {
        String id = Data.s(check, "id", "");
        return !"ACCEPT-NO-REASON".equals(id) && !"STALE-ACCEPT".equals(id);
    }

    /// Dismisses a finding with a reason: it is right about the code and does not apply.
    static void accept(final AppAdvisor app, Map<String, Object> check) {
        final String id = Data.s(check, "id");
        // By name where it has one: a place can hold several findings of a rule.
        String subject = Data.s(check, "subject", "");
        final String where = subject.length() > 0 ? subject : Data.s(check, "where", "");
        final TextArea text = field("", "Why it does not apply, as you would tell the reviewer");
        final Dialog d = dialog("Dismiss " + id);
        d.add(new SpanLabel(Data.s(check, "message", ""), "StudioMessage"));
        d.add(text);
        d.add(new SpanLabel("The finding stops counting, and nothing in the application changes. The reason goes to "
                + "store-audit-accepted.txt, and into the draft of the review notes.",
                "StudioHint"));
        d.add(buttons(d, "Dismiss", () -> {
            String reason = text.getText().trim();
            if (reason.length() > 0) {
                d.dispose();
                write(app, () -> AppAdvisor.getService().accept(id, where, reason));
            }
        }));
        d.showPacked(BorderLayout.CENTER, false);
    }

    private interface Change {
        String make();
    }

    private static void write(final AppAdvisor app, final Change change) {
        AppAdvisor.off(() -> {
            final String problem = Data.error(Data.parse(change.make()));
            CN.callSerially(() -> {
                if (problem != null) {
                    failed("The project was not changed", problem);
                }
                app.reviewAsync(true);
            });
        });
    }

    /// Goes on when nothing would be lost, or when the developer says so.
    static void leave(FixView v, Runnable then) {
        if (v == null || !v.isDirty() || Dialog.show("Leave without saving?", "The change of " + v.getPath()
                + " is not saved.", "Leave", "Stay")) {
            then.run();
        }
    }

    private static void failed(String title, String message) {
        Dialog.show(title, message, "OK", null);
    }

    private static Dialog dialog(String title) {
        Dialog d = new Dialog(title, BoxLayout.y());
        d.setDisposeWhenPointerOutOfBounds(false);
        return d;
    }

    private static TextArea field(String value, String hint) {
        TextArea t = new TextArea(value == null ? "" : value, 3, 60);
        t.setHint(hint);
        t.setSingleLineTextArea(false);
        return t;
    }

    private static Component buttons(final Dialog d, String action, final Runnable r) {
        Button cancel = new Button("Cancel", "StudioTool");
        cancel.addActionListener(e -> d.dispose());
        Button ok = new Button(action, "StudioToolOn");
        ok.addActionListener(e -> r.run());
        return FlowLayout.encloseRight(cancel, ok);
    }
}
