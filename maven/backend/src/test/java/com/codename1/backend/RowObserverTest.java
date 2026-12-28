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
package com.codename1.backend;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.codename1.backend.orm.EntityManager;
import com.codename1.impl.orm.Attribute;
import com.codename1.impl.orm.CommitObserver;
import com.codename1.impl.orm.EntityModel;
import com.codename1.impl.orm.Models;
import com.codename1.impl.orm.RowChange;
import com.codename1.impl.orm.RowObserver;
import com.codename1.impl.orm.SessionImpl;
import com.codename1.orm.session.PersistenceException;
import com.codename1.orm.session.Session;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/// Every way a session can change a synced row is reported, in the transaction
/// that changes it, with the values before and after; nothing rolled back is.
class RowObserverTest {
    static class Visit {
        String id;
        String note;
        long hits;
    }

    static class VisitModel extends EntityModel<Visit> {
        private final Attribute[] attrs = {
            new Attribute("id", "id", Attribute.TEXT, true, false, false, false),
            new Attribute("note", "note", Attribute.TEXT, false, false, true, false),
            new Attribute("hits", "hits", Attribute.BIGINT, false, false, false, false)
        };
        @Override
        public Class<Visit> type() {
            return Visit.class;
        }
        @Override
        public String table() {
            return "visit";
        }
        @Override
        public String syncName() {
            return "Visit";
        }
        @Override
        public Attribute[] attributes() {
            return attrs;
        }
        @Override
        public boolean counter(int index) {
            return index == 2;
        }
        @Override
        public Visit create() {
            return new Visit();
        }
        @Override
        public Object get(Visit v, int i) {
            return i == 0 ? v.id : i == 1 ? v.note : (Object) Long.valueOf(v.hits);
        }
        @Override
        public void set(Visit v, int i, Object value) {
            if (i == 0) {
                v.id = (String) value;
            } else if (i == 1) {
                v.note = (String) value;
            } else {
                v.hits = ((Number) value).longValue();
            }
        }
    }

    private final List<RowChange> seen = new ArrayList<RowChange>();
    private boolean fail;
    private int committed;
    private DataSource pool;
    private EntityManager entities;

    @BeforeEach
    void open() throws Exception {
        Models.register(new VisitModel());
        Models.observeRows(new RowObserver() {
            @Override
            public Object beforeCommit(SessionImpl session, List<RowChange> changes) throws IOException {
                assertTrue(session.isTransactionActive(), "told outside the transaction");
                if (fail) {
                    throw new IOException("no room");
                }
                seen.addAll(changes);
                return Integer.valueOf(changes.size());
            }
            @Override
            public void committed(Object note) {
                committed += ((Integer) note).intValue();
            }
        });
        pool = DataSource.open(":memory:", 1);
        entities = EntityManager.open(pool);
        Session s = entities.openSession();
        s.createTables();
        s.close();
    }

    @AfterEach
    void close() {
        Models.observeRows(null);
        Models.unregister(Visit.class);
        pool.close();
    }

    private static Visit visit(String id, String note) {
        Visit v = new Visit();
        v.id = id;
        v.note = note;
        return v;
    }

    private void save(String... ids) {
        Session s = entities.openSession();
        s.beginTransaction();
        for (String id : ids) {
            s.persist(visit(id, "new"));
        }
        s.commitTransaction();
        s.close();
        seen.clear();
    }

    @Test
    void entityWritesCarryBeforeAndAfter() {
        Session s = entities.openSession();
        s.beginTransaction();
        s.persist(visit("a", "one"));
        s.commitTransaction();
        assertEquals(1, seen.size());
        assertNull(seen.get(0).before);
        assertArrayEquals(new Object[] {"a", "one", 0L}, seen.get(0).after);
        assertEquals(1, committed);
        seen.clear();

        s.beginTransaction();
        s.find(Visit.class, "a").note = "two";
        s.commitTransaction();
        assertEquals(1, seen.size());
        assertArrayEquals(new Object[] {"a", "one", 0L}, seen.get(0).before);
        assertArrayEquals(new Object[] {"a", "two", 0L}, seen.get(0).after);
        seen.clear();

        s.beginTransaction();
        s.find(Visit.class, "a");
        s.commitTransaction();
        assertTrue(seen.isEmpty(), "a read was reported as a write");

        s.beginTransaction();
        s.remove(s.find(Visit.class, "a"));
        s.commitTransaction();
        assertEquals(1, seen.size());
        assertNull(seen.get(0).after);
        assertEquals("a", seen.get(0).key());
        s.close();
    }

