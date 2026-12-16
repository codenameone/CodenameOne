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

import com.codename1.components.SpanLabel;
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

/// The Share dialog for a file on OneDrive: starts or joins an end to
/// end encrypted shared session kept in a drive folder, shows how it stands, invites and
/// removes people, and leaves it. One per open document; while a session runs it is
/// polled every few seconds.
public final class DriveSessionUi {
    static final String START = "Start encrypted session";
    static final String JOIN = "Join";
    static final String INVITE = "Invite";
    static final String REMOVE = "Remove";
    static final String LEAVE = "Leave session";
    static final String RESUME = "Rejoin your session";
    static final String JOIN_CODE = "Join code";
    private static final int JOIN_POLL_MS = 2000;
    // the separator between a join code's editor kind and the session id: drive and
    // OneDrive ids never contain it
    private static final char KIND_SEPARATOR = ':';

    /// The owner's session state, kept in the app's preferences.
    static final DriveSession.Store PREFS = new DriveSession.Store() {
        @Override
        public String get(String key) {
            return com.codename1.io.Preferences.get("office.drive." + key, (String) null);
        }

        @Override
        public void put(String key, String value) {
            if (value == null) {
                com.codename1.io.Preferences.delete("office.drive." + key);
            } else {
                com.codename1.io.Preferences.set("office.drive." + key, value);
            }
        }
    };

    /// Told when a joined (or resumed) session's content has arrived, so the host opens an
    /// editor of the right kind over the filled document.
    public interface Joined {
        /// The session's content is in `doc`.
        ///
        /// #### Parameters
        ///
        /// - `kind`: the editor kind the join code named (a `PartKind` name), or null
        ///   when the code named none
        /// - `session`: the session, live
        /// - `doc`: the document the session fills; the editor binds to it
        /// - `code`: the join code, which the new editor's Share dialog shows again
        void joined(String kind, DriveSession session, CollabDocument doc, String code);
    }
    private static final int POLL_MS = 5000;

    /// How a session is opened; the drive by default, a folder in memory in tests.
    interface Opener {
        DriveSession start() throws IOException;

        // false where the open document cannot be the joining one: an editor's session
        // seeds the file it opened, and joining would merge that into someone else's
        boolean canJoin();

        DriveSession join(String id) throws IOException;

        // what others type to join, the session id with the editor kind in front
        default String joinCode(DriveSession s) {
            return s.getId();
        }

        // true where this device started a session for the open file earlier, before the
        // app restarted
        default boolean canResume() {
            return false;
        }

        // opens the owner's session again, in an editor started from its snapshot
        default void resume() {
        }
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
    public DriveSessionUi(Form form, final CloudProvider drive, final String title, final String fileId,
            final String kind, final CollabDocument doc, final Runnable resume) {
        this(form, drive, title, fileId, kind, doc, resume, null);
    }

    /// The dialog for one open document whose deck keeps its clips in the session's clip
    /// folder, sealed, rather than inside the session's snapshot.
    ///
    /// #### Parameters
    ///
    /// - `form`: the document's form, which carries the poll timer
    /// - `drive`: the drive the file is on, signed in
    /// - `title`: the document's title, which names a new session's folder
    /// - `doc`: the document being edited
    /// - `clips`: moves a deck's clips into a new session's clip store, or null
    public DriveSessionUi(Form form, final CloudProvider drive, final String title, final String fileId,
            final String kind, final CollabDocument doc, final Runnable resume, final DriveSession.Clips clips) {
        this(form, new Opener() {
            @Override
            public DriveSession start() throws IOException {
                DriveSession s = DriveSession.start(drive, title, doc, PREFS, clips);
                if (fileId != null) {
                    PREFS.put(FILE + fileId, code(kind, s.getId()));
                }
                return s;
            }

            @Override
            public boolean canJoin() {
                // the editor's document already holds the open file's content, which a
                // join would publish into the owner's session; joining opens an editor
                // of its own from the file list instead (see showJoin)
                return false;
            }

            @Override
            public DriveSession join(String id) throws IOException {
                return DriveSession.join(drive, id, doc);
            }

            @Override
            public String joinCode(DriveSession s) {
                return code(kind, s.getId());
            }

            @Override
            public boolean canResume() {
                return resume != null && resumeCode(PREFS, fileId) != null;
            }

            @Override
            public void resume() {
                resume.run();
            }
        });
    }

