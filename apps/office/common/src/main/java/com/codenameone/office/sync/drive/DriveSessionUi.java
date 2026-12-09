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
package com.codenameone.office.sync.drive;

import com.codename1.collab.CollabDocument;
import com.codename1.ui.Button;
import com.codename1.ui.Command;
import com.codename1.ui.Container;
import com.codename1.ui.Dialog;
import com.codename1.ui.Form;
import com.codename1.ui.Label;
import com.codename1.ui.TextField;
import com.codename1.ui.layouts.BoxLayout;
import com.codename1.ui.util.UITimer;
import com.codenameone.office.storage.CloudProvider;

import java.io.IOException;

/// The Share dialog for a file on Google Drive or OneDrive: starts or joins an end to
/// end encrypted shared session kept in a drive folder, shows how it stands, invites and
/// removes people, and leaves it. One per open document; while a session runs it is
/// polled every few seconds.
public final class DriveSessionUi {
    static final String START = "Start encrypted session";
    static final String JOIN = "Join";
    static final String INVITE = "Invite";
    static final String REMOVE = "Remove";
    static final String LEAVE = "Leave session";
    private static final int POLL_MS = 5000;

    /// How a session is opened; the drive by default, a folder in memory in tests.
    interface Opener {
        DriveSession start() throws IOException;

        // false where the open document cannot be the joining one: an editor's session
        // seeds the file it opened, and joining would merge that into someone else's
        boolean canJoin();

        DriveSession join(String id) throws IOException;
    }

    private final Form form;
    private final Opener opener;
    private DriveSession session;
    private UITimer timer;
    // a request waits inside invokeAndBlock, so the EDT keeps running and the timer can
    // fire again before it returns; one exchange at a time keeps the relay's state whole
    private boolean busy;
    private String problem;

    /// The dialog for one open document.
    ///
    /// #### Parameters
    ///
    /// - `form`: the document's form, which carries the poll timer
    /// - `drive`: the drive the file is on, signed in
    /// - `title`: the document's title, which names a new session's folder
    /// - `doc`: the document being edited
    public DriveSessionUi(Form form, final CloudProvider drive, final String title, final CollabDocument doc) {
        this(form, new Opener() {
            @Override
            public DriveSession start() throws IOException {
                return DriveSession.start(drive, title, doc);
            }

            @Override
            public boolean canJoin() {
                // the editor's document already holds the open file's content, which a
                // join would publish into the owner's session; joining needs an editor
                // started empty from the session's snapshot, which the file list does
                // not offer yet
                return false;
            }

            @Override
            public DriveSession join(String id) throws IOException {
                return DriveSession.join(drive, id, doc);
            }
        });
    }

    DriveSessionUi(Form form, Opener opener) {
        this.form = form;
        this.opener = opener;
    }

    /// Shows the dialog.
    public void show() {
        Container body = new Container(BoxLayout.y());
        fill(body);
        Dialog.show("Encrypted session", body, new Command("Done"));
    }

    // the current session, null when there is none
    DriveSession getSession() {
        return session;
    }

    // the dialog's content for the current state; every action rebuilds it in place
    void fill(final Container body) {
        body.removeAll();
        if (problem != null) {
            body.add(new Label(problem));
        }
        if (session == null) {
            body.add(new Label("Edit this file with others through your drive. Edits are encrypted "
                    + "on each device, so the drive stores only what it cannot read."));
            Button start = new Button(START);
            start.addActionListener(e -> open(body, true, null));
            body.add(start);
            if (opener.canJoin()) {
                final TextField id = new TextField("", "Session id");
                Button join = new Button(JOIN);
                join.addActionListener(e -> open(body, false, id.getText()));
                body.addAll(id, join);
            }
        } else {
            body.add(new Label("State: " + session.getState()));
            TextField id = new TextField(session.getId());
            id.setEditable(false);
            body.add(new Label("Session id")).add(id);
            for (String r : session.getRefused()) {
                body.add(new Label(r + " has new keys and was not let in"));
            }
            if (session.isOwner()) {
                for (final String who : session.getInvited()) {
                    Button remove = new Button(REMOVE);
                    remove.addActionListener(e -> act(body, () -> session.remove(who)));
                    body.add(BoxLayout.encloseX(new Label(who + (session.isLetIn(who) ? " (in)" : " (invited)")),
                            remove));
                }
                final TextField who = new TextField("", "E-mail");
                Button invite = new Button(INVITE);
                invite.addActionListener(e -> act(body, () -> session.invite(who.getText())));
                body.addAll(who, invite);
            }
            Button leave = new Button(LEAVE);
            leave.addActionListener(e -> {
                leave();
                fill(body);
            });
            body.add(leave);
        }
        body.revalidateLater();
    }

    private interface Action {
        void run() throws IOException;
    }

    private void act(Container body, Action a) {
        if (busy) {
            return;
        }
        busy = true;
        try {
            a.run();
            problem = null;
        } catch (IOException ex) {
            problem = ex.getMessage();
        } finally {
            busy = false;
        }
        fill(body);
    }

    private void open(Container body, boolean start, String id) {
        if (!start && (id == null || id.length() == 0)) {
            problem = "Type the session id the owner shared";
            fill(body);
            return;
        }
        act(body, () -> {
            session = start ? opener.start() : opener.join(id.trim());
            if (form != null) {
                timer = UITimer.timer(POLL_MS, true, form, this::poll);
            }
        });
    }

    // a failed poll is retried on the next tick; the dialog shows the latest problem
    void poll() {
        if (session == null || busy) {
            return;
        }
        busy = true;
        try {
            session.poll();
            problem = null;
        } catch (IOException ex) {
            problem = ex.getMessage();
        } finally {
            busy = false;
        }
    }

    /// Leaves the session, if any, and stops polling. Called when the document closes.
    public void leave() {
        if (timer != null) {
            timer.cancel();
            timer = null;
        }
        if (session != null) {
            session.leave();
            session = null;
        }
    }
}
