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

import com.codename1.collab.CollabDocument;
import com.codename1.testing.junit.CodenameOneTest;
import com.codenameone.office.model.OfficeFile;
import com.codenameone.office.model.PartKind;
import com.codenameone.office.script.MacroGuidelines;
import com.codenameone.office.script.OfficeScripting;
import org.junit.jupiter.api.Test;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/// The nearby protocol, sharing, the classroom and co-editing over an in-memory link.
@CodenameOneTest
public class NearbyTest {
    /// Devices on one in-memory network; frames queue so none is delivered inside
    /// another's handler, as the radio delivers them one EDT callback at a time.
    static final class Air {
        final ArrayDeque<Runnable> queue = new ArrayDeque<Runnable>();
        final List<Device> devices = new ArrayList<Device>();
        int frames;

        Device device(String id) {
            Device d = new Device(this, id);
            devices.add(d);
            return d;
        }

        void flush() {
            while (!queue.isEmpty()) {
                queue.poll().run();
            }
        }
    }

    static final class Device implements NearbyLink {
        final Air air;
        final String id;
        final List<Receiver> receivers = new ArrayList<Receiver>();

        Device(Air air, String id) {
            this.air = air;
            this.id = id;
        }

        @Override
        public void send(final String peer, final byte[] data) {
            air.frames++;
            air.queue.add(() -> {
                for (Device d : air.devices) {
                    if (d.id.equals(peer)) {
                        for (Receiver r : new ArrayList<Receiver>(d.receivers)) {
                            r.received(id, data.clone());
                        }
                    }
                }
            });
        }

        @Override
        public void addReceiver(Receiver r) {
            receivers.add(r);
        }

        @Override
        public void removeReceiver(Receiver r) {
            receivers.remove(r);
        }
    }

    private static OfficeFile withMacro(String title) {
        OfficeFile f = new OfficeFile(PartKind.DOCUMENT, title);
        f.putMacro("hello.js", "print('macro ran');");
        return f;
    }

    @Test
    public void framesRoundTripAndBadFramesAreRefused() {
        byte[] body = {1, 2, 3, 0, -1};
        NearbyMessage m = new NearbyMessage(NearbyMessage.HANDIN, "Dana\n\u001b[31m", "Essay \u00e9", "0420", 99L, body);
        byte[] wire = m.encode();
        assertEquals('C', wire[0]);
        assertEquals('B', wire[3]);
        assertEquals(1, wire[4]);
        assertEquals(NearbyMessage.HANDIN, wire[5]);
        NearbyMessage back = NearbyMessage.decode(wire);
        assertNotNull(back);
        assertEquals(NearbyMessage.HANDIN, back.getType());
        assertEquals("Dana[31m", back.getSender());
        assertEquals("Essay \u00e9", back.getTitle());
        assertEquals("0420", back.getCode());
        assertEquals(99L, back.getTime());
        assertEquals(5, back.getBody().length);
        assertEquals(-1, back.getBody()[4]);

        byte[] cut = new byte[wire.length - 1];
        System.arraycopy(wire, 0, cut, 0, cut.length);
        assertNull(NearbyMessage.decode(cut));
        byte[] padded = new byte[wire.length + 1];
        System.arraycopy(wire, 0, padded, 0, wire.length);
        assertNull(NearbyMessage.decode(padded));
        byte[] bad = wire.clone();
        bad[0] = 'X';
        assertNull(NearbyMessage.decode(bad));
        bad = wire.clone();
        bad[5] = 42;
        assertNull(NearbyMessage.decode(bad));
        assertNull(NearbyMessage.decode(null));
        assertThrows(IllegalArgumentException.class, () -> new NearbyMessage(NearbyMessage.OFFER, "a", "b", null, 0,
                new byte[NearbyMessage.MAX_BODY + 1]).encode());
        StringBuilder longName = new StringBuilder();
        for (int i = 0; i < 300; i++) {
            longName.append('x');
        }
        assertEquals(NearbyMessage.MAX_NAME, NearbyMessage.decode(new NearbyMessage(NearbyMessage.JOIN,
                longName.toString(), null, null, 0, null).encode()).getSender().length());
    }

