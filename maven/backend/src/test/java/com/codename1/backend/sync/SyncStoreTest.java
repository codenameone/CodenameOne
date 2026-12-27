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
        ann.close();
        db.close();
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
    void aRowDeletedHereCanBeBroughtBack() throws Exception {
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
}
