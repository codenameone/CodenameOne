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
package com.codename1.backend.orm;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;

import com.codename1.backend.Database;
import com.codename1.backend.DataSource;
import com.codename1.backend.search.SearchEngine;
import com.codename1.backend.search.SearchIndexer;
import com.codename1.backend.search.SqlSearchEngine;
import com.codename1.impl.orm.BackendSqlAccess;
import com.codename1.impl.orm.EntityModel;
import com.codename1.impl.orm.SessionImpl;
import java.util.LinkedHashMap;
import java.util.Map;
import org.junit.jupiter.api.Test;

/// A searchable entity is indexed when its transaction commits, never when it
/// rolls back, and leaves the index when it is removed.
class SearchIndexerTest {
    static class Searchable extends ManagedSessionTest.Model {
        @Override
        public String searchIndex() {
            return "records";
        }
        @Override
        public boolean searchField(int index) {
            return index != 2;
        }
    }

    static com.codename1.impl.orm.Attribute[] textId(com.codename1.impl.orm.Attribute[] base) {
        com.codename1.impl.orm.Attribute[] out = base.clone();
        out[0] = new com.codename1.impl.orm.Attribute("id", "id", com.codename1.impl.orm.Attribute.TEXT,
                true, false, false, false);
        return out;
    }

    @Test
    void documentIdsFitTheEngineAlphabet() {
        assertEquals("42", SearchIndexer.documentId(new Searchable(), Long.valueOf(42)));
        Searchable textKeyed = new Searchable() {
            private final com.codename1.impl.orm.Attribute[] attrs = textId(super.attributes());
            @Override
            public com.codename1.impl.orm.Attribute[] attributes() {
                return attrs;
            }
        };
        assertEquals("a.0040b.002ecom", SearchIndexer.documentId(textKeyed, "a@b.com"));
        assertEquals("x.003ay_z", SearchIndexer.documentId(textKeyed, "x:y_z"));
    }

    /// A session opened inside a transaction is done before that is, which can
    /// still roll back. The index is elsewhere, so what gets there stays.
    @Test
    void aSessionInsideATransactionIndexesWhenThatCommits() throws Exception {
        DataSource pool = DataSource.open(":memory:", 1);
        SearchEngine engine = new SqlSearchEngine(DataSource.open(":memory:", 1), true);
        Map<String, EntityModel<?>> models = new LinkedHashMap<String, EntityModel<?>>();
        models.put(ManagedSessionTest.Record.class.getName(), new Searchable());
        try {
            SessionImpl first = new SessionImpl(new BackendSqlAccess(pool, null, pool.dialect()), models);
            first.createTables();
            first.close();
            engine.refresh("records");
            for (boolean fails : new boolean[] {true, false}) {
                final ManagedSessionTest.Record record = new ManagedSessionTest.Record();
                record.name = "blue shoes";
                com.codename1.backend.Transactions.Work work = () -> {
                    SessionImpl session = new SessionImpl(new BackendSqlAccess(pool, null, pool.dialect()), models);
                    session.setCommitObserver(SearchIndexer.to(engine));
                    session.beginTransaction();
                    session.persist(record);
                    session.commitTransaction();
                    session.close();
                    assertNull(elsewhere(engine, String.valueOf(record.id)));
                    record.name = "changed later";
                    if (fails) {
                        throw new java.io.IOException("undone");
                    }
                    return null;
                };
                if (fails) {
                    org.junit.jupiter.api.Assertions.assertThrows(java.io.IOException.class,
                            () -> com.codename1.backend.Transactions.execute(work));
                } else {
                    com.codename1.backend.Transactions.execute(work);
                }
                engine.refresh("records");
                Map doc = engine.get("records", String.valueOf(record.id));
                assertEquals(fails ? null : "blue shoes", doc == null ? null : doc.get("name"));
            }
        } finally {
            engine.close();
            pool.close();
        }
    }

    private static SessionImpl indexed(DataSource pool, Database db, Map<String, EntityModel<?>> models,
            SearchEngine engine) throws Exception {
        SessionImpl session = new SessionImpl(new BackendSqlAccess(pool, db, pool.dialect()), models);
        session.setCommitObserver(SearchIndexer.to(engine));
        return session;
    }

    private static void name(SessionImpl session, Object id, String name) {
        session.find(ManagedSessionTest.Record.class, id).name = name;
        session.flush();
    }

