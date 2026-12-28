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
package com.codename1.backend.sync;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.codename1.backend.sync.Fixture.Check;
import com.codename1.backend.sync.Fixture.Job;
import com.codename1.impl.orm.sync.SyncStore;
import com.codename1.orm.session.Session;
import java.io.IOException;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/// What a device does with edits the server refused or settled otherwise.
class SyncStoreTest {
    private Fixture db;
    private SyncServer server;
    private Device ann;

    @BeforeEach
    void open() throws Exception {
        db = new Fixture("SQLITE");
        server = SyncServer.open(db.entities, new Fixture.Rules() {
            @Override
            public String refuse(SyncWrite write, Session session) {
                if (write.getAfter() instanceof Job && "".equals(((Job) write.getAfter()).title)) {
                    return "A job needs a title.";
                }
                return super.refuse(write, session);
            }
        });
        office("j1", "Boiler", "open");
        ann = new Device("ann");
        ann.settle(server);
    }

    @AfterEach
    void close() {
        if (ann != null) {
            ann.close();
        }
        if (db != null) {
            db.close();
        }
    }

    private void office(String id, String title, String status) {
        Session s = db.entities.openSession();
        s.beginTransaction();
        Job job = s.find(Job.class, id);
        boolean fresh = job == null;
        if (fresh) {
            job = new Job();
            job.id = id;
            job.tech = "ann";
        }
        job.title = title;
        job.status = status;
        if (fresh) {
            s.persist(job);
        }
        s.commitTransaction();
        s.close();
    }

    private void set(String title, String status, int parts) {
        ann.edit(s -> {
            Job job = s.find(Job.class, "j1");
            job.title = title == null ? job.title : title;
            job.status = status == null ? job.status : status;
            job.used += parts;
        });
    }

    private String server() {
        Session s = db.entities.openSession();
        Job job = s.find(Job.class, "j1");
        s.close();
        return job == null ? null : job.title + "/" + job.status + "/" + job.used;
    }

    private String device() {
        List<Job> jobs = ann.all(Job.class);
        return jobs.isEmpty() ? null : jobs.get(0).title + "/" + jobs.get(0).status + "/" + jobs.get(0).used;
    }

    private List<SyncStore.Tx> refused() throws IOException {
        return ann.store(store -> store.refused());
    }

    @Test
    void aRefusedEditWaitsForItsRepair() throws Exception {
        set("", "busy", 2);
        set(null, "done", 1);
        ann.edit(s -> {
            Check check = new Check();
            check.id = "c1";
            check.job = "j1";
            s.persist(check);
        });
        ann.settle(server);
        // The edit stays visible, what was built on it waits, the rest went.
        assertEquals("Boiler/open/0", server());
        assertEquals("/done/3", device());
        assertEquals(1, refused().size());
        assertEquals("A job needs a title.", refused().get(0).reason);
        assertEquals(1, ann.store(store -> store.pending()).intValue());
        Session s = db.entities.openSession();
        assertEquals("j1", s.find(Check.class, "c1").job);
        s.close();

        // Sending it again unchanged is refused again; repaired it goes through.
        long id = refused().get(0).id;
        ann.store(store -> {
            store.retry(id);
            return null;
        });
        ann.settle(server);
        assertEquals(1, refused().size());
        set("Boiler 2", null, 0);
        ann.store(store -> {
            store.retry(refused().get(0).id);
            return null;
        });
        ann.settle(server);
        assertEquals("Boiler 2/done/3", server());
        assertEquals("Boiler 2/done/3", device());
        assertTrue(refused().isEmpty());
        assertEquals(0, ann.store(store -> store.conflicts()).size());
    }

    @Test
    void discardingKeepsWhatFollowed() throws Exception {
        set("", "busy", 2);
        set(null, "done", 1);
        ann.settle(server);
        long id = refused().get(0).id;
        ann.store(store -> {
            store.discard(id);
            return null;
        });
        assertEquals("Boiler/done/1", device());
        ann.settle(server);
        assertEquals("Boiler/done/1", server());
        assertEquals("Boiler/done/1", device());
        // Its base went with it, so the second edit is no conflict.
        assertEquals(0, ann.store(store -> store.conflicts()).size());
    }

    /// The application holds a session, and with it a job as it was before a pull.
    @Test
    void discardingAnEditOfAnObjectReadLongAgoKeepsWhatCameSince() throws Exception {
        com.codename1.impl.orm.SessionImpl held = ann.session();
        try {
            Job job = held.find(Job.class, "j1");
            office("j1", "Boiler", "urgent");
            ann.settle(server);
            held.beginTransaction();
            job.title = "";
            held.commitTransaction();
        } finally {
            held.close();
        }
        assertEquals("/urgent/0", device());
        ann.settle(server);
        long id = refused().get(0).id;
        ann.store(store -> {
            store.discard(id);
            return null;
        });
        assertEquals("Boiler/urgent/0", device());
    }

    private interface Held {
        void write(com.codename1.impl.orm.SessionImpl session, Job job) throws Exception;
    }

    /// Writes a job as it was read before the office changed it and that came here.
    private void withOldObject(Held write) throws Exception {
        com.codename1.impl.orm.SessionImpl held = ann.session();
        try {
            Job job = held.find(Job.class, "j1");
            Session s = db.entities.openSession();
            s.beginTransaction();
            Job theirs = s.find(Job.class, "j1");
            theirs.title = "Pump";
            theirs.used = 3;
            s.commitTransaction();
            s.close();
            ann.settle(server);
            assertEquals("Pump/open/3", device());
            held.beginTransaction();
            write.write(held, job);
            held.commitTransaction();
        } finally {
            held.close();
        }
    }

