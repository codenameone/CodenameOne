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
package com.codenameone.office.nearby;

import com.codenameone.office.commands.Trouble;
import com.codenameone.office.server.OrgPolicy;
import com.codename1.l10n.SimpleDateFormat;
import com.codename1.ui.FontImage;
import com.codenameone.office.commands.Ask;
import com.codenameone.office.commands.CommandSet;
import com.codenameone.office.commands.OfficeCommand;
import com.codenameone.office.model.OfficeFile;
import com.codenameone.office.sync.CollabSession;

import java.io.IOException;
import java.util.ArrayList;
import java.util.Date;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;
import java.util.function.Supplier;

/// The nearby commands: Share nearby, and the classroom (teach, join, hand out, hand in,
/// submissions). One radio link serves the whole app and starts on first use.
public final class NearbyUi implements TransportLink.Peers {
    private static final NearbyUi INSTANCE = new NearbyUi();

    private final Map<String, String> inRange = new LinkedHashMap<String, String>();
    private final Map<String, String> connected = new LinkedHashMap<String, String>();
    private Consumer<OfficeFile> opener;
    private TransportLink link;
    private Classroom classroom;
    private NearbyShare share;
    private String me;
    private LinkCollab collab;
    private CollabSession collabSession;
    private final List<String> coPeers = new ArrayList<String>();
    /// What to do with a device the person picked, once its connection is up.
    private final Map<String, Runnable> pending = new LinkedHashMap<String, Runnable>();
    /// Starts a connection. Discovery never calls it: a device in range is only listed,
    /// and connecting (which asks the person on the other device) waits for a pick here.
    private final Consumer<String> connector;

    private NearbyUi() {
        this(null);
    }

    NearbyUi(Consumer<String> connector) {
        this.connector = connector != null ? connector : p -> link.connect(p);
        opener = f -> { };
    }

    /// Adds the nearby commands.
    ///
    /// #### Parameters
    ///
    /// - `set`: the editor's commands
    /// - `current`: the open document
    /// - `opener`: opens a received document
    public static void register(CommandSet set, final Supplier<OfficeFile> current, Consumer<OfficeFile> opener) {
        register(set, current, opener, null);
    }

    /// Registers the nearby commands, including live co-editing of the open document.
    ///
    /// #### Parameters
    ///
    /// - `set`: the document's commands
    /// - `current`: the open file
    /// - `opener`: opens a received file
    /// - `session`: the open document's collaboration session, started on demand; null
    ///   when the document cannot be co-edited
    public static void register(CommandSet set, final Supplier<OfficeFile> current, Consumer<OfficeFile> opener,
            final Supplier<CollabSession> session) {
        final NearbyUi ui = INSTANCE;
        if (session != null) {
            set.add(new OfficeCommand("file.coEditNearby", "File", "File", "Co-edit nearby",
                    FontImage.MATERIAL_PEOPLE, a -> ui.coEdit(session.get())).hide()
                    .keywords("live collaborate together nearby offline join"));
        }
        ui.opener = opener;
        set.add(new OfficeCommand("file.shareNearby", "File", "File", "Share nearby", FontImage.MATERIAL_WIFI_TETHERING,
                a -> ui.shareNearby(current.get())).hide().keywords("send nearby airdrop local offline"));
        set.add(new OfficeCommand("tools.classroomTeach", "Tools", "Classroom", "Start a classroom",
                FontImage.MATERIAL_SCHOOL, a -> ui.teach()).hide().keywords("teacher class session"));
        set.add(new OfficeCommand("tools.classroomJoin", "Tools", "Classroom", "Join a classroom",
                FontImage.MATERIAL_GROUP_ADD, a -> ui.join()).hide().keywords("student class code"));
        set.add(new OfficeCommand("tools.classroomHandOut", "Tools", "Classroom", "Hand out this document",
                FontImage.MATERIAL_SEND, a -> ui.handOut(current.get())).hide().keywords("assignment broadcast"));
        set.add(new OfficeCommand("tools.classroomHandIn", "Tools", "Classroom", "Hand in this document",
                FontImage.MATERIAL_ASSIGNMENT_TURNED_IN, a -> ui.handIn(current.get())).hide()
                .keywords("submit homework"));
        set.add(new OfficeCommand("tools.classroomSubmissions", "Tools", "Classroom", "Submissions",
                FontImage.MATERIAL_INBOX, a -> ui.submissions()).hide().keywords("handed in work"));
    }