    /// Several sessions write in one transaction. What was written last is what
    /// the index has, in whichever sequence the sessions end, and what a session
    /// committed by itself is there although the transaction rolls back.
    @Test
    void theIndexFollowsTheWritesOfEverySession() throws Exception {
        java.io.File file = java.io.File.createTempFile("cn1index", ".db");
        DataSource pool = DataSource.open(file.getPath(), 2);
        Database own = Database.open(":memory:");
        SearchEngine engine = new SqlSearchEngine(DataSource.open(":memory:", 1), true);
        Map<String, EntityModel<?>> models = new LinkedHashMap<String, EntityModel<?>>();
        models.put(ManagedSessionTest.Record.class.getName(), new Searchable());
        try {
            ManagedSessionTest.Record record = new ManagedSessionTest.Record();
            record.name = "first";
            SessionImpl setup = indexed(pool, null, models, engine);
            setup.createTables();
            setup.beginTransaction();
            setup.persist(record);
            setup.commitTransaction();
            setup.close();
            for (boolean lateFirst : new boolean[] {true, false}) {
                String last = "late " + lateFirst;
                com.codename1.backend.Transactions.execute(() -> {
                    SessionImpl early = indexed(pool, null, models, engine);
                    early.beginTransaction();
                    name(early, record.id, "early");
                    SessionImpl late = indexed(pool, null, models, engine);
                    late.beginTransaction();
                    name(late, record.id, last);
                    for (SessionImpl ending : lateFirst ? new SessionImpl[] {late, early}
                            : new SessionImpl[] {early, late}) {
                        ending.commitTransaction();
                        ending.close();
                    }
                    return null;
                });
                engine.refresh("records");
                assertEquals(last, engine.get("records", String.valueOf(record.id)).get("name"));
            }

            SessionImpl apart = indexed(pool, own, models, engine);
            apart.createTables();
            ManagedSessionTest.Record kept = new ManagedSessionTest.Record();
            kept.name = "apart";
            org.junit.jupiter.api.Assertions.assertThrows(java.io.IOException.class,
                    () -> com.codename1.backend.Transactions.execute(() -> {
                        apart.beginTransaction();
                        apart.persist(kept);
                        apart.commitTransaction();
                        throw new java.io.IOException("undone");
                    }));
            apart.close();
            engine.refresh("records");
            assertEquals("apart", engine.get("records", String.valueOf(kept.id)).get("name"));
        } finally {
            engine.close();
            own.close();
            pool.close();
            file.delete();
        }
    }

    /// A session on a connection of its own commits, and waits with the index for the
    /// transaction around it. One that this is set aside for writes the same
    /// row meanwhile, and has its turn first.
    @Test
    void whatWasWrittenLaterStaysInTheIndex() throws Exception {
        java.io.File file = java.io.File.createTempFile("cn1index", ".db");
        DataSource pool = DataSource.open(file.getPath(), 2);
        Database own = Database.open(file.getPath());
        SearchEngine engine = new SqlSearchEngine(DataSource.open(":memory:", 1), true);
        Map<String, EntityModel<?>> models = new LinkedHashMap<String, EntityModel<?>>();
        models.put(ManagedSessionTest.Record.class.getName(), new Searchable());
        try {
            ManagedSessionTest.Record record = new ManagedSessionTest.Record();
            record.name = "first";
            SessionImpl setup = indexed(pool, null, models, engine);
            setup.createTables();
            setup.beginTransaction();
            setup.persist(record);
            setup.commitTransaction();
            setup.close();
            com.codename1.backend.Transactions.execute(() -> {
                SessionImpl early = indexed(pool, own, models, engine);
                early.beginTransaction();
                name(early, record.id, "early");
                early.commitTransaction();
                early.close();
                com.codename1.backend.Transactions.execute(
                        com.codename1.backend.annotations.Propagation.REQUIRES_NEW, false, -1,
                        com.codename1.backend.annotations.Isolation.DEFAULT, () -> {
                            SessionImpl late = indexed(pool, null, models, engine);
                            late.beginTransaction();
                            name(late, record.id, "late");
                            late.commitTransaction();
                            late.close();
                            return null;
                        });
                // What is remembered of that is still needed.
                System.gc();
                return null;
            });
            engine.refresh("records");
            assertEquals("late", engine.get("records", String.valueOf(record.id)).get("name"));
        } finally {
            engine.close();
            own.close();
            pool.close();
            file.delete();
        }
    }