    @Test
    void anEditOfAnOldObjectIsAConflict() throws Exception {
        withOldObject((session, job) -> job.title = "Boiler 2");
        assertEquals("Boiler 2/open/3", device());
        ann.settle(server);
        assertEquals("Pump/open/3", server());
        assertEquals("Pump/open/3", device());
        SyncStore.Conflict conflict = ann.store(store -> store.conflicts()).get(0);
        assertEquals("Boiler", conflict.base);
        assertEquals("Boiler 2", conflict.device);
    }

    @Test
    void aCounterOfAnOldObjectCountsOn() throws Exception {
        withOldObject((session, job) -> {
            job.used += 1;
            session.flush();
            job.used += 1;
        });
        assertEquals("Pump/open/5", device());
        ann.settle(server);
        assertEquals("Pump/open/5", server());
        assertEquals("Pump/open/5", device());
    }

    /// Counted to the very value the table has by now.
    @Test
    void aCounterOfAnOldObjectCountsOnFromTheSameValue() throws Exception {
        withOldObject((session, job) -> job.used += 3);
        assertEquals("Pump/open/6", device());
        ann.settle(server);
        assertEquals("Pump/open/6", server());
    }

    @Test
    void deletingAnOldObjectKeepsWhatItDidNotShow() throws Exception {
        withOldObject((session, job) -> session.remove(job));
        assertEquals(null, device());
        ann.settle(server);
        assertEquals("Pump/open/3", server());
        assertEquals("Pump/open/3", device());
        assertEquals(1, ann.store(store -> store.conflicts()).size());
    }

    /// Two objects of one device are not two people.
    @Test
    void anOldObjectGoesOnTopOfAnEditStillToBeSent() throws Exception {
        office("j2", "Pump", "open");
        office("j3", "Valve", "open");
        ann.edit(s -> {
            Check check = new Check();
            check.id = "c1";
            check.job = "j1";
            s.persist(check);
        });
        ann.settle(server);
        com.codename1.impl.orm.SessionImpl held = ann.session();
        try {
            Check check = held.find(Check.class, "c1");
            ann.edit(s -> s.find(Check.class, "c1").job = "j2");
            held.beginTransaction();
            check.job = "j3";
            held.commitTransaction();
        } finally {
            held.close();
        }
        ann.settle(server);
        assertEquals("j3", ann.all(Check.class).get(0).job);
        assertEquals(0, ann.store(store -> store.conflicts()).size());
    }

    @Test
    void theLosingValueCanStillBeChosen() throws Exception {
        office("j1", "Boiler", "cancelled");
        set(null, "done", 0);
        ann.settle(server);
        assertEquals("Boiler/cancelled/0", device());
        SyncStore.Conflict conflict = ann.store(store -> store.conflicts()).get(0);
        assertEquals("open", conflict.base);
        assertEquals("done", conflict.device);
        ann.store(store -> {
            store.keepDevice(conflict);
            return null;
        });
        assertEquals("Boiler/done/0", device());
        ann.settle(server);
        assertEquals("Boiler/done/0", server());
        assertEquals(0, ann.store(store -> store.conflicts()).size());
    }

    @Test
    void aRowTheServerDeletedCanBeBroughtBack() throws Exception {
        set(null, "done", 0);
        Session s = db.entities.openSession();
        s.beginTransaction();
        s.remove(s.find(Job.class, "j1"));
        s.commitTransaction();
        s.close();
        ann.settle(server);
        assertNull(device());
        SyncStore.Conflict conflict = ann.store(store -> store.conflicts()).get(0);
        assertEquals("deleted", conflict.kind);
        assertEquals("Boiler", conflict.row.get("title"), "the row in the conflict is not whole");
        ann.store(store -> {
            store.keepDevice(conflict);
            return null;
        });
        ann.settle(server);
        assertEquals("Boiler/done/0", server());
        assertEquals("Boiler/done/0", device());
    }

    @Test
    void anotherAccountCannotUseTheDatabase() {
        assertThrows(IOException.class, () -> ann.store(store -> {
            store.open("bob");
            return null;
        }));
    }

    /// An update may add a column no earlier pull has filled.
    @Test
    void otherFieldsReadEverythingAgain() throws Exception {
        ann.edit(s -> { });
        Map<?, ?> before = (Map<?, ?>) ann.request(1, 10).get("scopes");
        ann.store(store -> {
            store.open("ann");
            return null;
        });
        assertEquals(before, ann.request(1, 10).get("scopes"));
        ann.execute("UPDATE cn1_sync_state SET value = 'old' WHERE name = 'fields'");
        ann.execute("UPDATE sync_job SET title = NULL");
        ann.store(store -> {
            store.open("ann");
            return null;
        });
        ann.settle(server);
        assertEquals("Boiler/open/0", device());
    }

    /// Two rows trade a unique value on the server; a device that receives them
    /// one at a time cannot store the first until it has the second.
    @Test
    void uniqueValuesMayTradePlaces() throws Exception {
        office("j2", "Pump", "open");
        ann.settle(server);
        ann.execute("CREATE UNIQUE INDEX one_title ON sync_job (title)");
        office("j1", "x", "open");
        office("j2", "Boiler", "open");
        office("j1", "Pump", "open");
        ann.settle(server);
        assertEquals("Pump/open/0", device());
        assertEquals("Boiler", ann.all(Job.class).get(1).title);
    }