    @Test
    void aMergedCopyIsReported() {
        save("a");
        Session s = entities.openSession();
        s.beginTransaction();
        s.merge(visit("a", "from a form"));
        s.merge(visit("b", "not there before"));
        s.commitTransaction();
        s.close();
        assertEquals(2, seen.size());
        RowChange first = "a".equals(seen.get(0).key()) ? seen.get(0) : seen.get(1);
        RowChange second = first == seen.get(0) ? seen.get(1) : seen.get(0);
        assertArrayEquals(new Object[] {"a", "new", 0L}, first.before);
        assertArrayEquals(new Object[] {"a", "from a form", 0L}, first.after);
        assertNull(second.before);
        assertArrayEquals(new Object[] {"b", "not there before", 0L}, second.after);
    }

    @Test
    void statementsThatBypassEntitiesAreReported() {
        save("a", "b", "c");
        Session s = entities.openSession();
        s.beginTransaction();
        assertTrue(s.increment(Visit.class, "a", "hits", 3));
        s.commitTransaction();
        assertEquals(1, seen.size());
        assertEquals(0L, seen.get(0).before[2]);
        assertEquals(3L, seen.get(0).after[2]);
        seen.clear();

        String visit = Visit.class.getName();
        s.beginTransaction();
        assertEquals(2, s.createQuery("UPDATE " + visit + " v SET v.note = :n WHERE v.id <> :id")
                .setParameter("n", "bulk").setParameter("id", "a").executeUpdate());
        s.commitTransaction();
        assertEquals(2, seen.size());
        for (RowChange change : seen) {
            assertEquals("new", change.before[1]);
            assertEquals("bulk", change.after[1]);
        }
        seen.clear();

        s.beginTransaction();
        // The rows no longer match their own WHERE once updated.
        assertEquals(2, s.createQuery("UPDATE " + visit + " v SET v.note = :n WHERE v.note = :o")
                .setParameter("n", "again").setParameter("o", "bulk").executeUpdate());
        assertEquals(1, s.createQuery("DELETE FROM " + visit + " v WHERE v.id = :id")
                .setParameter("id", "b").executeUpdate());
        s.commitTransaction();
        assertEquals(3, seen.size());
        assertEquals("again", seen.get(0).after[1]);
        assertNull(seen.get(2).after);
        assertEquals("b", seen.get(2).key());
        seen.clear();

        // The rows are looked for twice, in a collection that can be read once.
        final java.util.Iterator<String> once = java.util.Arrays.asList("a", "c").iterator();
        Iterable<String> ids = () -> once;
        s.beginTransaction();
        assertEquals(2, s.createQuery("UPDATE " + visit + " v SET v.note = :n WHERE v.id IN :ids")
                .setParameter("n", "last").setParameter("ids", ids).executeUpdate());
        s.commitTransaction();
        assertEquals(2, seen.size());
        s.close();
    }

    /// A query keeps the caller's own collection, and asks it each time it runs.
    @Test
    void aStatementRunAgainReadsItsCollectionAgain() {
        save("a", "b");
        final List<String> wanted = new ArrayList<String>(java.util.Arrays.asList("a"));
        Iterable<String> live = () -> wanted.iterator();
        Session s = entities.openSession();
        s.beginTransaction();
        com.codename1.orm.session.JpqlQuery<Object> update = s.createQuery("UPDATE " + Visit.class.getName()
                + " v SET v.note = 'x' WHERE v.id IN :ids").setParameter("ids", live);
        assertEquals(1, update.executeUpdate());
        wanted.add("b");
        assertEquals(2, update.executeUpdate());
        s.commitTransaction();
        s.close();
        assertEquals(3, seen.size());
    }

    /// More rows than one statement names by their keys.
    @Test
    void aStatementWithASubqueryChangesEveryRowItFound() {
        String visit = Visit.class.getName();
        Session s = entities.openSession();
        s.beginTransaction();
        for (int i = 0; i < 1201; i++) {
            s.persist(visit("v" + i, "new"));
        }
        s.commitTransaction();
        seen.clear();
        String found = " WHERE v.id IN (SELECT o.id FROM " + visit + " o WHERE o.note = :o)";
        s.beginTransaction();
        assertEquals(1201, s.createQuery("UPDATE " + visit + " v SET v.note = :n" + found)
                .setParameter("n", "x").setParameter("o", "new").executeUpdate());
        String counted = "UPDATE " + visit + " v SET v.hits = (SELECT COUNT(o) FROM " + visit + " o)" + found;
        // It reads the table it changes. The servers refuse that for so many rows, see
        // SyncRecordingTest.
        assertEquals(1201, s.createQuery(counted).setParameter("o", "x").executeUpdate());
        assertEquals(1201, s.createQuery("DELETE FROM " + visit + " v" + found)
                .setParameter("o", "x").executeUpdate());
        s.commitTransaction();
        assertEquals(3603, seen.size());
        assertEquals("x", seen.get(1200).after[1]);
        assertEquals(1201L, seen.get(2401).after[2]);
        assertNull(seen.get(3602).after);
        s.close();
    }

