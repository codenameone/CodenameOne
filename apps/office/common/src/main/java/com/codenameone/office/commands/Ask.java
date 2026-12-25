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
package com.codenameone.office.commands;

import com.codename1.ui.Button;
import com.codename1.ui.Command;
import com.codename1.ui.Component;
import com.codename1.ui.Container;
import com.codename1.ui.Dialog;
import com.codename1.ui.FontImage;
import com.codename1.ui.TextField;
import com.codename1.ui.layouts.BoxLayout;
import com.codenameone.office.ui.Shell;

/// The small questions commands ask: a value in a field, or one of a few choices, as a menu
/// under the tool that asked or, from a menu or a search, as a dialog.
public final class Ask {
    /// Answers questions without showing anything, for tests and agents; null shows dialogs.
    public interface Answers {
        /// The answer to a question for a value.
        ///
        /// #### Parameters
        ///
        /// - `title`: the question
        ///
        /// #### Returns
        ///
        /// the value, or null to cancel
        String value(String title);

        /// The answer to a choice.
        ///
        /// #### Parameters
        ///
        /// - `title`: the question
        /// - `labels`: the choices
        ///
        /// #### Returns
        ///
        /// the index chosen, or -1 to cancel
        int choice(String title, String[] labels);

        /// A message was shown.
        ///
        /// #### Parameters
        ///
        /// - `title`: its title
        /// - `text`: what it said
        void told(String title, String text);
    }

    private static Answers answers;

    private Ask() {
    }

    /// Routes every question to an answerer instead of the screen.
    ///
    /// #### Parameters
    ///
    /// - `a`: the answerer, or null to show dialogs again
    public static void setAnswers(Answers a) {
        answers = a;
    }

    /// The answerer questions go to now.
    ///
    /// #### Returns
    ///
    /// the answerer, or null when dialogs are shown
    public static Answers getAnswers() {
        return answers;
    }

    /// Asks for a value.
    ///
    /// #### Parameters
    ///
    /// - `title`: the question
    /// - `hint`: the field's hint
    /// - `initial`: the value to start from
    ///
    /// #### Returns
    ///
    /// the value, trimmed, or null when cancelled or empty
    public static String value(String title, String hint, String initial) {
        if (answers != null) {
            return answers.value(title);
        }
        TextField f = new TextField(initial == null ? "" : initial, hint, 20, TextField.ANY);
        if (!prompt(title, f, verb(title), "Cancel", f)) {
            return null;
        }
        String t = f.getText().trim();
        return t.length() == 0 ? null : t;
    }

    /// Asks for a value under a sentence saying why it is asked. The field's hint is gone
    /// once the field holds a value, so an explanation given as the hint was never read.
    ///
    /// #### Parameters
    ///
    /// - `title`: the question
    /// - `message`: why it is asked, shown over the field
    /// - `hint`: the field's hint
    /// - `initial`: the value to start from
    /// - `primary`: the button that answers, named for what it does
    ///
    /// #### Returns
    ///
    /// the value, trimmed, or null when cancelled or empty
    public static String value(String title, String message, String hint, String initial, String primary) {
        if (answers != null) {
            return answers.value(title);
        }
        TextField f = new TextField(initial == null ? "" : initial, hint, 20, TextField.ANY);
        Container body = new Container(new BoxLayout(BoxLayout.Y_AXIS));
        com.codename1.components.SpanLabel why = new com.codename1.components.SpanLabel(message);
        why.setTextUIID("DialogBody");
        body.add(why);
        body.add(f);
        if (!prompt(title, body, primary, "Cancel", f)) {
            return null;
        }
        String t = f.getText().trim();
        return t.length() == 0 ? null : t;
    }

    /// Asks for a password in a masked field. Unlike `value` the answer is not trimmed:
    /// spaces are part of a password.
    ///
    /// #### Parameters
    ///
    /// - `title`: the prompt's title
    /// - `hint`: the field's hint
    ///
    /// #### Returns
    ///
    /// the password, or null when cancelled or empty
    public static String password(String title, String hint) {
        if (answers != null) {
            return answers.value(title);
        }
        TextField f = new TextField("", hint, 20, TextField.PASSWORD);
        if (!prompt(title, f, "OK", "Cancel", f)) {
            return null;
        }
        String t = f.getText();
        return t.length() == 0 ? null : t;
    }