    /// A server that keeps its data in memory starts over with another history,
    /// which soon holds more changes than the device had read of the first.
    @Test
    void anotherServerDatabaseIsReadFromTheStart() throws Exception {
        office("j2", "Pump", "open");
        ann.settle(server);
        db.close();
        db = new Fixture("SQLITE");
        server = SyncServer.open(db.entities, new Fixture.Rules());
        for (int i = 0; i < 9; i++) {
            office("n" + i, "New " + i, "open");
        }
        ann.settle(server);
        assertEquals(9, ann.all(Job.class).size());
        assertEquals("New 0", ann.all(Job.class).get(0).title);
    }

    /// Told twice, by an impatient finger, it is still sent once.
    @Test
    void retryingTwiceSendsOnce() throws Exception {
        set("", null, 2);
        ann.settle(server);
        long id = refused().get(0).id;
        set("Fixed", null, 0);
        for (int i = 0; i < 2; i++) {
            ann.store(store -> {
                store.retry(id);
                return null;
            });
            if (i == 0) {
                ann.request(20, 100);
            }
        }
        Object uid = ((Map<?, ?>) ((List<?>) ann.request(20, 100).get("push")).get(0)).get("id");
        long later = ann.store(store -> store.refused()).size();
        assertEquals(0, later);
        ann.store(store -> {
            store.retry(id);
            return null;
        });
        assertEquals(uid, ((Map<?, ?>) ((List<?>) ann.request(20, 100).get("push")).get(0)).get("id"),
                "what is under way got another name");
        ann.settle(server);
        assertEquals("Fixed/open/2", server());
    }

    /// Another refused edit builds on the one that is sent again, and stays behind.
    @Test
    void whatIsSentAgainStaysBeforeWhatBuildsOnIt() throws Exception {
        office("j2", "Pump", "open");
        ann.settle(server);
        ann.edit(s -> {
            s.find(Job.class, "j1").title = "";
            s.find(Job.class, "j2").title = "";
        });
        ann.settle(server);
        long first = refused().get(0).id;
        set("Second", null, 0);
        ann.execute("UPDATE cn1_sync_tx SET refused = 1 WHERE id > " + first);
        long second = refused().get(1).id;
        ann.edit(s -> s.find(Job.class, "j2").status = "done");
        ann.store(store -> {
            store.retry(first);
            return null;
        });
        assertEquals(1, refused().size());
        List<?> sent = (List<?>) ann.request(20, 100).get("push");
        assertEquals(2, sent.size());
        ann.store(store -> {
            store.discard(second);
            return null;
        });
        assertEquals("/open/0", device());
        assertTrue(ann.queued("j1").contains("title0:"), ann.queued("j1"));
    }

    /// One row took the unique value of another, or both traded theirs, and the user
    /// gives that up offline.
    @Test
    void discardingATradeShowsBothRows() throws Exception {
        office("j2", "Pump", "open");
        ann.settle(server);
        ann.execute("CREATE UNIQUE INDEX one_title ON sync_job (title)");
        for (boolean both : new boolean[] {false, true}) {
            ann.edit(s -> {
                s.find(Job.class, "j1").title = "tmp";
                s.flush();
                s.find(Job.class, "j2").title = "Boiler";
                if (both) {
                    s.flush();
                    s.find(Job.class, "j1").title = "Pump";
                }
            });
            assertEquals(java.util.Arrays.asList(both ? "j1Pump" : "j1tmp", "j2Boiler"), titles());
            ann.execute("UPDATE cn1_sync_tx SET refused = 1");
            long id = refused().get(0).id;
            ann.store(store -> {
                store.discard(id);
                return null;
            });
            assertEquals(java.util.Arrays.asList("j1Boiler", "j2Pump"), titles());
        }
    }

    private List<String> titles() {
        List<String> titles = new java.util.ArrayList<String>();
        for (Job job : ann.all(Job.class)) {
            titles.add(job.id + job.title);
        }
        java.util.Collections.sort(titles);
        return titles;
    }

    /// Android's database joins half an emoji with what follows it.
    @Test
    void aTextCutInAnEmojiIsQueuedWhole() throws Exception {
        String emoji = new String(Character.toChars(0x1f600));
        set("ab" + emoji.charAt(0), emoji + emoji.charAt(1) + "c", 0);
        String queued = ann.queued("j1");
        assertTrue(queued.contains("title3:ab" + (char) 0xfffd), queued);
        assertTrue(queued.contains("status4:" + emoji + (char) 0xfffd + "c"), queued);
        ann.settle(server);
        assertEquals("ab" + (char) 0xfffd + "/" + emoji + (char) 0xfffd + "c/0", server());
    }

    /// The delete names the row as the device had it, the increments included.
    @Test
    void aDroppedIncrementIsNotInALaterDelete() throws Exception {
        set("", null, 5);
        set(null, null, 1);
        ann.edit(s -> s.remove(s.find(Job.class, "j1")));
        ann.settle(server);
        long id = refused().get(0).id;
        ann.store(store -> {
            store.discard(id);
            return null;
        });
        ann.settle(server);
        assertEquals(0, ann.store(store -> store.conflicts()).size());
        assertNull(server());
        assertNull(device());
    }

    /// The row left while an edit to it waited, which then holds all of it. It
    /// comes back before that is sent, and it is still an edit of one field.
    @Test
    void anEditThatHoldsTheWholeRowChangesOnlyWhatItDid() throws Exception {
        Map<?, ?> request = ann.request(20, 100);
        assign("j1", "Boiler", "bob");
        Map<?, ?> answer = Device.send(server, "ann", request);
        set(null, "done", 0);
        ann.apply(answer, 50, 1000);
        assertNull(device());
        assign("j1", "Kettle", "ann");
        ann.settle(server);
        assertEquals("Kettle/done/0", server());
        assertEquals("Kettle/done/0", device());
        assertEquals(0, ann.store(store -> store.conflicts()).size());
    }