    /// The clock moves on between looking for the rows and writing them. It has to
    /// be within the times of the rows then, so a slow machine tries again with
    /// later ones.
    @Test
    void aBulkStatementReadsTheClockOnce() throws Exception {
        String visit = Visit.class.getName();
        Session s = entities.openSession();
        long lead = 0;
        int changed = 0;
        for (int attempt = 0; attempt < 5 && (changed == 0 || changed == 3000); attempt++) {
            s.beginTransaction();
            long began = System.currentTimeMillis();
            for (int i = 0; i < 3000; i++) {
                Visit v = visit("t" + attempt + "-" + i, "new");
                v.hits = began + lead + i;
                s.persist(v);
            }
            s.commitTransaction();
            seen.clear();
            s.beginTransaction();
            for (int i = 0; i < 2000; i++) {
                s.persist(visit("p" + attempt + "-" + i, "new"));
            }
            long took = System.currentTimeMillis() - began;
            changed = s.createQuery("UPDATE " + visit + " v SET v.note = 'x' WHERE v.hits >= CURRENT_TIMESTAMP"
                    + " AND v.id LIKE :these").setParameter("these", "t" + attempt + "-%").executeUpdate();
            s.commitTransaction();
            assertEquals(2000 + changed, seen.size());
            lead = Math.max(0, took - 1500);
        }
        s.close();
        assertTrue(changed > 0 && changed < 3000, "The clock was never within the times: " + changed);
    }

    @Test
    void nothingRolledBackIsReported() {
        Session s = entities.openSession();
        s.beginTransaction();
        s.persist(visit("a", "gone"));
        s.flush();
        s.rollbackTransaction();
        s.beginTransaction();
        s.commitTransaction();
        assertTrue(seen.isEmpty());

        fail = true;
        s.beginTransaction();
        s.persist(visit("b", "unrecorded"));
        assertThrows(PersistenceException.class, s::commitTransaction);
        if (s.isTransactionActive()) {
            s.rollbackTransaction();
        }
        fail = false;
        assertEquals(0, committed, "told of a commit that did not happen");
        assertNull(s.find(Visit.class, "b"), "a row was kept although its change could not be recorded");
        s.close();
    }

    @Test
    void savepointRollbackForgetsItsWrites() throws Exception {
        final List<Object> told = new ArrayList<Object>();
        Transactions.Transaction outer = Transactions.begin(Transactions.REQUIRED, false, -1);
        Session s = Transactions.session(entities);
        ((SessionImpl) s).setCommitObserver(new CommitObserver() {
            @Override
            public Object noted(SessionImpl session, EntityModel<?> model) {
                return null;
            }
            @Override
            public void committed(EntityModel<?> model, Object entity, int event, Object note) {
                told.add(((Visit) entity).id);
            }
        });
        s.persist(visit("kept", "x"));
        Transactions.Transaction nested = Transactions.begin(Transactions.NESTED, false, -1);
        s.persist(visit("undone", "x"));
        s.flush();
        Transactions.afterThrow(nested, true);
        s.persist(visit("after", "x"));
        Transactions.commit(outer);

        List<Object> keys = new ArrayList<Object>();
        for (RowChange change : seen) {
            keys.add(change.key());
        }
        assertEquals(java.util.Arrays.asList("kept", "after"), keys);
        assertEquals(java.util.Arrays.asList("kept", "after"), told);
    }

    /// What failed inside a nested scope is undone with it, and the transaction
    /// around it carries on.
    @Test
    void aFailureInANestedScopeStaysThere() throws Exception {
        Transactions.Transaction outer = Transactions.begin(Transactions.REQUIRED, false, -1);
        Session s = Transactions.session(entities);
        s.persist(visit("kept", "x"));
        s.flush();
        Transactions.Transaction nested = Transactions.begin(Transactions.NESTED, false, -1);
        s.clear();
        s.persist(visit("kept", "again"));
        assertThrows(PersistenceException.class, s::flush);
        assertTrue(s.isRollbackOnly());
        Transactions.afterThrow(nested, true);
        assertFalse(s.isRollbackOnly());
        s.persist(visit("after", "x"));
        Transactions.commit(outer);
        Session look = entities.openSession();
        assertEquals("x", look.find(Visit.class, "kept").note);
        assertEquals("x", look.find(Visit.class, "after").note);
        look.close();
    }

