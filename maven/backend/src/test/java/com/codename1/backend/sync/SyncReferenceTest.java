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
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;

/// An edit from a device that refers to another synced row.
class SyncReferenceTest {
    /// As the build makes them of an entity: references go through the state,
    /// which knows whether they were loaded.
    static class Note implements ManagedEntity {
        String id;
        String owner;
        Job job;
        Place place;
        Note peer;
        private EntityState state;

        Object relation(int index) {
            if (state != null) {
                state.beforeRead(this, index);
            }
            return index == 0 ? job : index == 1 ? place : peer;
        }

        void relate(int index, Object value) {
            if (state != null) {
                state.beforeWrite(this, index);
            }
            if (index == 0) {
                job = (Job) value;
            } else if (index == 1) {
                place = (Place) value;
            } else {
                peer = (Note) value;
            }
        }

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
            new Attribute("job", "job_id", Attribute.TEXT, false, false, true, false),
            new Attribute("place.company", "place_company", Attribute.TEXT, false, false, true, false),
            new Attribute("place.number", "place_number", Attribute.BIGINT, false, false, true, false),
            new Attribute("peer", "peer_id", Attribute.TEXT, false, false, true, false)
        };
        private final Relationship[] relations = {
            new Relationship("job", Job.class, false, false, 2, "", "", "", "", 0, false),
            new Relationship("place", Place.class, false, false, 3, "", "", "", "", 0, false),
            new Relationship("peer", Note.class, false, true, 5, "", "", "", "", 0, false)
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
            return anew(relations);
        }

        @Override
        public Object relation(Note note, int index) {
            return note.relation(index);
        }

        @Override
        public void relation(Note note, int index, Object value) {
            note.relate(index, value);
        }

        @Override
        public Note create() {
            return new Note();
        }