    private void assign(String id, String title, String tech) {
        Session s = db.entities.openSession();
        s.beginTransaction();
        Job job = s.find(Job.class, id);
        job.title = title;
        job.tech = tech;
        s.commitTransaction();
        s.close();
    }

    @Test
    void everyEditOfADeletedRowKeepsTheWholeRow() throws Exception {
        set(null, "busy", 0);
        set(null, "done", 0);
        set("Boiler room", null, 0);
        Session s = db.entities.openSession();
        s.beginTransaction();
        s.remove(s.find(Job.class, "j1"));
        s.commitTransaction();
        s.close();
        ann.settle(server);
        List<SyncStore.Conflict> conflicts = ann.store(store -> store.conflicts());
        assertEquals(3, conflicts.size());
        for (SyncStore.Conflict conflict : conflicts) {
            assertEquals("ann", conflict.row.get("tech"), "the row in the conflict is not whole");
        }
        assertEquals("Boiler room/done", conflicts.get(2).row.get("title") + "/" + conflicts.get(2).row.get("status"));
    }

    /// The repair of one refused edit was made on top of another one.
    @Test
    void aRetriedEditStaysBehindWhatItBuildsOn() throws Exception {
        office("j2", "Pump", "open");
        ann.settle(server);
        set("", null, 0);
        ann.edit(s -> {
            Job job = s.find(Job.class, "j2");
            job.title = "";
            job.status = "busy";
        });
        ann.edit(s -> {
            s.find(Job.class, "j1").title = "Boiler 2";
            s.find(Job.class, "j2").title = "Pump 2";
            s.find(Job.class, "j2").status = "done";
        });
        ann.settle(server);
        assertEquals(2, refused().size());
        long first = refused().get(0).id;
        ann.store(store -> {
            store.retry(first);
            return null;
        });
        ann.settle(server);
        assertEquals("Pump 2", ann.all(Job.class).get(1).title);
        assertEquals("Boiler/open/0", server(), "it went ahead of what it builds on");
        long second = refused().get(0).id;
        ann.store(store -> {
            store.retry(second);
            return null;
        });
        ann.settle(server);
        assertTrue(refused().isEmpty());
        assertEquals("Boiler 2/open/0", server());
        Session s = db.entities.openSession();
        assertEquals("Pump 2/done", s.find(Job.class, "j2").title + "/" + s.find(Job.class, "j2").status);
        s.close();
        assertEquals(0, ann.store(store -> store.conflicts()).size());
    }

    /// An update of the app may drop an entity that still has edits.
    @Test
    void editsOfAnEntityThisBuildDoesNotHave() throws Exception {
        set("", null, 0);
        ann.settle(server);
        ann.execute("UPDATE cn1_sync_op SET entity = 'Former'");
        long id = refused().get(0).id;
        ann.store(store -> {
            store.retry(id);
            return null;
        });
        ann.settle(server);
        assertEquals("This server does not know: Former", refused().get(0).reason);
        ann.store(store -> {
            store.discard(id);
            return null;
        });
        ann.settle(server);
        assertTrue(refused().isEmpty());
        assertEquals(0, ann.store(store -> store.pending()).intValue());
    }

    /// The value the user takes back has been given to another row meanwhile.
    @Test
    void keepingAValueThatIsTaken() throws Exception {
        ann.execute("CREATE UNIQUE INDEX one_title ON sync_job (title)");
        office("j1", "Office", "open");
        set("Mine", null, 0);
        ann.settle(server);
        SyncStore.Conflict conflict = ann.store(store -> store.conflicts()).get(0);
        office("j2", "Mine", "open");
        ann.settle(server);
        ann.store(store -> {
            store.keepDevice(conflict);
            return null;
        });
        assertEquals(1, ann.store(store -> store.wanted()).intValue());
        office("j2", "Other", "open");
        ann.settle(server);
        ann.settle(server);
        assertEquals(2, ann.all(Job.class).size());
        assertEquals("Mine/open/0", device());
        assertEquals("Mine/open/0", server());
    }

    @Test
    void rowsStoredBeforeTheyWereSyncedAreSent() throws Exception {
        ann.execute("INSERT INTO sync_job (id, title, status, tech, used_parts, version) VALUES"
                + " ('mine', 'Written before', 'open', 'ann', 3, 0)");
        ann.store(store -> {
            store.open("ann");
            return null;
        });
        assertEquals(0, ann.store(store -> store.pending()).intValue(), "that is only done once");
        ann.execute("DELETE FROM cn1_sync_state WHERE name = 'synced Job'");
        ann.store(store -> {
            store.open("ann");
            return null;
        });
        assertEquals(1, ann.store(store -> store.pending()).intValue(), "only what the server cannot know");
        ann.settle(server);
        Session s = db.entities.openSession();
        assertEquals(3, s.find(Job.class, "mine").used);
        s.close();
        assertEquals(2, ann.all(Job.class).size());
    }

    /// Whatever stands between may answer something else, and the sync has to
    /// end in a failure it can report.
    @Test
    void anAnswerThatMakesNoSenseIsAnError() throws Exception {
        for (String answer : new String[] {
            "{\"results\":[],\"rows\":[],\"scopes\":{\"tech/ann\":{\"seq\":\"x\",\"from\":\"1\"}}}",
            "{\"results\":[],\"rows\":[{\"e\":\"Job\",\"r\":{\"title\":\"x\"}}],\"scopes\":{}}"}) {
            assertThrows(IOException.class, () -> ann.apply((Map<?, ?>) com.codename1.backend.Json.parse(answer), 50,
                    100), answer);
        }
        assertEquals("Boiler/open/0", device());
    }

