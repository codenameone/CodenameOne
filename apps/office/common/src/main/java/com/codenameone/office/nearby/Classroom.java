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

import com.codenameone.office.model.OfficeFile;

import java.io.IOException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/// A classroom over a nearby link. The teacher opens a session with a short code; a
/// student in range joins with that code, receives what the teacher hands out and hands
/// work back, which the teacher sees as a list of submissions.
///
/// Only peers who joined with the right code are on the roster, and only the roster's
/// hand-ins are kept; a student takes assignments only from the teacher who welcomed
/// it. Everything received opens with its macros disabled.
public final class Classroom implements NearbyLink.Receiver {
    /// What a classroom reports, on the EDT.
    public interface Listener {
        /// A student joined (teacher side).
        ///
        /// #### Parameters
        ///
        /// - `name`: the student's name
        void joined(String name);

        /// The teacher welcomed this student (student side).
        ///
        /// #### Parameters
        ///
        /// - `teacher`: the teacher's name
        /// - `className`: the classroom's name
        void welcomed(String teacher, String className);

        /// An assignment arrived (student side).
        ///
        /// #### Parameters
        ///
        /// - `file`: the document, macros disabled
        /// - `teacher`: the teacher's name
        void assignment(OfficeFile file, String teacher);

        /// Work was handed in (teacher side).
        ///
        /// #### Parameters
        ///
        /// - `s`: the submission
        void submitted(Submission s);
    }

    /// One piece of work handed in.
    public static final class Submission {
        private final String student;
        private final String title;
        private final long time;
        private final byte[] data;

        Submission(String student, String title, long time, byte[] data) {
            this.student = student;
            this.title = title;
            this.time = time;
            this.data = data;
        }

        /// The student's name.
        ///
        /// #### Returns
        ///
        /// the name
        public String getStudent() {
            return student;
        }

        /// The document's title.
        ///
        /// #### Returns
        ///
        /// the title
        public String getTitle() {
            return title;
        }

        /// When the teacher received it.
        ///
        /// #### Returns
        ///
        /// milliseconds since the epoch
        public long getTime() {
            return time;
        }

        /// Opens the work, macros disabled.
        ///
        /// #### Returns
        ///
        /// the file
        ///
        /// #### Throws
        ///
        /// - `IOException`: when it is not a document
        public OfficeFile open() throws IOException {
            return ReceivedFiles.open(data);
        }
    }

    private final NearbyLink link;
    private final String name;
    private final boolean teacher;
    private final String className;
    private final String code;
    private final Listener listener;
    private final Map<String, String> roster = new LinkedHashMap<String, String>();
    private final Map<String, String> keyByPeer = new LinkedHashMap<String, String>();
    private final List<Submission> submissions = new ArrayList<Submission>();
    private String teacherPeer;
    private String pendingTeacher;

    private Classroom(NearbyLink link, String name, boolean teacher, String className, String code,
            Listener listener) {
        this.link = link;
        this.name = name;
        this.teacher = teacher;
        this.className = className;
        this.code = code;
        this.listener = listener;
        link.addReceiver(this);
    }

    /// Opens a classroom as its teacher.
    ///
    /// #### Parameters
    ///
    /// - `link`: the link
    /// - `teacherName`: the teacher's name
    /// - `className`: the classroom's name
    /// - `code`: the code students join with
    /// - `l`: the listener
    ///
    /// #### Returns
    ///
    /// the classroom
    public static Classroom teach(NearbyLink link, String teacherName, String className, String code, Listener l) {
        return new Classroom(link, teacherName, true, className, code, l);
    }

    /// Takes part in a classroom as a student; call `join` once the teacher is in range.
    ///
    /// #### Parameters
    ///
    /// - `link`: the link
    /// - `studentName`: the student's name
    /// - `l`: the listener
    ///
    /// #### Returns
    ///
    /// the classroom
    public static Classroom attend(NearbyLink link, String studentName, Listener l) {
        return new Classroom(link, studentName, false, null, null, l);
    }