    /// What records the rows runs last before the COMMIT and can still refuse it,
    /// so an observer such as the search index has to come after.
    @Test
    void anObserverIsToldAfterTheCommitAndNotBefore() throws Exception {
        final List<Object> told = new ArrayList<Object>();
        for (final boolean refused : new boolean[] {true, false}) {
            Transactions.Transaction tx = Transactions.begin(Transactions.REQUIRED, false, -1);
            Session s = Transactions.session(entities);
            ((SessionImpl) s).setCommitObserver(new CommitObserver() {
                @Override
                public Object noted(SessionImpl session, EntityModel<?> model) {
                    return null;
                }
                @Override
                public void committed(EntityModel<?> model, Object entity, int event, Object note) {
                    told.add(((Visit) entity).id);
                    if (told.size() == 1) {
                        throw new IllegalStateException("index");
                    }
                }
            });
            s.persist(visit("a", "x"));
            s.persist(visit("b", "x"));
            com.codename1.impl.backend.BackendAccess.get().atCommit(
                    new com.codename1.impl.backend.BackendAccess.CommitStep() {
                @Override
                public void record() throws IOException {
                    assertTrue(told.isEmpty());
                    if (refused) {
                        throw new IOException("rule");
                    }
                }
                @Override
                public void committed() {
                    told.add("step");
                }
            });
            assertThrows(TransactionException.class, () -> Transactions.commit(tx));
            assertEquals(refused ? java.util.Arrays.asList() : java.util.Arrays.asList("a", "b", "step"), told);
        }
        Session look = entities.openSession();
        assertEquals("x", look.find(Visit.class, "b").note);
        look.close();
    }

    /// A session that read a row before somebody else wrote it records what was
    /// there when it wrote, not what it remembers.
    @Test
    void whatWasThereIsWhatIsRecorded() throws Exception {
        save("a", "b");
        Session held = entities.openSession();
        Visit a = held.find(Visit.class, "a");
        Visit b = held.find(Visit.class, "b");
        Session other = entities.openSession();
        other.beginTransaction();
        other.find(Visit.class, "a").hits = 7;
        other.find(Visit.class, "b").note = "moved";
        other.commitTransaction();
        other.close();
        seen.clear();
        held.beginTransaction();
        a.note = "two";
        held.remove(b);
        held.commitTransaction();
        held.close();
        assertEquals(2, seen.size());
        for (RowChange change : seen) {
            if ("a".equals(change.key())) {
                assertArrayEquals(new Object[] {"a", "new", 7L}, change.before);
                assertArrayEquals(new Object[] {"a", "two", 7L}, change.after);
            } else {
                assertArrayEquals(new Object[] {"b", "moved", 0L}, change.before);
                assertNull(change.after);
            }
        }
    }

    /// The callback of the second row writes to the first, which is new as well.
    @Test
    void aWriteOfACallbackComesAfterTheInsert() throws Exception {
        for (String how : new String[] {"increment", "UPDATE", "DELETE"}) {
            final Session[] current = new Session[1];
            Models.register(new VisitModel() {
                @Override
                public void lifecycle(Visit visit, int event) {
                    if (event != 1 || !visit.id.startsWith("b")) {
                        return;
                    }
                    String first = "a" + how;
                    if ("increment".equals(how)) {
                        current[0].increment(Visit.class, first, "hits", 1);
                    } else {
                        current[0].createQuery("UPDATE".equals(how) ? "UPDATE " + Visit.class.getName()
                                + " v SET v.note = 'bulk' WHERE v.id = :id" : "DELETE FROM " + Visit.class.getName()
                                + " v WHERE v.id = :id", Object.class).setParameter("id", first)
                                .executeUpdate();
                    }
                }
            });
            seen.clear();
            Session s = entities.openSession();
            current[0] = s;
            s.beginTransaction();
            for (String id : new String[] {"a", "b"}) {
                Visit visit = new Visit();
                visit.id = id + how;
                visit.note = "one";
                s.persist(visit);
            }
            s.commitTransaction();
            s.close();
            assertEquals(3, seen.size(), how);
            assertNull(seen.get(0).before, how);
            assertArrayEquals(new Object[] {"a" + how, "one", 0L}, seen.get(0).after);
            RowChange last = seen.get(1).before == null ? seen.get(2) : seen.get(1);
            assertEquals("a" + how, last.key());
            assertArrayEquals(seen.get(0).after, last.before);
            if ("DELETE".equals(how)) {
                assertNull(last.after);
            } else {
                assertEquals("UPDATE".equals(how) ? "bulk" : "one", last.after[1]);
                assertEquals("UPDATE".equals(how) ? 0L : 1L, last.after[2]);
            }
        }
    }

