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
import com.codename1.ui.CN;
import com.codename1.ui.Command;
import com.codename1.ui.Component;
import com.codename1.ui.Container;
import com.codename1.ui.Dialog;
import com.codename1.ui.TextArea;
import com.codename1.ui.layouts.BorderLayout;
import com.codename1.ui.layouts.BoxLayout;
import com.codename1.ui.layouts.FlowLayout;
import com.codenameone.office.storage.CloudException;
import com.codenameone.office.storage.SignInException;
import java.io.EOFException;
import java.io.FileNotFoundException;

/// Turns a failure into words a person can act on. A dialog never shows an exception's own
/// text as the explanation: it says what happened in plain terms and the step to take next
/// (try again, check the connection, choose another folder), and keeps the technical text
/// behind a collapsed "Details" for whoever has to report it.
public final class Trouble {
    /// The words core's spreadsheet reader uses when a file has more cells than it is
    /// allowed to read; `TroubleTest` reads a file over a small limit to keep this in step.
    static final String CELL_LIMIT_TEXT = "more cells than a workbook is read with";

    private Trouble() {
    }

    /// What went wrong, as a sentence, then what to do about it, as another.
    ///
    /// #### Parameters
    ///
    /// - `ex`: the failure, or null
    ///
    /// #### Returns
    ///
    /// the explanation, never the exception's own text unless it was written for a person
    public static String explain(Throwable ex) {
        String raw = ex == null ? null : ex.getMessage();
        if (raw != null && raw.indexOf(CELL_LIMIT_TEXT) >= 0) {
            return "This spreadsheet is too large to open on this device. Open it on a computer "
                    + "with more memory, or split it into smaller workbooks and open those.";
        }
        if (ex instanceof SignInException) {
            return signIn((SignInException) ex);
        }
        if (ex instanceof com.codenameone.office.server.StorageFullException) {
            // a 413 too, but the account is full, not the file too large
            return ((com.codenameone.office.server.StorageFullException) ex).getKeptAs() != null
                    ? "Your storage is full. " + com.codenameone.office.server.StorageText.KEPT
                    : "Your storage is full. Free up space or get more storage, then try again.";
        }
        if (ex instanceof CloudException) {
            return status(((CloudException) ex).getStatus());
        }
        if (ex instanceof FileNotFoundException) {
            return "The file is no longer where it was. It may have been moved, renamed or deleted; "
                    + "open it again from where it is now.";
        }
        if (ex instanceof EOFException) {
            return "The file ends too soon; it may be damaged or still being copied. "
                    + "Wait for the copy to finish, or open a backup.";
        }
        if (ex instanceof SecurityException) {
            return "This app is not allowed to use that location. Choose another folder, "
                    + "or allow access in the system settings.";
        }
        if (raw != null) {
            String n = raw;
            if (contains(n, "No space") || contains(n, "disk full") || contains(n, "quota")) {
                return "There is no room left to save it. Free some space or choose another folder, "
                        + "then try again.";
            }
            if (contains(n, "Permission denied") || contains(n, "Access is denied")
                    || contains(n, "Read-only") || contains(n, "read-only")) {
                return "That folder cannot be written to. Choose another folder and try again.";
            }
            if (contains(n, "reach") || contains(n, "timed out") || contains(n, "Timeout")
                    || contains(n, "No response from") || contains(n, "UnknownHost")
                    || contains(n, "Connection refused") || contains(n, "Connection reset")) {
                return "The server could not be reached. Check your connection and try again.";
            }
            if (contains(n, "damaged") || contains(n, "Cannot read the")) {
                return "The file could not be read; it may be damaged or in a version this app "
                        + "does not read. Open a backup, or ask whoever sent it for a new copy.";
            }
        }
        return "Something stopped this from finishing. Try again; if it keeps happening, "
                + "the details below help whoever looks into it.";
    }