    @Test
    void anEditNoRequestCanHoldIsHandedBack() throws Exception {
        char[] much = new char[7 * 1024 * 1024];
        java.util.Arrays.fill(much, 'x');
        set(new String(much), null, 0);
        ann.edit(s -> {
            Job job = new Job();
            job.id = "j9";
            job.title = "Small";
            job.tech = "ann";
            s.persist(job);
        });
        assertEquals(1, ((List<?>) ann.request(20, 100).get("push")).size());
        ann.settle(server);
        assertEquals(1, refused().size());
        assertTrue(refused().get(0).reason.contains("too large"));
        Session s = db.entities.openSession();
        assertEquals("Small", s.find(Job.class, "j9").title);
        s.close();
    }

    /// A build may have a field its server does not send yet.
    @Test
    void aValueTheServerDoesNotSendIsWhatANewObjectHas() throws Exception {
        final String[] initial = {"fresh"};
        com.codename1.impl.orm.Models.register(new Fixture.JobModel() {
            @Override
            public com.codename1.impl.orm.Attribute[] attributes() {
                com.codename1.impl.orm.Attribute[] all = super.attributes().clone();
                all[2] = new com.codename1.impl.orm.Attribute("status", "status",
                        com.codename1.impl.orm.Attribute.TEXT, false, false, false, false);
                return all;
            }
            @Override
            public String mapping(int index) {
                return index == 2 ? "enum:Status" : "";
            }
            @Override
            public Job create() {
                Job job = new Job();
                job.status = initial[0];
                return job;
            }
        });
        String reply = "{\"results\":[],\"wanted\":[{\"e\":\"Job\",\"k\":\"KEY\",\"in\":[\"tech/ann\"],"
                + "\"r\":{\"id\":\"KEY\",\"title\":\"New\",\"tech\":\"ann\"}}]}";
        ann.apply((Map<?, ?>) com.codename1.backend.Json.parse(reply.replace("KEY", "a1")), 50, 100);
        assertEquals("New/fresh/0", device());
        // Without one the row would be there and no screen could read it.
        initial[0] = null;
        ann.apply((Map<?, ?>) com.codename1.backend.Json.parse(reply.replace("KEY", "a2")), 50, 100);
        assertEquals(2, ann.all(Job.class).size());
        assertEquals(0, ann.store(store -> store.wanted()).intValue());
    }

    private void pick(int refusal, boolean retry) throws Exception {
        long id = refused().get(refusal).id;
        ann.store(store -> {
            if (retry) {
                store.retry(id);
            } else {
                store.discard(id);
            }
            return null;
        });
    }

    private void create(String id, String title) {
        ann.edit(s -> {
            Job job = new Job();
            job.id = id;
            job.title = title;
            job.status = "open";
            job.tech = "ann";
            s.persist(job);
        });
    }

    private void remove(String id) {
        ann.edit(s -> s.remove(s.find(Job.class, id)));
    }

    private void officeRemoves(String id) {
        Session s = db.entities.openSession();
        s.beginTransaction();
        s.remove(s.find(Job.class, id));
        s.commitTransaction();
        s.close();
    }

    /// A key may be used again after a delete, and that row is a new one.
    @Test
    void aRowMadeAnewOutlivesTheEditDroppedBeforeIt() throws Exception {
        set("", null, 0);
        remove("j1");
        create("j1", "Again");
        ann.settle(server);
        pick(0, false);
        assertEquals("Again/open/0", device());
        ann.settle(server);
        assertEquals("Again/open/0", device());
        assertEquals("Again/open/0", server());
        assertEquals(0, ann.store(store -> store.conflicts()).size());

        create("j2", "");
        remove("j2");
        create("j2", "Right");
        ann.settle(server);
        pick(0, false);
        ann.settle(server);
        assertEquals("Right", ann.all(Job.class).get(1).title);
        Session s = db.entities.openSession();
        assertEquals("Right", s.find(Job.class, "j2").title);
        s.close();
    }

    @Test
    void largeRowsFromBeforeAreNotSentAsOne() throws Exception {
        char[] much = new char[200 * 1024];
        java.util.Arrays.fill(much, 'x');
        for (int i = 0; i < 50; i++) {
            ann.execute("INSERT INTO sync_job (id, title, status, tech, used_parts, version) VALUES ('old" + i
                    + "', '" + new String(much) + "', 'open', 'ann', 0, 0)");
        }
        ann.execute("DELETE FROM cn1_sync_state WHERE name = 'synced Job'");
        ann.store(store -> {
            store.open("ann");
            return null;
        });
        ann.settle(server);
        assertTrue(refused().isEmpty());
        assertEquals(51, ann.all(Job.class).size());
    }

    @Test
    void aRowThatCameByNameLeavesWithItsScope() throws Exception {
        ann.apply((Map<?, ?>) com.codename1.backend.Json.parse("{\"results\":[],\"wanted\":[{\"e\":\"Job\",\"k\":\"b1\","
                + "\"in\":[\"tech/bob\"],\"r\":{\"id\":\"b1\",\"title\":\"Bob's\",\"tech\":\"bob\"}}]}"), 50, 100);
        assertEquals(2, ann.all(Job.class).size());
        ann.settle(server);
        assertEquals(1, ann.all(Job.class).size());
    }

    /// One value from a newer server must not end syncing.
    @Test
    void aValueThisBuildCannotHoldStopsNothing() throws Exception {
        ann.apply((Map<?, ?>) com.codename1.backend.Json.parse("{\"results\":[],\"wanted\":[{\"e\":\"Job\",\"k\":\"j1\","
                + "\"in\":[\"tech/ann\"],\"r\":{\"id\":\"j1\",\"used\":\"1.5\"}},{\"e\":\"Job\",\"k\":\"n1\","
                + "\"in\":[\"tech/ann\"],\"r\":{\"id\":\"n1\",\"title\":\"Next\",\"used\":\"1\"}}]}"), 50, 100);
        assertEquals("Next/null/1", device());
        assertEquals(0, ann.store(store -> store.wanted()).intValue());
    }