    /// Removing one removes another in its callback, after the deletes began.
    @Test
    void aRowRemovedByACallbackIsTold() throws Exception {
        final Session[] current = new Session[1];
        Models.register(new VisitModel() {
            @Override
            public void lifecycle(Visit visit, int event) {
                if (event == 4 && "a".equals(visit.id)) {
                    current[0].remove(current[0].find(Visit.class, "b"));
                }
            }
        });
        Session s = entities.openSession();
        current[0] = s;
        s.beginTransaction();
        for (String id : new String[] {"a", "b"}) {
            Visit visit = new Visit();
            visit.id = id;
            visit.note = "of " + id;
            s.persist(visit);
        }
        s.commitTransaction();
        seen.clear();
        s.beginTransaction();
        s.find(Visit.class, "b");
        s.remove(s.find(Visit.class, "a"));
        s.commitTransaction();
        s.close();
        assertEquals(2, seen.size());
        for (RowChange change : seen) {
            assertEquals("of " + change.key(), change.before[1]);
            assertNull(change.after);
        }
    }

    /// The engine is opened by the first write to the index, and not while the
    /// transaction of that write is there: it has a database of its own.
    @Test
    void theFirstWriteToTheIndexIsNotLostInATransaction() throws Exception {
        java.io.File file = java.io.File.createTempFile("cn1search", ".db");
        java.util.Properties set = new java.util.Properties();
        set.setProperty("cn1.datasource.url", file.getPath());
        Tasks.Registry server = Tasks.open(Config.of(set, null));
        Object previous = Tasks.enter(server);
        Models.register(new VisitModel() {
            @Override
            public String searchIndex() {
                return "visits";
            }
        });
        try {
            Transactions.execute(() -> {
                Session s = entities.openSession();
                s.beginTransaction();
                s.persist(visit("a", "found"));
                s.commitTransaction();
                s.close();
                return null;
            });
            com.codename1.backend.search.SearchEngine engine = com.codename1.backend.search.SearchEngines.current();
            engine.refresh("visits");
            Map found = engine.get("visits", "a");
            assertEquals("found", found == null ? null : found.get("note"));
        } finally {
            Tasks.leave(previous);
            Tasks.shutdown(server, 0);
            file.delete();
        }
    }

    /// The callback writes the row that is being removed, past the entity.
    @Test
    void aRowIsRemovedAsItsCallbackLeftIt() throws Exception {
        final Session[] current = new Session[1];
        Models.register(new VisitModel() {
            @Override
            public void lifecycle(Visit visit, int event) {
                if (event == 4) {
                    current[0].createQuery("UPDATE " + Visit.class.getName() + " v SET v.note = 'left'", Object.class)
                            .executeUpdate();
                }
            }
        });
        Session s = entities.openSession();
        current[0] = s;
        s.beginTransaction();
        Visit visit = new Visit();
        visit.id = "a";
        visit.note = "came";
        s.persist(visit);
        s.commitTransaction();
        seen.clear();
        s.beginTransaction();
        s.remove(s.find(Visit.class, "a"));
        s.commitTransaction();
        s.close();
        RowChange last = seen.get(seen.size() - 1);
        assertNull(last.after);
        assertEquals("left", last.before[1]);
        assertEquals("left", last.seen[1]);
    }