    /// A fresh four digit code.
    ///
    /// #### Parameters
    ///
    /// - `seed`: any changing number, such as the time
    ///
    /// #### Returns
    ///
    /// the code
    public static String newCode(long seed) {
        long n = (seed ^ (seed >>> 17)) % 10000L;
        if (n < 0) {
            n = -n;
        }
        String s = "000" + n;
        return s.substring(s.length() - 4);
    }

    /// Asks a teacher's device to let this student in.
    ///
    /// #### Parameters
    ///
    /// - `peer`: the teacher's device
    /// - `joinCode`: the code the teacher shows
    public void join(String peer, String joinCode) {
        pendingTeacher = peer;
        send(peer, NearbyMessage.JOIN, null, joinCode, null);
    }

    /// Hands a document to every student on the roster.
    ///
    /// #### Parameters
    ///
    /// - `file`: the assignment
    ///
    /// #### Returns
    ///
    /// how many students it was sent to
    ///
    /// #### Throws
    ///
    /// - `IOException`: when it cannot be written
    public int broadcast(OfficeFile file) throws IOException {
        byte[] data = new NearbyMessage(NearbyMessage.ASSIGNMENT, name, file.getTitle(), null,
                System.currentTimeMillis(), file.toBytes()).encode();
        for (String peer : roster.keySet()) {
            link.send(peer, data);
        }
        return roster.size();
    }

    /// Hands an assignment to the students in a group, a grade's whole reach
    /// included: the server answers with the active members of the group and of
    /// every class under it (an archived subtree excluded), and those are the
    /// keys [#broadcastTo] matches against the roster.
    ///
    /// #### Parameters
    ///
    /// - `file`: the assignment
    /// - `groups`: the groups service
    /// - `groupId`: the group, or grade, to target
    ///
    /// #### Returns
    ///
    /// how many students it was sent to
    ///
    /// #### Throws
    ///
    /// - `IOException`: when the server cannot be reached or refuses, or the file cannot be written
    public int broadcastToGroup(OfficeFile file, com.codenameone.office.api.GroupsApi groups, String groupId)
            throws IOException {
        if (groups == null) {
            throw new IOException("Not connected to an Office server");
        }
        final com.codename1.util.AsyncResource<com.codename1.io.rest.Response<
                List<com.codenameone.office.api.LabelDto>>> r = new com.codename1.util.AsyncResource<>();
        groups.reach(groupId, resp -> r.complete(resp));
        com.codename1.io.rest.Response<List<com.codenameone.office.api.LabelDto>> resp = r.get();
        int code = resp == null ? 0 : resp.getResponseCode();
        if (code < 200 || code >= 300 || resp.getResponseData() == null) {
            throw new IOException(code == 0 ? "Could not reach the server" : "The server answered " + code);
        }
        List<String> keys = new ArrayList<String>();
        for (com.codenameone.office.api.LabelDto l : resp.getResponseData()) {
            keys.add(l.value());
        }
        return broadcastTo(file, keys);
    }

    /// Hands a document to the students on the roster a target group reaches:
    /// those whose stable key (see [#getRosterIds]) is among `keys`, which the
    /// caller takes from the group's members, a grade's including all its
    /// classes. Students outside the group get nothing.
    ///
    /// #### Parameters
    ///
    /// - `file`: the assignment
    /// - `keys`: the user ids (or names) the target reaches
    ///
    /// #### Returns
    ///
    /// how many students it was sent to
    ///
    /// #### Throws
    ///
    /// - `IOException`: when it cannot be written
    public int broadcastTo(OfficeFile file, java.util.Collection<String> keys) throws IOException {
        byte[] data = null;
        int sent = 0;
        for (Map.Entry<String, String> e : keyByPeer.entrySet()) {
            if (keys == null || !keys.contains(e.getValue()) || !roster.containsKey(e.getKey())) {
                continue;
            }
            if (data == null) {
                data = new NearbyMessage(NearbyMessage.ASSIGNMENT, name, file.getTitle(), null,
                        System.currentTimeMillis(), file.toBytes()).encode();
            }
            link.send(e.getKey(), data);
            sent++;
        }
        return sent;
    }