    /// A row that Android takes and does not hand out again.
    @Test
    void aRowTooLargeToReadStopsNothing() throws Exception {
        StringBuilder half = new StringBuilder();
        for (int i = 0; i < 1100000; i++) {
            half.append('x');
        }
        ann.apply((Map<?, ?>) com.codename1.backend.Json.parse("{\"results\":[],\"rows\":[{\"e\":\"Job\",\"k\":\"big\","
                + "\"in\":[\"tech/ann\"],\"r\":{\"id\":\"big\",\"title\":\"" + half + "\",\"status\":\"" + half
                + "\",\"used\":\"1\"}},{\"e\":\"Job\",\"k\":\"n1\",\"in\":[\"tech/ann\"],\"r\":{\"id\":\"n1\","
                + "\"title\":\"Next\",\"used\":\"1\"}}]}"), 50, 100);
        assertEquals(2, ann.all(Job.class).size());
        assertEquals(0, ann.store(store -> store.wanted()).intValue());
    }

    /// Nor must a key: the server went from int to long.
    @Test
    void anIdentifierThisBuildCannotHoldStopsNothing() throws Exception {
        final com.codename1.impl.orm.EntityModel<?> narrow = new Fixture.JobModel() {
            private final com.codename1.impl.orm.Attribute[] attrs = super.attributes().clone();
            {
                attrs[0] = new com.codename1.impl.orm.Attribute("id", "id", com.codename1.impl.orm.Attribute.INTEGER,
                        true, false, false, false);
            }
            @Override
            public com.codename1.impl.orm.Attribute[] attributes() {
                return attrs;
            }
            @Override
            public Object get(Job job, int index) {
                return index == 0 && job.id != null ? (Object) Long.valueOf(job.id) : super.get(job, index);
            }
            @Override
            public void set(Job job, int index, Object value) {
                super.set(job, index, index == 0 ? String.valueOf(value) : value);
            }
        };
        com.codename1.impl.orm.Models.register(narrow);
        Device device = new Device("ann");
        try {
            device.apply((Map<?, ?>) com.codename1.backend.Json.parse("{\"results\":[],\"rows\":[{\"e\":\"Job\","
                    + "\"k\":\"5000000000\",\"in\":[\"tech/ann\"],\"r\":{\"id\":\"5000000000\",\"used\":\"1\"}},"
                    + "{\"e\":\"Job\",\"k\":\"5000000000\"},{\"e\":\"Job\",\"k\":\"7\",\"in\":[\"tech/ann\"],"
                    + "\"r\":{\"id\":\"7\",\"title\":\"Next\",\"used\":\"1\"}}]}"), 50, 100);
            List<Object[]> rows = device.query("SELECT id, title FROM sync_job", new Object[0],
                    new int[] {com.codename1.impl.orm.Attribute.TEXT, com.codename1.impl.orm.Attribute.TEXT});
            assertEquals(1, rows.size());
            assertEquals("Next", rows.get(0)[1]);
            assertEquals(0, device.store(store -> store.wanted()).intValue());
        } finally {
            device.close();
            com.codename1.impl.orm.Models.register(new Fixture.JobModel());
        }
    }

    /// Close to where a counter ends the edits still say what was counted.
    @Test
    void aCountThatDoesNotFitIsRefusedAndNotLost() throws Exception {
        long most = Long.MAX_VALUE - 2;
        for (boolean retried : new boolean[] {false, true}) {
            office("j1", "Boiler", "open");
            Session s = db.entities.openSession();
            s.beginTransaction();
            s.find(Job.class, "j1").used = most;
            s.commitTransaction();
            s.close();
            ann.settle(server);
            set(null, null, -10);
            ann.execute("UPDATE cn1_sync_tx SET refused = 1, reason = 'No.'");
            set(null, null, 11);
            long refused = refused().get(0).id;
            ann.store(store -> {
                if (retried) {
                    store.retry(refused);
                } else {
                    store.discard(refused);
                }
                return null;
            });
            ann.settle(server);
            assertEquals(retried ? 0 : 1, refused().size(), "retried " + retried);
            assertTrue(server().endsWith("/" + (retried ? most + 1 : most)), server());
            if (!retried) {
                long full = refused().get(0).id;
                ann.store(store -> {
                    store.discard(full);
                    return null;
                });
                ann.settle(server);
            }
        }
    }

    /// An update dropped a field that an edit from before it still names.
    @Test
    void aFieldThisBuildDroppedDoesNotHoldBackTheRest() throws Exception {
        set(null, "done", 0);
        ann.execute("UPDATE cn1_sync_op SET was = '6:former1:a' || was, now = '6:former1:b' || now");
        ann.settle(server);
        assertEquals("This server does not know: Job.former", refused().get(0).reason);
        long id = refused().get(0).id;
        ann.store(store -> {
            store.retry(id);
            return null;
        });
        ann.settle(server);
        assertEquals(0, refused().size());
        assertTrue(server().contains("/done/"), server());
        // And one in a row that was deleted while it was edited.
        set("Newest", null, 0);
        officeRemoves("j1");
        ann.settle(server);
        ann.execute("UPDATE cn1_sync_conflict SET content = '6:former1:a' || content, device = '6:former1:b' || device");
        SyncStore.Conflict conflict = ann.store(store -> store.conflicts()).get(0);
        ann.store(store -> {
            store.keepDevice(conflict);
            return null;
        });
        ann.settle(server);
        assertEquals(0, refused().size());
        assertTrue(server().startsWith("Newest/"), server());
    }