    /// The primary button of a value prompt says what it does: "Insert" for "Insert link".
    static String verb(String title) {
        String first = title.indexOf(' ') < 0 ? title : title.substring(0, title.indexOf(' '));
        String[] verbs = {"Insert", "Find", "Replace", "Go", "Set", "Comment", "Rename"};
        for (String v : verbs) {
            if (v.equals(first)) {
                return v;
            }
        }
        return "Apply";
    }

    /// Shows a dialog of the caller's own controls with a primary and a Cancel button, and
    /// waits for it.
    ///
    /// #### Parameters
    ///
    /// - `title`: the dialog's title
    /// - `body`: the controls
    /// - `primary`: the button that applies them, named for what it does
    ///
    /// #### Returns
    ///
    /// true when the primary button was pressed; false when cancelled, and always false while
    /// a test answers the prompts
    public static boolean form(String title, Component body, String primary) {
        if (answers != null) {
            return false;
        }
        return prompt(title, body, primary, "Cancel", null);
    }

    /// Shows a prompt over the window and waits for it: the body, then a secondary button
    /// and a filled primary one at the right. Enter in `field` answers the primary,
    /// Escape or a press outside answers the secondary.
    private static boolean prompt(String title, Component body, String primary, String secondary,
            TextField field) {
        final Dialog d = new Dialog(title, new com.codename1.ui.layouts.BorderLayout());
        final boolean[] yes = new boolean[1];
        d.add(com.codename1.ui.layouts.BorderLayout.CENTER, body);
        Button go = new Button(primary, "RaisedButton");
        go.addActionListener(e -> {
            yes[0] = true;
            d.dispose();
        });
        Container row = new Container(new com.codename1.ui.layouts.FlowLayout(Component.RIGHT));
        if (secondary != null) {
            Button no = new Button(secondary, "Button");
            no.addActionListener(e -> d.dispose());
            row.add(no);
            d.setBackCommand(new Command(secondary) {
                @Override
                public void actionPerformed(com.codename1.ui.events.ActionEvent e) {
                    d.dispose();
                }
            });
        }
        row.add(go);
        d.add(com.codename1.ui.layouts.BorderLayout.SOUTH, row);
        if (field != null) {
            field.addActionListener(e -> {
                yes[0] = true;
                d.dispose();
            });
            d.setEditOnShow(field);
        }
        d.setDisposeWhenPointerOutOfBounds(secondary != null);
        int w = com.codename1.ui.CN.getDisplayWidth();
        int width = Math.min(w - com.codename1.ui.CN.convertToPixels(8), com.codename1.ui.CN.convertToPixels(110));
        // a text area wraps at the width it has, and before it is shown it has none, so it
        // measured its lines at its column count: a message wider than one line got the
        // height of fewer lines and was cut off mid-sentence. Measured at the real width.
        body.setWidth(width);
        body.setShouldCalcPreferredSize(true);
        body.setPreferredSize(new com.codename1.ui.geom.Dimension(width, body.getPreferredH()));
        d.showPacked(com.codename1.ui.layouts.BorderLayout.CENTER, true);
        return yes[0];
    }

    /// Offers choices.
    ///
    /// #### Parameters
    ///
    /// - `anchor`: the tool that asked, or null
    /// - `title`: the question
    /// - `labels`: the choices
    /// - `checked`: the current one, -1 for none
    /// - `actions`: what each does
    public static void choose(Component anchor, String title, String[] labels, int checked, Runnable[] actions) {
        if (answers != null) {
            int i = answers.choice(title, labels);
            if (i >= 0 && i < actions.length) {
                actions[i].run();
            }
            return;
        }
        if (anchor != null && anchor.isVisible() && anchor.getComponentForm() != null) {
            Shell.popup(anchor, labels, checked, actions);
            return;
        }
        final Dialog d = new Dialog(title, BoxLayout.y());
        d.setDisposeWhenPointerOutOfBounds(true);
        d.getContentPane().setScrollableY(true);
        for (int i = 0; i < labels.length; i++) {
            final int n = i;
            Button b = Shell.button(labels[i], i == checked ? FontImage.MATERIAL_CHECK : 0,
                    i == checked ? "MenuItemSelected" : "MenuItem", e -> {
                        d.dispose();
                        actions[n].run();
                    });
            d.add(b);
        }
        d.showPacked(com.codename1.ui.layouts.BorderLayout.CENTER, true);
    }