    /// Hands work back to the teacher.
    ///
    /// #### Parameters
    ///
    /// - `file`: the work
    ///
    /// #### Returns
    ///
    /// false when no teacher has welcomed this student yet
    ///
    /// #### Throws
    ///
    /// - `IOException`: when it cannot be written
    public boolean handIn(OfficeFile file) throws IOException {
        if (teacherPeer == null) {
            return false;
        }
        send(teacherPeer, NearbyMessage.HANDIN, file.getTitle(), null, file.toBytes());
        return true;
    }

    /// The students who joined.
    ///
    /// #### Returns
    ///
    /// their names, in joining order
    public List<String> getRoster() {
        return new ArrayList<String>(roster.values());
    }

    /// The students who joined, by the stable key each matches on: the user id
    /// a signed-in device advertises, else its advertised name.
    ///
    /// #### Returns
    ///
    /// the keys, in joining order
    public List<String> getRosterIds() {
        return new ArrayList<String>(keyByPeer.values());
    }

    /// The work handed in.
    ///
    /// #### Returns
    ///
    /// the submissions, oldest first
    public List<Submission> getSubmissions() {
        return new ArrayList<Submission>(submissions);
    }

    /// The code students join with.
    ///
    /// #### Returns
    ///
    /// the code, or `null` on a student's side
    public String getCode() {
        return code;
    }

    /// Whether a teacher welcomed this student.
    ///
    /// #### Returns
    ///
    /// true once joined
    public boolean isJoined() {
        return teacherPeer != null;
    }

    /// Leaves the classroom.
    public void close() {
        link.removeReceiver(this);
    }

    @Override
    public void received(String peer, byte[] data) {
        NearbyMessage m = NearbyMessage.decode(data);
        if (m == null) {
            return;
        }
        if (teacher) {
            teacherReceived(peer, m);
        } else {
            studentReceived(peer, m);
        }
    }

    private void teacherReceived(String peer, NearbyMessage m) {
        if (m.getType() == NearbyMessage.JOIN && code.equals(m.getCode())) {
            // a student is the user id they advertise: rejoining under a new
            // display name, or from a new connection, is the same student
            String key = NearbyIdentity.key(m.getSender());
            String display = NearbyIdentity.display(m.getSender());
            String old = null;
            for (Map.Entry<String, String> e : keyByPeer.entrySet()) {
                if (e.getValue().equals(key)) {
                    old = e.getKey();
                    break;
                }
            }
            if (old != null && !old.equals(peer)) {
                roster.remove(old);
                keyByPeer.remove(old);
            }
            roster.put(peer, display);
            keyByPeer.put(peer, key);
            send(peer, NearbyMessage.WELCOME, className, null, null);
            if (old == null) {
                listener.joined(display);
            }
        } else if (m.getType() == NearbyMessage.HANDIN && roster.containsKey(peer)) {
            Submission s = new Submission(roster.get(peer), m.getTitle(), System.currentTimeMillis(), m.getBody());
            submissions.add(s);
            listener.submitted(s);
        }
    }

    private void studentReceived(String peer, NearbyMessage m) {
        if (m.getType() == NearbyMessage.WELCOME && peer.equals(pendingTeacher)) {
            teacherPeer = peer;
            listener.welcomed(NearbyIdentity.display(m.getSender()), m.getTitle());
        } else if (m.getType() == NearbyMessage.ASSIGNMENT && peer.equals(teacherPeer)) {
            try {
                listener.assignment(ReceivedFiles.open(m.getBody()), NearbyIdentity.display(m.getSender()));
            } catch (IOException e) {
                // not a document: nothing to show, and nothing from it runs
                com.codename1.io.Log.p("Ignored an assignment that is not a document: " + e.getMessage());
            }
        }
    }

    private void send(String peer, int type, String title, String c, byte[] body) {
        link.send(peer, new NearbyMessage(type, name, title, c, System.currentTimeMillis(), body).encode());
    }
}