    /// The dialog for an editor opened over a session that is already running: one
    /// joined, or resumed by its owner. Polling starts at once.
    ///
    /// #### Parameters
    ///
    /// - `form`: the editor's form, which carries the poll timer
    /// - `running`: the session
    /// - `code`: its join code
    public DriveSessionUi(Form form, DriveSession running, final String code) {
        this(form, new Opener() {
            @Override
            public DriveSession start() throws IOException {
                throw new IOException("This editor is already in a session");
            }

            @Override
            public boolean canJoin() {
                return false;
            }

            @Override
            public DriveSession join(String id) throws IOException {
                throw new IOException("This editor is already in a session");
            }

            @Override
            public String joinCode(DriveSession s) {
                return code;
            }
        });
        session = running;
        if (form != null) {
            timer = UITimer.timer(POLL_MS, true, form, this::poll);
        }
    }

    private static final String FILE = "file:";

    /// The join code of the session this device started for a file, or null.
    ///
    /// #### Parameters
    ///
    /// - `store`: the store
    /// - `fileId`: the file's id on the drive
    ///
    /// #### Returns
    ///
    /// the code, null when this device started none or forgot it
    static String resumeCode(DriveSession.Store store, String fileId) {
        if (fileId == null) {
            return null;
        }
        String c = store.get(FILE + fileId);
        return c != null && DriveSession.isOwnedHere(store, sessionId(c)) ? c : null;
    }

    /// The join code of the session this device started for a file, kept in the app's
    /// preferences, or null.
    ///
    /// #### Parameters
    ///
    /// - `fileId`: the file's id on the drive
    ///
    /// #### Returns
    ///
    /// the code, null when there is none to resume
    public static String resumeCodeFor(String fileId) {
        return resumeCode(PREFS, fileId);
    }

    /// The join code for a session: the editor kind, the separator and the id.
    ///
    /// #### Parameters
    ///
    /// - `kind`: the editor kind, or null
    /// - `id`: the session id
    ///
    /// #### Returns
    ///
    /// the code
    static String code(String kind, String id) {
        return kind == null ? id : kind + KIND_SEPARATOR + id;
    }

    /// The editor kind a join code names, or null for a bare session id.
    ///
    /// #### Parameters
    ///
    /// - `code`: the code, trimmed
    ///
    /// #### Returns
    ///
    /// the kind
    static String kindOf(String code) {
        int i = code.indexOf(KIND_SEPARATOR);
        return i <= 0 ? null : code.substring(0, i);
    }

    /// The session id in a join code.
    ///
    /// #### Parameters
    ///
    /// - `code`: the code, trimmed
    ///
    /// #### Returns
    ///
    /// the id
    static String sessionId(String code) {
        int i = code.indexOf(KIND_SEPARATOR);
        return i <= 0 ? code : code.substring(i + 1);
    }

    /// Opens a session from its join code with an empty document, as an invited person
    /// (or, when this device started the session, as its owner again), and waits for its
    /// content. Nothing of any open file goes into the session.
    ///
    /// #### Parameters
    ///
    /// - `opener`: opens the session over a document, owner or not
    /// - `code`: the join code
    /// - `replica`: the new document's replica id
    ///
    /// #### Returns
    ///
    /// the waiting join
    ///
    /// #### Throws
    ///
    /// - `IOException`: the drive refused, or this device has no secure storage for keys
    static Joining begin(SessionOpener opener, String code, String replica) throws IOException {
        String c = code.trim();
        CollabDocument doc = new CollabDocument(replica);
        return new Joining(opener.open(sessionId(c), doc), doc, c);
    }