    /// The older write is under way, and slow, when the newer comes. It may fail
    /// for good then, or its failure not be logged.
    @org.junit.jupiter.params.ParameterizedTest
    @org.junit.jupiter.params.provider.ValueSource(strings = {"", "write", "log"})
    void aSlowWriteDoesNotReplaceANewerOne(String fails) throws Exception {
        final java.util.concurrent.CountDownLatch begun = new java.util.concurrent.CountDownLatch(1);
        final java.util.concurrent.CountDownLatch go = new java.util.concurrent.CountDownLatch(1);
        final Map<String, Object> stored = new java.util.concurrent.ConcurrentHashMap<String, Object>();
        SearchEngine engine = (SearchEngine) java.lang.reflect.Proxy.newProxyInstance(getClass().getClassLoader(),
                new Class[] {SearchEngine.class}, (proxy, method, args) -> {
                    if ("index".equals(method.getName())) {
                        Object name = ((Map) args[2]).get("name");
                        if ("old".equals(name)) {
                            begun.countDown();
                            go.await(60, java.util.concurrent.TimeUnit.SECONDS);
                            if ("write".equals(fails)) {
                                throw new StackOverflowError("on purpose");
                            }
                            if ("log".equals(fails)) {
                                throw new java.io.IOException("on purpose");
                            }
                        }
                        stored.put((String) args[1], name);
                        return null;
                    }
                    return "hashCode".equals(method.getName()) ? (Object) Integer.valueOf(1)
                            : Boolean.valueOf("equals".equals(method.getName()) && proxy == args[0]);
                });
        final SearchIndexer indexer = SearchIndexer.to(engine);
        final Searchable model = new Searchable();
        final ManagedSessionTest.Record old = new ManagedSessionTest.Record();
        old.id = 7L;
        old.name = "old";
        final Object first = indexer.noted(null, model);
        ManagedSessionTest.Record changed = new ManagedSessionTest.Record();
        changed.id = 7L;
        changed.name = "new";
        Object second = indexer.noted(null, model);
        Thread slow = new Thread(() -> indexer.committed(model, old, com.codename1.impl.orm.CommitObserver.UPDATED, first));
        final Throwable[] thrown = new Throwable[1];
        slow.setUncaughtExceptionHandler((thread, error) -> thrown[0] = error);
        slow.setDaemon(true);
        if ("log".equals(fails)) {
            com.codename1.backend.log.Logging.setSink((level, logger, line, error) -> {
                throw new IllegalStateException("on purpose");
            });
        }
        slow.start();
        try {
            org.junit.jupiter.api.Assertions.assertTrue(begun.await(60, java.util.concurrent.TimeUnit.SECONDS));
            indexer.committed(model, changed, com.codename1.impl.orm.CommitObserver.UPDATED, second);
        } finally {
            go.countDown();
            slow.join(60000);
            com.codename1.backend.log.Logging.setSink(null);
        }
        assertEquals("new", stored.get("7"));
        assertEquals("write".equals(fails) ? StackOverflowError.class
                : "log".equals(fails) ? IllegalStateException.class : null,
                thrown[0] == null ? null : thrown[0].getClass());
    }

    /// What somebody outside the transaction finds.
    private static Object elsewhere(SearchEngine engine, String id) throws Exception {
        java.util.concurrent.FutureTask<Object> look = new java.util.concurrent.FutureTask<Object>(() -> {
            engine.refresh("records");
            return engine.get("records", id);
        });
        Thread thread = new Thread(look);
        thread.setDaemon(true);
        thread.start();
        return look.get(60, java.util.concurrent.TimeUnit.SECONDS);
    }

    @Test
    void indexesOnCommitOnly() throws Exception {
        Database db = Database.open(":memory:");
        SearchEngine engine = new SqlSearchEngine(DataSource.open(":memory:", 1), true);
        Map<String, EntityModel<?>> models = new LinkedHashMap<String, EntityModel<?>>();
        models.put(ManagedSessionTest.Record.class.getName(), new Searchable());
        SessionImpl session = new SessionImpl(new BackendSqlAccess(null, db, db.dialect()), models);
        try {
            session.setCommitObserver(SearchIndexer.to(engine));
            session.createTables();

            session.beginTransaction();
            ManagedSessionTest.Record dropped = new ManagedSessionTest.Record();
            dropped.name = "rolled back";
            session.persist(dropped);
            session.flush();
            String droppedId = String.valueOf(dropped.id);
            session.rollbackTransaction();
            engine.refresh("records");
            assertNull(engine.get("records", droppedId));

            session.beginTransaction();
            ManagedSessionTest.Record kept = new ManagedSessionTest.Record();
            kept.name = "blue shoes";
            kept.counter = 7;
            session.persist(kept);
            session.commitTransaction();
            String id = String.valueOf(kept.id);
            engine.refresh("records");
            Map doc = engine.get("records", id);
            assertNotNull(doc);
            assertEquals("blue shoes", doc.get("name"));
            assertFalse(doc.containsKey("counter"));
            assertFalse(doc.containsKey("bytes"));

            session.beginTransaction();
            kept.name = "red shoes";
            session.commitTransaction();
            engine.refresh("records");
            assertEquals("red shoes", engine.get("records", id).get("name"));

            session.beginTransaction();
            session.remove(kept);
            session.commitTransaction();
            engine.refresh("records");
            assertNull(engine.get("records", id));
        } finally {
            session.close();
            engine.close();
            db.close();
        }
    }
}
