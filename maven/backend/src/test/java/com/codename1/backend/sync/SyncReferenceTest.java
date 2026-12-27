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

import com.codename1.backend.Json;
import com.codename1.backend.sync.Fixture.Job;
import com.codename1.impl.orm.Attribute;
import com.codename1.impl.orm.EntityModel;
import com.codename1.impl.orm.EntityState;
import com.codename1.impl.orm.ManagedEntity;
import com.codename1.impl.orm.Models;
import com.codename1.impl.orm.Relationship;
import com.codename1.orm.session.Session;
import java.util.Arrays;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;

/// An edit from a device that refers to another synced row.
class SyncReferenceTest {
    static class Note implements ManagedEntity {
        String id;
        String owner;
        Job job;
        private EntityState state;

        @Override
        public EntityState __cn1OrmState() {
            return state;
        }

        @Override
        public void __cn1OrmState(EntityState value) {
            state = value;
        }
    }

    static class NoteModel extends EntityModel<Note> {
        private final Attribute[] attrs = {
            new Attribute("id", "id", Attribute.TEXT, true, false, false, false),
            new Attribute("owner", "owner", Attribute.TEXT, false, false, true, false),
            new Attribute("job", "job_id", Attribute.TEXT, false, false, true, false)
        };
        private final Relationship[] relations = {
            new Relationship("job", Job.class, false, false, 2, "", "", "", "", 0, false)
        };

        @Override
        public Class<Note> type() {
            return Note.class;
        }

        @Override
        public String table() {
            return "sync_note";
        }

        @Override
        public String syncName() {
            return "Note";
        }

        @Override
        public Attribute[] attributes() {
            return attrs;
        }

        @Override
        public Relationship[] relationships() {
            return relations;
        }

        @Override
        public Object relation(Note note, int index) {
            return note.job;
        }

        @Override
        public void relation(Note note, int index, Object value) {
            note.job = (Job) value;
        }

        @Override
        public Note create() {
            return new Note();
        }

        @Override
        public Object get(Note note, int index) {
            return index == 0 ? note.id : index == 1 ? note.owner : note.job == null ? null : note.job.id;
        }

        @Override
        public void set(Note note, int index, Object value) {
            if (index == 0) {
                note.id = (String) value;
            } else if (index == 1) {
                note.owner = (String) value;
            }
        }
    }

    private static class Rules extends Fixture.Rules {
        @Override
        public Collection<String> scopesOf(Object row, Session session) {
            return row instanceof Note ? Arrays.asList("tech/" + ((Note) row).owner) : super.scopesOf(row, session);
        }

        @Override
        public String refuse(SyncWrite write, Session session) {
            return null;
        }
    }

    private Fixture db;

    @AfterEach
    void close() {
        Models.unregister(Note.class);
        if (db != null) {
            db.close();
        }
    }

    @Test
    void onlyARowTheUserReadsCanBeReferredTo() throws Exception {
        Models.register(new NoteModel());
        db = new Fixture("SQLITE");
        SyncServer server = SyncServer.open(db.entities, new Rules());
        Session s = db.entities.openSession();
        s.beginTransaction();
        for (String tech : new String[] {"ann", "bob"}) {
            Job job = new Job();
            job.id = "of-" + tech;
            job.title = "x";
            job.tech = tech;
            s.persist(job);
        }
        s.commitTransaction();
        s.close();

        Map<?, ?> own = push(server, "n1", "of-ann");
        assertEquals("ok", own.get("status"), String.valueOf(own));
        assertEquals("ok", push(server, "n2", null).get("status"));
        // Bob's, and one that never was, get the same answer.
        Map<?, ?> others = push(server, "n3", "of-bob");
        Map<?, ?> nobodys = push(server, "n4", "never");
        assertEquals("refused", others.get("status"));
        assertEquals("refused", nobodys.get("status"));
        assertEquals(nobodys.get("reason"), others.get("reason"));

        s = db.entities.openSession();
        assertEquals("of-ann", s.find(Note.class, "n1").job.id);
        assertSame(null, s.find(Note.class, "n2").job);
        assertSame(null, s.find(Note.class, "n3"));
        s.close();
    }

    private static Map<?, ?> push(SyncServer server, String key, String job) throws Exception {
        Map<String, Object> op = SyncServerTest.map("e", "Note", "k", key, "b", null,
                "a", SyncServerTest.map("id", key, "owner", "ann", "job", job));
        Map<String, Object> request = SyncServerTest.map("push", Arrays.asList(SyncServerTest.map("id", "t-" + key,
                "ops", Arrays.asList(op))));
        Map<?, ?> answer = (Map<?, ?>) Json.parse(Json.write(server.sync("ann",
                (Map<?, ?>) Json.parse(Json.write(request)))));
        return (Map<?, ?>) ((List<?>) answer.get("results")).get(0);
    }
}
