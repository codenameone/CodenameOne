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
import com.codename1.ui.Container;
import com.codename1.ui.Dialog;
import com.codename1.ui.Label;
import com.codename1.ui.TextArea;
import com.codename1.ui.layouts.BorderLayout;
import com.codename1.ui.layouts.BoxLayout;
import com.codename1.ui.layouts.FlowLayout;

import java.util.List;
import java.util.Map;

/// The dialogs that change the project, each after showing exactly what it will write.
final class Changes {
    private Changes() {
    }

    /// Shows what setting or removing a hint changes in the settings file, and changes it when asked.
    static void fix(final AppAdvisor app, final String hint, final String value, boolean needsText) {
        if (needsText) {
            final TextArea text = field("", value);
            final Dialog d = dialog("Write the text");
            d.add(new SpanLabel("The text of " + hint + ". The user reads it when the system asks, so say what this "
                    + "application does with the access." + (value == null ? "" : " For example: " + value),
                    "StudioMessage"));
            d.add(text);
            d.add(buttons(d, "Show the change", () -> {
                String t = text.getText().trim();
                if (t.length() > 0) {
                    d.dispose();
                    CN.callSerially(() -> preview(app, hint, t));
                }
            }));
            d.showPacked(BorderLayout.CENTER, false);
            return;
        }
        preview(app, hint, value);
    }

    private static void preview(final AppAdvisor app, final String hint, final String value) {
        AppAdvisor.off(() -> {
            final Map<String, Object> change = Data.parse(AppAdvisor.getService().preview(hint, value));
            CN.callSerially(() -> {
                if (Data.error(change) != null) {
                    failed("The project was not changed", Data.error(change));
                    return;
                }
                final Dialog d = dialog("Change the project");
                d.add(new SpanLabel(Data.s(change, "file"), "StudioMessage"));
                lines(d, Data.strings(change, "removed"), "- ", "AdvisorRemoved");
                lines(d, Data.strings(change, "added"), "+ ", "AdvisorAdded");
                d.add(buttons(d, "Apply", () -> {
                    d.dispose();
                    write(app, () -> AppAdvisor.getService().apply(hint, value));
                }));
                d.showPacked(BorderLayout.CENTER, false);
            });
        });
    }

    private static void lines(Dialog d, List<String> lines, String mark, String uiid) {
        for (String l : lines) {
            d.add(new SpanLabel(mark + l, uiid));
        }
    }

    /// Accepts a finding with a reason.
    static void accept(final AppAdvisor app, Map<String, Object> check) {
        final String id = Data.s(check, "id");
        // By name where it has one: a place can hold several findings of a rule.
        String subject = Data.s(check, "subject", "");
        final String where = subject.length() > 0 ? subject : Data.s(check, "where", "");
        final TextArea text = field("", "Why it does not apply, as you would tell the reviewer");
        final Dialog d = dialog("Accept " + id);
        d.add(new SpanLabel(Data.s(check, "message", ""), "StudioMessage"));
        d.add(text);
        d.add(new SpanLabel("The reason goes to store-audit-accepted.txt, and into the draft of the review notes.",
                "StudioHint"));
        d.add(buttons(d, "Accept", () -> {
            String reason = text.getText().trim();
            if (reason.length() > 0) {
                d.dispose();
                write(app, () -> AppAdvisor.getService().accept(id, where, reason));
            }
        }));
        d.showPacked(BorderLayout.CENTER, false);
    }

    /// Opens a place in the developer's IDE; without one, its lines are shown here.
    static void open(final String path, final int line) {
        AppAdvisor.off(() -> {
            final String problem = Data.error(Data.parse(AppAdvisor.getService().open(path, line)));
            if (problem == null) {
                return;
            }
            if (line > 0) {
                source(path + ':' + line);
            } else {
                CN.callSerially(() -> failed(path + " was not opened", problem));
            }
        });
    }

    /// Shows the lines around a place in the project.
    static void source(final String where) {
        AppAdvisor.off(() -> {
            final Map<String, Object> s = Data.parse(AppAdvisor.getService().source(where));
            CN.callSerially(() -> {
                if (Data.error(s) != null) {
                    failed("The lines cannot be shown", Data.error(s));
                    return;
                }
                Dialog d = dialog(where);
                int n = Data.i(s, "first", 1);
                int at = Data.i(s, "line", 0);
                Container code = new Container(BoxLayout.y());
                for (String l : Data.strings(s, "lines")) {
                    code.add(new Label(n + "  " + l, n == at ? "AdvisorCodeOn" : "AdvisorCode"));
                    n++;
                }
                code.setScrollableX(true);
                d.add(code);
                Button close = new Button("Close", "StudioTool");
                close.addActionListener(e -> d.dispose());
                d.add(FlowLayout.encloseRight(close));
                d.showPacked(BorderLayout.CENTER, false);
            });
        });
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