    /// What an HTTP status means for the person, with the next step.
    ///
    /// #### Parameters
    ///
    /// - `status`: the status, 0 when nothing answered
    ///
    /// #### Returns
    ///
    /// the explanation
    public static String status(int status) {
        if (status == 0) {
            return "The server could not be reached. Check your connection and try again.";
        }
        if (status == 401) {
            return "You are signed out of the server. Sign in again, then try once more.";
        }
        if (status == 403 || status == 404) {
            return "You do not have access to this any more. Ask its owner to share it with you again.";
        }
        if (status == 409) {
            return "Someone changed this at the same time. Open it again to see the latest version.";
        }
        if (status == 413) {
            return "This file is larger than the server accepts. Make it smaller (fewer or "
                    + "smaller pictures), or ask the server's administrator to raise the limit.";
        }
        if (status == 429) {
            return "Too many attempts in a short time. Wait a minute, then try again.";
        }
        if (status >= 500) {
            return "The server had a problem. Try again in a few minutes; if it keeps happening, "
                    + "tell the server's administrator.";
        }
        return "The server refused this (" + status + "). Try again; if it keeps happening, "
                + "tell the server's administrator.";
    }

    private static String signIn(SignInException ex) {
        switch (ex.getKind()) {
            case CANCELLED:
                return "Signing in was cancelled. Try again when you are ready.";
            case TIMEOUT:
                return "The browser did not come back in time. Try again, and finish signing in "
                        + "in the browser window that opens.";
            case DENIED:
                return "Access was not allowed. Try again and approve the request in the browser.";
            case PORT_BUSY:
                return "Another program is using the port sign-in needs. Close it, then try again.";
            case OFFLINE:
                return "The service could not be reached. Check your connection and try again.";
            default:
                // the kinds above are worded by the provider code for a person already
                return ex.getMessage() == null ? "Signing in did not finish. Try again." : ex.getMessage();
        }
    }

    private static boolean contains(String s, String part) {
        return s.indexOf(part) >= 0;
    }

    /// The technical text of a failure, for the collapsed details.
    ///
    /// #### Parameters
    ///
    /// - `ex`: the failure, or null
    ///
    /// #### Returns
    ///
    /// the class and message, or null when there is nothing to add
    public static String details(Throwable ex) {
        if (ex == null) {
            return null;
        }
        String m = ex.getMessage();
        String name = ex.getClass().getName();
        name = name.substring(name.lastIndexOf('.') + 1);
        return m == null ? name : name + ": " + m;
    }

    /// Shows a failure: the explanation and the next step, with the technical text collapsed.
    ///
    /// #### Parameters
    ///
    /// - `title`: what could not be done, such as "Cannot save"
    /// - `ex`: the failure
    public static void show(String title, Throwable ex) {
        record(title, ex);
        if (ex instanceof com.codenameone.office.server.StorageFullException) {
            // a full account is a limit with next steps, not an error: the guide, once
            com.codenameone.office.server.StoragePage.guide((com.codenameone.office.server.StorageFullException) ex);
            return;
        }
        show(title, explain(ex), details(ex), null);
    }

    // into the log as well: a dialog the person dismisses was the only trace of the failure
    private static void record(String title, Throwable ex) {
        com.codename1.io.Log.p(title + ": " + ex, com.codename1.io.Log.ERROR);
        com.codename1.io.Log.e(ex);
    }

    /// Shows a failure that can be tried again.
    ///
    /// #### Parameters
    ///
    /// - `title`: what could not be done
    /// - `ex`: the failure
    /// - `retry`: the label of the button that tries again, or null for OK alone
    ///
    /// #### Returns
    ///
    /// true when the person chose to try again
    public static boolean show(String title, Throwable ex, String retry) {
        record(title, ex);
        if (ex instanceof com.codenameone.office.server.StorageFullException) {
            com.codenameone.office.server.StoragePage.guide((com.codenameone.office.server.StorageFullException) ex);
            return false;
        }
        return show(title, explain(ex), details(ex), retry);
    }