    /// Opens a session over an empty document for [#begin].
    interface SessionOpener {
        DriveSession open(String id, CollabDocument doc) throws IOException;
    }

    /// A join waiting for the session's content.
    static final class Joining {
        final DriveSession session;
        final CollabDocument doc;
        final String code;

        Joining(DriveSession session, CollabDocument doc, String code) {
            this.session = session;
            this.doc = doc;
            this.code = code;
        }

        /// One exchange; true once there is content to open an editor over.
        boolean step() throws IOException {
            session.poll();
            return session.hasContent();
        }

        void done(Joined to) {
            to.joined(kindOf(code), session, doc, code);
        }
    }

    /// The file list's Join dialog: asks for the join code, opens the session with an
    /// empty document and, once its snapshot and edits arrived, hands it to `done`.
    /// A code for a session this device started resumes it as the owner.
    ///
    /// #### Parameters
    ///
    /// - `drive`: the signed in drive
    /// - `replica`: the new document's replica id
    /// - `code`: the code to start with, or null to ask for one
    /// - `done`: told when the content arrived
    public static void showJoin(final CloudProvider drive, final String replica, String code, final Joined done) {
        final Dialog d = new Dialog("Join encrypted session", BoxLayout.y());
        final Label state = new Label(" ");
        final TextField field = new TextField(code == null ? "" : code, JOIN_CODE);
        final Button join = new Button(JOIN);
        final UITimer[] timer = new UITimer[1];
        final boolean[] busy = new boolean[1];
        join.addActionListener(e -> {
            String c = field.getText().trim();
            if (c.length() == 0 || timer[0] != null) {
                return;
            }
            try {
                final Joining j = begin((id, doc) -> DriveSession.isOwnedHere(PREFS, id)
                        ? DriveSession.resume(drive, id, doc, PREFS) : DriveSession.join(drive, id, doc), c, replica);
                state.setText(DriveSession.WAITING);
                timer[0] = UITimer.timer(JOIN_POLL_MS, true, d, () -> {
                    if (busy[0]) {
                        return;
                    }
                    busy[0] = true;
                    try {
                        if (j.step()) {
                            timer[0].cancel();
                            d.dispose();
                            j.done(done);
                        }
                    } catch (IOException ex) {
                        state.setText(com.codenameone.office.commands.Trouble.explain(ex));
                    } finally {
                        busy[0] = false;
                    }
                });
            } catch (IOException ex) {
                state.setText(com.codenameone.office.commands.Trouble.explain(ex));
            }
            d.revalidateLater();
        });
        Button cancel = new Button("Cancel");
        cancel.addActionListener(e -> {
            if (timer[0] != null) {
                timer[0].cancel();
            }
            d.dispose();
        });
        d.addAll(new SpanLabel("Type the join code the person who shared the session sent you."), field, join,
                state, cancel);
        if (code != null) {
            join.pressed();
            join.released();
        }
        d.show();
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
            body.add(new SpanLabel("Edit this file with others through your drive. Edits are encrypted "
                    + "on each device, so the drive stores only what it cannot read."));
            Button start = new Button(START);
            start.addActionListener(e -> open(body, true, null));
            body.add(start);
            if (opener.canResume()) {
                Button resume = new Button(RESUME);
                resume.addActionListener(e -> opener.resume());
                body.add(resume);
            }
            if (opener.canJoin()) {
                final TextField id = new TextField("", "Session id");
                Button join = new Button(JOIN);
                join.addActionListener(e -> open(body, false, id.getText()));
                body.addAll(id, join);
            }
        } else {
            body.add(new Label("State: " + session.getState()));
            TextField id = new TextField(opener.joinCode(session));
            id.setEditable(false);
            body.add(new Label(JOIN_CODE)).add(id);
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
            problem = com.codenameone.office.commands.Trouble.explain(ex);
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
            problem = com.codenameone.office.commands.Trouble.explain(ex);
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