    private boolean ensureLink() {
        if (link != null) {
            return true;
        }
        if (!TransportLink.isSupported()) {
            Ask.tell("Nearby", "This device cannot reach devices nearby.");
            return false;
        }
        me = Ask.value("Nearby", "Your name, as nearby devices see it", me == null ? null : NearbyIdentity.display(me));
        if (me == null || me.trim().length() == 0) {
            return false;
        }
        me = NearbyMessage.clean(NearbyIdentity.encode(com.codenameone.office.server.OfficeServer.user(),
                NearbyIdentity.display(me)));
        link = new TransportLink(me, this);
        share = new NearbyShare(link, me, (sender, title, size, accept) -> {
            if (Ask.confirm("Nearby file", NearbyIdentity.display(sender) + " wants to send you \"" + title + "\" (" + (size / 1024 + 1)
                    + " KB). Its macros stay off until you review them.", "Accept")) {
                accept.run();
            }
        }, new NearbyShare.Opener() {
            @Override
            public void open(OfficeFile file, String sender) {
                opener.accept(file);
            }

            @Override
            public void failed(String message) {
                Ask.tell("Nearby file", message);
            }
        });
        link.start();
        return true;
    }

    private String pickPeer(String title, Map<String, String> from) {
        if (from.isEmpty()) {
            Ask.tell(title, "No device is in range yet. Open Office on the other device and try again.");
            return null;
        }
        List<String> ids = new ArrayList<String>();
        for (Map.Entry<String, String> e : from.entrySet()) {
            // Classroom: a student sees only the devices of their class
            if (OrgPolicy.nearbyAllowed(e.getValue())) {
                ids.add(e.getKey());
            }
        }
        if (ids.isEmpty()) {
            Ask.tell(title, "No device of your class is in range.");
            return null;
        }
        String[] labels = new String[ids.size()];
        for (int i = 0; i < labels.length; i++) {
            labels[i] = NearbyIdentity.display(from.get(ids.get(i)));
        }
        int i = Ask.pick(title, "Choose a device", labels);
        return i < 0 ? null : ids.get(i);
    }

    /// Starts, or joins, live co-editing of the open document with a device in range. Both
    /// devices run this on the same document; each then sends the other its edits.
    void coEdit(CollabSession s) {
        if (s == null) {
            Ask.tell("Co-edit nearby", "This document cannot be edited together.");
            return;
        }
        if (!ensureLink()) {
            return;
        }
        String peer = pickPeer("Co-edit nearby", inRange);
        if (peer == null) {
            return;
        }
        attachCollab(s, peer);
        if (!connected.containsKey(peer)) {
            connector.accept(peer);
        }
    }

    /// Attaches `s` to the nearby link, once, and adds `peer` to it; called again for every
    /// device that connects while the session is live.
    LinkCollab attachCollab(CollabSession s, String peer) {
        if (collab == null || collabSession != s) { //NOPMD CompareObjectsWithEquals - one session object per open document
            if (collab != null) {
                collab.close();
            }
            collab = new LinkCollab(link, me);
            collab.attach(s);
            collabSession = s;
            coPeers.clear();
        }
        if (!coPeers.contains(peer)) {
            coPeers.add(peer);
        }
        if (connected.containsKey(peer)) {
            collab.addPeer(peer);
        }
        return collab;
    }

    private void shareNearby(OfficeFile file) {
        if (file == null || !ensureLink()) {
            return;
        }
        String peer = pickPeer("Share nearby", inRange);
        if (peer == null) {
            return;
        }
        whenConnected(peer, () -> {
            try {
                share.offer(peer, file);
            } catch (IOException | IllegalArgumentException e) {
                Trouble.show("Cannot share nearby", e);
            }
        });
    }

    /// Runs `action` with `peer` connected: at once when it already is, otherwise after
    /// connecting to it, which is the only place a connection starts from a pick.
    void whenConnected(String peer, Runnable action) {
        if (connected.containsKey(peer)) {
            action.run();
            return;
        }
        pending.put(peer, action);
        connector.accept(peer);
    }