    /// Where the target ends in the statements of each engine.
    @Test
    void theTargetOfANativeStatementIsFound() {
        Map<String, String> synced = Collections.singletonMap("jobs", "Job");
        for (String writes : new String[] {
            "UPDATE jobs SET x = 1",
            "UPDATE items JOIN crew USING (crew_id) JOIN jobs ON jobs.item = items.id SET jobs.title = 'x'",
            "UPDATE items i JOIN (SELECT id FROM crew WHERE active = 1) c ON c.id = i.crew "
                    + "JOIN jobs j ON j.item = i.id SET j.title = 'x'",
            "WITH c AS (SELECT id FROM crew WHERE active = 1) UPDATE jobs SET x = 1",
            "WITH c AS (SELECT id FROM crew WHERE active = 1) DELETE FROM jobs WHERE id IN (SELECT id FROM c)",
            "UPDATE # set aside\n jobs SET x = 1",
            "UPDATE items # '\n JOIN jobs ON 1 = 1 SET x = 1",
            "DELETE FROM jobs USING crew WHERE crew.id = jobs.crew",
            "DELETE j FROM items JOIN crew USING (crew_id) JOIN jobs j ON j.item = items.id",
            "UPDATE j SET x = 1 FROM jobs j",
            "UPDATE 'jobs' SET x = 1",
            "UPDATE OR IGNORE 'jobs' SET x = 1",
            "DELETE FROM 'jobs'",
            "DELETE FROM main.'jobs' WHERE id = 1",
            "INSERT INTO 'jobs' (id) VALUES (1)",
            "UPDATE items SET x = 1 OUTPUT inserted.id INTO jobs WHERE id = 1",
            "UPDATE items SET x = 1 WHERE id = 1 DELETE FROM jobs",
            "UPDATE items SET x = 1 UPDATE jobs SET x = 1",
            "DELETE FROM items WHERE id = 1 INSERT INTO dbo.jobs (id) VALUES (1)",
            "UPDATE dbo.jobs SET x = 1",
            "UPDATE j SET x = 1 FROM (SELECT x, ROW_NUMBER() OVER (ORDER BY id) AS rn FROM jobs) AS j WHERE j.rn = 1",
            "UPDATE (SELECT x FROM jobs WHERE id = 1) SET x = 2",
            "UPDATE app.jobs JOIN app.app ON app.app.id = app.jobs.id SET app.jobs.x = 1",
            "UPDATE shop.jobs, shop SET x = 1",
            "UPDATE items i JOIN crew c ON c.id = i.crew, jobs SET jobs.x = 1",
            "DELETE jobs FROM items",
            "DELETE jobs.* FROM jobs JOIN items ON items.id = jobs.item",
            "DELETE FROM j USING (jobs AS j JOIN crew)",
            "WITH j AS (SELECT * FROM jobs) UPDATE j SET x = 1",
            "WITH j AS (DELETE FROM jobs RETURNING id) SELECT id FROM j",
            "MERGE INTO jobs USING crew ON jobs.id = crew.id WHEN MATCHED THEN DELETE",
            "SELECT 1 DELETE FROM jobs",
            "SELECT 1 UPDATE j SET x = 1 FROM jobs j",
            "SELECT id INTO jobs FROM crew",
            "UPDATE items JOIN crew ON crew.id = CASE WHEN items.a = 1 THEN 1 ELSE 2 END, jobs SET jobs.x = 1",
            "UPDATE items JOIN crew ON value = 1, jobs SET jobs.x = 1",
            "UPDATE value, jobs SET jobs.x = 1",
            "UPDATE items value, jobs SET jobs.x = 1",
            "UPDATE items returning, jobs SET jobs.x = 1",
            "UPDATE output o, jobs SET jobs.x = 1",
            "UPDATE limit l, jobs SET jobs.x = 1",
            "DELETE FROM items OUTPUT deleted.id INTO jobs WHERE id = 1",
            // Which of these are written is not told apart from those that are read.
            "DELETE FROM items USING jobs WHERE jobs.item = items.id",
            "UPDATE items SET x = jobs.x FROM jobs WHERE jobs.item = items.id"
        }) {
            assertThrows(PersistenceException.class, () -> SessionImpl.checkNativeTarget(writes, synced), writes);
        }
        for (String reads : new String[] {
            "UPDATE items SET x = (SELECT COUNT(*) FROM jobs)",
            "UPDATE #jobless SET x = 1",
            "UPDATE items SET x = '# jobs' WHERE id = 1",
            "DELETE FROM items WHERE name NOT IN (SELECT title FROM jobs)",
            "DELETE FROM items WHERE owner IN (SELECT jobs FROM crew)",
            "INSERT INTO items (name) VALUES ('jobs')",
            "UPDATE items SET x = 'jobs'",
            "UPDATE items i JOIN crew c ON c.jobs = i.id SET i.x = 1",
            "UPDATE dbo.items JOIN crew ON crew.[jobs] = items.id SET x = 1",
            "MERGE INTO items USING crew ON items.id = crew.id WHEN MATCHED THEN UPDATE SET x = 1 "
                    + "WHEN NOT MATCHED THEN INSERT (id, jobs) VALUES (crew.id, 1)",
            "UPDATE items SET x = INSERT(jobs, 1, 1, 'x')",
            "UPDATE c SET n = 1 FROM customer c WHERE EXISTS (SELECT 1 FROM jobs c WHERE c.x = 1)",
            "UPDATE items SET x = REPLACE(y, 'a', 'b'), jobs = 1 WHERE jobs IS DISTINCT FROM jobs",
            "INSERT INTO items (id, jobs) VALUES (1, 2) ON DUPLICATE KEY UPDATE x = 1, jobs = 2",
            "UPDATE items SET x = 1 FROM crew WITH (NOLOCK) WHERE crew.jobs = 1",
            "UPDATE jobs.items SET x = 1",
            "UPDATE #jobs SET x = 1",
            "UPDATE @jobs SET x = 1",
            "DELETE FROM ##jobs WHERE x = 1",
            "DELETE FROM items OUTPUT deleted.id, deleted.jobs WHERE id = 1",
            "DELETE FROM items WHERE id = 1 RETURNING id, jobs",
            "INSERT INTO items (id, jobs) VALUE (1, 2) ON DUPLICATE KEY UPDATE jobs = 2",
            "MERGE INTO items USING crew ON items.id = crew.id WHEN MATCHED THEN UPDATE SET x = 1, jobs = 2",
            "UPDATE [jobs].items SET x = 1",
            "SELECT id FROM jobs FOR UPDATE",
            "SELECT j.id FROM jobs j JOIN crew c ON c.id = j.crew ORDER BY j.id",
            "SELECT REPLACE(title, 'a', 'b') FROM jobs",
            "WITH j AS (SELECT * FROM jobs) SELECT id FROM j"
        }) {
            try {
                SessionImpl.checkNativeTarget(reads, synced);
            } catch (PersistenceException refused) {
                throw new AssertionError(reads, refused);
            }
        }
    }