    @Test
    void whatIsKeptIsOnlyWhatWasEditedHere() throws Exception {
        set(null, "done", 0);
        officeRemoves("j1");
        ann.settle(server);
        SyncStore.Conflict conflict = ann.store(store -> store.conflicts()).get(0);
        assertEquals(java.util.Collections.singleton("status"), conflict.edited().keySet());
        office("j1", "Boiler, new address", "open");
        ann.settle(server);
        for (int i = 0; i < 2; i++) {
            ann.store(store -> {
                store.keepDevice(conflict);
                return null;
            });
            ann.settle(server);
            assertEquals(i == 0 ? "Boiler, new address/done/0" : "Newest/done/0", server());
            set("Newest", null, 0);
            ann.settle(server);
        }
    }

    @Test
    void aRowOfAFormerEntityIsNotAskedForTwice() throws Exception {
        ann.execute("INSERT INTO cn1_sync_shadow (entity, row_key, content, want) VALUES ('Former', 'x', NULL, 1)");
        ann.settle(server);
        assertEquals(0, ann.store(store -> store.wanted()).intValue());
    }

    /// A build without the entity, and one that has it again: what was made in
    /// between is found, and conflicts nobody can settle are gone.
    @Test
    void anEntityThatIsSyncedAgainIsLookedThroughAgain() throws Exception {
        ann.execute("INSERT INTO cn1_sync_state (name, value) VALUES ('synced Former', '1')");
        for (String[] conflict : new String[][] {{"Former", "x"}, {"Job", "former"}, {"Job", "title"}}) {
            ann.execute("INSERT INTO cn1_sync_conflict (entity, row_key, kind, field, found, tx) VALUES ('"
                    + conflict[0] + "', 'j1', 'field', '" + conflict[1] + "', 1, 1)");
        }
        reopen();
        String all = "SELECT COUNT(*) FROM cn1_sync_conflict UNION ALL SELECT COUNT(*) FROM cn1_sync_state"
                + " WHERE name LIKE 'synced %'";
        int[] number = {com.codename1.impl.orm.Attribute.BIGINT};
        assertEquals(3L, ann.query(all, new Object[0], number).get(0)[0]);
        ann.execute("UPDATE cn1_sync_state SET value = 'another build' WHERE name = 'fields'");
        reopen();
        assertEquals(1L, ann.query(all, new Object[0], number).get(0)[0]);
        assertEquals(2L, ann.query(all, new Object[0], number).get(1)[0]);
    }

    /// The first of a long queue, with one in front that others wait for.
    @Test
    void aLongQueueIsSentInOrder() throws Exception {
        set("", null, 0);
        ann.settle(server);
        assertEquals(1, refused().size());
        for (int i = 0; i < 450; i++) {
            final int number = i;
            ann.edit(s -> {
                if (number % 2 == 0) {
                    s.find(Job.class, "j1").used++;
                } else {
                    Job job = new Job();
                    job.id = "q" + number;
                    job.title = "Q";
                    job.tech = "ann";
                    s.persist(job);
                }
            });
        }
        List<?> push = (List<?>) ann.request(150, 10).get("push");
        assertEquals(150, push.size());
        for (int i = 0; i < push.size(); i++) {
            Map<?, ?> op = (Map<?, ?>) ((List<?>) ((Map<?, ?>) push.get(i)).get("ops")).get(0);
            assertEquals("q" + (2 * i + 1), op.get("k"));
        }
        ann.settle(server);
        assertEquals(225, ann.store(store -> store.pending()).intValue());
        assertEquals(Boolean.FALSE, ann.store(store -> store.canPush()));
    }

    private void reopen() throws IOException {
        ann.store(store -> {
            store.open("ann");
            return null;
        });
    }

    private void old(String id, String title) throws IOException {
        ann.execute("INSERT INTO sync_job (id, title, status, tech, used_parts, version) VALUES ('" + id + "', '"
                + title + "', 'open', 'ann', 0, 0)");
    }

    private Job onServer(String id) {
        Session s = db.entities.openSession();
        try {
            return s.find(Job.class, id);
        } finally {
            s.close();
        }
    }

    /// An app that was updated may write before it opens sync for the first time.
    @Test
    void editsMadeBeforeSyncIsOpenedFollowTheRowsTheyChange() throws Exception {
        old("o1", "First");
        old("o2", "Second");
        ann.execute("DELETE FROM cn1_sync_state WHERE name = 'synced Job'");
        ann.edit(s -> s.find(Job.class, "o1").title = "Changed");
        ann.edit(s -> s.remove(s.find(Job.class, "o2")));
        reopen();
        ann.settle(server);
        assertTrue(refused().isEmpty());
        assertEquals("Changed", onServer("o1").title);
        assertNull(onServer("o2"));
        assertEquals(2, ann.all(Job.class).size());
    }

    @Test
    void anOldRowTheServerRefusesTakesNoOtherWithIt() throws Exception {
        old("o1", "");
        old("o2", "Fine");
        ann.execute("DELETE FROM cn1_sync_state WHERE name = 'synced Job'");
        reopen();
        ann.settle(server);
        assertEquals(1, refused().size());
        assertNull(onServer("o1"));
        assertEquals("Fine", onServer("o2").title);
    }