    @Test
    public void anOfferWaitsForAcceptAndItsMacrosNeverRun() throws Exception {
        Air air = new Air();
        Device a = air.device("a");
        Device b = air.device("b");
        final List<Runnable> asked = new ArrayList<Runnable>();
        final List<String> who = new ArrayList<String>();
        final List<OfficeFile> opened = new ArrayList<OfficeFile>();
        NearbyShare sender = new NearbyShare(a, "Ana", (s, t, n, accept) -> fail(), null);
        new NearbyShare(b, "Ben", (s, t, n, accept) -> {
            who.add(s + "|" + t);
            asked.add(accept);
        }, new NearbyShare.Opener() {
            @Override
            public void open(OfficeFile file, String from) {
                opened.add(file);
            }

            @Override
            public void failed(String message) {
                fail();
            }
        });
        sender.offer("b", withMacro("Plan"));
        air.flush();
        assertEquals(1, asked.size());
        assertEquals("Ana|Plan", who.get(0));
        assertTrue(opened.isEmpty(), "nothing opens before the person accepts");
        asked.get(0).run();
        assertEquals(1, opened.size());
        String macro = opened.get(0).getMacros().get("hello.js");
        assertTrue(MacroGuidelines.isDisabled(macro));
        OfficeScripting scripting = new OfficeScripting(new ArrayList<com.codename1.ai.Tool>());
        String out = scripting.run("hello.js", macro);
        assertFalse(out.contains("macro ran"), out);
    }

    private static void fail() {
        throw new AssertionError("unexpected");
    }

    @Test
    public void classroomHandsOutAndCollectsWork() throws Exception {
        Air air = new Air();
        Device t = air.device("teacher");
        Device s1 = air.device("s1");
        Device s2 = air.device("s2");
        Device stranger = air.device("x");
        Rec tr = new Rec();
        Rec r1 = new Rec();
        Rec r2 = new Rec();
        Classroom teacher = Classroom.teach(t, "Ms Lee", "Biology", "4821", tr);
        Classroom a = Classroom.attend(s1, "Avi", r1);
        Classroom b = Classroom.attend(s2, "Bo", r2);
        Classroom x = Classroom.attend(stranger, "Eve", new Rec());
        a.join("teacher", "4821");
        b.join("teacher", "4821");
        x.join("teacher", "0000");
        air.flush();
        assertEquals(2, teacher.getRoster().size());
        assertTrue(a.isJoined());
        assertFalse(x.isJoined());
        assertEquals("Ms Lee/Biology", r1.welcome);
        assertEquals(1, teacher.broadcastTo(withMacro("Group only"), java.util.Arrays.asList("Bo")),
                "a group target reaches only its members on the roster");
        assertEquals(0, teacher.broadcastTo(withMacro("Nobody"), java.util.Arrays.asList("Eve")));
        com.codenameone.office.server.GroupsUiTest.Stub groups = new com.codenameone.office.server.GroupsUiTest.Stub();
        groups.reached.add(new com.codenameone.office.api.LabelDto("Bo"));
        assertEquals(1, teacher.broadcastToGroup(withMacro("Grade task"), groups, "grade-1"),
                "a grade reaches the students of every class under it, as the server lists them");
        assertEquals("grade-1", groups.reachedFor);
        groups.code = 403;
        assertThrows(java.io.IOException.class,
                () -> teacher.broadcastToGroup(withMacro("Refused"), groups, "grade-1"));
        air.flush();
        assertEquals(0, r1.assignments.size());
        assertEquals("Group only", r2.assignments.get(0).getTitle());
        r2.assignments.clear();
        assertEquals(2, teacher.broadcast(withMacro("Worksheet")));
        air.flush();
        assertEquals(1, r1.assignments.size());
        assertEquals("Worksheet", r2.assignments.get(0).getTitle());
        assertTrue(MacroGuidelines.isDisabled(r1.assignments.get(0).getMacros().get("hello.js")));
        assertTrue(a.handIn(new OfficeFile(PartKind.DOCUMENT, "Avi's answers")));
        assertFalse(x.handIn(new OfficeFile(PartKind.DOCUMENT, "spam")));
        // a hand-in from a device that never joined is ignored
        stranger.send("teacher", new NearbyMessage(NearbyMessage.HANDIN, "Eve", "spam", null, 0,
                new OfficeFile(PartKind.DOCUMENT, "spam").toBytes()).encode());
        air.flush();
        List<Classroom.Submission> subs = teacher.getSubmissions();
        assertEquals(1, subs.size());
        assertEquals("Avi", subs.get(0).getStudent());
        assertEquals("Avi's answers", subs.get(0).open().getTitle());
        assertTrue(subs.get(0).getTime() > 0);
        assertEquals(4, Classroom.newCode(123456789L).length());
    }