        @Override
        public Object get(Note note, int index) {
            switch (index) {
                case 0: return note.id;
                case 1: return note.owner;
                case 2: return Models.foreignKey(note, 0, note.job);
                case 3: return Models.foreignKey(note, 1, note.place, 0);
                case 4: return Models.foreignKey(note, 1, note.place, 1);
                default: return Models.foreignKey(note, 2, note.peer);
            }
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

    /// Has an identifier of two columns.
    static class Place {
        String company;
        long number;
        String owner;
    }

    static class PlaceModel extends EntityModel<Place> {
        private final Attribute[] attrs = {
            new Attribute("company", "company", Attribute.TEXT, true, false, false, false),
            new Attribute("number", "nr", Attribute.BIGINT, true, false, false, false),
            new Attribute("owner", "owner", Attribute.TEXT, false, false, true, false)
        };

        @Override
        public Class<Place> type() {
            return Place.class;
        }

        @Override
        public String table() {
            return "sync_place";
        }

        @Override
        public String syncName() {
            return "Place";
        }

        @Override
        public Attribute[] attributes() {
            return attrs;
        }

        @Override
        public Place create() {
            return new Place();
        }

        @Override
        public Object get(Place place, int index) {
            return index == 0 ? place.company : index == 1 ? (Object) Long.valueOf(place.number) : place.owner;
        }

        @Override
        public void set(Place place, int index, Object value) {
            if (index == 0) {
                place.company = (String) value;
            } else if (index == 1) {
                place.number = ((Number) value).longValue();
            } else {
                place.owner = (String) value;
            }
        }
    }

    /// Has a main contact, once there is one.
    static class Customer implements ManagedEntity {
        String id;
        String owner;
        Contact main;
        private EntityState state;

        void refer(Contact value) {
            if (state != null) {
                state.beforeWrite(this, 0);
            }
            main = value;
        }

        @Override
        public EntityState __cn1OrmState() {
            return state;
        }

        @Override
        public void __cn1OrmState(EntityState value) {
            state = value;
        }
    }

    static class CustomerModel extends EntityModel<Customer> {
        private final Attribute[] attrs = {
            new Attribute("id", "id", Attribute.TEXT, true, false, false, false),
            new Attribute("owner", "owner", Attribute.TEXT, false, false, true, false),
            new Attribute("main", "main_id", Attribute.TEXT, false, false, true, false)
        };
        private final Relationship[] relations = {
            new Relationship("main", Contact.class, false, false, 2, "", "", "", "", 0, false)
        };

        @Override
        public Class<Customer> type() {
            return Customer.class;
        }

        @Override
        public String table() {
            return "sync_customer";
        }

        @Override
        public String syncName() {
            return "Customer";
        }

        @Override
        public Attribute[] attributes() {
            return attrs;
        }

        @Override
        public Relationship[] relationships() {
            return anew(relations);
        }

        @Override
        public Object relation(Customer row, int index) {
            if (row.state != null) {
                row.state.beforeRead(row, 0);
            }
            return row.main;
        }

        @Override
        public void relation(Customer row, int index, Object value) {
            row.refer((Contact) value);
        }

        @Override
        public Customer create() {
            return new Customer();
        }

        @Override
        public Object get(Customer row, int index) {
            return index == 0 ? row.id : index == 1 ? row.owner : Models.foreignKey(row, 0, row.main);
        }

        @Override
        public void set(Customer row, int index, Object value) {
            if (index == 0) {
                row.id = (String) value;
            } else if (index == 1) {
                row.owner = (String) value;
            }
        }
    }

    /// Always has a customer.
    static class Contact implements ManagedEntity {
        String id;
        String owner;
        Customer customer;
        private EntityState state;

        void refer(Customer value) {
            if (state != null) {
                state.beforeWrite(this, 0);
            }
            customer = value;
        }

        @Override
        public EntityState __cn1OrmState() {
            return state;
        }

        @Override
        public void __cn1OrmState(EntityState value) {
            state = value;
        }
    }

    static class ContactModel extends EntityModel<Contact> {
        private final Attribute[] attrs = {
            new Attribute("id", "id", Attribute.TEXT, true, false, false, false),
            new Attribute("owner", "owner", Attribute.TEXT, false, false, true, false),
            new Attribute("customer", "customer_id", Attribute.TEXT, false, false, false, false)
        };
        private final Relationship[] relations = {
            new Relationship("customer", Customer.class, false, false, 2, "", "", "", "", 0, false)
        };

        @Override
        public Class<Contact> type() {
            return Contact.class;
        }

        @Override
        public String table() {
            return "sync_contact";
        }

        @Override
        public String syncName() {
            return "Contact";
        }

        @Override
        public Attribute[] attributes() {
            return attrs;
        }

        @Override
        public Relationship[] relationships() {
            return anew(relations);
        }

        @Override
        public Object relation(Contact row, int index) {
            if (row.state != null) {
                row.state.beforeRead(row, 0);
            }
            return row.customer;
        }

        @Override
        public void relation(Contact row, int index, Object value) {
            row.refer((Customer) value);
        }

        @Override
        public Contact create() {
            return new Contact();
        }

        @Override
        public Object get(Contact row, int index) {
            return index == 0 ? row.id : index == 1 ? row.owner : Models.foreignKey(row, 0, row.customer);
        }

        @Override
        public void set(Contact row, int index, Object value) {
            if (index == 0) {
                row.id = (String) value;
            } else if (index == 1) {
                row.owner = (String) value;
            }
        }
    }

    /// Generated models answer new relationships at each call.
    private static Relationship[] anew(Relationship[] relations) {
        Relationship[] result = new Relationship[relations.length];
        for (int i = 0; i < result.length; i++) {
            Relationship each = relations[i];
            result[i] = new Relationship(each.field, each.target, each.many, each.lazy, each.column, each.mappedBy,
                    each.joinTable, each.joinColumn, each.inverseJoinColumn, each.cascade, each.orphanRemoval);
        }
        return result;
    }

    private static class Rules extends Fixture.Rules {
        private boolean keepsAll;

        /// The job a contested change refers to, or null to go by the entity's own
        /// rule.
        private String jobs;
        /// The fields asked about when only the company of a place is the device's.
        private List<String> companies;

        @Override
        public boolean deviceWins(SyncWrite write, String field, boolean clientWins, Session session) {
            if (companies != null) {
                companies.add(field);
                return "place.company".equals(field);
            }
            if (jobs == null) {
                return super.deviceWins(write, field, clientWins, session);
            }
            jobs = ((Job) ((Note) write.getAfter()).relation(0)).id;
            return true;
        }

        @Override
        public Collection<String> scopesOf(Object row, Session session) {
            return row instanceof Note ? Arrays.asList("tech/" + ((Note) row).owner)
                    : row instanceof Place ? Arrays.asList("tech/" + ((Place) row).owner)
                    : row instanceof Customer ? Arrays.asList("tech/" + ((Customer) row).owner)
                    : row instanceof Contact ? Arrays.asList("tech/" + ((Contact) row).owner)
                    : super.scopesOf(row, session);
        }

        @Override
        public String refuse(SyncWrite write, Session session) {
            return keepsAll && write.isDelete() ? "Nothing is deleted." : null;
        }
    }

    private Fixture db;
    private SyncServer server;
    private Rules rules;

    private void open(String engine) throws Exception {
        Models.register(new NoteModel());
        Models.register(new PlaceModel());
        Models.register(new CustomerModel());
        Models.register(new ContactModel());
        db = new Fixture(engine);
        rules = new Rules();
        server = SyncServer.open(db.entities, rules);
        office(s -> {
            for (String tech : new String[] {"ann", "bob"}) {
                Job job = new Job();
                job.id = "of-" + tech;
                job.title = "x";
                job.tech = tech;
                s.persist(job);
            }
            for (String company : new String[] {"acme", "other"}) {
                for (int number = 1; number < 4; number++) {
                    Place place = new Place();
                    place.company = company;
                    place.number = number;
                    place.owner = number == 3 ? "bob" : "ann";
                    s.persist(place);
                }
            }
        });
    }

    @AfterEach
    void close() {
        Models.unregister(Note.class);
        Models.unregister(Place.class);
        Models.unregister(Customer.class);
        Models.unregister(Contact.class);
        if (db != null) {
            db.close();
        }
    }

    /// The root of a tree can be its own parent.
    @ParameterizedTest
    @ValueSource(strings = {"SQLITE", "POSTGRES", "MYSQL", "SQLSERVER", "ORACLE"})
    void aNewRowCanReferToItself(String engine) throws Exception {
        open(engine);
        Map<?, ?> root = apply(server, SyncServerTest.map("e", "Note", "k", "root", "b", null,
                "a", SyncServerTest.map("id", "root", "owner", "ann", "peer", "root")));
        assertEquals("ok", root.get("status"), String.valueOf(root));
        assertEquals("root", stored("root", "peer"));
        Map<?, ?> other = apply(server, SyncServerTest.map("e", "Note", "k", "n1", "b", null,
                "a", SyncServerTest.map("id", "n1", "owner", "ann", "peer", "n2")));
        assertEquals("refused", other.get("status"));
    }

    @ParameterizedTest
    @ValueSource(strings = {"SQLITE", "POSTGRES", "MYSQL", "SQLSERVER", "ORACLE"})
    void onlyARowTheUserReadsCanBeReferredTo(String engine) throws Exception {
        open(engine);
        Map<?, ?> own = push(server, "n1", "of-ann");
        assertEquals("ok", own.get("status"), String.valueOf(own));
        assertEquals("ok", push(server, "n2", null).get("status"));
        // Bob's, and one that never was, get the same answer.
        Map<?, ?> others = push(server, "n3", "of-bob");
        Map<?, ?> nobodys = push(server, "n4", "never");
        assertEquals("refused", others.get("status"));
        assertEquals("refused", nobodys.get("status"));
        assertEquals(nobodys.get("reason"), others.get("reason"));

        // The same goes for one that is changed.
        assertEquals("refused", change("n1", SyncServerTest.map("job", "of-ann"),
                SyncServerTest.map("job", "of-bob")).get("status"));
        assertEquals("refused", change("n1", SyncServerTest.map("job", "of-ann"),
                SyncServerTest.map("job", "never")).get("status"));

        office(s -> {
            assertEquals("of-ann", s.find(Note.class, "n1").job.id);
            assertSame(null, s.find(Note.class, "n2").job);
            assertSame(null, s.find(Note.class, "n3"));
        });

        assertEquals("ok", change("n1", SyncServerTest.map("job", "of-ann"), SyncServerTest.map("job", null))
                .get("status"));
        assertEquals(null, stored("n1", "job"));
        // It was there when the device changed it, and is not any more.
        Map<?, ?> late = change("n1", SyncServerTest.map("job", "of-bob"), SyncServerTest.map("job", "of-ann"));
        assertEquals("ok", late.get("status"));
        assertEquals(1, ((List<?>) late.get("conflicts")).size());
        assertEquals(null, stored("n1", "job"));
    }

    /// Rules can decide by what a row would refer to.
    @ParameterizedTest
    @ValueSource(strings = {"SQLITE", "POSTGRES", "MYSQL", "SQLSERVER", "ORACLE"})
    void rulesFollowAReferenceThatIsContested(String engine) throws Exception {
        open(engine);
        office(s -> s.persist(job("second", "second")));
        assertEquals("ok", push(server, "n1", "second").get("status"));
        rules.jobs = "";
        Map<?, ?> late = change("n1", SyncServerTest.map("job", null), SyncServerTest.map("job", "of-ann"));
        assertEquals("ok", late.get("status"), String.valueOf(late));
        assertEquals("of-ann", rules.jobs);
        assertEquals("of-ann", stored("n1", "job"));
    }

    /// What the device chose is not there any more, or not for its user, and the
    /// office chose something else. That is an ordinary conflict: the rest of the
    /// edit is stored, and the rules are not asked about a row that cannot be.
    @ParameterizedTest
    @ValueSource(strings = {"SQLITE", "POSTGRES", "MYSQL", "SQLSERVER", "ORACLE"})
    void aContestedReferenceToARowThatIsGoneLoses(String engine) throws Exception {
        open(engine);
        for (String gone : new String[] {"never", "of-bob"}) {
            String note = "n-" + gone;
            assertEquals("ok", push(server, note, "of-ann").get("status"));
            rules.jobs = "";
            Map<?, ?> late = change(note, SyncServerTest.map("job", null, "place.company", null, "place.number", null),
                    SyncServerTest.map("job", gone, "place.company", "acme", "place.number", "1"));
            assertEquals("ok", late.get("status"), String.valueOf(late));
            assertEquals("of-ann", stored(note, "job"));
            assertEquals("acme/1", at(note));
            assertEquals("", rules.jobs);
            Map<?, ?> conflict = (Map<?, ?>) ((List<?>) late.get("conflicts")).get(0);
            assertEquals(1, ((List<?>) late.get("conflicts")).size());
            assertEquals(Arrays.asList("job", gone, "of-ann", "server"), Arrays.asList(conflict.get("f"),
                    conflict.get("device"), conflict.get("server"), conflict.get("won")));
        }
        // Both columns of a place, one of which is the same.
        Map<?, ?> late = change("n-never", place("other", "2"), place("acme", "9"));
        assertEquals("ok", late.get("status"), String.valueOf(late));
        assertEquals(2, ((List<?>) late.get("conflicts")).size());
        assertEquals("acme/1", at("n-never"));
    }

    /// A row that was refused is not there to refer to until the user settled it.
    /// Refused for good, the second edit would have to be settled as well.
    @ParameterizedTest
    @ValueSource(strings = {"SQLITE", "POSTGRES", "MYSQL", "SQLSERVER", "ORACLE"})
    void whatRefersToARefusedRowWaitsForIt(String engine) throws Exception {
        open(engine);
        Device ann = new Device("ann");
        try {
            ann.settle(server);
            ann.edit(session -> {
                Note first = new Note();
                first.id = "first";
                first.owner = "ann";
                first.relate(0, session.find(Job.class, "of-ann"));
                session.persist(first);
            });
            ann.execute("UPDATE cn1_sync_op SET now = REPLACE(now, 'of-ann', 'nobody') WHERE row_key = 'first'");
            for (String id : new String[] {"second", "third"}) {
                ann.edit(session -> {
                    Note next = new Note();
                    next.id = id;
                    next.owner = "ann";
                    next.relate(2, session.find(Note.class, "second".equals(id) ? "first" : "second"));
                    session.persist(next);
                });
            }
            ann.edit(session -> session.find(Note.class, "first").relate(1, place(session, "acme", 1)));
            Map<?, ?> answer = Device.send(server, "ann", ann.request(10, 100));
            List<Object> outcomes = new java.util.ArrayList<Object>();
            for (Object result : (List<?>) answer.get("results")) {
                outcomes.add(((Map<?, ?>) result).get("status"));
            }
            assertEquals(Arrays.<Object>asList("refused", "waits", "waits", "waits"), outcomes);
            ann.apply(answer, 100, Integer.MAX_VALUE);
            assertEquals(1, ann.store(store -> store.refused()).size());
            // The device holds them back as well, from now on.
            assertEquals(false, ann.store(store -> Boolean.valueOf(store.canPush())).booleanValue());
            assertEquals(0, ((List<?>) ann.request(10, 100).get("push")).size());
            // Repaired, it goes with all that waited, in an order that works.
            ann.execute("UPDATE cn1_sync_op SET now = REPLACE(now, 'nobody', 'of-ann') WHERE row_key = 'first'");
            ann.store(store -> {
                store.retry(store.refused().get(0).id);
                return null;
            });
            assertEquals(1, ((List<?>) ann.request(10, 100).get("push")).size());
            ann.settle(server);
            assertEquals(0, ann.store(store -> store.refused()).size());
            assertEquals("second", stored("third", "peer"));
            assertEquals("first", stored("second", "peer"));
        } finally {
            ann.close();
        }
    }

    /// Two columns that name one row are one value. Half of the device's and half
    /// of the server's would be a third place, which nobody chose.
    @ParameterizedTest
    @ValueSource(strings = {"SQLITE", "POSTGRES", "MYSQL", "SQLSERVER", "ORACLE"})
    void aReferenceOfTwoColumnsIsMergedAsOne(String engine) throws Exception {
        open(engine);
        assertEquals("ok", push(server, "n1", null).get("status"));
        assertEquals("ok", change("n1", place(null, null), place("acme", "1")).get("status"));
        assertEquals("acme/1", at("n1"));
        // The office moves it, and the device goes to another company.
        assertEquals("ok", change("n1", place("acme", "1"), place("acme", "2")).get("status"));
        Map<?, ?> both = change("n1", place("acme", "1"), place("other", "1"));
        assertEquals("ok", both.get("status"));
        assertEquals("acme/2", at("n1"));
        assertEquals(2, ((List<?>) both.get("conflicts")).size(), "each column has its value kept");
        // Only one of the two differs, and the pair is somebody else's.
        assertEquals("refused", change("n1", place("acme", "2"), place("acme", "3")).get("status"));
        assertEquals("ok", change("n1", place("acme", "2"), place("other", "2")).get("status"));
        assertEquals("other/2", at("n1"));
    }

    /// A rule that lets the device have the first column lets it have both.
    @ParameterizedTest
    @ValueSource(strings = {"SQLITE", "POSTGRES", "MYSQL", "SQLSERVER", "ORACLE"})
    void aReferenceOfTwoColumnsIsOneQuestionInAnUpdate(String engine) throws Exception {
        open(engine);
        assertEquals("ok", push(server, "n1", null).get("status"));
        assertEquals("ok", change("n1", place(null, null), place("acme", "2")).get("status"));
        rules.companies = new java.util.ArrayList<String>();
        assertEquals("ok", change("n1", place("acme", "1"), place("other", "1")).get("status"));
        assertEquals(Arrays.asList("place.company"), rules.companies);
        assertEquals("other/1", at("n1"));
    }

    /// Whoever deletes a row is asked about such a reference once as well.
    @ParameterizedTest
    @ValueSource(strings = {"SQLITE", "POSTGRES", "MYSQL", "SQLSERVER", "ORACLE"})
    void aReferenceOfTwoColumnsIsOneQuestionInADeletion(String engine) throws Exception {
        open(engine);
        for (String number : new String[] {"1", "2"}) {
            String id = "n" + number;
            assertEquals("ok", push(server, id, null).get("status"));
            assertEquals("ok", change(id, place(null, null), place("acme", number)).get("status"));
            // The device knew another place: other in both columns, or in one.
            rules.companies = new java.util.ArrayList<String>();
            Map<?, ?> answer = change(id, place("other", "1"), null);
            assertEquals(Arrays.asList("place.company"), rules.companies);
            assertEquals("ok", answer.get("status"));
            rules.companies = null;
            office(s -> org.junit.jupiter.api.Assertions.assertNull(s.find(Note.class, id)));
        }
        assertEquals("ok", push(server, "n3", null).get("status"));
        assertEquals("ok", change("n3", place(null, null), place("acme", "1")).get("status"));
        rules.companies = new java.util.ArrayList<String>();
        change("n3", place("acme", "2"), null);
        assertEquals(Arrays.asList("place.company"), rules.companies);
    }

    private static Map<String, Object> place(String company, String number) {
        return SyncServerTest.map("place.company", company, "place.number", number);
    }

    private String at(String key) throws Exception {
        return stored(key, "place.company") + "/" + stored(key, "place.number");
    }

    interface Use {
        void with(Device device) throws Exception;
    }

    private void device(Use use) throws Exception {
        Device ann = new Device("ann");
        try {
            ann.settle(server);
            use.with(ann);
            assertEquals(0, ann.store(store -> store.refused()).size());
            assertEquals(0, ann.store(store -> store.pending()).intValue());
        } finally {
            ann.close();
        }
    }

    private interface Work {
        void run(Session session) throws Exception;
    }

    private void office(Work work) throws Exception {
        Session s = db.entities.openSession();
        try {
            s.beginTransaction();
            work.run(s);
            s.commitTransaction();
        } finally {
            s.close();
        }
    }

    private static Job job(String id, String title) {
        Job job = new Job();
        job.id = id;
        job.title = title;
        job.tech = "ann";
        return job;
    }

    private static Place place(Session session, String company, long number) {
        return session.find(Place.class,
                com.codename1.orm.session.Identifier.of(new Object[] {company, Long.valueOf(number)}));
    }

    /// Only one reference of the circle can be made afterwards, and it is not the
    /// one that closes it.
    @ParameterizedTest
    @ValueSource(strings = {"SQLITE", "POSTGRES", "MYSQL", "SQLSERVER", "ORACLE"})
    void aCircleIsOpenedWhereItCanBe(String engine) throws Exception {
        open(engine);
        device(ann -> {
            ann.edit(session -> {
                Customer customer = new Customer();
                customer.id = "cu";
                customer.owner = "ann";
                session.persist(customer);
                session.flush();
                Contact contact = new Contact();
                contact.id = "co";
                contact.owner = "ann";
                contact.customer = customer;
                session.persist(contact);
                session.flush();
                customer.refer(contact);
            });
            ann.settle(server);
            office(s -> {
                assertEquals("co", s.find(Customer.class, "cu").main.id);
                assertEquals("cu", s.find(Contact.class, "co").customer.id);
            });
        });
    }

    /// An update changed the identifier of what an edit in the queue refers to.
    @ParameterizedTest
    @ValueSource(strings = {"SQLITE", "POSTGRES", "MYSQL", "SQLSERVER", "ORACLE"})
    void aReferenceThisBuildCannotReadBlocksNothing(String engine) throws Exception {
        open(engine);
        device(ann -> {
            ann.edit(session -> session.persist(job("j1", "first")));
            ann.execute("UPDATE cn1_sync_tx SET refused = 1, reason = 'No.'");
            ann.execute("INSERT INTO cn1_sync_tx (uid, created, refused) VALUES ('later', 1, 0)");
            ann.execute("INSERT INTO cn1_sync_op (tx, entity, row_key, was, now) SELECT id, 'Note', 'n1', NULL,"
                    + " '2:id2:n113:place.company1:x12:place.number3:abc' FROM cn1_sync_tx WHERE uid = 'later'");
            assertEquals(Boolean.TRUE, ann.store(store -> store.canPush()));
            assertEquals(1, ((List<?>) ann.request(20, 100).get("push")).size());
            assertEquals(1, ann.store(store -> store.refused()).size());
            ann.execute("DELETE FROM cn1_sync_op");
            ann.execute("DELETE FROM cn1_sync_tx");
        });
    }

    /// An update of the app syncs an entity whose rows refer to one that is on
    /// its way, with an edit behind it.
    @ParameterizedTest
    @ValueSource(strings = {"SQLITE", "POSTGRES", "MYSQL", "SQLSERVER", "ORACLE"})
    void aFoundRowWaitsForWhatItRefersTo(String engine) throws Exception {
        open(engine);
        device(ann -> {
            ann.edit(session -> session.persist(job("j1", "first")));
            ann.edit(session -> session.persist(job("j2", "second")));
            ann.edit(session -> session.find(Job.class, "j2").title = "changed");
            ann.execute("INSERT INTO sync_note (id, owner, job_id) VALUES ('n1', 'ann', 'j1')");
            ann.execute("INSERT INTO sync_note (id, owner, job_id) VALUES ('n2', 'ann', 'j2')");
            ann.execute("INSERT INTO sync_note (id, owner, peer_id) VALUES ('n3', 'ann', 'n1')");
            ann.execute("INSERT INTO sync_note (id, owner) VALUES ('n4', 'ann')");
            ann.execute("DELETE FROM cn1_sync_state WHERE name = 'synced Note'");
            ann.store(store -> {
                store.open("ann");
                return null;
            });
            StringBuilder order = new StringBuilder();
            for (Object push : (List<?>) ann.request(20, 100).get("push")) {
                for (Object op : (List<?>) ((Map<?, ?>) push).get("ops")) {
                    order.append(((Map<?, ?>) op).get("k")).append(' ');
                }
            }
            assertEquals("n4 j1 n1 n3 j2 ", order.substring(0, 15));
            ann.edit(session -> session.persist(job("j3", "third")));
            ann.settle(server);
            assertEquals("j1", stored("n1", "job"));
            assertEquals("j2", stored("n2", "job"));
            assertEquals("n1", stored("n3", "peer"));
            office(s -> assertEquals("changed", s.find(Job.class, "j2").title));
        });
    }

    /// Settling the conflict about one column settles the reference.
    @ParameterizedTest
    @ValueSource(strings = {"SQLITE", "POSTGRES", "MYSQL", "SQLSERVER", "ORACLE"})
    void keepingAReferenceOfTwoColumnsKeepsBoth(String engine) throws Exception {
        open(engine);
        for (boolean keep : new boolean[] {true, false}) {
            String id = "keep" + keep;
            device(ann -> {
                ann.edit(session -> {
                    Note note = new Note();
                    note.id = id;
                    note.owner = "ann";
                    note.place = place(session, "acme", 1);
                    session.persist(note);
                });
                ann.settle(server);
                office(s -> s.find(Note.class, id).relate(1, place(s, "acme", 2)));
                ann.edit(session -> session.find(Note.class, id).relate(1, place(session, "other", 1)));
                ann.settle(server);
                ann.store(store -> {
                    List<com.codename1.impl.orm.sync.SyncStore.Conflict> found = store.conflicts();
                    assertEquals(2, found.size());
                    if (keep) {
                        store.keepDevice(found.get(0));
                    } else {
                        store.dismiss(found.get(1));
                    }
                    assertEquals(0, store.conflicts().size());
                    return null;
                });
                ann.settle(server);
                assertEquals(keep ? "other/1" : "acme/2", at(id));
            });
        }
    }

    /// Of two edits that lost, the user keeps the first: not half of each.
    @ParameterizedTest
    @ValueSource(strings = {"SQLITE", "POSTGRES", "MYSQL", "SQLSERVER", "ORACLE"})
    void keepingTheOlderOfTwoLostReferences(String engine) throws Exception {
        open(engine);
        device(ann -> {
            ann.edit(session -> {
                Note note = new Note();
                note.id = "n1";
                note.owner = "ann";
                note.place = place(session, "acme", 1);
                session.persist(note);
            });
            ann.settle(server);
            office(s -> s.find(Note.class, "n1").relate(1, place(s, "acme", 2)));
            ann.edit(session -> session.find(Note.class, "n1").relate(1, place(session, "other", 1)));
            ann.settle(server);
            office(s -> s.find(Note.class, "n1").relate(1, place(s, "acme", 3)));
            ann.edit(session -> session.find(Note.class, "n1").relate(1, place(session, "other", 3)));
            ann.settle(server);
            ann.store(store -> {
                assertEquals(4, store.conflicts().size());
                store.keepDevice(store.conflicts().get(0));
                assertEquals(0, store.conflicts().size());
                return null;
            });
            ann.settle(server);
            assertEquals("other/1", at("n1"));
        });
    }

    /// Two updates of the app, before the device was online: the second finds what
    /// a row of the first refers to.
    @ParameterizedTest
    @ValueSource(strings = {"SQLITE", "POSTGRES", "MYSQL", "SQLSERVER", "ORACLE"})
    void whatALaterUpdateFindsGoesFirst(String engine) throws Exception {
        open(engine);
        device(ann -> {
            ann.execute("INSERT INTO sync_job (id, title, tech, status, used_parts, version) VALUES"
                    + " ('o1', 'Old', 'ann', 'open', 0, 0)");
            ann.execute("INSERT INTO sync_note (id, owner, job_id) VALUES ('n9', 'ann', 'o1')");
            for (String entity : new String[] {"Note", "Job"}) {
                ann.execute("DELETE FROM cn1_sync_state WHERE name = 'synced " + entity + "'");
                ann.store(store -> {
                    store.open("ann");
                    return null;
                });
            }
            ann.settle(server);
            assertEquals(0, ann.store(store -> store.refused()).size());
            assertEquals("o1", stored("n9", "job"));
        });
    }

    /// A row takes a unique value that another gives up later in the transaction,
    /// and a third refers to it.
    @ParameterizedTest
    @ValueSource(strings = {"SQLITE", "POSTGRES", "MYSQL", "SQLSERVER", "ORACLE"})
    void whatRefersToAPostponedRowWaitsWithIt(String engine) throws Exception {
        open(engine);
        office(s -> s.remove(s.find(Job.class, "of-bob")));
        db.uniqueTitles();
        device(ann -> {
            ann.edit(session -> {
                Job made = job("made", "for now");
                session.persist(made);
                session.flush();
                Note note = new Note();
                note.id = "n1";
                note.owner = "ann";
                note.job = made;
                session.persist(note);
                session.flush();
                session.remove(session.find(Job.class, "of-ann"));
                session.flush();
                made.title = "x";
            });
            ann.settle(server);
            assertEquals("made", stored("n1", "job"));
        });
    }

    /// Its references are cleared before a row is deleted, which is no part of
    /// what the device tells the server, or the server its rules.
    @ParameterizedTest
    @ValueSource(strings = {"SQLITE", "POSTGRES", "MYSQL", "SQLSERVER", "ORACLE"})
    void aRowIsDeletedWithWhatItRefersTo(String engine) throws Exception {
        open(engine);
        device(ann -> {
            ann.edit(session -> {
                Note note = new Note();
                note.id = "gone";
                note.owner = "ann";
                note.relate(0, session.find(Job.class, "of-ann"));
                session.persist(note);
            });
            ann.settle(server);
            assertEquals("of-ann", stored("gone", "job"));
            ann.edit(session -> session.remove(session.find(Note.class, "gone")));
            ann.settle(server);
            assertEquals(0, ann.store(store -> store.conflicts()).size());
            office(s -> org.junit.jupiter.api.Assertions.assertNull(s.find(Note.class, "gone")));
            assertEquals(0, ann.all(Note.class).size());
        });
    }

    /// The server's own changes to a row show, although it was made anew here
    /// after a deletion the server refused.
    @ParameterizedTest
    @ValueSource(strings = {"SQLITE", "POSTGRES", "MYSQL", "SQLSERVER", "ORACLE"})
    void aRowMadeAnewAfterARefusedDeletionShowsWhatTheOfficeChanges(String engine) throws Exception {
        open(engine);
        rules.keepsAll = true;
        device(ann -> {
            ann.edit(session -> session.remove(session.find(Job.class, "of-ann")));
            ann.settle(server);
            ann.edit(session -> session.persist(job("of-ann", "mine")));
            ann.store(store -> {
                store.discard(store.refused().get(0).id);
                return null;
            });
            assertEquals("5:title4:mine ", ann.queued("of-ann"));
            ann.settle(server);
            office(s -> assertEquals("mine", s.find(Job.class, "of-ann").title));
            office(s -> s.find(Job.class, "of-ann").title = "theirs");
            ann.settle(server);
            ann.edit(session -> assertEquals("theirs", session.find(Job.class, "of-ann").title));
        });
    }

    /// Two rows made in one transaction may refer to each other. Neither can be
    /// stored before the other, so one reference is made afterwards.
    @ParameterizedTest
    @ValueSource(strings = {"SQLITE", "POSTGRES", "MYSQL", "SQLSERVER", "ORACLE"})
    void rowsThatReferToEachOther(String engine) throws Exception {
        open(engine);
        Device ann = new Device("ann");
        try {
            ann.settle(server);
            ann.edit(session -> {
                Note[] ring = new Note[3];
                for (int i = 0; i < ring.length; i++) {
                    ring[i] = new Note();
                    ring[i].id = "r" + i;
                    ring[i].owner = "ann";
                    session.persist(ring[i]);
                }
                session.flush();
                for (int i = 0; i < ring.length; i++) {
                    ring[i].relate(2, ring[(i + 1) % ring.length]);
                }
            });
            // And a chain that begins with its last link.
            ann.edit(session -> {
                Note[] chain = new Note[3];
                for (int i = chain.length - 1; i >= 0; i--) {
                    chain[i] = new Note();
                    chain[i].id = "c" + i;
                    chain[i].owner = "ann";
                    session.persist(chain[i]);
                }
                session.flush();
                chain[0].relate(2, chain[1]);
                chain[1].relate(2, chain[2]);
            });
            ann.settle(server);
            assertEquals(0, ann.store(store -> store.refused()).size());
            assertEquals(0, ann.store(store -> store.pending()).intValue());
            assertEquals("r1", stored("r0", "peer"));
            assertEquals("r2", stored("r1", "peer"));
            assertEquals("r0", stored("r2", "peer"));
            assertEquals("c1", stored("c0", "peer"));
            assertEquals("c2", stored("c1", "peer"));
        } finally {
            ann.close();
        }
    }

    private String stored(String key, String field) throws Exception {
        Session s = db.entities.openSession();
        try {
            NoteModel model = new NoteModel();
            Object value = model.get(s.find(Note.class, key), model.index(field));
            return value == null ? null : String.valueOf(value);
        } finally {
            s.close();
        }
    }

    private Map<?, ?> change(String key, Object before, Object after) throws Exception {
        return apply(server, SyncServerTest.map("e", "Note", "k", key, "b", before, "a", after));
    }

    private static Map<?, ?> push(SyncServer server, String key, String job) throws Exception {
        Map<String, Object> op = SyncServerTest.map("e", "Note", "k", key, "b", null,
                "a", SyncServerTest.map("id", key, "owner", "ann", "job", job));
        return apply(server, op);
    }

    private static Map<?, ?> apply(SyncServer server, Map<String, Object> op) throws Exception {
        Map<String, Object> request = SyncServerTest.map("push", Arrays.asList(SyncServerTest.map("id",
                "t" + System.nanoTime(), "ops", Arrays.asList(op))));
        Map<?, ?> answer = (Map<?, ?>) Json.parse(Json.write(server.sync("ann",
                (Map<?, ?>) Json.parse(Json.write(request)))));
        return (Map<?, ?>) ((List<?>) answer.get("results")).get(0);
    }
}