    @Test
    void nativeSqlMayReadASyncedTableButNotWriteIt() {
        Session s = entities.openSession();
        assertThrows(PersistenceException.class,
                () -> s.createNativeQuery("UPDATE \"visit\" SET note = 'x'", Object.class));
        assertThrows(PersistenceException.class,
                () -> s.createNativeQuery("delete from Visit where id = 'x'", Object.class));
        s.createNativeQuery("UPDATE other SET n = (SELECT COUNT(*) FROM visit)", Object.class);
        for (String target : new String[] {"FROM visit v", "FROM [visit] AS v WHERE v.id = 1", "FROM dbo.visit v"}) {
            assertThrows(PersistenceException.class,
                    () -> s.createNativeQuery("UPDATE v SET note = 'x' " + target, Object.class), target);
        }
        s.createNativeQuery("UPDATE o SET n = (SELECT MAX(id) FROM visit) FROM other o", Object.class);
        assertThrows(PersistenceException.class,
                () -> s.createNativeQuery("SELECT 1 DELETE FROM visit", Long.class));
        // A column, or the next table in a list, is no alias.
        s.createNativeQuery("UPDATE customer SET n = (SELECT COUNT(*) FROM visit WHERE visit.customer = customer.id)",
                Object.class);
        s.createNativeQuery("DELETE FROM customer WHERE id NOT IN (SELECT visit.customer FROM visit)", Object.class);
        assertEquals(Long.valueOf(0), s.createNativeQuery("SELECT COUNT(*) FROM visit", Long.class).first());
        Map<String, String> synced = java.util.Collections.singletonMap("visit", "Visit");
        for (String select : new String[] {"SELECT merge FROM visit", "SELECT id, merge FROM visit",
            "SELECT merge, id FROM visit", "SELECT merge AS m FROM visit", "SELECT merge m FROM visit",
            "SELECT id FROM visit ORDER BY merge", "SELECT truncate FROM visit", "SELECT id, truncate FROM visit",
            "UPDATE customer SET truncate = 1 WHERE id IN (SELECT id FROM visit)"}) {
            SessionImpl.checkNativeTarget(select, synced);
        }
        for (String write : new String[] {"SELECT 1 MERGE visit USING x ON 1 = 1 WHEN MATCHED THEN DELETE",
            "SELECT 1; merge into [visit] using x ON 1 = 1 WHEN MATCHED THEN DELETE", "TRUNCATE visit",
            "TRUNCATE TABLE visit", "SELECT 1 TRUNCATE TABLE visit", "SELECT 1; truncate visit"}) {
            assertThrows(PersistenceException.class, () -> SessionImpl.checkNativeTarget(write, synced));
        }
        // A quote in a name is written twice.
        for (String[] odd : new String[][] {{"a\"b", "\"a\"\"b\""}, {"a`b", "`a``b`"}, {"a]b", "[a]]b]"}}) {
            assertThrows(PersistenceException.class, () -> SessionImpl.checkNativeTarget("DELETE FROM " + odd[1],
                    java.util.Collections.singletonMap(odd[0], "Odd")), odd[1]);
        }
        assertThrows(IllegalStateException.class, () -> entities.dao(Visit.class));
        assertFalse(s.isTransactionActive());
        s.close();
    }

    static class Stamp {
        String id;
        String made;
        String first;
    }