    /// The devices in range, by endpoint, for the picker and for tests.
    Map<String, String> inRange() {
        return inRange;
    }

    private void teach() {
        if (!ensureLink()) {
            return;
        }
        String name = Ask.value("Start a classroom", "The classroom's name", null);
        if (name == null) {
            return;
        }
        classroom = Classroom.teach(link, me, name, Classroom.newCode(System.currentTimeMillis()), listener());
        Ask.tell("Classroom", "Students join with code " + classroom.getCode() + ".");
    }

    private void join() {
        if (!ensureLink()) {
            return;
        }
        String peer = pickPeer("Join a classroom", inRange);
        String code = peer == null ? null : Ask.value("Join a classroom", "The code your teacher shows", null);
        if (code != null) {
            whenConnected(peer, () -> {
                classroom = Classroom.attend(link, me, listener());
                classroom.join(peer, code.trim());
            });
        }
    }

    private void handOut(OfficeFile file) {
        if (classroom == null || classroom.getCode() == null || file == null) {
            Ask.tell("Classroom", "Start a classroom first.");
            return;
        }
        try {
            Ask.tell("Classroom", "Sent to " + classroom.broadcast(file) + " students.");
        } catch (IOException | IllegalArgumentException e) {
            Trouble.show("Classroom", e);
        }
    }

    private void handIn(OfficeFile file) {
        try {
            if (classroom == null || file == null || !classroom.handIn(file)) {
                Ask.tell("Classroom", "Join a classroom first.");
            }
        } catch (IOException | IllegalArgumentException e) {
            Trouble.show("Classroom", e);
        }
    }

    private void submissions() {
        List<Classroom.Submission> all = classroom == null ? new ArrayList<Classroom.Submission>()
                : classroom.getSubmissions();
        if (all.isEmpty()) {
            Ask.tell("Submissions", "Nothing has been handed in yet.");
            return;
        }
        SimpleDateFormat time = new SimpleDateFormat("HH:mm");
        String[] labels = new String[all.size()];
        for (int i = 0; i < labels.length; i++) {
            Classroom.Submission s = all.get(i);
            labels[i] = s.getStudent() + " - " + s.getTitle() + " - " + time.format(new Date(s.getTime()));
        }
        int i = Ask.pick("Submissions", "Open a submission", labels);
        if (i >= 0) {
            try {
                opener.accept(all.get(i).open());
            } catch (IOException e) {
                Trouble.show("Cannot open the submission", e);
            }
        }
    }

    private Classroom.Listener listener() {
        return new Classroom.Listener() {
            @Override
            public void joined(String name) {
                Ask.tell("Classroom", name + " joined.");
            }

            @Override
            public void welcomed(String teacher, String className) {
                Ask.tell("Classroom", "You joined " + className + " with " + teacher + ".");
            }

            @Override
            public void assignment(OfficeFile file, String teacher) {
                if (Ask.confirm("Classroom", teacher + " handed out \"" + file.getTitle() + "\".", "Open")) {
                    opener.accept(file);
                }
            }

            @Override
            public void submitted(Classroom.Submission s) {
                Ask.tell("Classroom", s.getStudent() + " handed in \"" + s.getTitle() + "\".");
            }
        };
    }

    @Override
    public void peer(String peer, String name, boolean isConnected) {
        inRange.put(peer, name);
        if (isConnected) {
            connected.put(peer, name);
            if (collab != null && coPeers.contains(peer)) {
                collab.addPeer(peer);
            }
            Runnable next = pending.remove(peer);
            if (next != null) {
                next.run();
            }
        }
        // a device merely in range is listed, never connected to: connecting asks the
        // person on the other device, so it waits until someone here picks it
    }

    @Override
    public void lost(String peer) {
        inRange.remove(peer);
        connected.remove(peer);
        pending.remove(peer);
        if (collab != null) {
            collab.removePeer(peer);
        }
    }

    @Override
    public void requested(String peer, String name, String token, Consumer<Boolean> answer) {
        answer.accept(Boolean.valueOf(Ask.confirm("Nearby", "\"" + name + "\" wants to connect to this device"
                + (token == null || token.length() == 0 ? "." : ". Check that it shows the code " + token + ".")
                + " Connect only to devices you know.", "Connect")));
    }
}