    /// Android reads no row of more than two megabytes, so these are read in
    /// pieces; a piece may end between any two characters.
    @Test
    void longTextsComeBackWhole() throws Exception {
        for (int length : new int[] {100 * 1024 - 1, 100 * 1024, 200 * 1024, 200 * 1024 + 7}) {
            StringBuilder much = new StringBuilder();
            for (int i = 0; much.length() < length; i++) {
                much.append(i % 1000 == 0 ? "\ud83d\udd27" : i % 7 == 0 ? "\u05d0" : "x");
            }
            set(much.toString(), null, 0);
            Map<?, ?> op = (Map<?, ?>) ((List<?>) ((Map<?, ?>) ((List<?>) ann.request(20, 100).get("push")).get(0))
                    .get("ops")).get(0);
            assertEquals(much.toString(), ((Map<?, ?>) op.get("a")).get("title"));
            ann.settle(server);
            assertEquals(much.toString(), onServer("j1").title);
            office("j1", much + " office", "open");
            set(much + " mine", null, 0);
            ann.settle(server);
            SyncStore.Conflict conflict = ann.store(store -> store.conflicts()).get(0);
            assertEquals(much + " mine", conflict.device);
            assertEquals(much + " office", conflict.server);
            ann.store(store -> {
                store.dismiss(conflict);
                return null;
            });
        }
    }

    /// One that ends where a piece does.
    @Test
    void aTextOfWholePiecesComesBackWhole() throws Exception {
        int piece = 100 * 1024;
        for (int length : new int[] {piece - 1, piece, piece + 1, 2 * piece, 2 * piece + 1}) {
            char[] letters = new char[length];
            java.util.Arrays.fill(letters, 'm');
            String mine = new String(letters);
            java.util.Arrays.fill(letters, 'o');
            String theirs = new String(letters);
            office("j1", theirs, "open");
            set(mine, null, 0);
            ann.settle(server);
            SyncStore.Conflict conflict = ann.store(store -> store.conflicts()).get(0);
            assertTrue(mine.equals(conflict.device), length + " came back as " + conflict.device.length());
            assertTrue(theirs.equals(conflict.server), length + " came back as " + conflict.server.length());
            ann.store(store -> {
                store.dismiss(conflict);
                return null;
            });
        }
    }

    /// What was added offline is added to what is there now, not put in its place.
    @Test
    void aKeptCounterIsAdded() throws Exception {
        set(null, null, 2);
        officeRemoves("j1");
        ann.settle(server);
        SyncStore.Conflict conflict = ann.store(store -> store.conflicts()).get(0);
        Session s = db.entities.openSession();
        s.beginTransaction();
        Job job = new Job();
        job.id = "j1";
        job.title = "Again";
        job.status = "open";
        job.tech = "ann";
        job.used = 5;
        s.persist(job);
        s.commitTransaction();
        s.close();
        ann.settle(server);
        ann.store(store -> {
            store.keepDevice(conflict);
            return null;
        });
        ann.settle(server);
        assertEquals("Again/open/7", server());
    }

    @Test
    void aValueOfARowThatLeftCannotBeKept() throws Exception {
        office("j1", "Office", "open");
        set("Mine", null, 0);
        ann.settle(server);
        SyncStore.Conflict conflict = ann.store(store -> store.conflicts()).get(0);
        officeRemoves("j1");
        ann.settle(server);
        assertThrows(IOException.class, () -> ann.store(store -> {
            store.keepDevice(conflict);
            return null;
        }));
        assertEquals(1, ann.store(store -> store.conflicts()).size());
    }

    /// An update of the app may drop a field somebody still has a conflict about.
    @Test
    void aConflictAboutAFormerFieldIsNotShown() throws Exception {
        office("j1", "Office", "open");
        set("Mine", null, 0);
        ann.settle(server);
        ann.execute("UPDATE cn1_sync_conflict SET field = 'former'");
        assertTrue(ann.store(store -> store.conflicts()).isEmpty());
    }

    /// The next version of the app may hold what this one cannot.
    @Test
    void aValueThatDidNotFitIsAskedForAgainAtTheNextStart() throws Exception {
        ann.apply((Map<?, ?>) com.codename1.backend.Json.parse("{\"results\":[],\"wanted\":[{\"e\":\"Job\",\"k\":\"j1\","
                + "\"in\":[\"tech/ann\"],\"r\":{\"id\":\"j1\",\"used\":\"1.5\"}}]}"), 50, 100);
        assertEquals(0, ann.store(store -> store.wanted()).intValue());
        reopen();
        assertEquals(1, ann.store(store -> store.wanted()).intValue());
        ann.settle(server);
        assertEquals("Boiler/open/0", device());
    }

    /// A table of the application's own can refer to a synced row. What the server
    /// decides about the row is carried out all the same.
    @Test
    void aForeignKeyOfTheAppHoldsNothingUp() throws Exception {
        ann.execute("CREATE TABLE mine (job TEXT REFERENCES sync_job (id))");
        ann.execute("INSERT INTO mine VALUES ('j1')");
        db.write(s -> s.remove(s.find(Job.class, "j1")));
        ann.settle(server);
        assertEquals(0, ann.all(Job.class).size());

        // Nor is it in the way of giving up a row that was refused.
        ann.edit(s -> {
            Job job = new Job();
            job.id = "j2";
            job.title = "";
            job.status = "open";
            job.tech = "ann";
            s.persist(job);
        });
        ann.execute("INSERT INTO mine VALUES ('j2')");
        ann.settle(server);
        SyncStore.Tx refused = ann.store(store -> store.refused()).get(0);
        ann.store(store -> {
            store.discard(refused.id);
            return null;
        });
        assertEquals(0, ann.all(Job.class).size());
        // The application's own writes are checked as before.
        assertThrows(java.io.IOException.class, () -> ann.execute("INSERT INTO mine VALUES ('j3')"));
    }
}