    /// Shows an explanation already worded for a person, with optional technical details.
    ///
    /// #### Parameters
    ///
    /// - `title`: what could not be done
    /// - `text`: the explanation and the next step
    /// - `details`: technical text shown only when asked for, or null
    /// - `retry`: the label of a try-again button, or null
    ///
    /// #### Returns
    ///
    /// true when the person chose to try again
    public static boolean show(String title, String text, String details, String retry) {
        Ask.Answers answers = Ask.getAnswers();
        if (answers != null) {
            if (retry != null) {
                return answers.choice(title + ": " + text, new String[] {retry, "Close"}) == 0;
            }
            answers.told(title, text);
            return false;
        }
        int width = Math.min(CN.getDisplayWidth() - CN.convertToPixels(8), CN.convertToPixels(110));
        final Dialog d = new Dialog(title, new BorderLayout());
        d.setName("trouble");
        final boolean[] again = new boolean[1];
        // the dialog's width is held here rather than with setPreferredW on its content pane:
        // that fixes the height too, at what it was when the dialog opened, so "Show details"
        // revealed text the dialog never grew to show
        Container body = new Container(BoxLayout.y()) {
            @Override
            protected com.codename1.ui.geom.Dimension calcPreferredSize() {
                com.codename1.ui.geom.Dimension pref = super.calcPreferredSize();
                pref.setWidth(width);
                return pref;
            }
        };
        TextArea message = new TextArea(text);
        message.setUIID("DialogBody");
        message.setEditable(false);
        message.setFocusable(false);
        message.setName("troubleText");
        // A packed dialog measures its text before it has a width, as one line, and
        // cut the explanation off: give it the lines it wraps to at the dialog's width.
        int usable = Math.max(1, width - CN.convertToPixels(14));
        message.setGrowByContent(false);
        message.setRows(wrappedLines(message.getStyle().getFont(), text, usable));
        body.add(message);
        Button toggle = null;
        if (details != null && details.length() > 0) {
            final TextArea more = new TextArea(details);
            more.setUIID("TroubleDetails");
            more.setEditable(false);
            more.setGrowByContent(true);
            more.setName("troubleDetails");
            more.setHidden(true);
            more.setVisible(false);
            final Button t = new Button("Show details", "SectionAction");
            t.setName("troubleToggle");
            t.addActionListener(e -> {
                boolean open = more.isHidden();
                more.setHidden(!open);
                more.setVisible(open);
                t.setText(open ? "Hide details" : "Show details");
                d.growOrShrink();
            });
            toggle = t;
            body.add(more);
        }
        d.add(BorderLayout.CENTER, body);
        Container row = new Container(new FlowLayout(Component.RIGHT));
        Button close = new Button(retry == null ? "OK" : "Close", retry == null ? "RaisedButton" : "Button");
        close.addActionListener(e -> d.dispose());
        row.add(close);
        if (retry != null) {
            Button go = new Button(retry, "RaisedButton");
            go.setName("troubleRetry");
            go.addActionListener(e -> {
                again[0] = true;
                d.dispose();
            });
            row.add(go);
        }
        // the toggle sits beside the answers: in the body it was measured before the
        // message wrapped and its last line was cut off
        // both halves centred on one line: the link and the raised button differ in height,
        // and a side of a BorderLayout puts its text at the top of the row
        ((FlowLayout) row.getLayout()).setValign(Component.CENTER);
        Container left = null;
        if (toggle != null) {
            FlowLayout lf = new FlowLayout(Component.LEFT);
            lf.setValign(Component.CENTER);
            left = new Container(lf);
            left.add(toggle);
        }
        d.add(BorderLayout.SOUTH, toggle == null ? row : BorderLayout.centerEastWest(row, null, left));
        d.setBackCommand(new Command("Close") {
            @Override
            public void actionPerformed(com.codename1.ui.events.ActionEvent e) {
                d.dispose();
            }
        });
        // the keyboard starts on the default answer, not on the details
        d.addShowListener(e -> close.requestFocus());
        d.showPacked(BorderLayout.CENTER, true);
        return again[0];
    }

    /// The lines `text` wraps to at `width` pixels, word by word as a text area breaks it:
    /// a character count divided by the width under-counts the breaks, and the margin added
    /// for that left blank lines under a short message.
    static int wrappedLines(com.codename1.ui.Font f, String text, int width) {
        int lines = 0;
        for (String para : com.codename1.util.StringUtil.tokenize(text, '\n')) {
            lines++;
            int x = 0;
            for (String word : com.codename1.util.StringUtil.tokenize(para, ' ')) {
                int w = f.stringWidth(word);
                int space = x == 0 ? 0 : f.charWidth(' ');
                if (x > 0 && x + space + w > width) {
                    lines++;
                    x = w;
                } else {
                    x += space + w;
                }
            }
        }
        return Math.max(1, lines);
    }
}
