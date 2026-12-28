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
import java.util.List;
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

    /// The clock moves on between looking for the rows and writing them.
    @Test
    void aBulkStatementReadsTheClockOnce() throws Exception {
        String visit = Visit.class.getName();
        Session s = entities.openSession();
        s.beginTransaction();
        long now = System.currentTimeMillis();
        for (int i = 0; i < 3000; i++) {
            Visit v = visit("t" + i, "new");
            v.hits = now + i;
            s.persist(v);
        }
        s.commitTransaction();
        seen.clear();
        s.beginTransaction();
        for (int i = 0; i < 2000; i++) {
            s.persist(visit("p" + i, "new"));
        }
        int changed = s.createQuery("UPDATE " + visit + " v SET v.note = 'x' WHERE v.hits >= CURRENT_TIMESTAMP")
                .executeUpdate();
        s.commitTransaction();
        s.close();
        assertEquals(2000 + changed, seen.size());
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
            public void committed(EntityModel<?> model, Object entity, int event) {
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
        s.createNativeQuery("UPDATE o SET n = v.id FROM other o, visit v", Object.class);
        assertEquals(Long.valueOf(0), s.createNativeQuery("SELECT COUNT(*) FROM visit", Long.class).first());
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
            public void committed(EntityModel<?> model, Object entity, int event) {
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