    static class StampModel extends EntityModel<Stamp> {
        private final Attribute[] attrs = {
            new Attribute("id", "id", Attribute.TEXT, true, false, false, false),
            new Attribute("made", "made", Attribute.TEXT, false, false, true, false, null, 0, false, true),
            new Attribute("first", "first", Attribute.TEXT, false, false, true, false, null, 0, true, false)
        };
        @Override
        public Class<Stamp> type() {
            return Stamp.class;
        }
        @Override
        public String table() {
            return "stamp";
        }
        @Override
        public String syncName() {
            return "Stamp";
        }
        @Override
        public Attribute[] attributes() {
            return attrs;
        }
        @Override
        public Stamp create() {
            return new Stamp();
        }
        @Override
        public Object get(Stamp v, int i) {
            return i == 0 ? v.id : i == 1 ? v.made : v.first;
        }
        @Override
        public void set(Stamp v, int i, Object value) {
            if (i == 0) {
                v.id = (String) value;
            } else if (i == 1) {
                v.made = (String) value;
            } else {
                v.first = (String) value;
            }
        }
    }

    /// As [#aColumnThatIsNotWrittenIsReportedAsItIs], for a second write in the
    /// session that made the first.
    @Test
    void whatWasNotWrittenIsNotReportedLaterEither() {
        Models.register(new StampModel());
        try {
            Session s = entities.openSession();
            s.createTables();
            s.beginTransaction();
            Stamp stamp = new Stamp();
            stamp.id = "s";
            stamp.made = "not stored";
            stamp.first = "one";
            s.persist(stamp);
            s.flush();
            stamp.first = "not written";
            stamp.made = "1";
            s.flush();
            stamp.made = "2";
            s.commitTransaction();
            s.close();
            assertEquals(3, seen.size());
            assertArrayEquals(new Object[] {"s", null, "one"}, seen.get(0).after);
            assertArrayEquals(new Object[] {"s", null, "one"}, seen.get(1).before);
            assertArrayEquals(new Object[] {"s", "1", "one"}, seen.get(1).after);
            assertArrayEquals(new Object[] {"s", "2", "one"}, seen.get(2).after);
        } finally {
            Models.unregister(Stamp.class);
        }
    }

    /// An entity keeps its values over a bulk statement, but not the row.
    @Test
    void aWriteAfterABulkStatementReportsBoth() {
        save("a");
        Session s = entities.openSession();
        s.beginTransaction();
        Visit a = s.find(Visit.class, "a");
        s.createQuery("UPDATE " + Visit.class.getName() + " v SET v.note = 'bulk'").executeUpdate();
        a.hits = 5;
        s.commitTransaction();
        s.close();
        assertEquals(2, seen.size());
        assertArrayEquals(new Object[] {"a", "bulk", 0L}, seen.get(1).before);
        assertArrayEquals(new Object[] {"a", "bulk", 5L}, seen.get(1).after);
    }

    /// What is reported is what the table holds, not what the object says: some
    /// columns are left out of an INSERT, others out of an UPDATE.
    @Test
    void aColumnThatIsNotWrittenIsReportedAsItIs() {
        Models.register(new StampModel());
        try {
            Session s = entities.openSession();
            s.createTables();
            s.beginTransaction();
            Stamp stamp = new Stamp();
            stamp.id = "a";
            stamp.made = "not stored";
            stamp.first = "one";
            s.persist(stamp);
            s.commitTransaction();
            s.close();
            assertArrayEquals(new Object[] {"a", null, "one"}, seen.get(seen.size() - 1).after);
            s = entities.openSession();
            s.beginTransaction();
            stamp = s.find(Stamp.class, "a");
            stamp.made = "now";
            stamp.first = "not stored";
            s.commitTransaction();
            s.close();
            assertArrayEquals(new Object[] {"a", "now", "one"}, seen.get(seen.size() - 1).after);
        } finally {
            Models.unregister(Stamp.class);
        }
    }

    /// Another observer that fails after the commit must not keep this one from
    /// hearing that it happened.
    @Test
    void aCommitIsToldWhateverElseFails() {
        SessionImpl s = (SessionImpl) entities.openSession();
        s.setCommitObserver(new com.codename1.impl.orm.CommitObserver() {
            @Override
            public Object noted(SessionImpl session, EntityModel<?> model) {
                return null;
            }
            @Override
            public void committed(EntityModel<?> model, Object entity, int event, Object note) {
                throw new IllegalStateException("the index is down");
            }
        });
        s.beginTransaction();
        s.persist(visit("a", "one"));
        try {
            s.commitTransaction();
            org.junit.jupiter.api.Assertions.fail("the failure was swallowed");
        } catch (IllegalStateException expected) {
            assertEquals("the index is down", expected.getMessage());
        }
        assertEquals(1, committed);
        s.close();
    }
}