    /// Tells the person something.
    ///
    /// #### Parameters
    ///
    /// - `title`: the title
    /// - `text`: the message
    public static void tell(String title, String text) {
        if (answers != null) {
            answers.told(title, text);
            return;
        }
        prompt(title, message(text), "OK", null, null);
    }

    /// Asks a yes or no question.
    ///
    /// #### Parameters
    ///
    /// - `title`: the title
    /// - `text`: the question
    /// - `yes`: the label of yes
    ///
    /// #### Returns
    ///
    /// true for yes
    public static boolean confirm(String title, String text, String yes) {
        if (answers != null) {
            return answers.choice(title, new String[] {yes, "Cancel"}) == 0;
        }
        return prompt(title, message(text), yes, "Cancel", null);
    }

    /// Asks the person to pick one of several answers to a message.
    ///
    /// #### Parameters
    ///
    /// - `title`: the title
    /// - `text`: the message
    /// - `labels`: the answers
    ///
    /// #### Returns
    ///
    /// the index of the answer, or -1 when the question was dismissed
    public static int pick(String title, String text, String[] labels) {
        if (answers != null) {
            return answers.choice(title, labels);
        }
        // laid out as every other question here is -- the message, then the answers on the
        // right, the first one raised -- rather than Dialog.show's full-width button grid,
        // whose cells ran into the window's edges and lost their contrast in the dark
        final Dialog d = new Dialog(title, new com.codename1.ui.layouts.BorderLayout());
        final int[] answer = {-1};
        d.add(com.codename1.ui.layouts.BorderLayout.CENTER, message(text));
        Container row = new Container(new com.codename1.ui.layouts.FlowLayout(Component.RIGHT));
        Button cancel = new Button("Cancel", "Button");
        cancel.addActionListener(e -> d.dispose());
        row.add(cancel);
        for (int i = labels.length - 1; i >= 0; i--) {
            final int n = i;
            Button b = new Button(labels[i], i == 0 ? "RaisedButton" : "Button");
            b.addActionListener(e -> {
                answer[0] = n;
                d.dispose();
            });
            row.add(b);
        }
        d.add(com.codename1.ui.layouts.BorderLayout.SOUTH, row);
        d.setBackCommand(new Command("Cancel") {
            @Override
            public void actionPerformed(com.codename1.ui.events.ActionEvent e) {
                d.dispose();
            }
        });
        int width = Math.min(com.codename1.ui.CN.getDisplayWidth() - com.codename1.ui.CN.convertToPixels(8),
                com.codename1.ui.CN.convertToPixels(110));
        d.getContentPane().setPreferredW(width);
        d.showPacked(com.codename1.ui.layouts.BorderLayout.CENTER, true);
        return answer[0];
    }

    private static Component message(String text) {
        com.codename1.ui.TextArea t = new com.codename1.ui.TextArea(text);
        t.setUIID("DialogBody");
        t.setEditable(false);
        t.setFocusable(false);
        t.setGrowByContent(true);
        return t;
    }

    /// Parses a number a person typed, with an optional unit after it.
    ///
    /// #### Parameters
    ///
    /// - `s`: the text
    /// - `fallback`: the answer when it is not a number
    ///
    /// #### Returns
    ///
    /// the number
    public static float number(String s, float fallback) {
        if (s == null) {
            return fallback;
        }
        int end = 0;
        String t = s.trim();
        while (end < t.length() && (Character.isDigit(t.charAt(end)) || t.charAt(end) == '.'
                || end == 0 && t.charAt(end) == '-')) {
            end++;
        }
        if (end == 0) {
            return fallback;
        }
        try {
            return Float.parseFloat(t.substring(0, end));
        } catch (NumberFormatException e) {
            return fallback;
        }
    }
}