    @Test
    public void aRenamedStudentIsStillTheSameStudent() throws Exception {
        String a = NearbyIdentity.encode("auth0|avi", "Avi");
        assertEquals("auth0|avi", NearbyIdentity.userId(a));
        assertEquals("Avi", NearbyIdentity.display(a));
        assertNull(NearbyIdentity.userId("Avi"));
        assertEquals("Avi", NearbyIdentity.display("Avi"));
        // the frame's name cut only ever shortens the display part
        StringBuilder longName = new StringBuilder();
        for (int i = 0; i < 100; i++) {
            longName.append('n');
        }
        assertEquals("auth0|avi", NearbyIdentity.userId(NearbyMessage.clean(NearbyIdentity.encode("auth0|avi",
                longName.toString()))));

        Air air = new Air();
        Device t = air.device("teacher");
        Device s1 = air.device("s1");
        Device s1b = air.device("s1b");
        Rec tr = new Rec();
        Classroom teacher = Classroom.teach(t, "Ms Lee", "Biology", "4821", tr);
        Classroom.attend(s1, a, new Rec()).join("teacher", "4821");
        air.flush();
        // the same account comes back on a new connection under another name
        Rec r2 = new Rec();
        Classroom back = Classroom.attend(s1b, NearbyIdentity.encode("auth0|avi", "Avi M."), r2);
        back.join("teacher", "4821");
        air.flush();
        assertEquals(1, teacher.getRoster().size());
        assertEquals("Avi M.", teacher.getRoster().get(0));
        assertEquals("auth0|avi", teacher.getRosterIds().get(0));
        assertEquals(1, tr.joined.size());
        assertTrue(back.handIn(new OfficeFile(PartKind.DOCUMENT, "Answers")));
        air.flush();
        assertEquals("Avi M.", teacher.getSubmissions().get(0).getStudent());
    }

    static final class Rec implements Classroom.Listener {
        String welcome;
        final List<OfficeFile> assignments = new ArrayList<OfficeFile>();
        final List<String> joined = new ArrayList<String>();

        @Override
        public void joined(String name) {
            joined.add(name);
        }

        @Override
        public void welcomed(String teacher, String className) {
            welcome = teacher + "/" + className;
        }

        @Override
        public void assignment(OfficeFile file, String teacher) {
            assignments.add(file);
        }

        @Override
        public void submitted(Classroom.Submission s) {
        }
    }

    @Test
    public void twoDocumentsConvergeOverTheLink() {
        Air air = new Air();
        Device da = air.device("a");
        Device db = air.device("b");
        CollabDocument a = new CollabDocument("ra");
        CollabDocument b = new CollabDocument("rb");
        a.getText("body").insert(0, "Hello");
        LinkCollab la = new LinkCollab(da, "A");
        LinkCollab lb = new LinkCollab(db, "B");
        la.attach(a);
        lb.attach(b);
        // b made edits while out of range, before it met a
        b.getText("body").insert(0, "World");
        la.addPeer("b");
        lb.addPeer("a");
        air.flush();
        assertEquals(a.getText("body").toString(), b.getText("body").toString());
        assertEquals(10, a.getText("body").length());
        // concurrent live edits on both sides
        a.getText("body").insert(0, "<");
        b.getText("body").insert(b.getText("body").length(), ">");
        air.flush();
        String sa = a.getText("body").toString();
        assertEquals(sa, b.getText("body").toString());
        assertTrue(sa.startsWith("<") && sa.endsWith(">"), sa);
        // a peer not added is ignored
        Device dc = air.device("c");
        dc.send("a", new NearbyMessage(NearbyMessage.OPS, "C", null, null, 0, new byte[] {'x'}).encode());
        air.flush();
        assertEquals(sa, a.getText("body").toString());
    }

    @Test
    void discoveryListsDevicesAndConnectsOnlyOnPick() {
        List<String> dialed = new ArrayList<String>();
        NearbyUi ui = new NearbyUi(dialed::add);
        ui.peer("e1", "Tablet", false);
        ui.peer("e2", "Phone", false);
        assertEquals(2, ui.inRange().size(), "both devices are listed");
        assertTrue(dialed.isEmpty(), "discovery never connects, so no device is asked");
        List<String> ran = new ArrayList<String>();
        ui.whenConnected("e2", () -> ran.add("share"));
        assertEquals(1, dialed.size());
        assertEquals("e2", dialed.get(0), "only the picked device is dialed");
        assertTrue(ran.isEmpty(), "the action waits for the connection");
        ui.peer("e2", "Phone", true);
        assertEquals(1, ran.size(), "and runs once it is up");
        ui.whenConnected("e2", () -> ran.add("again"));
        assertEquals(1, dialed.size(), "a connected device is not dialed twice");
        assertEquals(2, ran.size());
    }
}
